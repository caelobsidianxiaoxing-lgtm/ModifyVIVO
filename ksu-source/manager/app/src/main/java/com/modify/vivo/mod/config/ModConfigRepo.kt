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
import com.modify.vivo.appCtx
import com.modify.vivo.util.RootShell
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

    /**
     * 本地预览副本：目标进程需要 /data/bbkcore 下的文件，
     * 但本应用（untrusted_app）读不到该目录，所以保存时在应用私有目录留一份给预览用。
     */
    private fun previewFile(module: String, name: String) =
        File(appCtx.filesDir, "previews/${module}_$name")

    private fun keepPreview(module: String, name: String, source: File) {
        runCatching {
            val target = previewFile(module, name)
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

    suspend fun read(module: String, name: String): String = withContext(Dispatchers.IO) {
        runCatching {
            ShellUtils.fastCmd(RootShell.get(), "cat '${dirOf(module)}/$name' 2>/dev/null")
        }.getOrDefault("")
    }

    suspend fun write(module: String, name: String, content: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(appCtx.cacheDir, "modifyvivo_cfg_${module}_$name")
                tmp.writeText(content)
                ShellUtils.fastCmd(
                    RootShell.get(),
                    "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                        "chmod 644 '${dirOf(module)}/$name' && rm -f '${tmp.absolutePath}'"
                )
                tmp.delete()
                true
            }.getOrDefault(false)
        }

    suspend fun saveImage(module: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(appCtx.cacheDir, "modifyvivo_bg_${module}.img")
            appCtx.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            keepPreview(module, "bg.png", tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
            ShellUtils.fastCmd(RootShell.get(), "rm -f '${dirOf(module)}/$name'")
            true
        }.getOrDefault(false)
    }

    suspend fun exists(module: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ShellUtils.fastCmd(RootShell.get(), "[ -f '${dirOf(module)}/$name' ] && echo yes || echo no")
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
            val src = appCtx.contentResolver.openInputStream(uri)?.use { input ->
                android.graphics.BitmapFactory.decodeStream(input)
            } ?: return@runCatching false

            val metrics = appCtx.resources.displayMetrics
            val outW = metrics.widthPixels.coerceAtLeast(1)
            val outH = metrics.heightPixels.coerceAtLeast(1)

            val processed = ImageProcessor.process(src, outW, outH, offset, mode, alphaPct)
                ?: return@runCatching false

            val tmp = File(appCtx.cacheDir, "modifyvivo_bg_${module}.png")
            tmp.outputStream().use { out ->
                processed.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            src.recycle()
            processed.recycle()

            keepPreview(module, "bg.png", tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeStream(input, null, options)
                    var sample = 1
                    while (options.outWidth / sample > maxSize || options.outHeight / sample > maxSize) {
                        sample *= 2
                    }
                    appCtx.contentResolver.openInputStream(uri)?.use { again ->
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
            val src = appCtx.contentResolver.openInputStream(uri)?.use {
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

            val tmp = File(appCtx.cacheDir, "modifyvivo_avatar_${module}.png")
            tmp.outputStream().use { stream ->
                out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
            src.recycle()
            if (square !== src) square.recycle()
            if (scaled !== square) scaled.recycle()
            out.recycle()

            keepPreview(module, "avatar.png", tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
                val tmp = File(appCtx.cacheDir, "modifyvivo_${module}_$name")
                appCtx.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                } ?: return@runCatching false
                keepPreview(module, name, tmp)
                ShellUtils.fastCmd(
                    RootShell.get(),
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
            val src = appCtx.contentResolver.openInputStream(uri)?.use {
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

            val tmp = File(appCtx.cacheDir, "modifyvivo_${module}_$name")
            tmp.outputStream().use { work.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            if (work !== scaled) work.recycle()
            if (scaled !== src) scaled.recycle()
            src.recycle()

            keepPreview(module, name, tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
                val cacheCopy = File(appCtx.cacheDir, "pv_${module}_${name.replace('/', '_')}")
                val uid = android.os.Process.myUid()
                ShellUtils.fastCmd(
                    RootShell.get(),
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
                appCtx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, options)
                }
                var sample = 1
                while (options.outWidth / sample > maxWidth) sample *= 2

                val src = appCtx.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(
                        it, null,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                    )
                } ?: return@runCatching false

                val tmp = File(appCtx.cacheDir, "modifyvivo_src_${module}.png")
                tmp.outputStream().use { src.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                src.recycle()

                keepPreview(module, "src.png", tmp)
                ShellUtils.fastCmd(
                    RootShell.get(),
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
            val metrics = appCtx.resources.displayMetrics
            val out = ImageProcessor.process(
                src,
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                offset, mode, alphaPct,
            ) ?: return@runCatching false

            val tmp = File(appCtx.cacheDir, "modifyvivo_bg_${module}.png")
            tmp.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            src.recycle()
            out.recycle()

            keepPreview(module, "bg.png", tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
            val src = appCtx.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val outW = baseWidth
            val outH = (baseWidth * aspectH / aspectW).toInt().coerceAtLeast(1)
            val processed = ImageProcessor.process(src, outW, outH, 0.5f, ImageProcessor.MODE_NONE, 0)
                ?: return@runCatching false
            if (fadePercent > 0) ImageProcessor.applyTopFade(processed, fadePercent)
            if (spreadPercent > 0) ImageProcessor.applyRadialSpread(processed, spreadPercent)

            val tmp = File(appCtx.cacheDir, "modifyvivo_${module}_$name")
            tmp.outputStream().use { processed.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            src.recycle()
            processed.recycle()

            keepPreview(module, name, tmp)
            ShellUtils.fastCmd(
                RootShell.get(),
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
            val src = appCtx.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it)
            } ?: return@runCatching false

            val outW = 1440
            val outH = 1170
            val processed = ImageProcessor.process(src, outW, outH, 0.5f, ImageProcessor.MODE_NONE, 0)
                ?: return@runCatching false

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
        val tmp = File(appCtx.cacheDir, "modifyvivo_${module}_$name")
        tmp.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        keepPreview(module, name, tmp)
        ShellUtils.fastCmd(
            RootShell.get(),
            "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                "chmod 644 '${dirOf(module)}/$name'"
        )
        tmp.delete()
    }

    /** 应用配置后强停目标应用，让 Hook 重新加载 */
    suspend fun restartApps(vararg packages: String) = withContext(Dispatchers.IO) {
        runCatching {
            val cmd = packages.joinToString("; ") { "am force-stop $it" }
            ShellUtils.fastCmd(RootShell.get(), cmd)
        }
    }

    // ------------------------------------------------------------ 全局开关

    /**
     * resetprop 在不同 root 方案里位置不一样（Magisk 是 subcommand，KernelSU/APatch 是独立二进制），
     * 统一做一个探测前缀，后面接 `$_RP -n <key> <value>`。
     */
    private const val RP = "if command -v resetprop >/dev/null 2>&1; then _RP=resetprop; " +
        "elif [ -x /data/adb/ksu/bin/resetprop ]; then _RP=/data/adb/ksu/bin/resetprop; " +
        "elif [ -x /data/adb/ap/bin/resetprop ]; then _RP=/data/adb/ap/bin/resetprop; " +
        "elif command -v magisk >/dev/null 2>&1; then _RP='magisk resetprop'; " +
        "else _RP=resetprop; fi; "

    /** App 自己读不了 /data/bbkcore（SELinux），判断存在必须走 root */
    private fun existsByRoot(path: String): Boolean =
        RootShell.exec("[ -e '$path' ] && echo 1 || echo 0").trim() == "1"

    /** 目录权限自检：曾经出现过 0666（没有 x 位）导致目标进程全部读不到配置 */
    private const val ENSURE_DIR =
        "mkdir -p '$ROOT' && chmod 755 '$ROOT'"

    suspend fun ensureRootDir() = withContext(Dispatchers.IO) {
        runCatching { RootShell.exec(ENSURE_DIR) }
    }

    /** 全局暂停全部注入 */
    suspend fun setAllPaused(paused: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (paused) {
                RootShell.exec("$ENSURE_DIR && echo 1 > '$ROOT/disable' && chmod 644 '$ROOT/disable'")
            } else {
                RootShell.exec("rm -f '$ROOT/disable'")
            }
        }
    }

    suspend fun isAllPaused(): Boolean = withContext(Dispatchers.IO) {
        existsByRoot("$ROOT/disable")
    }

    /** 强制截屏开关（目标进程读 /data/bbkcore/modifyvivo/noshot 判断） */
    suspend fun setNoShot(enabled: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (enabled) {
                RootShell.exec("$ENSURE_DIR && echo 1 > '$ROOT/noshot' && chmod 644 '$ROOT/noshot'")
            } else {
                RootShell.exec("rm -f '$ROOT/noshot'")
            }
        }
    }

    suspend fun isNoShotEnabled(): Boolean = withContext(Dispatchers.IO) {
        existsByRoot("$ROOT/noshot")
    }
    // ------------------------------------------------------------ 品牌属性（型号 / series）

    /** 我们改过的属性，改之前先把 ROM 原值存一份（只在第一次改时存） */
    private val origPropsFile get() = File(appCtx.filesDir, "orig_props.txt")

    private fun saveOriginalProps(names: List<String>) {
        runCatching {
            val f = origPropsFile
            val existing = if (f.isFile) f.readLines().toMutableList() else mutableListOf()
            val savedKeys = existing.map { it.substringBefore("=") }.toMutableSet()
            var changed = false
            names.forEach { name ->
                if (name !in savedKeys) {
                    val value = RootShell.exec("getprop $name").trim()
                    existing.add("$name=$value")
                    savedKeys.add(name)
                    changed = true
                }
            }
            if (changed || !f.isFile) f.writeText(existing.joinToString("\n"))
        }
    }

    private fun savedOriginal(name: String): String? = runCatching {
        val f = origPropsFile
        if (!f.isFile) return@runCatching null
        f.readLines()
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** 恢复一个属性：优先删掉我们的覆盖（getprop 就会回到 ROM 自己的值），删完仍为空才用存档值兜底 */
    private fun restoreProp(name: String): String {
        RootShell.exec(RP + "\$_RP --delete $name")
        val now = RootShell.exec("getprop $name").trim()
        if (now.isEmpty()) {
            savedOriginal(name)?.let { saved ->
                RootShell.exec(RP + "\$_RP -n $name '$saved'")
                return saved
            }
        }
        return now
    }

    /**
     * 隐藏 / 恢复 vivo·iQOO 品牌大字（改 ro.vivo.product.series）。
     *
     * ⚠️ 这里**绝不能瞎编值**：恢复时一律走「删除覆盖 → 回到 ROM 原值」，
     * 以前这里写死 "V2505A" / "iQOO"，把用户机器上的型号改成了内部代号。
     */
    suspend fun setIqooHidden(hide: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val script = "/data/adb/service.d/zz_iqoo_hide.sh"
            if (hide) {
                saveOriginalProps(listOf("ro.vivo.product.series", "persist.vivo.product.series"))
                RootShell.exec(
                    RP + "\$_RP -n ro.vivo.product.series vivo; " +
                        "\$_RP -n persist.vivo.product.series vivo"
                )
                val body = buildString {
                    append("#!/system/bin/sh\n")
                    append("R=resetprop\n")
                    append("[ -x /data/adb/ksu/bin/resetprop ] && R=/data/adb/ksu/bin/resetprop\n")
                    append("[ -z \"\$(command -v \$R)\" ] && R=\"magisk resetprop\"\n")
                    append("\$R -n ro.vivo.product.series vivo\n")
                }
                RootShell.exec(
                    "mkdir -p /data/adb/service.d && printf '%s' '" + body + "' > $script && chmod 755 $script"
                )
            } else {
                RootShell.exec("rm -f $script")
                restoreProp("ro.vivo.product.series")
                restoreProp("persist.vivo.product.series")
            }
        }
    }

    /** 改型号大字：先存档 ROM 原值，再覆盖 */
    suspend fun setModelName(name: String) = withContext(Dispatchers.IO) {
        runCatching {
            if (name.isBlank()) return@runCatching
            saveOriginalProps(listOf("ro.vivo.market.name", "ro.product.model"))
            RootShell.exec(
                RP + "\$_RP -n ro.vivo.market.name '$name'; \$_RP -n ro.product.model '$name'"
            )
        }
    }

    /** 恢复原始型号：删掉我们的覆盖（回到 ROM 原值），绝不写死任何字符串 */
    suspend fun restoreModelName() = withContext(Dispatchers.IO) {
        runCatching {
            restoreProp("ro.vivo.market.name")
            restoreProp("ro.product.model")
        }
    }
    /** 读取当前品牌属性，供 UI 显示 */
    suspend fun currentSeries(): String = withContext(Dispatchers.IO) {
        RootShell.exec("getprop ro.vivo.product.series").trim()
    }

    // ------------------------------------------------------------ 系统升级

    suspend fun setUpdateFake(enabled: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (enabled) {
                RootShell.exec(
                    "$ENSURE_DIR && mkdir -p '$ROOT/update_fake' && rm -f '$ROOT/update_fake/off' && " +
                        "echo 1 > '$ROOT/update_fake/on' && chmod 644 '$ROOT/update_fake/on'"
                )
            } else {
                RootShell.exec(
                    "rm -f '$ROOT/update_fake/on' && mkdir -p '$ROOT/update_fake' && " +
                        "echo 1 > '$ROOT/update_fake/off' && chmod 644 '$ROOT/update_fake/off'"
                )
            }
        }
    }

    private const val UPDATER_PKG = "com.bbk.updater"
    private const val BLOCK_SCRIPT = "/data/adb/service.d/zz_block_updater.sh"

    private fun updaterUid(): Int? = runCatching {
        val out = RootShell.exec("dumpsys package $UPDATER_PKG | grep -m1 userId=")
        Regex("userId=(\\d+)").find(out)?.groupValues?.get(1)?.toInt()
    }.getOrNull()

    /**
     * 禁止系统升级器联网：红点和「检测到新版本」都是升级器联网之后才出现的，
     * 直接断掉它的出口，界面保持原样。规则同时写进 service.d 以便重启后恢复。
     */
    suspend fun setBlockUpdater(block: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val uid = updaterUid() ?: return@runCatching
            val rule = "-m owner --uid-owner $uid -j DROP"
            if (block) {
                RootShell.exec("iptables -C OUTPUT $rule 2>/dev/null || iptables -I OUTPUT $rule")
                val body = "#!/system/bin/sh\niptables -C OUTPUT $rule 2>/dev/null || iptables -I OUTPUT $rule\n"
                RootShell.exec("mkdir -p /data/adb/service.d && printf '%s' '" + body + "' > $BLOCK_SCRIPT && chmod 755 $BLOCK_SCRIPT")
            } else {
                RootShell.exec("iptables -D OUTPUT $rule 2>/dev/null || true")
                RootShell.exec("rm -f $BLOCK_SCRIPT")
            }
            RootShell.exec(
                "$ENSURE_DIR && echo " + (if (block) 1 else 0) + " > '$ROOT/updater_block' && chmod 644 '$ROOT/updater_block'"
            )
        }
    }

    suspend fun isUpdaterBlocked(): Boolean = withContext(Dispatchers.IO) {
        RootShell.exec("cat '$ROOT/updater_block' 2>/dev/null").trim() == "1"
    }

    suspend fun isUpdateFakeEnabled(): Boolean = withContext(Dispatchers.IO) {
        !existsByRoot("$ROOT/update_fake/off")
    }
}

/** 给首页自检用：配置目录是否已经建好（权限不对时目标进程读不到任何配置） */
suspend fun isConfigDirReady(): Boolean = withContext(Dispatchers.IO) {
    RootShell.exec("stat -c '%a' '/data/bbkcore/modifyvivo' 2>/dev/null").trim() == "755"
}
