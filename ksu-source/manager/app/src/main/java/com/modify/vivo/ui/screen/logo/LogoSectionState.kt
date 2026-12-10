package com.modify.vivo.ui.screen.logo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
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
import com.modify.vivo.logo.LogoStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 「系统版本图片」板块的全部状态与动作。
 *
 * 设置页两套 UI 共用这一个状态，避免 Miuix / Material 各写一份逻辑。
 */
@Stable
class LogoSectionState(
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

    private var source: Bitmap? = null
    private var previewBlur = -1

    init {
        reload()
    }

    /** 重新读盘（进入页面、选完图、清除后调用）。 */
    fun reload() {
        hasImage = LogoStore.hasImage(context)
        blurPercent = LogoStore.blur(context)
        source = LogoStore.loadImage(context).also { if (it == null) preview = null }
        previewBlur = -1
        refreshPreview()
    }

    /** 滑块松手时调用：只改内存里的参数 + 重画预览。 */
    fun setBlur(value: Int) {
        blurPercent = value.coerceIn(LogoStore.BLUR_MIN, LogoStore.BLUR_MAX)
        refreshPreview()
    }

    fun onPicked(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val raw = LogoStore.decode(context, uri) ?: return@withContext false
                val cropped = LogoStore.cropToTarget(raw)
                LogoStore.saveImage(context, cropped)
            }
            busy = false
            status = if (ok) "已选择图片，已按卡片比例自动裁剪" else "读取图片失败，换一张试试"
            reload()
        }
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

    /** 恢复默认：清空配置，并强行停止「设置」，让它回到原生样子。 */
    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { LogoStore.reset(context) }
            val killed = restartTarget()
            busy = false
            status = if (killed) "已恢复默认，设置已重启" else "已恢复默认（未取得 root，设置需手动重启）"
            reload()
        }
    }

    /** 应用：写参数 + 换 stamp，并强行停止「设置」，下次打开就是新图。 */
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
            status = if (killed) "已应用，设置已重启" else "已应用（未取得 root，设置需手动重启）"
        }
    }

    /** 强行停止作用域应用（com.android.settings），只杀这个 App，不动系统。 */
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
            return
        }
        if (previewBlur == blurPercent && preview != null) return
        preview = runCatching { renderPreview(src, blurPercent) }.getOrNull()
        previewBlur = blurPercent
    }

    private companion object {
        const val TARGET_PACKAGE = "com.android.settings"

        /** 预览图尺寸（保持 1260:831 的卡片比例） */
        const val PREVIEW_W = 720
        const val PREVIEW_H = 476

        /** 真机上图片在卡片里的位置：90/1440 起，宽 1260/1440，高 831/1004 */
        private const val IMAGE_LEFT_RATIO = 90f / 1440f
        private const val IMAGE_WIDTH_RATIO = 1260f / 1440f
        private const val IMAGE_HEIGHT_RATIO = 831f / 1004f

        /**
         * 预览：先把「蔓延」背景画出来（和注入端同一套 CLAMP + 放大插值原理），
         * 再把裁剪后的图片按真机位置贴上去，所见即所得。
         */
        fun renderPreview(src: Bitmap, blurPercent: Int): Bitmap {
            val out = Bitmap.createBitmap(PREVIEW_W, PREVIEW_H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val left = IMAGE_LEFT_RATIO * PREVIEW_W
            val top = 0f
            val width = IMAGE_WIDTH_RATIO * PREVIEW_W
            val height = IMAGE_HEIGHT_RATIO * PREVIEW_H

            // 1) 蔓延背景（低分辨率 + 放大 = 模糊 + 边缘色外扩）
            val progress = blurPercent.coerceIn(0, 100) / 100f
            val sampleW = (170f - 160f * progress).roundToInt().coerceIn(8, 200)
            val sampleH = (sampleW.toFloat() * PREVIEW_H / PREVIEW_W).roundToInt().coerceAtLeast(4)

            val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = Matrix()
            matrix.setScale(width / src.width, height / src.height)
            matrix.postTranslate(left, top)
            shader.setLocalMatrix(matrix)
            val glowPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            glowPaint.shader = shader

            val sample = Bitmap.createBitmap(sampleW, sampleH, Bitmap.Config.ARGB_8888)
            Canvas(sample).drawRect(0f, 0f, sampleW.toFloat(), sampleH.toFloat(), glowPaint)
            canvas.drawBitmap(
                Bitmap.createScaledBitmap(sample, PREVIEW_W, PREVIEW_H, true),
                0f,
                0f,
                Paint(Paint.FILTER_BITMAP_FLAG),
            )

            // 2) 图片本身
            canvas.drawBitmap(
                src,
                android.graphics.Rect(0, 0, src.width, src.height),
                android.graphics.RectF(left, top, left + width, top + height),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
            return out
        }
    }
}

@Composable
fun rememberLogoSectionState(): LogoSectionState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { LogoSectionState(context, scope) }
}
