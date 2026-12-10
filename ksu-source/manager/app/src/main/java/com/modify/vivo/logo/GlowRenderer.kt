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
 * 做法：
 *  1. 把源图按「图片在卡片里的真实位置」贴进一张低分辨率画布，画布用 CLAMP 采样
 *     → 图片以外的区域自动变成**边缘像素向外延伸**的颜色（这就是"抓边缘色"）；
 *  2. 对这张低分辨率画布做一次 3×3 盒式模糊（真正的模糊，不是硬边）；
 *  3. 放大到目标尺寸，放大时的双线性插值再糊一层 → 边缘彻底化开。
 *
 * blurPercent 同时放大模糊半径和蔓延范围：1% 只在图边上淡淡晕开，100% 铺满整张卡片。
 */
object GlowRenderer {

    private const val SAMPLE_MAX_W = 140f
    private const val SAMPLE_MIN_W = 12f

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
        val sampleW = (SAMPLE_MAX_W - (SAMPLE_MAX_W - SAMPLE_MIN_W) * progress).toInt().coerceIn(8, 200)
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
            // 真模糊：半径随滑块变大（1% → 1px，100% → 6px 的小画布已经是很大一片）
            val radius = (1 + progress * 5f).toInt().coerceIn(0, 8)
            val blurred = boxBlur(sample, radius)
            Bitmap.createScaledBitmap(blurred, outWidth, outHeight, true)
        }.getOrNull()
    }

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

    /** 可分离盒式模糊：先横后竖，各通道滑动求和。 */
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
