package com.modify.vivo.mod

/**
 * 公共基础设施：
 *  - ModLog：统一日志（tag = ModifyVIVO-Mod）
 *  - ModFiles：按 /data/bbkcore/modifyvivo/<module>/ 定位配置文件
 *  - ModImages：位图按 mtime 缓存，避免重复解码
 *
 * 目录约定与文件格式详见 docs/injection/02-配置与UI.md。
 */

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

object ModImages {
    private data class Entry(val mtime: Long, val bitmap: Bitmap)

    private val cache = ConcurrentHashMap<String, Entry>()

    fun load(file: File?): Bitmap? {
        file ?: return null
        val mtime = file.lastModified()
        cache[file.absolutePath]?.let { if (it.mtime == mtime) return it.bitmap }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        cache[file.absolutePath] = Entry(mtime, bitmap)
        return bitmap
    }
}
