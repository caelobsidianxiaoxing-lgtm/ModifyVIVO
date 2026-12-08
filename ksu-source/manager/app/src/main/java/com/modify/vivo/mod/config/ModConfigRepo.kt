package com.modify.vivo.mod.config

/**
 * App 侧配置读写。
 *
 * 为什么需要 root：
 *  目标进程（设置/SystemUI）读的是 /data/bbkcore/modifyvivo 下的文件，
 *  而 App 自身受 SELinux 限制读不了该目录，所以：
 *   - 写：先写 cacheDir，再用 root cp + chmod 644
 *   - 读：优先读私有预览副本；没有则用 root cat 到缓存再 chown 给 App
 *
 * 另外负责：强停目标应用、强制截屏开关、品牌/型号属性、升级伪装开关。
 */

import android.net.Uri
import com.modify.vivo.ksuApp
import com.modify.vivo.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 读写各功能模块的配置文件（/data/bbkcore/modifyvivo/<module>/）。
 * 目标进程没有 root，所以文件必须放在 777 的 /data/bbkcore 下；
 * 本应用通过 root shell 写文件并统一 chmod 644。
 */
object ModConfigRepo {
    private const val ROOT = "/data/bbkcore/modifyvivo"

    private fun dirOf(module: String) = "$ROOT/$module"

    // ------------------------------------------------------------ 写盘打点（保序）
    // 每个 root 命令都记一次时间戳，restartApps 等「写盘静默」之后再杀进程，
    // 避免「先 force-stop、后落盘」导致应用不生效。
    private val activeShells = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var lastShellAt = 0L

    /** 所有 root 命令的统一入口（带打点），失败返回空串 */
    private fun sh(cmd: String): String {
        activeShells.incrementAndGet()
        lastShellAt = android.os.SystemClock.elapsedRealtime()
        return try {
            runCatching { ShellUtils.fastCmd(getRootShell(), cmd) }.getOrDefault("")
        } finally {
            lastShellAt = android.os.SystemClock.elapsedRealtime()
            activeShells.decrementAndGet()
        }
    }

    /** 等到连续 [quietMs] 没有新的 root 命令在跑（最多等 [timeoutMs]） */
    private suspend fun awaitConfigSettled(quietMs: Long = 350L, timeoutMs: Long = 20_000L) {
        val start = android.os.SystemClock.elapsedRealtime()
        while (android.os.SystemClock.elapsedRealtime() - start < timeoutMs) {
            val idle = android.os.SystemClock.elapsedRealtime() - lastShellAt
            if (activeShells.get() == 0 && idle >= quietMs) return
            kotlinx.coroutines.delay(50)
        }
    }

    /** 单引号转义，供 root shell 拼接用户输入 */
    private fun String.shellQuote(): String = "'" + replace("'", "'\\''") + "'"

    /**
     * 本地预览副本：目标进程需要 /data/bbkcore 下的文件，
     * 但本应用（untrusted_app）读不到该目录，所以保存时在应用私有目录留一份给预览用。
     */
    private fun previewFile(module: String, name: String) =
        File(ksuApp.filesDir, "previews/${module}_$name")

    private fun keepPreview(module: String, name: String, source: File) {
        runCatching {
            val target = previewFile(module, name)
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

    suspend fun read(module: String, name: String): String = withContext(Dispatchers.IO) {
        runCatching {
            sh("cat '${dirOf(module)}/$name' 2>/dev/null")
        }.getOrDefault("")
    }

    suspend fun write(module: String, name: String, content: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(ksuApp.cacheDir, "modifyvivo_cfg_${module}_$name")
                tmp.writeText(content)
                sh(
                    "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                        "chmod 644 '${dirOf(module)}/$name' && rm -f '${tmp.absolutePath}'"
                )
                tmp.delete()
                true
            }.getOrDefault(false)
        }

    suspend fun saveImage(module: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(ksuApp.cacheDir, "modifyvivo_bg_${module}.img")
            ksuApp.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            keepPreview(module, "bg.png", tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/bg.png' && " +
                    "chmod 644 '${dirOf(module)}/bg.png'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    suspend fun delete(module: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            runCatching { previewFile(module, name).delete() }
            sh("rm -f '${dirOf(module)}/$name'")
            true
        }.getOrDefault(false)
    }

    suspend fun exists(module: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            sh("[ -f '${dirOf(module)}/$name' ] && echo yes || echo no")
                .contains("yes")
        }.getOrDefault(false)
    }

    /** 读入相册图片，按屏幕比例裁切 + 应用效果后保存为 bg.png */
    suspend fun saveProcessedBackground(
        module: String,
        uri: Uri,
        offset: Float,
        mode: Int,
        alphaPct: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = ksuApp.contentResolver.openInputStream(uri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input)
            } ?: return@runCatching false

            val metrics = ksuApp.resources.displayMetrics
            val outW = metrics.widthPixels.coerceAtLeast(1)
            val outH = metrics.heightPixels.coerceAtLeast(1)

            val processed = ImageProcessor.process(src, outW, outH, offset, mode, alphaPct)
                ?: run { src.recycle(); return@runCatching false }

            val tmp = File(ksuApp.cacheDir, "modifyvivo_bg_${module}.png")
            tmp.outputStream().use { out ->
                processed.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            src.recycle()
            processed.recycle()

            keepPreview(module, "bg.png", tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/bg.png' && " +
                    "chmod 644 '${dirOf(module)}/bg.png'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    /** 直接读取已保存的背景图（目录 777 / 文件 644，本应用可读） */
    suspend fun loadBackground(module: String): android.graphics.Bitmap? = loadImage(module, "bg.png")

    /** 预览相册里的原图（裁切前） */
    suspend fun previewUri(uri: Uri, maxSize: Int = 1080): android.graphics.Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                ksuApp.contentResolver.openInputStream(uri)?.use { input ->
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeStream(input, null, options)
                    var sample = 1
                    while (options.outWidth / sample > maxSize || options.outHeight / sample > maxSize) {
                        sample *= 2
                    }
                    ksuApp.contentResolver.openInputStream(uri)?.use { again ->
                        android.graphics.BitmapFactory.decodeStream(
                            again, null,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                        )
                    }
                }
            }.getOrNull()
        }

    /** 头像：自动中心裁切为正方形并缩放到 512，存为 avatar.png */
    suspend fun saveAvatar(module: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = ksuApp.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val side = minOf(src.width, src.height)
            val x = (src.width - side) / 2
            val y = (src.height - side) / 2
            val square = android.graphics.Bitmap.createBitmap(src, x, y, side, side)
            val scaled = android.graphics.Bitmap.createScaledBitmap(square, 512, 512, true)

            // 真正裁成圆形：圆外透明
            val out = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(out)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.BitmapShader(
                scaled,
                android.graphics.Shader.TileMode.CLAMP,
                android.graphics.Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(256f, 256f, 256f, paint)

            val tmp = File(ksuApp.cacheDir, "modifyvivo_avatar_${module}.png")
            tmp.outputStream().use { stream ->
                out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
            src.recycle()
            if (square !== src) square.recycle()
            if (scaled !== square) scaled.recycle()
            out.recycle()

            keepPreview(module, "avatar.png", tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/avatar.png' && " +
                    "chmod 644 '${dirOf(module)}/avatar.png'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    suspend fun loadAvatar(module: String): android.graphics.Bitmap? = loadImage(module, "avatar.png")

    /** 通用命名图片保存：module 目录下的 name（如 card_a.png） */
    suspend fun saveImageAs(module: String, uri: Uri, name: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(ksuApp.cacheDir, "modifyvivo_${module}_$name")
                ksuApp.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                } ?: return@runCatching false
                keepPreview(module, name, tmp)
                sh(
                    "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                        "chmod 644 '${dirOf(module)}/$name'"
                )
                tmp.delete()
                true
            }.getOrDefault(false)
        }

    /**
     * 游戏侧边栏 / 卡包这类「悬浮面板」素材：解码 → 可选反色 → 限长边 1600 → 写入。
     *
     * 不裁比例：侧边栏高度随面板走，硬裁会把人脸/图标切掉。
     * 反色用于「素材是黑底白线、面板也是黑的」这种看不见的情况。
     */
    suspend fun savePanelImage(
        module: String,
        uri: Uri,
        name: String,
        invertColors: Boolean = false,
        maxSide: Int = 1600,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = ksuApp.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val longest = maxOf(src.width, src.height)
            val scaled = if (longest > maxSide) {
                val ratio = maxSide.toFloat() / longest
                android.graphics.Bitmap.createScaledBitmap(
                    src,
                    (src.width * ratio).toInt().coerceAtLeast(1),
                    (src.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                src
            }
            val work = if (scaled.isMutable) scaled
            else scaled.copy(android.graphics.Bitmap.Config.ARGB_8888, true) ?: return@runCatching false
            if (invertColors) ImageProcessor.invert(work)

            val tmp = File(ksuApp.cacheDir, "modifyvivo_${module}_$name")
            tmp.outputStream().use { work.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            if (work !== scaled) work.recycle()
            if (scaled !== src) scaled.recycle()
            src.recycle()

            keepPreview(module, name, tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                    "chmod 644 '${dirOf(module)}/$name' && chmod 755 '$ROOT'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    suspend fun loadImage(module: String, name: String): android.graphics.Bitmap? =        withContext(Dispatchers.IO) {
            runCatching {
                val local = previewFile(module, name)
                if (local.isFile) {
                    android.graphics.BitmapFactory.decodeFile(local.absolutePath)?.let { return@runCatching it }
                }
                // 老图片没有本地副本时，用 root 拷贝一份到缓存再读（app 自己读不了 /data/bbkcore）
                val cacheCopy = File(ksuApp.cacheDir, "pv_${module}_${name.replace('/', '_')}")
                val uid = android.os.Process.myUid()
                sh(
                    "cat '${dirOf(module)}/$name' > '${cacheCopy.absolutePath}' 2>/dev/null && " +
                        "chown $uid:$uid '${cacheCopy.absolutePath}'"
                )
                val bitmap = if (cacheCopy.isFile) {
                    android.graphics.BitmapFactory.decodeFile(cacheCopy.absolutePath)
                } else null
                runCatching { cacheCopy.delete() }
                bitmap
            }.getOrNull()
        }

    /** 保存原图（未加工），供预览实时套用效果；最大宽度限制避免占用过大 */
    suspend fun saveSource(module: String, uri: Uri, maxWidth: Int = 1440): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ksuApp.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, options)
                }
                var sample = 1
                while (options.outWidth / sample > maxWidth) sample *= 2

                val src = ksuApp.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(
                        it, null,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                    )
                } ?: return@runCatching false

                val tmp = File(ksuApp.cacheDir, "modifyvivo_src_${module}.png")
                tmp.outputStream().use { src.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                src.recycle()

                keepPreview(module, "src.png", tmp)
                sh(
                    "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/src.png' && " +
                        "chmod 644 '${dirOf(module)}/src.png'"
                )
                tmp.delete()
                true
            }.getOrDefault(false)
        }

    /** 用已保存的原图 + 当前参数生成最终背景 bg.png */
    suspend fun applyBackgroundFromSource(
        module: String,
        offset: Float,
        mode: Int,
        alphaPct: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = loadImage(module, "src.png") ?: return@runCatching false
            val metrics = ksuApp.resources.displayMetrics
            val out = ImageProcessor.process(
                src,
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                offset, mode, alphaPct,
            ) ?: run { src.recycle(); return@runCatching false }

            val tmp = File(ksuApp.cacheDir, "modifyvivo_bg_${module}.png")
            tmp.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            src.recycle()
            out.recycle()

            keepPreview(module, "bg.png", tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/bg.png' && " +
                    "chmod 644 '${dirOf(module)}/bg.png'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    /** 按目标比例自动中心裁切后保存（用于卡片、侧边栏等固定比例素材） */
    suspend fun saveCroppedImage(
        module: String,
        uri: Uri,
        name: String,
        aspectW: Float,
        aspectH: Float,
        baseWidth: Int = 1440,
        fadePercent: Int = 0,
        spreadPercent: Int = 0,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = ksuApp.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val outW = baseWidth
            val outH = (baseWidth * aspectH / aspectW).toInt().coerceAtLeast(1)
            val processed = ImageProcessor.process(src, outW, outH, 0.5f, ImageProcessor.MODE_NONE, 0)
                ?: run { src.recycle(); return@runCatching false }
            if (fadePercent > 0) ImageProcessor.applyTopFade(processed, fadePercent)
            if (spreadPercent > 0) ImageProcessor.applyRadialSpread(processed, spreadPercent)

            val tmp = File(ksuApp.cacheDir, "modifyvivo_${module}_$name")
            tmp.outputStream().use { processed.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            src.recycle()
            processed.recycle()

            keepPreview(module, name, tmp)
            sh(
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                    "chmod 644 '${dirOf(module)}/$name'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    /**
     * 拨号整块底图：用户只选一张，自动裁成 1440×1170，
     * 上半 900px 给键区（keypad.png），下半 270px 给底部（bottom.png）。
     *
     * 真机 y 范围：键区约 1650-2550，底部约 2650-2820，合计约 1170。
     */
    suspend fun saveDialpadCombined(module: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = ksuApp.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val outW = 1440
            val outH = 1170
            val processed = ImageProcessor.process(src, outW, outH, 0.5f, ImageProcessor.MODE_NONE, 0)
                ?: run { src.recycle(); return@runCatching false }

            val keyH = 900
            val bottomH = outH - keyH

            val keyBmp = android.graphics.Bitmap.createBitmap(processed, 0, 0, outW, keyH)
            val bottomBmp = android.graphics.Bitmap.createBitmap(processed, 0, keyH, outW, bottomH)

            writeBitmap(module, "keypad.png", keyBmp)
            writeBitmap(module, "bottom.png", bottomBmp)
            writeBitmap(module, "bg.png", processed)

            src.recycle()
            processed.recycle()
            keyBmp.recycle()
            bottomBmp.recycle()
            true
        }.getOrDefault(false)
    }

    private fun writeBitmap(module: String, name: String, bitmap: android.graphics.Bitmap) {
        val tmp = File(ksuApp.cacheDir, "modifyvivo_${module}_$name")
        tmp.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        keepPreview(module, name, tmp)
        sh(
            "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                "chmod 644 '${dirOf(module)}/$name'"
        )
        tmp.delete()
    }

    /** 应用配置后强停目标应用，让 Hook 重新加载 */
    suspend fun restartApps(vararg packages: String) = withContext(Dispatchers.IO) {
        // 关键时序：页面里的「应用」是 scope.launch{ 写文件 }，这里以前紧接着就 force-stop，
        // 结果是先杀进程、后落盘 —— 用户看到的就是「点了没反应 / 只生效一半」。
        // 现在先等写盘静默，再重启。
        awaitConfigSettled()
        runCatching {
            val cmd = packages.joinToString("; ") { "am force-stop $it" }
            sh(cmd)
        }
    }

    /** 全局暂停全部注入 */
    suspend fun setAllPaused(paused: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (paused) {
                sh("mkdir -p /data/bbkcore/modifyvivo && echo 1 > /data/bbkcore/modifyvivo/disable")
            } else {
                sh("rm -f /data/bbkcore/modifyvivo/disable")
            }
        }
    }

    suspend fun isAllPaused(): Boolean = withContext(Dispatchers.IO) {
        runCatching { File("/data/bbkcore/modifyvivo/disable").isFile }.getOrDefault(false)
    }

    /** 强制截屏开关文件（目标进程读取，/data/bbkcore 可读） */
    suspend fun setNoShot(enabled: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val dir = "/data/bbkcore/modifyvivo"
            if (enabled) {
                sh("mkdir -p '$dir' && echo 1 > '$dir/noshot' && chmod 644 '$dir/noshot'")
            } else {
                sh("rm -f '$dir/noshot'")
            }
        }
    }

    suspend fun isNoShotEnabled(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            File("/data/bbkcore/modifyvivo/noshot").isFile
        }.getOrDefault(false)
    }

    /** 隐藏/恢复 vivo·iQOO 品牌大字：改 ro.vivo.product.series 并写开机脚本 */
    suspend fun setIqooHidden(hide: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val series = if (hide) "vivo" else "IQOO"
            val script = "/data/adb/service.d/zz_iqoo_hide.sh"
            val cmd = buildString {
                append("resetprop -n ro.vivo.product.series ").append(series)
                append("; resetprop -n persist.vivo.product.series ").append(series)
                if (hide) {
                    append("; mkdir -p /data/adb/service.d")
                    append("; printf '#!/system/bin/sh\\n/data/adb/ksu/bin/resetprop -n ro.vivo.product.series vivo\\n' > ")
                    append(script)
                    append("; chmod 755 ").append(script)
                } else {
                    append("; rm -f ").append(script)
                }
            }
            sh("PATH=/data/adb/ksu/bin:\$PATH; " + cmd)
        }
    }

    /** 改型号大字：先保存原始值，再改属性 */
    suspend fun setModelName(name: String) = withContext(Dispatchers.IO) {
        runCatching {
            if (name.isBlank()) return@runCatching
            val origFile = File(ksuApp.filesDir, "orig_market_name.txt")
            if (!origFile.isFile) {
                val origin = sh("getprop ro.vivo.market.name").trim()
                if (origin.isNotEmpty()) origFile.writeText(origin)
            }
            // 名字里可能有空格 / 引号 / 分号：整体单引号转义，否则会被 root shell 当命令执行
            val quoted = name.shellQuote()
            sh(
                "PATH=/data/adb/ksu/bin:\$PATH; " +
                    "resetprop -n ro.vivo.market.name $quoted; " +
                    "resetprop -n ro.product.model $quoted",
            )
        }
    }

    /** 恢复原始型号 */
    suspend fun restoreModelName() = withContext(Dispatchers.IO) {
        runCatching {
            val origFile = File(ksuApp.filesDir, "orig_market_name.txt")
            val saved = if (origFile.isFile) origFile.readText().trim() else ""
            // 没有历史记录时回退到本机默认（V2505A / iQOO 15）
            val origin = saved.ifEmpty { "V2505A" }
            if (origin.isNotEmpty()) {
                sh(
                    "PATH=/data/adb/ksu/bin:\$PATH; " +
                        "resetprop -n ro.vivo.market.name '$origin'; " +
                        "resetprop -n ro.product.model '$origin'",
                )
            }
            // 市场名恢复为默认显示名
            if (saved.isEmpty()) {
                sh(
                    "PATH=/data/adb/ksu/bin:\$PATH; resetprop -n ro.vivo.market.name 'iQOO 15'",
                )
            }
            origFile.delete()
        }
    }

    /** 读取当前品牌属性，供 UI 显示 */
    suspend fun currentSeries(): String = withContext(Dispatchers.IO) {
        runCatching {
            sh("getprop ro.vivo.product.series").trim()
        }.getOrDefault("")
    }

    /** 系统升级伪装开关（写入目标进程可读的目录） */
    suspend fun setUpdateFake(enabled: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (enabled) {
                sh("mkdir -p /data/bbkcore/modifyvivo/update_fake && rm -f /data/bbkcore/modifyvivo/update_fake/off && echo 1 > /data/bbkcore/modifyvivo/update_fake/on && chmod 644 /data/bbkcore/modifyvivo/update_fake/on")
            } else {
                sh("rm -f /data/bbkcore/modifyvivo/update_fake/on && echo 1 > /data/bbkcore/modifyvivo/update_fake/off && chmod 644 /data/bbkcore/modifyvivo/update_fake/off")
            }
        }
    }

    // ------------------------------------------------------------ 系统升级联网

    private const val UPDATER_PKG = "com.bbk.updater"
    private const val BLOCK_SCRIPT = "/data/adb/service.d/zz_block_updater.sh"

    private fun updaterUid(): Int? = runCatching {
        val out = sh("dumpsys package " + UPDATER_PKG + " | grep -m1 userId=")
        Regex("userId=(\\d+)").find(out)?.groupValues?.get(1)?.toInt()
    }.getOrNull()

    /**
     * 禁止系统升级器联网。
     *
     * 红点和「检测到新版本」都是升级器联网查到之后才会出现，
     * 直接断掉它的出口，系统自己就会安静下来，界面保持原样。
     * 规则同时写进 /data/adb/service.d 以便重启后自动恢复。
     */
    suspend fun setBlockUpdater(block: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val uid = updaterUid() ?: return@runCatching
            val shell = getRootShell()
            val rule = "-m owner --uid-owner " + uid + " -j DROP"
            if (block) {
                ShellUtils.fastCmd(shell, "iptables -C OUTPUT " + rule + " 2>/dev/null || iptables -I OUTPUT " + rule)
                ShellUtils.fastCmd(shell, "mkdir -p /data/adb/service.d")
                val script = "#!/system/bin/sh\niptables -C OUTPUT " + rule + " 2>/dev/null || iptables -I OUTPUT " + rule + "\n"
                ShellUtils.fastCmd(shell, "printf '%s' '" + script + "' > " + BLOCK_SCRIPT)
                ShellUtils.fastCmd(shell, "chmod 755 " + BLOCK_SCRIPT)
            } else {
                ShellUtils.fastCmd(shell, "iptables -D OUTPUT " + rule + " 2>/dev/null || true")
                ShellUtils.fastCmd(shell, "rm -f " + BLOCK_SCRIPT)
            }
            File("/data/bbkcore/modifyvivo").mkdirs()
            File("/data/bbkcore/modifyvivo/updater_block").writeText(if (block) "1" else "0")
        }
    }

    suspend fun isUpdaterBlocked(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            File("/data/bbkcore/modifyvivo/updater_block").readText().trim() == "1"
        }.getOrDefault(false)
    }

    suspend fun isUpdateFakeEnabled(): Boolean = withContext(Dispatchers.IO) {
        runCatching { !File("/data/bbkcore/modifyvivo/update_fake/off").isFile }.getOrDefault(false)
    }
}
