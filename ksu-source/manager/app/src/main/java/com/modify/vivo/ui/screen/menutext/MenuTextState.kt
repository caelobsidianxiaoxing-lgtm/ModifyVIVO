package com.modify.vivo.ui.screen.menutext

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.modify.vivo.menutext.MenuTextStore
import com.modify.vivo.util.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「模块 → 菜单文字修改」的状态与动作。
 *
 * 改动只存内存；点「应用」才落盘（`commit()`）+ 换 stamp，
 * 注入端下次进设置页按新配置替换。两套 UI 共用本类。
 */
@Stable
class MenuTextState(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    var config by mutableStateOf(MenuTextStore.load(context))
        private set
    var applied by mutableStateOf(MenuTextStore.isEnabled(context))
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** 一级菜单有几项填了 */
    val homeCount: Int get() = config.home.size

    // ------------------------------------------------------------ 一级菜单

    fun applyHome(original: String, value: String) {
        config = config.withHome(original, value.trim())
    }

    // ------------------------------------------------------------ 顶部标题 / 搜索提示

    fun applyToolbarTitle(value: String) {
        config = config.copy(toolbarTitle = value.trim())
    }

    fun applySearchHint(value: String) {
        config = config.copy(searchHint = value.trim())
    }

    // ------------------------------------------------------------ 添加条目

    fun addExtra() {
        config = config.plusExtra()
    }

    fun removeExtra(index: Int) {
        config = config.minusExtra(index)
    }

    fun applyExtraPage(index: Int, value: String) {
        val extra = config.extras.getOrNull(index) ?: return
        config = config.withExtra(index, extra.copy(page = value.trim()))
    }

    fun applyExtraFrom(index: Int, value: String) {
        val extra = config.extras.getOrNull(index) ?: return
        config = config.withExtra(index, extra.copy(from = value.trim()))
    }

    fun applyExtraTo(index: Int, value: String) {
        val extra = config.extras.getOrNull(index) ?: return
        config = config.withExtra(index, extra.copy(to = value.trim()))
    }

    // ------------------------------------------------------------ 应用 / 恢复

    fun apply() {
        if (config.home.isEmpty() && config.extras.none { it.from.isNotBlank() && it.to.isNotBlank() }) {
            status = "一个字都没改，先填点东西"
            return
        }
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { MenuTextStore.save(context, config) }
            val killed = if (ok) restartTarget() else false
            busy = false
            applied = ok
            status = when {
                !ok -> "保存失败，配置没有写入"
                killed -> "已应用，设置已重启，重新进设置看效果"
                else -> "已应用（未取得 root，需手动重启设置）"
            }
        }
    }

    fun resetToDefault() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { MenuTextStore.reset(context) }
            val killed = restartTarget()
            busy = false
            config = MenuTextStore.Config()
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
fun rememberMenuTextState(): MenuTextState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember(context) { MenuTextState(context, scope) }
}