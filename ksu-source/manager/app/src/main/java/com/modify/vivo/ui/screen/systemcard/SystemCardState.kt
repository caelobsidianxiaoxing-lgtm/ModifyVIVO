package com.modify.vivo.ui.screen.systemcard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.modify.vivo.logo.GlowRenderer
import com.modify.vivo.logo.LogoStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 系统卡片修改」二级页的状态与动作。
 *
 * 两个开关，都会让「蔓延」整张卡消失：
 *  - [noSpread] 禁止蔓延：图照常裁剪铺满，只是不画色晕
 *  - [noCrop]   真的不裁切：整张原图等比显示（可留白），蔓延一起关掉
 */
@Stable
class SystemCardState(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var hasImage by mutableStateOf(false)
        private set
    var blurPercent by mutableIntStateOf(LogoStore.BLUR_DEFAULT)
        private set
    var noSpread by mutableStateOf(false)
        private set
    var noCrop by mutableStateOf(false)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 两个开关任一开启都不画蔓延 */
    val spreadEnabled: Boolean get() = !noSpread && !noCrop

    private var source: Bitmap? = null
    private var renderedKey: String = ""

    init {
        reload()
    }

    fun reload() {
        hasImage = LogoStore.hasImage(context)
        blurPercent = LogoStore.blur(context)
        noSpread = LogoStore.noSpread(context)
        noCrop = LogoStore.noCrop(context)
        source = LogoStore.loadImage(context)
        renderedKey = ""
        refreshPreview()
    }

    fun setBlur(value: Int) {
        val safe = value.coerceIn(LogoStore.BLUR_MIN, LogoStore.BLUR_MAX)
        if (safe == blurPercent) return
        blurPercent = safe
        refreshPreview()
    }

    fun applyNoSpread(value: Boolean) {
        if (value == noSpread) return
        noSpread = value
        LogoStore.setModes(context, value, noCrop)
        status = if (value) "已禁止蔓延" else "已恢复蔓延"
        refreshPreview()
    }

    fun applyNoCrop(value: Boolean) {
        if (value == noCrop) return
        noCrop = value
        LogoStore.setModes(context, noSpread, value)
        status = if (value) "已改为「真的不裁切」：原图不裁不缩，按原尺寸居中" else "已恢复裁切铺满"
        refreshPreview()
    }

    fun pick(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = null
        // 同步做：vivo 会在退后台瞬间冻住进程，异步写盘会被吞掉（实测）
        val outcome = runCatching {
            val raw = LogoStore.decode(context, uri) ?: return@runCatching "解码失败（相册权限或格式问题）"
            if (!LogoStore.saveImage(context, raw)) return@runCatching "保存失败（磁盘写入被中断）"
            null
        }.getOrElse { "选择失败：" + it.message }
        busy = false
        status = outcome ?: "已选择图片（存的是原图，可随时切裁切/不裁切）"
        reload()
    }

    fun clearImage() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { LogoStore.clearImage(context) }
            busy = false
            status = "已清除图片"
            reload()
        }
    }

    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { LogoStore.reset(context) }
            val killed = restartTarget()
            busy = false
            status = if (killed) "已恢复默认，设置已重启" else "已恢复默认（未取得 root，需手动重启设置）"
            reload()
        }
    }

    fun apply() {
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                LogoStore.apply(context, blurPercent, noSpread, noCrop)
            }
            if (!ok) {
                busy = false
                status = "还没有选图片"
                return@launch
            }
            val killed = restartTarget()
            busy = false
            status = if (killed) "已应用，设置已重启，去「关于手机」看效果" else "已应用（未取得 root，需手动重启设置）"
            reload()
        }
    }

    private suspend fun restartTarget(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!RootShell.isRooted) return@runCatching false
            RootShell.execOk("am force-stop " + TARGET_PACKAGE)
        }.getOrDefault(false)
    }

    private fun refreshPreview() {
        val src = source
        if (src == null) {
            preview = null
            renderedKey = ""
            return
        }
        val key = blurPercent.toString() + "|" + noSpread + "|" + noCrop + "|" + src.hashCode()
        if (key == renderedKey) return
        preview = runCatching { compose(src, blurPercent, noSpread, noCrop) }.getOrNull()
        renderedKey = key
    }

    private companion object {
        const val TARGET_PACKAGE = "com.android.settings"

        // 预览画布：和真机卡片同比例（1440×1004 → 900×627）
        const val PREVIEW_W = 900
        const val PREVIEW_H = 627

        // 真机上图片在卡片里的位置：左边 90/1440、宽 1260/1440、高 831/1004
        const val LEFT_RATIO = 90f / 1440f
        const val WIDTH_RATIO = 1260f / 1440f
        const val HEIGHT_RATIO = 831f / 1004f

        fun compose(src: Bitmap, blurPercent: Int, noSpread: Boolean, noCrop: Boolean): Bitmap {
            val output = Bitmap.createBitmap(PREVIEW_W, PREVIEW_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val left = LEFT_RATIO * PREVIEW_W
            val width = WIDTH_RATIO * PREVIEW_W
            val height = HEIGHT_RATIO * PREVIEW_H
            val frame = RectF(left, 0f, left + width, height)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

            if (!noSpread && !noCrop) {
                val glow = GlowRenderer.render(
                    src = src,
                    outWidth = PREVIEW_W,
                    outHeight = PREVIEW_H,
                    innerLeft = frame.left,
                    innerTop = frame.top,
                    innerWidth = frame.width(),
                    innerHeight = frame.height(),
                    blurPercent = blurPercent,
                )
                if (glow != null) {
                    canvas.drawBitmap(glow, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }

            if (noCrop) {
                // 真的不裁切：不裁剪、不缩放，按原图 1:1 像素居中（预览按比例缩放同一个倍数），只裁圆角
                val k = frame.width() / 1260f
                val drawW = src.width * k
                val drawH = src.height * k
                val drawLeft = frame.left + (frame.width() - drawW) / 2f
                val drawTop = frame.top + (frame.height() - drawH) / 2f
                val visLeft = drawLeft.coerceAtLeast(frame.left)
                val visTop = drawTop.coerceAtLeast(frame.top)
                val visRight = (drawLeft + drawW).coerceAtMost(frame.right)
                val visBottom = (drawTop + drawH).coerceAtMost(frame.bottom)
                if (visRight > visLeft && visBottom > visTop) {
                    val radius = minOf(visRight - visLeft, visBottom - visTop) * LogoStore.CORNER_RADIUS_RATIO
                    canvas.save()
                    canvas.clipPath(roundedPath(visLeft, visTop, visRight - visLeft, visBottom - visTop, radius))
                    canvas.drawBitmap(
                        src,
                        Rect(0, 0, src.width, src.height),
                        RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH),
                        paint,
                    )
                    canvas.restore()
                }
            } else {
                // 裁切模式：居中裁剪铺满 + 圆角
                val radius = minOf(frame.width(), frame.height()) * LogoStore.CORNER_RADIUS_RATIO
                canvas.save()
                canvas.clipPath(roundedPath(frame.left, frame.top, frame.width(), frame.height(), radius))
                canvas.drawBitmap(src, centerCropRect(src, frame.width(), frame.height()), frame, paint)
                canvas.restore()
            }
            return output
        }

        fun roundedPath(left: Float, top: Float, width: Float, height: Float, radius: Float): Path {
            val path = Path()
            path.addRoundRect(
                RectF(left, top, left + width, top + height),
                radius,
                radius,
                Path.Direction.CW,
            )
            return path
        }

        fun centerCropRect(src: Bitmap, targetW: Float, targetH: Float): Rect {
            val sw = src.width
            val sh = src.height
            if (sw <= 0 || sh <= 0) return Rect(0, 0, sw, sh)
            val scale = maxOf(targetW / sw, targetH / sh)
            val w = (targetW / scale).toInt().coerceIn(1, sw)
            val h = (targetH / scale).toInt().coerceIn(1, sh)
            val left = (sw - w) / 2
            val top = (sh - h) / 2
            return Rect(left, top, left + w, top + h)
        }
    }
}

@Composable
fun rememberSystemCardState(): SystemCardState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { SystemCardState(context, scope) }
}
