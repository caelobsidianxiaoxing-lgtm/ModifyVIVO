package com.modify.vivo.logo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * 「关于手机 → 系统版本图片」的本地存储。
 *
 * 所有写入都用 **commit()** 而不是 apply()：这个机型上 App 一退到后台就会被 vivo 冻住，
 * apply() 的异步落盘会被直接吞掉，导致注入端永远读到「未启用」。
 */
object LogoStore {

    const val AUTHORITY = "com.modify.vivo.logo"

    /** 目标图宽高比：真机 origin_logo_image = 1260×831 */
    const val TARGET_RATIO = 1260f / 831f

    /** 圆角半径 = 短边 × 这个比例（和注入端 CORNER_RADIUS_RATIO 保持一致） */
    const val CORNER_RADIUS_RATIO = 0.08f

    const val BLUR_MIN = 0
    const val BLUR_MAX = 100
    const val BLUR_DEFAULT = 50

    private const val TAG = "ModifyVIVO-Logo"
    private const val PREFS = "logo"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STAMP = "stamp"
    private const val KEY_BLUR = "blur"
    private const val KEY_USE_ORIGINAL = "use_original"
    private const val IMAGE_NAME = "current.png"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- 开关

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    /** true = 不裁切，直接按原图比例完整显示（此时蔓延自动关闭） */
    fun useOriginal(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_ORIGINAL, false)

    fun setUseOriginal(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_ORIGINAL, value).commit()
    }

    fun blur(context: Context): Int =
        prefs(context).getInt(KEY_BLUR, BLUR_DEFAULT).coerceIn(BLUR_MIN, BLUR_MAX)

    /** 应用：打开注入 + 换 stamp，同步落盘。 */
    fun apply(context: Context, blurPercent: Int, useOriginal: Boolean): Boolean {
        val hasImage = hasImage(context)
        val committed = prefs(context).edit()
            .putBoolean(KEY_ENABLED, hasImage)
            .putInt(KEY_BLUR, blurPercent.coerceIn(BLUR_MIN, BLUR_MAX))
            .putBoolean(KEY_USE_ORIGINAL, useOriginal)
            .putLong(KEY_STAMP, System.currentTimeMillis())
            .commit()
        if (!committed) Log.w(TAG, "写配置失败（commit=false）")
        return hasImage
    }

    // ---------------------------------------------------------------- 图片

    fun imageFile(context: Context): File =
        File(context.applicationContext.filesDir, "logo/$IMAGE_NAME")

    fun hasImage(context: Context): Boolean {
        val file = imageFile(context)
        return file.isFile && file.length() > 0L
    }

    fun loadImage(context: Context): Bitmap? = runCatching {
        val file = imageFile(context)
        if (!file.isFile || file.length() <= 0L) null else BitmapFactory.decodeFile(file.absolutePath)
    }.onFailure { Log.w(TAG, "读图失败", it) }.getOrNull()

    fun saveImage(context: Context, bitmap: Bitmap): Boolean {
        val file = imageFile(context)
        file.parentFile?.mkdirs()
        val ok = runCatching {
            FileOutputStream(file).use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                out.fd.sync()
                compressed
            }
        }.onFailure { Log.w(TAG, "存图失败：" + file.absolutePath, it) }.getOrDefault(false)
        val usable = file.isFile && file.length() > 0L
        if (!ok || !usable) Log.w(TAG, "存图结果 ok=" + ok + " size=" + file.length())
        return ok && usable
    }

    fun clearImage(context: Context) {
        runCatching { imageFile(context).delete() }
        prefs(context).edit().putBoolean(KEY_ENABLED, false)
            .putLong(KEY_STAMP, System.currentTimeMillis())
            .commit()
    }

    fun reset(context: Context) {
        runCatching { imageFile(context).delete() }
        prefs(context).edit().clear().commit()
    }

    // ---------------------------------------------------------------- 选图 → 裁剪 → 圆角

    /** 解码用户选的图（限制最长边，避免小内存机型 OOM）。 */
    fun decode(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.w(TAG, "解码取尺寸失败 uri=" + uri)
            return@runCatching null
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.onFailure { Log.w(TAG, "解码图片失败 uri=" + uri, it) }.getOrNull()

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
