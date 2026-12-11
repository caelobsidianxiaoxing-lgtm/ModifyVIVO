package com.modify.vivo.ui.screen.systemcard

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.modify.vivo.hook.PingProvider
import com.modify.vivo.logo.LogoStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 系统卡片修改」二级页的全部状态与动作。
 *
 * 图片存在本 App 私有目录，注入端通过 `com.modify.vivo.logo` 只读拿；
 * 只替换图片，不做颜色蔓延。
 */
@Stable
class SystemCardState(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var hasImage by mutableStateOf(false)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 注入状态：最近一次「设置」进程上报回执的时间戳，0 表示从来没收到过 */
    var lastPingAt by mutableStateOf(0L)
        private set

    init {
        reload()
    }

    fun reload() {
        hasImage = LogoStore.hasImage(context)
        preview = LogoStore.loadImage(context)
        refreshInjection()
    }

    fun refreshInjection() {
        val prefs = context.getSharedPreferences(PingProvider.PREFS, Context.MODE_PRIVATE)
        lastPingAt = prefs.getLong(TARGET_PACKAGE, 0L)
    }

    /** 注入状态文案：多久以前收到过回执 */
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
            val ok = withContext(Dispatchers.IO) { LogoStore.apply(context) }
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

    private companion object {
        const val TARGET_PACKAGE = "com.android.settings"
    }
}

@Composable
fun rememberSystemCardState(): SystemCardState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { SystemCardState(context, scope) }
}
