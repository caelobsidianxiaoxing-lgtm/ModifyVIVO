package com.modify.vivo.mod

/**
 * 公共基础设施：
 *  - ModLog：统一日志（tag = ModifyVIVO-Mod）
 *  - ModFiles：按 /data/bbkcore/modifyvivo/<module>/ 定位配置文件
 *  - ModCache：ModFiles 的热路径缓存（注入层每个控件都会读配置，必须缓存）
 *  - ModImages：位图按 mtime 缓存 + 按屏幕尺寸降采样，避免整窗大图吃光宿主内存
 *
 * 目录约定与文件格式详见 docs/injection/02-配置与UI.md。
 */

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object ModLog {
    private const val TAG = "ModifyVIVO-Mod"

    fun i(msg: String) {
        Log.i(TAG, msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        Log.e(TAG, msg, t)
    }
}

/**
 * 统一的素材/配置定位：
 * 按顺序在多个根目录里找 <模块id>/<文件名>，没有就退回根目录直接找。
 *
 * 目录约定（全部按模块隔离）：
 *   /data/adb/modifyvivo/<module>/texts.txt     原文本==>新文本
 *   /data/adb/modifyvivo/<module>/bg.png        窗口背景
 *   /data/adb/modifyvivo/<module>/alpha.txt     透明度 0-255
 *   /data/adb/modifyvivo/<module>/icons.txt     资源名==>图片文件名
 *   /data/adb/modifyvivo/<module>/alpha_map.txt 资源名==>透明度
 *   /data/adb/modifyvivo/<module>/scope.txt     额外作用域包名（一行一个）
 */
object ModFiles {
    // 目标进程（设置、SystemUI 等）没有 root，/data/adb 权限为 700 读不到，
    // 所以配置放到 777 的 /data/bbkcore 下，老路径作为兼容保留。
    private val roots = listOf(
        "/data/bbkcore/modifyvivo",
        "/data/bbkcore/vigourbg",
        "/data/adb/modifyvivo",
        "/storage/emulated/0/Download/ModifyVIVO",
    )

    fun find(module: String, name: String): File? {
        for (root in roots) {
            val inModule = File(File(root, module), name)
            if (inModule.isFile) return inModule
            val direct = File(root, name)
            if (direct.isFile) return direct
        }
        return null
    }

    fun readText(module: String, name: String): String? =
        runCatching { find(module, name)?.readText() }.getOrNull()

    fun readMap(module: String, name: String): Map<String, String> {
        val raw = readText(module, name) ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        raw.lineSequence().forEach { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) return@forEach
            val idx = t.indexOf("==>")
            if (idx <= 0) return@forEach
            result[t.substring(0, idx).trim()] = t.substring(idx + 3).trim()
        }
        return result
    }

    fun readInt(module: String, name: String): Int? =
        readText(module, name)?.trim()?.toIntOrNull()

    fun readList(module: String, name: String): List<String> =
        (readText(module, name) ?: "")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

    fun mtime(module: String, name: String): Long = find(module, name)?.lastModified() ?: 0L
}

/**
 * 配置读取缓存。
 *
 * **为什么必须有这层**：`ModFiles.find` 每次要遍历 4 个根目录、每个根目录两次 `isFile`
 * （最多 8 次 stat），而注入层在 `TextView.setText`、每个控件 attach 时都会读配置。
 * 设置页一屏上百个控件就是上千次 stat + 若干次整文件读取，全部跑在宿主主线程上，
 * 表现就是滑动掉帧、返回桌面卡顿。
 *
 * 策略：按 key 缓存，**500ms 内不再碰文件系统**。UI 写完配置最多半秒生效，
 * 对「改完重启目标应用」的用法完全够用；需要立刻生效时调 [clear]。
 */
object ModCache {
    private const val THROTTLE_MS = 500L

    private class TextSlot(@Volatile var value: String?, @Volatile var checkedAt: Long)
    private class IntSlot(@Volatile var value: Int?, @Volatile var checkedAt: Long)
    private class FlagSlot(@Volatile var value: Boolean, @Volatile var checkedAt: Long)

    private val texts = ConcurrentHashMap<String, TextSlot>()
    private val ints = ConcurrentHashMap<String, IntSlot>()
    private val flags = ConcurrentHashMap<String, FlagSlot>()
    private val files = ConcurrentHashMap<String, TextSlot>()

    private fun fresh(checkedAt: Long): Boolean =
        SystemClock.elapsedRealtime() - checkedAt < THROTTLE_MS

    private fun key(module: String, name: String): String = "$module/$name"

    fun text(module: String, name: String): String? {
        val k = key(module, name)
        texts[k]?.let { if (fresh(it.checkedAt)) return it.value }
        val v = ModFiles.readText(module, name)
        texts[k] = TextSlot(v, SystemClock.elapsedRealtime())
        return v
    }

    fun int(module: String, name: String): Int? {
        val k = key(module, name)
        ints[k]?.let { if (fresh(it.checkedAt)) return it.value }
        val v = text(module, name)?.trim()?.toIntOrNull()
        ints[k] = IntSlot(v, SystemClock.elapsedRealtime())
        return v
    }

    fun exists(module: String, name: String): Boolean {
        val k = key(module, name)
        flags[k]?.let { if (fresh(it.checkedAt)) return it.value }
        val v = ModFiles.find(module, name) != null
        flags[k] = FlagSlot(v, SystemClock.elapsedRealtime())
        return v
    }

    /** 素材文件定位也要缓存：AssetLocator 在每控件路径上被调用 */
    fun filePath(module: String, name: String): String? {
        val k = key(module, name)
        files[k]?.let { if (fresh(it.checkedAt)) return it.value }
        val v = ModFiles.find(module, name)?.absolutePath
        files[k] = TextSlot(v, SystemClock.elapsedRealtime())
        return v
    }

    fun mtime(module: String, name: String): Long {
        val path = filePath(module, name) ?: return 0L
        return runCatching { File(path).lastModified() }.getOrDefault(0L)
    }

    /** 配置刚被改写时清空，下一次读取立刻回源 */
    fun clear() {
        texts.clear()
        ints.clear()
        flags.clear()
        files.clear()
    }
}

object ModImages {
    private class Entry(val mtime: Long, val bitmap: Bitmap)

    /** 最多同时缓存 8 张图；被挤出去的只丢引用（不 recycle，可能还被 Drawable 持有） */
    private const val MAX_CACHED = 8

    /** 解码上限：超过这个边长就按 2 的幂降采样。窗口背景是 FILL 铺满，2400 足够。 */
    private const val MAX_SIDE = 2400

    private val lock = Any()

    private val cache = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_CACHED
    }

    fun load(file: File?): Bitmap? {
        file ?: return null
        val path = file.absolutePath
        val mtime = file.lastModified()

        synchronized(lock) {
            cache[path]?.let { if (it.mtime == mtime) return it.bitmap }
        }

        val bitmap = decode(file) ?: return null
        synchronized(lock) { cache[path] = Entry(mtime, bitmap) }
        return bitmap
    }

    /**
     * 先读边界再按 [MAX_SIDE] 降采样。
     *
     * 以前直接 `BitmapFactory.decodeFile` 全尺寸解码：一张 4K 壁纸就是 30-50MB，
     * 而且注入进设置 / SystemUI / 桌面三个进程各留一份，很容易把宿主顶到 OOM。
     */
    private fun decode(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)

        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        if (maxDim > 0) {
            while (maxDim / sample > MAX_SIDE) sample *= 2
        }

        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }.getOrNull()
}
