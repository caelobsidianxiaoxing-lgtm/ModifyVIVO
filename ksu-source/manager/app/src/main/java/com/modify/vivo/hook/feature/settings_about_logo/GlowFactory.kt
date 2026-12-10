package com.modify.vivo.hook.feature.settings_about_logo

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.view.View

/**
 * 「图片蔓延」背景生成器（纯 CPU，一次性算好，不实时绘制）。
 *
 * 原理：把源图按前景 ImageView 的位置贴进一张小尺寸画布，画布用 CLAMP 采样 →
 *      前景矩形以外的区域自动是**边缘像素向外延伸**的颜色；再把这张小画布
 *      放大到目标尺寸，放大时的双线性插值就是「模糊」。
 *
 * blurPercent（0~100）同时控制**模糊强度**和**蔓延范围**：
 *   1%  → 采样宽度 170px，颜色贴着图走，只淡淡晕开；
 *   100%→ 采样宽度 10px，颜色被摊得很开，整张卡片都变成它的颜色。
 *
 * 顶部不蔓延：前景矩形上边贴在画布顶部，上面没留白，自然不往上飘。
 */
internal object GlowFactory {

    private const val SAMPLE_MAX_W = 170f
    private const val SAMPLE_MIN_W = 10f

    fun make(src: Bitmap, foreground: View, background: View, blurPercent: Int): Bitmap? {
        if (src.isRecycled) return null
        if (!foreground.isAttachedToWindow || !background.isAttachedToWindow) return null

        val bgW = background.width
        val bgH = background.height
        val fgW = foreground.width
        val fgH = foreground.height
        if (bgW <= 8 || bgH <= 8 || fgW <= 0 || fgH <= 0) return null

        // 输出只用一半分辨率（反正要模糊），ImageView 会自己放大
        val outW = bgW / 2
        val outH = bgH / 2
        if (outW <= 8 || outH <= 8) return null

        // 前景图相对背景图的偏移
        val fgPos = IntArray(2)
        val bgPos = IntArray(2)
        foreground.getLocationOnScreen(fgPos)
        background.getLocationOnScreen(bgPos)
        val scale = outW.toFloat() / bgW.toFloat()
        val fgLeft = (fgPos[0] - bgPos[0]) * scale
        val fgTop = (fgPos[1] - bgPos[1]) * scale
        val fgRectW = fgW * scale
        val fgRectH = fgH * scale
        if (fgRectW <= 0f || fgRectH <= 0f) return null

        // 滑块 → 采样宽度（越小越模糊、蔓延越大）
        val progress = blurPercent.coerceIn(0, 100) / 100f
        val sampleW = (SAMPLE_MAX_W - (SAMPLE_MAX_W - SAMPLE_MIN_W) * progress)
            .toInt()
            .coerceIn(8, 200)
        val sampleH = (sampleW.toFloat() * outH / outW).toInt().coerceAtLeast(4)

        val sx = sampleW.toFloat() / outW.toFloat()
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val matrix = Matrix()
        matrix.setScale(fgRectW * sx / src.width, fgRectH * sx / src.height)
        matrix.postTranslate(fgLeft * sx, fgTop * sx)
        shader.setLocalMatrix(matrix)

        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        paint.shader = shader

        return runCatching {
            val sample = Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888)
            Canvas(sample).drawRect(0f, 0f, sampleW.toFloat(), sampleH.toFloat(), paint)
            Bitmap.createScaledBitmap(sample, outW, outH, true)
        }.getOrNull()
    }
}
