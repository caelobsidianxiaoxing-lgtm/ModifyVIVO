package com.modify.vivo.hook.feature.settings_about_logo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import de.robv.android.xposed.callbacks.XC_LoadPackage
import com.modify.vivo.hook.core.ModuleApk
import java.util.zip.ZipFile

/**
 * 图片来源与开关来源。
 *
 * 优先级：管理器 App 通过只读 ContentProvider 给的图
 *        → 模块 APK 里 assets 的兜底图（可选，没放就跳过）。
 */
internal object LogoSource {

    const val AUTHORITY = "com.modify.vivo.logo"

    private val IMAGE_URI: Uri = Uri.parse("content://" + AUTHORITY + "/image")
    private val CONFIG_URI: Uri = Uri.parse("content://" + AUTHORITY + "/config")
    private val COLUMNS = arrayOf("enabled", "blur", "stamp", "no_spread", "no_crop")

    /** 兜底图（可选）：assets/settings_logo/logo.png */
    private const val FALLBACK_ASSET = "settings_logo/logo.png"

    data class Config(
        val enabled: Boolean,
        val blurPercent: Int,
        val stamp: Long,
        val noSpread: Boolean,
        val noCrop: Boolean,
    ) {
        /** 两开关任一开启都不画蔓延 */
        val spreadEnabled: Boolean get() = !noSpread && !noCrop
    }

    private var cached: Bitmap? = null
    private var cachedStamp: Long = Long.MIN_VALUE

    fun config(context: Context): Config? = runCatching {
        context.contentResolver.query(CONFIG_URI, COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                Config(
                    enabled = cursor.getInt(0) == 1,
                    blurPercent = cursor.getInt(1),
                    stamp = cursor.getLong(2),
                    noSpread = cursor.getInt(3) == 1,
                    noCrop = cursor.getInt(4) == 1,
                )
            }
        }
    }.getOrNull()

    fun image(context: Context, lpparam: XC_LoadPackage.LoadPackageParam, stamp: Long): Bitmap? {
        if (cached != null && cachedStamp == stamp) return cached
        val fromProvider = runCatching {
            context.contentResolver.openInputStream(IMAGE_URI)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
        val bitmap = fromProvider ?: asset(context, lpparam)
        if (bitmap != null) {
            cached = bitmap
            cachedStamp = stamp
        }
        return cached
    }

    private fun asset(context: Context, lpparam: XC_LoadPackage.LoadPackageParam): Bitmap? {
        val path = ModuleApk.path(context, lpparam) ?: return null
        return runCatching {
            ZipFile(path).use { zip ->
                val entry = zip.getEntry("assets/" + FALLBACK_ASSET) ?: return@use null
                zip.getInputStream(entry).use { input -> BitmapFactory.decodeStream(input) }
            }
        }.getOrNull()
    }

    fun invalidate() {
        cached = null
        cachedStamp = Long.MIN_VALUE
    }
}
