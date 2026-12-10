package com.modify.vivo.ui.screen.systemcard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
 * 「模块 → 系统卡片修改」二级页的全部状态与动作。
 *
 * 图片 / 参数存在本 App 私有目录，注入端通过 `com.modify.vivo.logo` 只读拿。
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
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 最近有没有被注入到「设置」：读注入回执 */
    var injected by mutableStateOf(false)
        private set

    private var source: Bitmap? = null
    private var renderedBlur = -1
    private var renderedSource: Bitmap? = null

    init {
        reload()
        refreshInjection()
    }

    fun reload() {
        hasImage = LogoStore.hasImage(context)
        blurPercent = LogoStore.blur(context)
        source = LogoStore.loadImage(context)
        renderedBlur = -1
        renderedSource = null
        refreshPreview()
        refreshInjection()
    }

    fun refreshInjection() {
        val prefs = context.getSharedPreferences(PingProvider.PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(TARGET_PACKAGE, 0L)
        injected = last > 0L && System.currentTimeMillis() - last <= INJECT_WINDOW_MS
    }

    /** 滑块每动一次都调，预览立刻跟着变。 */
    fun setBlur(value: Int) {
        val safe = value.coerceIn(LogoStore.BLUR_MIN, LogoStore.BLUR_MAX)
        if (safe == blurPercent) return
        blurPercent = safe
        refreshPreview()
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
        status = outcome ?: "已选择图片，已按卡片比例自动裁剪"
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
            val ok = withContext(Dispatchers.IO) { LogoStore.apply(context, blurPercent) }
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
        if (renderedSource === src && renderedBlur == blurPercent) return
        preview = runCatching { compose(src, blurPercent) }.getOrNull()
        renderedBlur = blurPercent
        renderedSource = src
    }

    private companion object {
        const val TARGET_PACKAGE = "com.android.settings"
        const val INJECT_WINDOW_MS = 30L * 60L * 1000L

        const val PREVIEW_W = 900
        const val PREVIEW_H = 627

        // 真机上图片在卡片里的位置：宽 1260/1440、高 831/1004、左边距 90/1440
        const val LEFT_RATIO = 90f / 1440f
        const val WIDTH_RATIO = 1260f / 1440f
        const val HEIGHT_RATIO = 831f / 1004f

        /** 预览 = 蔓延背景 + 图片本体，和注入端同一套算法 */
        fun compose(src: Bitmap, blurPercent: Int): Bitmap {
            val out = Bitmap.createBitmap(PREVIEW_W, PREVIEW_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val left = LEFT_RATIO * PREVIEW_W
            val top = 0f
            val width = WIDTH_RATIO * PREVIEW_W
            val height = HEIGHT_RATIO * PREVIEW_H

            val glow = GlowRenderer.render(
                src = src,
                outWidth = PREVIEW_W,
                outHeight = PREVIEW_H,
                innerLeft = left,
                innerTop = top,
                innerWidth = width,
                innerHeight = height,
                blurPercent = blurPercent,
            )
            if (glow != null) {
                canvas.drawBitmap(glow, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            canvas.drawBitmap(
                src,
                Rect(0, 0, src.width, src.height),
                RectF(left, top, left + width, top + height),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
            return out
        }
    }
}

@Composable
fun rememberSystemCardState(): SystemCardState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { SystemCardState(context, scope) }
}
