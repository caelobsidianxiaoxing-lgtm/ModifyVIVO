package com.modify.vivo.logo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * 「关于手机 → 系统版本图片」的本地存储。
 *
 * 图片和参数都落在本 App 私有目录 / SharedPreferences("logo")，
 * 注入进程通过 [LogoProvider] 只读拿，不写任何系统位置。
 */
object LogoStore {

    const val AUTHORITY = "com.modify.vivo.logo"

    /** 目标图宽高比：真机 origin_logo_image = 1260×831 */
    const val TARGET_RATIO = 1260f / 831f

    const val BLUR_MIN = 0
    const val BLUR_MAX = 100
    const val BLUR_DEFAULT = 32

    private const val PREFS = "logo"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BLUR = "blur"
    private const val KEY_STAMP = "stamp"
    private const val IMAGE_NAME = "current.png"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- 参数

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun blur(context: Context): Int =
        prefs(context).getInt(KEY_BLUR, BLUR_DEFAULT).coerceIn(BLUR_MIN, BLUR_MAX)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    /** 应用：打开注入 + 写入参数 + 换 stamp（注入进程靠 stamp 判断要不要重画）。 */
    fun apply(context: Context, blurPercent: Int): Boolean {
        val safe = blurPercent.coerceIn(BLUR_MIN, BLUR_MAX)
        val ok = hasImage(context)
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, ok)
            .putInt(KEY_BLUR, safe)
            .putLong(KEY_STAMP, System.currentTimeMillis())
            .apply()
        return ok
    }

    // ---------------------------------------------------------------- 图片

    fun imageFile(context: Context): File =
        File(context.applicationContext.filesDir, "logo/$IMAGE_NAME")

    fun hasImage(context: Context): Boolean {
        val file = imageFile(context)
        return file.isFile && file.length() > 0L
    }

    fun loadImage(context: Context): Bitmap? = runCatching {
        if (!hasImage(context)) null else BitmapFactory.decodeFile(imageFile(context).absolutePath)
    }.getOrNull()

    fun saveImage(context: Context, bitmap: Bitmap): Boolean = runCatching {
        val file = imageFile(context)
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        true
    }.getOrDefault(false)

    /** 清除图片：图删掉，注入一并关掉（不影响系统）。 */
    fun clearImage(context: Context) {
        runCatching { imageFile(context).delete() }
        prefs(context).edit().putBoolean(KEY_ENABLED, false)
            .putLong(KEY_STAMP, System.currentTimeMillis()).apply()
    }

    /** 恢复默认：图片和参数全部清掉。 */
    fun reset(context: Context) {
        runCatching { imageFile(context).delete() }
        prefs(context).edit().clear().apply()
    }

    // ---------------------------------------------------------------- 选图 → 裁剪

    /** 解码用户选的图（限制最长边，避免小内存机型 OOM）。 */
    fun decode(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

    /** 居中裁剪到目标比例（自动裁剪，不拉伸）。 */
    fun cropToTarget(src: Bitmap): Bitmap {
        val width = src.width
        val height = src.height
        if (width <= 0 || height <= 0) return src
        var cropW = width
        var cropH = (width / TARGET_RATIO).toInt()
        if (cropH > height) {
            cropH = height
            cropW = (height * TARGET_RATIO).toInt()
        }
        if (cropW <= 0 || cropH <= 0) return src
        val left = (width - cropW) / 2
        val top = (height - cropH) / 2
        return runCatching { Bitmap.createBitmap(src, left, top, cropW, cropH) }.getOrDefault(src)
    }
}
