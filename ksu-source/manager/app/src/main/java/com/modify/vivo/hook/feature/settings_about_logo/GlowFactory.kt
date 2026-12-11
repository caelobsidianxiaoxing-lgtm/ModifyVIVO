package com.modify.vivo.hook.feature.settings_about_logo

import android.graphics.Bitmap
import android.view.View
import com.modify.vivo.logo.GlowRenderer

/**
 * 把「前景图片在卡片里的真实位置」换算出来，交给 [GlowRenderer] 画蔓延。
 *
 * 输出**按背景 View 的真实像素尺寸**生成（不是半分辨率）：
 * 那个 ImageView 的 scaleType 是 CENTER_INSIDE（只缩不放），
 * 位图尺寸和控件不一致就会显示成小块。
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

        val fgPos = IntArray(2)
        val bgPos = IntArray(2)
        foreground.getLocationOnScreen(fgPos)
        background.getLocationOnScreen(bgPos)

        return GlowRenderer.render(
            src = src,
            outWidth = bgW,
            outHeight = bgH,
            innerLeft = (fgPos[0] - bgPos[0]).toFloat(),
            innerTop = (fgPos[1] - bgPos[1]).toFloat(),
            innerWidth = fgW.toFloat(),
            innerHeight = fgH.toFloat(),
            blurPercent = blurPercent,
        )
    }
}
