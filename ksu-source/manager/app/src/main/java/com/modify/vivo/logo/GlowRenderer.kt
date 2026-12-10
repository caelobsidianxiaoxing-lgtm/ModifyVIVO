package com.modify.vivo.logo

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader

/**
 * 「蔓延」渲染器（App 预览和注入端共用同一份算法，保证所见即所得）。
 *
 * 三步：
 *  1. 把源图按「图片在卡片里的真实位置」贴进一张低分辨率画布，CLAMP 采样
 *     → 图片以外的区域自动是**边缘像素向外延伸**的颜色；
 *  2. 乘两层蒙版：
 *     - 四周渐隐：图片边上 alpha=1，越往外越淡直到 0（转角取最外层比例，自然过渡）
 *     - 顶部渐隐：卡片顶部 15% 高度内 alpha 从 0 长到 1 → **顶边干净、不蔓延**
 *  3. 盒式模糊 + 放大（放大时双线性插值再糊一层），边缘彻底化开。
 *
 * blurPercent 越大 → 采样画布越小、模糊半径越大：1% 贴着图淡淡晕，100% 铺满整张卡。
 */
object GlowRenderer {

    private const val SAMPLE_MAX_W = 140f
    private const val SAMPLE_MIN_W = 12f

    /** 卡片顶部这段高度内，蔓延从 0 渐入到满 —— 保证「顶部不蔓延」 */
    private const val TOP_FADE_RATIO = 0.15f

    /**
     * @param innerLeft/innerTop/innerWidth/innerHeight 图片在**输出图坐标系**里的位置
     */
    fun render(
        src: Bitmap,
        outWidth: Int,
        outHeight: Int,
        innerLeft: Float,
        innerTop: Float,
        innerWidth: Float,
        innerHeight: Float,
        blurPercent: Int,
    ): Bitmap? {
        if (src.isRecycled || outWidth <= 8 || outHeight <= 8) return null
        if (innerWidth <= 0f || innerHeight <= 0f) return null

        val progress = blurPercent.coerceIn(0, 100) / 100f
        val sampleW = (SAMPLE_MAX_W - (SAMPLE_MAX_W - SAMPLE_MIN_W) * progress)
            .toInt()
            .coerceIn(8, 200)
        val sampleH = (sampleW.toFloat() * outHeight / outWidth).toInt().coerceAtLeast(4)

        val sx = sampleW.toFloat() / outWidth.toFloat()
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val matrix = Matrix()
        matrix.setScale(innerWidth * sx / src.width, innerHeight * sx / src.height)
        matrix.postTranslate(innerLeft * sx, innerTop * sx)
        shader.setLocalMatrix(matrix)

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        paint.shader = shader

        return runCatching {
            val sample = Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888)
            Canvas(sample).drawRect(0f, 0f, sampleW.toFloat(), sampleH.toFloat(), paint)

            val pixels = IntArray(sampleW * sampleH)
            sample.getPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)
            applyMask(
                pixels = pixels,
                width = sampleW,
                height = sampleH,
                left = innerLeft * sx,
                top = innerTop * sx,
                right = (innerLeft + innerWidth) * sx,
                bottom = (innerTop + innerHeight) * sx,
                topFadeRatio = TOP_FADE_RATIO,
            )
            sample.setPixels(pixels, 0, sampleW, 0, 0, sampleW, sampleH)

            val radius = (1 + progress * 5f).toInt().coerceIn(1, 8)
            val blurred = boxBlur(sample, radius)
            Bitmap.createScaledBitmap(blurred, outWidth, outHeight, true)
        }.getOrNull()
    }

    // ------------------------------------------------------------------ 渐隐蒙版

    /**
     * 图片矩形内 alpha=1；矩形外按「离矩形边界 / 到画布边界」的距离平滑衰减（四个方向取最外层比例，
     * 所以转角自然过渡）；再乘一层顶部渐入，保证卡片顶边没有颜色。
     */
    private fun applyMask(
        pixels: IntArray,
        width: Int,
        height: Int,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        topFadeRatio: Float,
    ) {
        val marginLeft = left.coerceAtLeast(0f)
        val marginTop = top.coerceAtLeast(0f)
        val marginRight = (width - right).coerceAtLeast(0f)
        val marginBottom = (height - bottom).coerceAtLeast(0f)
        val fadeDistance = height * topFadeRatio

        for (y in 0 until height) {
            val fy = y.toFloat()
            val topFactor = if (fadeDistance > 0f) {
                smoothStep((fy / fadeDistance).coerceIn(0f, 1f))
            } else {
                1f
            }
            for (x in 0 until width) {
                val fx = x.toFloat()
                var t = 0f
                if (marginLeft > 0f && fx < left) t = maxOf(t, (left - fx) / marginLeft)
                if (marginRight > 0f && fx > right) t = maxOf(t, (fx - right) / marginRight)
                if (marginTop > 0f && fy < top) t = maxOf(t, (top - fy) / marginTop)
                if (marginBottom > 0f && fy > bottom) t = maxOf(t, (fy - bottom) / marginBottom)

                var alpha = if (t <= 0f) 1f else (1f - smoothStep(t.coerceIn(0f, 1f)))
                alpha *= topFactor
                if (alpha >= 0.999f) continue

                val index = y * width + x
                val color = pixels[index]
                val a = (((color ushr 24) and 0xFF) * alpha).toInt()
                pixels[index] = (a shl 24) or (color and 0x00FFFFFF)
            }
        }
    }

    private fun smoothStep(t: Float): Float = t * t * (3f - 2f * t)

    // ------------------------------------------------------------------ 盒式模糊

    private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
        if (radius <= 0) return src
        val width = src.width
        val height = src.height
        if (width < 2 || height < 2) return src
        val pixels = IntArray(width * height)
        src.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = blurPixels(pixels, width, height, radius)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(out, 0, width, 0, 0, width, height)
        return result
    }

    /** 可分离盒式模糊：先横后竖，alpha 也一起糊，所以渐隐更自然。 */
    private fun blurPixels(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val r = radius
        val window = 2 * r + 1
        val horizontal = IntArray(pixels.size)

        for (y in 0 until height) {
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            val row = y * width
            for (i in -r..r) {
                val c = pixels[row + i.coerceIn(0, width - 1)]
                sumA += (c ushr 24) and 0xFF
                sumR += (c ushr 16) and 0xFF
                sumG += (c ushr 8) and 0xFF
                sumB += c and 0xFF
            }
            for (x in 0 until width) {
                horizontal[row + x] = (sumA / window shl 24) or (sumR / window shl 16) or
                    (sumG / window shl 8) or (sumB / window)
                val add = pixels[row + (x + r + 1).coerceAtMost(width - 1)]
                val sub = pixels[row + (x - r).coerceAtLeast(0)]
                sumA += ((add ushr 24) and 0xFF) - ((sub ushr 24) and 0xFF)
                sumR += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
                sumG += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
                sumB += (add and 0xFF) - (sub and 0xFF)
            }
        }

        val out = IntArray(pixels.size)
        for (x in 0 until width) {
            var sumA = 0
            var sumR = 0
            var sumG = 0
            var sumB = 0
            for (i in -r..r) {
                val c = horizontal[i.coerceIn(0, height - 1) * width + x]
                sumA += (c ushr 24) and 0xFF
                sumR += (c ushr 16) and 0xFF
                sumG += (c ushr 8) and 0xFF
                sumB += c and 0xFF
            }
            for (y in 0 until height) {
                out[y * width + x] = (sumA / window shl 24) or (sumR / window shl 16) or
                    (sumG / window shl 8) or (sumB / window)
                val add = horizontal[(y + r + 1).coerceAtMost(height - 1) * width + x]
                val sub = horizontal[(y - r).coerceAtLeast(0) * width + x]
                sumA += ((add ushr 24) and 0xFF) - ((sub ushr 24) and 0xFF)
                sumR += ((add ushr 16) and 0xFF) - ((sub ushr 16) and 0xFF)
                sumG += ((add ushr 8) and 0xFF) - ((sub ushr 8) and 0xFF)
                sumB += (add and 0xFF) - (sub and 0xFF)
            }
        }
        return out
    }
}
