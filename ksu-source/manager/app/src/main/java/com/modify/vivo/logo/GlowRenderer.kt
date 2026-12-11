package com.modify.vivo.logo

import android.graphics.Bitmap
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.pow

/**
 * 「蔓延」渲染器（App 预览和注入端共用同一份算法，所见即所得）。
 *
 * 真正的做法（不是把整张图缩到很小再放大，那样只会得到整张图的平均色）：
 *  1. 只看图片**四条边**：对画布里图片矩形外的每个像素，找到它在图片边上的**最近点**，
 *     取那里的颜色 —— 所以蔓延的颜色全部来自边缘；
 *  2. 沿「离图片边的距离 / 到画布边的距离」做 alpha 淡出（`(1-t)^k`，k 随滑块变），
 *     越往外越透明，不会有一刀切的直线；
 *  3. 顶部再乘一层 15% 高度的渐入 → 顶边不蔓延；
 *  4. 最后来一遍小半径盒式模糊，抹掉分层感。
 */
object GlowRenderer {

    /** 半分辨率渲染，最后放大，省内存也顺便更柔 */
    private const val DOWNSCALE = 2

    /** 卡片顶部这段高度内蔓延从 0 渐入到满 */
    private const val TOP_FADE_RATIO = 0.15f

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
        if (src.isRecycled) return null
        if (outWidth <= 16 || outHeight <= 16) return null
        if (innerWidth <= 0f || innerHeight <= 0f) return null

        val width = outWidth / DOWNSCALE
        val height = outHeight / DOWNSCALE
        if (width <= 8 || height <= 8) return null

        val left = innerLeft / DOWNSCALE
        val top = innerTop / DOWNSCALE
        val right = (innerLeft + innerWidth) / DOWNSCALE
        val bottom = (innerTop + innerHeight) / DOWNSCALE
        if (right <= left || bottom <= top) return null

        return runCatching {
            val sw = src.width
            val sh = src.height
            if (sw <= 0 || sh <= 0) return@runCatching null
            val sourcePixels = IntArray(sw * sh)
            src.getPixels(sourcePixels, 0, sw, 0, 0, sw, sh)

            // 图片实际显示的那块（居中裁剪），保证取的是"看得见的边"
            val frameW = (right - left).toFloat()
            val frameH = (bottom - top).toFloat()
            val fitScale = maxOf(frameW / sw, frameH / sh)
            val visibleW = frameW / fitScale
            val visibleH = frameH / fitScale
            val visibleLeft = (sw - visibleW) / 2f
            val visibleTop = (sh - visibleH) / 2f

            val progress = blurPercent.coerceIn(0, 100) / 100f
            // 滑块越大，衰减越慢（蔓延越远）；1% ≈ 贴着边就没了
            val falloff = 3.0f - 2.4f * progress
            val topFadeDistance = height * TOP_FADE_RATIO

            val pixels = IntArray(width * height)

            for (y in 0 until height) {
                val fy = y.toFloat()
                val ny = fy.coerceIn(top, bottom)
                val v = ((ny - top) / frameH).coerceIn(0f, 1f)
                val dy = when {
                    fy < top && top > 0f -> (top - fy) / top
                    fy > bottom && height - bottom > 0f -> (fy - bottom) / (height - bottom)
                    else -> 0f
                }
                val topFactor = if (topFadeDistance > 0f) {
                    smoothStep((fy / topFadeDistance).coerceIn(0f, 1f))
                } else {
                    1f
                }
                for (x in 0 until width) {
                    val fx = x.toFloat()
                    // 图片覆盖处也填 alpha=1：被图片盖住看不见，但留透明会让模糊把"缺口"拖到图片边缘
                    val nx = fx.coerceIn(left, right)
                    val u = ((nx - left) / frameW).coerceIn(0f, 1f)
                    val dx = when {
                        fx < left && left > 0f -> (left - fx) / left
                        fx > right && width - right > 0f -> (fx - right) / (width - right)
                        else -> 0f
                    }
                    // 欧氏距离：角上圆滑过渡（max 会变成方形等值线，角上像直角）
                    val t = min(1f, sqrt(dx * dx + dy * dy))
                    var alpha = if (t <= 0f) 1f else (1f - t).pow(falloff).coerceIn(0f, 1f)
                    alpha *= topFactor
                    if (alpha <= 0.004f) continue

                    val color = sampleEdge(
                        sourcePixels = sourcePixels,
                        sourceWidth = sw,
                        sourceHeight = sh,
                        visibleLeft = visibleLeft,
                        visibleTop = visibleTop,
                        visibleW = visibleW,
                        visibleH = visibleH,
                        u = u,
                        v = v,
                    )
                    val a = ((color ushr 24) and 0xFF)
                    val outA = (a * alpha).toInt()
                    pixels[y * width + x] = (outA shl 24) or (color and 0x00FFFFFF)
                }
            }

            val canvasBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            canvasBitmap.setPixels(pixels, 0, width, 0, 0, width, height)

            // 抹掉分层：半径随滑块 1→5（半分辨率上已经够糊）
            val radius = (1 + progress * 4f).toInt().coerceIn(1, 5)
            val blurred = boxBlur(canvasBitmap, radius)
            Bitmap.createScaledBitmap(blurred, outWidth, outHeight, true)
        }.getOrNull()
    }

    /** 取图片边缘颜色：u/v 是图片可见区域内的归一化坐标，取最近点的颜色 */
    private fun sampleEdge(
        sourcePixels: IntArray,
        sourceWidth: Int,
        sourceHeight: Int,
        visibleLeft: Float,
        visibleTop: Float,
        visibleW: Float,
        visibleH: Float,
        u: Float,
        v: Float,
    ): Int {
        val px = (visibleLeft + u * visibleW).toInt().coerceIn(0, sourceWidth - 1)
        val py = (visibleTop + v * visibleH).toInt().coerceIn(0, sourceHeight - 1)
        return sourcePixels[py * sourceWidth + px]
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
