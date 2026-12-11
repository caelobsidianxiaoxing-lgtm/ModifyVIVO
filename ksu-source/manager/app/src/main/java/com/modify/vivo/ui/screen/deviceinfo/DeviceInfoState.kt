package com.modify.vivo.ui.screen.deviceinfo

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
import com.modify.vivo.device.DeviceStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 关于本机信息」的状态与动作。
 *
 * 这里的改动全部只存在内存；点「应用」才落盘（`commit()`）并换 stamp，
 * 注入端下次进「关于手机」页才按新配置重画。两套 UI 共用本类，避免逻辑分叉。
 */
@Stable
class DeviceInfoState(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    var config by mutableStateOf(DeviceStore.load(context))
        private set
    var iconPreview by mutableStateOf<Bitmap?>(DeviceStore.loadIcon(context))
        private set
    var hasIcon by mutableStateOf(DeviceStore.hasIcon(context))
        private set
    var applied by mutableStateOf(DeviceStore.isEnabled(context))
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var editingModel by mutableStateOf(false)
        private set
    var tipNoteOpen by mutableStateOf(false)
        private set

    /** 型号按钮上显示的当前值（留空＝保留系统原文） */
    val modelSummary: String
        get() = config.modelText.ifBlank { "系统原文（例如 15）" }

    // ------------------------------------------------------------ 交互

    fun openModelEditor() {
        editingModel = true
    }

    fun closeModelEditor() {
        editingModel = false
    }

    fun toggleTipNote() {
        tipNoteOpen = !tipNoteOpen
    }

    // ------------------------------------------------------------ 文字

    fun applyHideBrand(value: Boolean) {
        config = config.copy(hideBrand = value)
    }

    fun applyModelText(value: String) {
        config = config.copy(modelText = value.trim())
    }

    fun applyAndroidText(value: String) {
        config = config.copy(androidText = value.trim())
    }

    fun applyRowText(key: String, isSummary: Boolean, value: String) {
        config = config.withRow(key, isSummary, value)
    }

    fun applyTipStorage(value: String) {
        config = config.copy(tipStorage = value)
    }

    fun applyTipRam(value: String) {
        config = config.copy(tipRam = value)
    }

    // ------------------------------------------------------------ 图标

    /** 开＝Android 字标图隐藏、整行用自填文字；关＝只替换版本号 */
    fun applyReplaceWordmark(value: Boolean) {
        config = config.copy(replaceWordmark = value)
    }

    fun applyIconCrop(value: Boolean) {
        config = config.copy(iconCrop = value)
    }

    fun pick(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = null
        // 同步做：vivo 会在退后台瞬间冻住进程，异步写盘会被吞掉（实测）
        val outcome = runCatching {
            val raw = DeviceStore.decodeIcon(context, uri) ?: return@runCatching "解码失败（相册权限或格式问题）"
            if (!DeviceStore.saveIcon(context, raw)) return@runCatching "保存失败（磁盘写入被中断）"
            null
        }.getOrElse { "选择失败：" + it.message }
        busy = false
        status = outcome ?: "已选择图标"
        iconPreview = DeviceStore.loadIcon(context)
        hasIcon = DeviceStore.hasIcon(context)
    }

    fun clearIcon() {
        DeviceStore.clearIcon(context)
        iconPreview = null
        hasIcon = false
        status = "已清除图标（底部图标回到系统原生）"
    }

    // ------------------------------------------------------------ 应用 / 恢复

    fun apply() {
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { DeviceStore.save(context, config) }
            val killed = if (ok) restartTarget() else false
            busy = false
            applied = ok
            status = when {
                !ok -> "保存失败，配置没有写入"
                killed -> "已应用，设置已重启，去「关于手机」看效果"
                else -> "已应用（未取得 root，需手动重启设置）"
            }
        }
    }

    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { DeviceStore.reset(context) }
            val killed = restartTarget()
            busy = false
            config = DeviceStore.Config()
            iconPreview = null
            hasIcon = false
            applied = false
            status = if (killed) "已恢复默认，设置已重启" else "已恢复默认（未取得 root，需手动重启设置）"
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
fun rememberDeviceInfoState(): DeviceInfoState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { DeviceInfoState(context, scope) }
}