package com.modify.vivo.ui.screen.accountinfo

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
import com.modify.vivo.account.AccountStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 账号区文字与头像」的状态与动作。
 *
 * 改动只存内存；点「应用」才落盘（`commit()`）+ 换 stamp，
 * 注入端下次进设置首页才按新配置重画。两套 UI 共用本类。
 */
@Stable
class AccountInfoState(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    var name by mutableStateOf(AccountStore.load(context).name)
        private set
    var subtitle by mutableStateOf(AccountStore.load(context).subtitle)
        private set
    var avatarPreview by mutableStateOf<Bitmap?>(AccountStore.loadAvatar(context))
        private set
    var hasAvatar by mutableStateOf(AccountStore.hasAvatar(context))
        private set
    var applied by mutableStateOf(AccountStore.isEnabled(context))
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    // ------------------------------------------------------------ 文字

    fun applyName(value: String) {
        name = value
    }

    fun applySubtitle(value: String) {
        subtitle = value
    }

    // ------------------------------------------------------------ 头像

    fun pick(uri: Uri?) {
        if (uri == null) return
        busy = true
        status = null
        // 同步做：vivo 会在退后台瞬间冻住进程，异步写盘会被吞掉（实测）
        val outcome = runCatching {
            val raw = AccountStore.decodeAvatar(context, uri) ?: return@runCatching "解码失败（相册权限或格式问题）"
            if (!AccountStore.saveAvatar(context, raw)) return@runCatching "保存失败（磁盘写入被中断）"
            null
        }.getOrElse { "选择失败：" + it.message }
        busy = false
        status = outcome ?: "已选择头像（显示时会自动裁成圆形）"
        avatarPreview = AccountStore.loadAvatar(context)
        hasAvatar = AccountStore.hasAvatar(context)
    }

    fun clearAvatar() {
        AccountStore.clearAvatar(context)
        avatarPreview = null
        hasAvatar = false
        status = "已清除头像（回到系统原生头像）"
    }

    // ------------------------------------------------------------ 应用 / 恢复

    fun apply() {
        if (name.isBlank() && subtitle.isBlank() && !hasAvatar) {
            status = "名字、小标题、头像都没填，先填一项"
            return
        }
        busy = true
        scope.launch {
            val config = AccountStore.Config(name = name.trim(), subtitle = subtitle.trim())
            val ok = withContext(Dispatchers.IO) { AccountStore.save(context, config) }
            val killed = if (ok) restartTarget() else false
            busy = false
            applied = ok
            status = when {
                !ok -> "保存失败，配置没有写入"
                killed -> "已应用，设置已重启，回桌面再进一次设置看效果"
                else -> "已应用（未取得 root，需手动重启设置）"
            }
        }
    }

    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { AccountStore.reset(context) }
            val killed = restartTarget()
            busy = false
            name = ""
            subtitle = ""
            avatarPreview = null
            hasAvatar = false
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
fun rememberAccountInfoState(): AccountInfoState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { AccountInfoState(context, scope) }
}