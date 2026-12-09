package com.modify.vivo.hook

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View

/**
 * 窗口背景：把整张图按 CENTER_CROP 铺满，再按 alpha 变淡。
 */
class WindowBgDrawable(
    private val bitmap: Bitmap,
    alphaPct: Int,
) : Drawable() {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val matrix = Matrix()

    init {
        paint.alpha = (alphaPct.coerceIn(0, 100) * 255 / 100)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val scale = maxOf(
            b.width().toFloat() / bitmap.width,
            b.height().toFloat() / bitmap.height,
        )
        val dx = b.left + (b.width() - bitmap.width * scale) / 2f
        val dy = b.top + (b.height() - bitmap.height * scale) / 2f
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 卡片图：圆角 + CENTER_CROP。
 */
class RoundCardDrawable(
    private val bitmap: Bitmap,
    private val cornerRadiusPx: Float = 0f,
) : Drawable() {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val rect = RectF()
    private val matrix = Matrix()

    init {
        paint.shader = shader
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        rect.set(b)

        val scale = maxOf(
            b.width().toFloat() / bitmap.width,
            b.height().toFloat() / bitmap.height,
        )
        val dx = (b.width() - bitmap.width * scale) / 2f - b.left
        val dy = (b.height() - bitmap.height * scale) / 2f - b.top
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        shader.setLocalMatrix(matrix)

        if (cornerRadiusPx > 0f) {
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
        } else {
            canvas.drawRect(rect, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 「蔓延」：卡片边缘颜色向外柔和晕开，做得像系统原生。
 *
 * 关键做法（决定像不像原生）：
 *  1. 原图先缩到很小（长边 ≈ 40px）再放大回来 —— 得到非常平滑的色块，不露照片细节；
 *  2. 取这张小图外围 2px 的平均色，叠一层「纯边缘色」，让外圈更像一个色晕而不是照片；
 *  3. 径向渐隐，离卡片越远越淡；
 *  4. 只画「卡片圆角以外」的环形区域，卡片本身保持干净。
 *
 * Drawable 画不到自己 bounds 之外，所以这个对象挂在**够大的祖先容器**的背景上，
 * 由 [anchor] 决定圆心/边缘位置（每次 draw 重算，滚动也能跟上）。
 */
class EdgeSpreadDrawable(
    private val host: View,
    private val anchor: View,
    private val bitmap: Bitmap,
    private val spreadPx: Float,
    private val cornerRadiusPx: Float,
    strengthPct: Int,
) : Drawable() {

    /** 极小尺寸副本：放大回去就是「大范围模糊」，比真高斯便宜得多 */
    private val tiny: Bitmap = downscale(bitmap, 40)
    private val shader = BitmapShader(tiny, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val edgeColor: Int = sampleEdgeColor(tiny)

    private val haloPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = this@EdgeSpreadDrawable.shader
    }
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val matrix = Matrix()
    private val clipPath = Path()
    private val anchorRect = RectF()
    private val outerRect = RectF()

    private val baseAlpha: Int = (120 + strengthPct.coerceIn(0, 100) * 1.35f).toInt().coerceIn(0, 255)

    init {
        fadePaint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        tintPaint.color = edgeColor
        haloPaint.alpha = baseAlpha
        tintPaint.alpha = (baseAlpha * 0.45f).toInt().coerceIn(0, 255)
    }

    override fun draw(canvas: Canvas) {
        if (spreadPx <= 0f) return
        if (!computeAnchorRect()) return

        outerRect.set(anchorRect)
        outerRect.inset(-spreadPx, -spreadPx)

        clipPath.reset()
        clipPath.fillType = Path.FillType.EVEN_ODD
        clipPath.addRect(outerRect, Path.Direction.CW)
        clipPath.addRoundRect(anchorRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)

        val layer = canvas.saveLayer(
            bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), bounds.bottom.toFloat(),
            null,
        )
        canvas.clipPath(clipPath)

        // 1) 铺一张「超模糊」的色块
        val scale = maxOf(
            outerRect.width() / tiny.width,
            outerRect.height() / tiny.height,
        )
        val dx = outerRect.left + (outerRect.width() - tiny.width * scale) / 2f
        val dy = outerRect.top + (outerRect.height() - tiny.height * scale) / 2f
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        shader.setLocalMatrix(matrix)
        canvas.drawRect(outerRect, haloPaint)

        // 2) 叠一层边缘平均色，收掉照片细节，更像原生的「色晕」
        canvas.drawRect(outerRect, tintPaint)

        // 3) 越往外越淡
        val half = maxOf(anchorRect.width(), anchorRect.height()) / 2f
        val outerRadius = (half + spreadPx * 1.15f).coerceAtLeast(1f)
        val solidStop = (half / outerRadius).coerceIn(0.02f, 0.95f)
        fadePaint.shader = RadialGradient(
            anchorRect.centerX(), anchorRect.centerY(), outerRadius,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, solidStop, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(outerRect, fadePaint)

        canvas.restoreToCount(layer)
    }

    /** 算 anchor 在 host 坐标系里的位置（含各层滚动偏移）；不是直系祖先就放弃 */
    private fun computeAnchorRect(): Boolean {
        if (anchor.width <= 0 || anchor.height <= 0) return false
        var x = 0f
        var y = 0f
        var v: View = anchor
        while (v !== host) {
            val parent = v.parent as? View ?: return false
            x += v.left + v.translationX - parent.scrollX
            y += v.top + v.translationY - parent.scrollY
            v = parent
        }
        x -= host.scrollX
        y -= host.scrollY
        anchorRect.set(x, y, x + anchor.width, y + anchor.height)
        return true
    }

    override fun setAlpha(alpha: Int) {
        haloPaint.alpha = alpha
        tintPaint.alpha = (alpha * 0.45f).toInt().coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        haloPaint.colorFilter = colorFilter
        tintPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {

        fun downscale(src: Bitmap, targetLongSide: Int): Bitmap {
            val longSide = maxOf(src.width, src.height)
            if (longSide <= targetLongSide) return src
            val ratio = targetLongSide.toFloat() / longSide
            return runCatching {
                Bitmap.createScaledBitmap(
                    src,
                    (src.width * ratio).toInt().coerceAtLeast(2),
                    (src.height * ratio).toInt().coerceAtLeast(2),
                    true,
                )
            }.getOrDefault(src)
        }

        /** 取外围 2px 的平均色：决定外圈晕开的基调 */
        fun sampleEdgeColor(bmp: Bitmap): Int {
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0L
            val edge = 2
            for (y in 0 until bmp.height) {
                val top = y < edge
                val bottom = y >= bmp.height - edge
                for (x in 0 until bmp.width) {
                    val left = x < edge
                    val right = x >= bmp.width - edge
                    if (!top && !bottom && !left && !right) continue
                    val c = runCatching { bmp.getPixel(x, y) }.getOrDefault(Color.TRANSPARENT)
                    r += Color.red(c)
                    g += Color.green(c)
                    b += Color.blue(c)
                    n++
                }
            }
            if (n == 0L) return Color.GRAY
            return Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }
    }
}
