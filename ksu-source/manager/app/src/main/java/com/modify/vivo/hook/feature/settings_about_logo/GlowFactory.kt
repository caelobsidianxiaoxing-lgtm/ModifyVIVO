package com.modify.vivo.hook.feature.settings_about_logo

import android.graphics.Bitmap
import android.view.View
import com.modify.vivo.logo.GlowRenderer

/**
 * 把「前景图片在卡片里的真实位置」换算出来，交给 [GlowRenderer] 画蔓延背景。
 *
 * 输出只用背景的一半分辨率（反正要模糊），ImageView 会自己放大，省内存。
 */
internal object GlowFactory {

    fun make(src: Bitmap, foreground: View, background: View, blurPercent: Int): Bitmap? {
        if (src.isRecycled) return null
        if (!foreground.isAttachedToWindow || !background.isAttachedToWindow) return null

        val bgW = background.width
        val bgH = background.height
        val fgW = foreground.width
        val fgH = foreground.height
        if (bgW <= 16 || bgH <= 16 || fgW <= 0 || fgH <= 0) return null

        val outW = bgW / 2
        val outH = bgH / 2
        if (outW <= 8 || outH <= 8) return null

        val fgPos = IntArray(2)
        val bgPos = IntArray(2)
        foreground.getLocationOnScreen(fgPos)
        background.getLocationOnScreen(bgPos)

        val scale = outW.toFloat() / bgW.toFloat()
        val left = (fgPos[0] - bgPos[0]) * scale
        val top = (fgPos[1] - bgPos[1]) * scale

        return GlowRenderer.render(
            src = src,
            outWidth = outW,
            outHeight = outH,
            innerLeft = left,
            innerTop = top,
            innerWidth = fgW * scale,
            innerHeight = fgH * scale,
            blurPercent = blurPercent,
        )
    }
}
