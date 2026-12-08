package com.modify.vivo.mod.config

/**
 * 图片处理：中心裁切 → 缩放 → 效果。
 *
 * 模式：
 *  - MODE_NONE 原图
 *  - MODE_GRADIENT 顶部白色渐隐
 *  - MODE_GRADIENT_DARK 顶部黑色渐隐
 *  - MODE_ALPHA 整体盖白（0–100）
 * 另提供 applyTopFade 用于“蔓延”效果。
 */

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 参考橘子7的 ImageProcessor：
 * 先按目标宽高比自动中心裁切（可调上下偏移），再缩放，
 * 最后按所选效果处理（原图 / 顶部渐隐 / 整体透明度）。
 */
object ImageProcessor {

    const val MODE_NONE = 0
    const val MODE_GRADIENT = 1
    const val MODE_ALPHA = 2
    const val MODE_GRADIENT_DARK = 3

    private const val Y1 = 0.26f
    private const val Y2 = 0.62f

    fun process(
        src: Bitmap,
        outW: Int,
        outH: Int,
        offset: Float = 0.5f,
        mode: Int = MODE_NONE,
        alphaPct: Int = 0,
    ): Bitmap? {
        val sw = src.width
        val sh = src.height
        if (sw <= 0 || sh <= 0 || outW <= 0 || outH <= 0) return null

        // 1) 自动裁切：按目标比例取最大区域
        val target = outW.toFloat() / outH
        val srcAsp = sw.toFloat() / sh
        val cw: Int
        val ch: Int
        if (srcAsp > target) {
            ch = sh
            cw = max(1, (sh * target).roundToInt())
        } else {
            cw = sw
            ch = max(1, (sw / target).roundToInt())
        }
        val cx = (sw - cw) / 2
        val cy = ((sh - ch) * offset.coerceIn(0f, 1f)).roundToInt()

        val cropped = runCatching { Bitmap.createBitmap(src, cx, cy, cw, ch) }.getOrElse { src }

        // 2) 缩放并复制成可写位图
        val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true) ?: run {
            // 复制失败时把中间位图收掉（以前这里直接 return，两个整图就漏了）
            if (scaled !== cropped && scaled !== src) scaled.recycle()
            if (cropped !== src) cropped.recycle()
            return null
        }

        // 中间位图必须回收：一张 4K 图裁切+缩放就是两个几十 MB 的 Bitmap
        if (scaled !== cropped && scaled !== src) scaled.recycle()
        if (cropped !== src) cropped.recycle()

        // 3) 效果
        when (mode) {
            MODE_GRADIENT -> applyGradient(out, dark = false)
            MODE_GRADIENT_DARK -> applyGradient(out, dark = true)
            MODE_ALPHA -> applyAlpha(out, alphaPct)
        }
        return out
    }

    /** 顶部 26% 纯白、26%~62% 渐隐，62% 以下原图 */
    private fun applyGradient(bitmap: Bitmap, dark: Boolean) {
        val h = bitmap.height.toFloat()
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val solid = if (dark) Color.BLACK else Color.WHITE
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                solid,
                solid,
                Color.TRANSPARENT,
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, Y1, Y2, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), h, paint)
    }

    /** 顶部渐隐：strength 0-100 控制覆盖高度与不透明度 */
    fun applyTopFade(bitmap: Bitmap, strength: Int) {
        val pct = strength.coerceIn(0, 100)
        if (pct <= 0) return
        val h = bitmap.height.toFloat()
        val fadeEnd = h * (pct / 100f) * 0.6f + h * 0.1f
        val canvas = Canvas(bitmap)
        val paint = Paint()
        paint.shader = LinearGradient(
            0f, 0f, 0f, fadeEnd,
            intArrayOf(Color.argb(255, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), fadeEnd, paint)
    }

    /**
     * 底部颜色蔓延：取图片最后几行的平均色，
     * 从 strength% 高度开始向下渐变到这个颜色，
     * 让底图边缘和页面背景过渡自然，而不是硬贴上一块。
     */
    fun applyBottomSpread(bitmap: Bitmap, strength: Int) {
        val pct = strength.coerceIn(0, 70)
        if (pct <= 0) return
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return

        val fadeStart = (h * (1f - pct / 100f)).toInt().coerceIn(0, h - 1)
        if (fadeStart >= h - 1) return

        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        val sampleRow = (h - 1).coerceAtLeast(0)
        var x = 0
        while (x < w) {
            val c = bitmap.getPixel(x, sampleRow)
            r += Color.red(c)
            g += Color.green(c)
            b += Color.blue(c)
            n++
            x += 4
        }
        if (n <= 0) return
        val avg = Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())

        val canvas = Canvas(bitmap)
        val paint = Paint()
        paint.shader = LinearGradient(
            0f, fadeStart.toFloat(), 0f, h.toFloat(),
            intArrayOf(Color.TRANSPARENT, avg),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, fadeStart.toFloat(), w.toFloat(), h.toFloat(), paint)
    }

    /**
     * 径向蔓延：取图片四周边缘的平均色，从中心向外做径向渐变，
     * 边缘变成该色，和下面的底图/页面背景自然连起来。
     *
     * strength 控制蔓延强度（0 关闭，100 最强）。
     */
    /**
     * 向外蔓延：把卡片边缘擦成透明，让下面的页面背景自然透上来。
     *
     * 之前是往边缘填一个采样色，视觉上是“向内收”，所以看着像又叠了一张底图。
     * 改成 DST_OUT：中心保留原图，靠外一圈逐渐擦掉 alpha，
     * 卡片就和背后的同款背景连成一片了。
     *
     * strength 0-100，越大擦得越多。
     */
    fun applyRadialSpread(bitmap: Bitmap, strength: Int) {
        val pct = strength.coerceIn(0, 100)
        if (pct <= 0) return
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        if (w <= 1f || h <= 1f) return

        val canvas = Canvas(bitmap)

        val paint = Paint()
        paint.isAntiAlias = true
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)

        // 以中心为圆心，半径覆盖到四角
        val radius = maxOf(w, h) * 0.62f
        // strength 越大，开始擦除的位置越靠近中心
        val start = (0.96f - pct / 100f * 0.58f).coerceIn(0.30f, 0.96f)

        paint.shader = android.graphics.RadialGradient(
            w / 2f, h / 2f, radius,
            intArrayOf(Color.TRANSPARENT, Color.BLACK),
            floatArrayOf(start, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
    }
    private fun edgeAverageColor(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0

        fun sample(x: Int, y: Int) {
            val px = x.coerceIn(0, w - 1)
            val py = y.coerceIn(0, h - 1)
            val c = bitmap.getPixel(px, py)
            r += Color.red(c)
            g += Color.green(c)
            b += Color.blue(c)
            n++
        }

        val step = maxOf(1, w / 24)
        var x = 0
        while (x < w) {
            sample(x, 0)
            sample(x, h - 1)
            x += step
        }
        val stepY = maxOf(1, h / 24)
        var y = 0
        while (y < h) {
            sample(0, y)
            sample(w - 1, y)
            y += stepY
        }

        if (n <= 0) return Color.BLACK
        return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }
    /**
     * 整体透明：把图片自身的 alpha 乘下去。
     *
     * 以前这里是在图上盖一层白（越透明越白），拖到底只会「越来越白」，
     * 看起来就是「透明度调不动」。现在改成真的改 alpha：
     * 图片变成半透明，下面的窗口底色透上来。
     */
    private fun applyAlpha(bitmap: Bitmap, alphaPct: Int) {
        val pct = alphaPct.coerceIn(0, 100)
        if (pct >= 100) return
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.alpha = (pct * 255 / 100).coerceIn(0, 255)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        bitmap.eraseColor(Color.TRANSPARENT)
        Canvas(bitmap).drawBitmap(out, 0f, 0f, null)
        out.recycle()
    }

    /**
     * 反色（颜色反转）。
     *
     * 游戏侧边栏、卡包这类面板本身是黑底，如果素材也是黑底白线，
     * 贴在面板上就「看不见」。勾「反色」后把图反过来存：黑变白、白变黑。
     */
    fun invert(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
        )
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        bitmap.eraseColor(Color.TRANSPARENT)
        Canvas(bitmap).drawBitmap(out, 0f, 0f, null)
        out.recycle()
    }
}
