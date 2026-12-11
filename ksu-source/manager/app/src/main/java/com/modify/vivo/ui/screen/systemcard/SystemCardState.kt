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
import com.modify.vivo.hook.PingProvider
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
 * 两种模式：
 *  - 裁切模式（默认）：居中裁剪成 1260:831 → 铺满 → 圆角 → 蔓延取这张图的边缘色
 *  - 不裁切模式：整张图等比放进 1260:831（小图放大）→ 圆角 → **蔓延自动关闭**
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
    var useOriginal by mutableStateOf(false)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 最近一次收到「设置」注入回执的时间戳，0 表示从没收到过 */
    var lastPingAt by mutableStateOf(0L)
        private set

    private var source: Bitmap? = null
    private var renderedBlur = -1
    private var renderedSource: Bitmap? = null
    private var renderedMode = false

    init {
        reload()
    }

    fun reload() {
        hasImage = LogoStore.hasImage(context)
        blurPercent = LogoStore.blur(context)
        useOriginal = LogoStore.useOriginal(context)
        source = LogoStore.loadImage(context)
        renderedBlur = -1
        renderedSource = null
        refreshPreview()
        refreshInjection()
    }

    fun refreshInjection() {
        val prefs = context.getSharedPreferences(PingProvider.PREFS, Context.MODE_PRIVATE)
        lastPingAt = prefs.getLong(TARGET_PACKAGE, 0L)
    }

    fun injectionText(): String {
        val at = lastPingAt
        if (at <= 0L) return "还没收到「设置」的注入回执"
        val minutes = ((System.currentTimeMillis() - at) / 60000L).coerceAtLeast(0L)
        return when {
            minutes < 1L -> "刚刚注入过「设置」"
            minutes < 60L -> minutes.toString() + " 分钟前注入过「设置」"
            minutes < 60L * 24L -> (minutes / 60L).toString() + " 小时前注入过「设置」"
            else -> (minutes / (60L * 24L)).toString() + " 天前注入过「设置」"
        }
    }

    fun setBlur(value: Int) {
        val safe = value.coerceIn(LogoStore.BLUR_MIN, LogoStore.BLUR_MAX)
        if (safe == blurPercent) return
        blurPercent = safe
        refreshPreview()
    }

    /**
     * 切模式：立刻存盘 + 重画预览（蔓延在「不裁切」下自动不生成）。
     *
     * 命名不能叫 setUseOriginal：上面的 `var useOriginal` 生成的 setter 已经占了
     * `setUseOriginal(Z)V` 这个 JVM 签名，重名会报 CONFLICTING_JVM_DECLARATIONS。
     */
    fun applyUseOriginal(value: Boolean) {
        if (value == useOriginal) return
        useOriginal = value
        LogoStore.setUseOriginal(context, value)
        renderedSource = null
        refreshPreview()
        status = if (value) "已切到「不启用裁切」，蔓延自动关闭" else "已切到裁切模式"
    }

    fun pick(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = null
        // 同步做：vivo 会在退后台瞬间冻住进程，异步写盘会被吞掉（实测）
        val outcome = runCatching {
            val raw = LogoStore.decode(context, uri) ?: return@runCatching "解码失败（相册权限或格式问题）"
            val cropped = LogoStore.cropToTarget(raw)
            if (!LogoStore.saveImage(context, cropped)) return@runCatching "保存失败（磁盘写入被中断）"
            null
        }.getOrElse { "选择失败：" + it.message }
        busy = false
        status = outcome ?: "已选择图片"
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
            val ok = withContext(Dispatchers.IO) { LogoStore.apply(context, blurPercent, useOriginal) }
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
            renderedBlur = -1
            renderedSource = null
            return
        }
        if (renderedSource === src && renderedBlur == blurPercent && renderedMode == useOriginal) return
        preview = runCatching { compose(src, blurPercent, useOriginal) }.getOrNull()
        renderedBlur = blurPercent
        renderedSource = src
        renderedMode = useOriginal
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

        fun compose(src: Bitmap, blurPercent: Int, useOriginal: Boolean): Bitmap {
            val output = Bitmap.createBitmap(PREVIEW_W, PREVIEW_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val left = LEFT_RATIO * PREVIEW_W
            val width = WIDTH_RATIO * PREVIEW_W
            val height = HEIGHT_RATIO * PREVIEW_H
            val frame = RectF(left, 0f, left + width, height)

            if (!useOriginal) {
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

            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (useOriginal) {
                // 等价缩放整张图放进框里（小图放大），居中，圆角
                val scale = minOf(frame.width() / src.width, frame.height() / src.height)
                val drawW = src.width * scale
                val drawH = src.height * scale
                val drawLeft = frame.left + (frame.width() - drawW) / 2f
                val drawTop = frame.top + (frame.height() - drawH) / 2f
                val radius = minOf(drawW, drawH) * LogoStore.CORNER_RADIUS_RATIO
                val path = Path()
                path.addRoundRect(RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH), radius, radius, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(path)
                canvas.drawBitmap(
                    src,
                    Rect(0, 0, src.width, src.height),
                    RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH),
                    paint,
                )
                canvas.restore()
            } else {
                val radius = minOf(frame.width(), frame.height()) * LogoStore.CORNER_RADIUS_RATIO
                val path = Path()
                path.addRoundRect(frame, radius, radius, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(path)
                canvas.drawBitmap(src, centerCropRect(src, frame.width(), frame.height()), frame, paint)
                canvas.restore()
            }
            return output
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
