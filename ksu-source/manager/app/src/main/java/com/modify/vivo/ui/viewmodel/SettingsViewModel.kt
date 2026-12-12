package com.modify.vivo.ui.viewmodel

import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.modify.vivo.appCtx
import com.modify.vivo.data.repository.SettingsRepository
import com.modify.vivo.data.repository.SettingsRepositoryImpl
import com.modify.vivo.ota.OtaBlockUpdater
import com.modify.vivo.ota.OtaModuleInstaller
import com.modify.vivo.ota.OtaStore
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.screen.settings.SettingsUiState
import com.modify.vivo.ui.theme.ColorMode

/**
 * 纯 UI：只管界面偏好，不写任何配置文件、不做注入。
 *
 * 注意：改「界面风格」或「Monet」时必须同时改写 color_mode，
 * 否则 MainActivity 监听的键没变，主题不会重建（这是之前踩过的坑）。
 */
class SettingsViewModel : ViewModel() {

    private val repo: SettingsRepository = SettingsRepositoryImpl()

    private val _uiState = MutableStateFlow(readUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun refresh() {
        _uiState.value = readUiState()
    }

    private fun readUiState() = SettingsUiState(
        uiMode = repo.uiMode,
        themeMode = repo.themeMode,
        miuixMonet = repo.miuixMonet,
        keyColor = repo.keyColor,
        colorStyle = repo.colorStyle,
        colorSpec = repo.colorSpec,
        pageScale = repo.pageScale,
        enableBlur = repo.enableBlur,
        enableFloatingBottomBar = repo.enableFloatingBottomBar,
        enableFloatingBottomBarBlur = repo.enableFloatingBottomBarBlur,
        enableNavigationBadge = repo.enableNavigationBadge,
        enablePredictiveBack = repo.enablePredictiveBack,
        enableSwipeDismiss = repo.enableSwipeDismiss,
        pagerInterceptionMode = repo.pagerInterceptionMode,
        moduleDescriptionMaxLines = repo.moduleDescriptionMaxLines,
        noShot = repo.uiNoShot,
        blockUpdater = repo.uiBlockUpdater,
        allPaused = repo.uiAllPaused,
        blockUpdaterNote = if (repo.uiBlockUpdater) BLOCK_ON_NOTE else "",
        otaModuleNote = moduleNote(),
    )

    /** 「上次刷入」的提示（从存储读，不进 root，避免每次开设置页就弹授权） */
    private fun moduleNote(): String {
        val version = OtaStore.moduleVersion(appCtx)
        if (version.isBlank()) return ""
        val time = OtaStore.moduleInstalledAt(appCtx)
        val stamp = if (time > 0L) {
            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(time))
        } else {
            ""
        }
        val tail = if (stamp.isNotEmpty()) "（" + stamp + "）" else ""
        return "已刷入 v" + version + tail + "，软重启后生效"
    }

    // ------------------------------------------------------------ 界面风格 / 主题

    fun setUiModeIndex(index: Int) {
        setUiMode(if (index == 1) UiMode.Material.value else UiMode.Miuix.value)
    }

    fun setUiMode(mode: String) {
        val oldMode = repo.uiMode
        val currentThemeMode = repo.themeMode

        val newThemeMode = when (oldMode) {
            UiMode.Material.value if mode == UiMode.Miuix.value -> {
                val colorMode = ColorMode.fromValue(currentThemeMode)
                val baseMode = if (colorMode == ColorMode.DARK_AMOLED) 2 else currentThemeMode
                if (repo.miuixMonet && !colorMode.isMonet) {
                    ColorMode.fromValue(baseMode).toMonetMode()
                } else if (!repo.miuixMonet && colorMode.isMonet) {
                    ColorMode.fromValue(baseMode).toNonMonetMode()
                } else {
                    baseMode
                }
            }

            UiMode.Miuix.value if mode == UiMode.Material.value -> {
                val colorMode = ColorMode.fromValue(currentThemeMode)
                if (colorMode.isMonet) colorMode.toNonMonetMode() else currentThemeMode
            }

            else -> currentThemeMode
        }

        repo.uiMode = mode
        repo.themeMode = newThemeMode
        _uiState.update { it.copy(uiMode = mode, themeMode = newThemeMode) }
    }

    fun setThemeMode(value: Int) {
        val effectiveMode = if (repo.uiMode == UiMode.Miuix.value && _uiState.value.miuixMonet) {
            value + 3
        } else {
            value
        }
        repo.themeMode = effectiveMode
        _uiState.update { it.copy(themeMode = effectiveMode) }
    }

    fun setColorMode(mode: ColorMode) {
        repo.themeMode = mode.value
        _uiState.update { it.copy(themeMode = mode.value) }
    }

    fun setMiuixMonet(enabled: Boolean) {
        val currentThemeMode = repo.themeMode
        val colorMode = ColorMode.fromValue(currentThemeMode)
        val newThemeMode = if (enabled) {
            if (!colorMode.isMonet) colorMode.toMonetMode() else currentThemeMode
        } else {
            if (colorMode.isMonet) colorMode.toNonMonetMode() else currentThemeMode
        }
        repo.miuixMonet = enabled
        repo.themeMode = newThemeMode
        _uiState.update { it.copy(miuixMonet = enabled, themeMode = newThemeMode) }
    }

    fun setKeyColor(color: Int) {
        repo.keyColor = color
        _uiState.update { it.copy(keyColor = color) }
    }

    fun setColorStyle(style: String) {
        repo.colorStyle = style
        _uiState.update { it.copy(colorStyle = style) }
    }

    fun setColorSpec(spec: String) {
        repo.colorSpec = spec
        _uiState.update { it.copy(colorSpec = spec) }
    }

    // ------------------------------------------------------------ 外观 / 交互

    fun setPageScale(value: Float) {
        repo.pageScale = value
        _uiState.update { it.copy(pageScale = value) }
    }

    fun setEnableBlur(value: Boolean) {
        repo.enableBlur = value
        _uiState.update { it.copy(enableBlur = value) }
    }

    fun setFloatingBottomBar(value: Boolean) {
        repo.enableFloatingBottomBar = value
        _uiState.update { it.copy(enableFloatingBottomBar = value) }
    }

    fun setEnableFloatingBottomBar(value: Boolean) = setFloatingBottomBar(value)

    fun setFloatingBottomBarBlur(value: Boolean) {
        repo.enableFloatingBottomBarBlur = value
        _uiState.update { it.copy(enableFloatingBottomBarBlur = value) }
    }

    fun setEnableFloatingBottomBarBlur(value: Boolean) = setFloatingBottomBarBlur(value)

    fun setNavigationBadge(value: Boolean) {
        repo.enableNavigationBadge = value
        _uiState.update { it.copy(enableNavigationBadge = value) }
    }

    fun setEnableNavigationBadge(value: Boolean) = setNavigationBadge(value)

    fun setEnablePredictiveBack(value: Boolean) {
        repo.enablePredictiveBack = value
        _uiState.update { it.copy(enablePredictiveBack = value) }
    }

    fun setEnableSwipeDismiss(value: Boolean) {
        repo.enableSwipeDismiss = value
        _uiState.update { it.copy(enableSwipeDismiss = value) }
    }

    fun setPagerInterceptionMode(value: Int) {
        repo.pagerInterceptionMode = value
        _uiState.update { it.copy(pagerInterceptionMode = repo.pagerInterceptionMode) }
    }

    fun setModuleDescriptionMaxLines(value: Int) {
        repo.moduleDescriptionMaxLines = value
        _uiState.update { it.copy(moduleDescriptionMaxLines = value) }
    }

    // ------------------------------------------------------------ 纯 UI 开关（不生效）

    fun setNoShot(value: Boolean) {
        repo.uiNoShot = value
        _uiState.update { it.copy(noShot = value) }
    }

    fun setAllPaused(value: Boolean) {
        repo.uiAllPaused = value
        _uiState.update { it.copy(allPaused = value) }
    }

    // ------------------------------------------------------------ 系统升级（真的动系统）

    /**
     * 「禁止升级」开关。
     *
     * 开：跑 clear-all.sh（清提醒 + 清桌面红点）→ 断掉更新器 / 设置的网络
     * 关：把我们自己插进去的断网规则删掉 → 恢复联网
     *
     * 失败时开关**弹回原位**，不让界面和系统状态对不上。
     */
    fun setBlockUpdater(value: Boolean) {
        if (_uiState.value.blockUpdaterBusy) return
        _uiState.update {
            it.copy(
                blockUpdater = value,
                blockUpdaterBusy = true,
                blockUpdaterNote = if (value) "正在清除提醒并断网…" else "正在恢复联网…",
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (value) OtaBlockUpdater.enable(appCtx) else OtaBlockUpdater.disable(appCtx)
            }
            val effective = if (result.ok) value else !value
            repo.uiBlockUpdater = effective
            _uiState.update {
                it.copy(
                    blockUpdater = effective,
                    blockUpdaterBusy = false,
                    blockUpdaterNote = result.message,
                )
            }
            // 结果一律用 Toast 提示（页面上只留一行小字说明，不堆长文案）
            toast(result.message)
        }
    }

    /** 「伪系统最高版本」：把内置模块刷进 `/data/adb/modules`，成功后提示软重启 */
    fun installOtaModule() {
        if (_uiState.value.otaModuleBusy) return
        val previousNote = _uiState.value.otaModuleNote
        _uiState.update { it.copy(otaModuleBusy = true, otaModuleNote = "正在刷入模块…") }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { OtaModuleInstaller.install(appCtx) }
            if (result.ok) {
                _uiState.update {
                    it.copy(otaModuleBusy = false, otaModuleNote = "已刷入 · 请进行软重启")
                }
                toast("请进行软重启")
            } else {
                // 失败不写进状态行（页面只留小字），用 Toast 说清原因；副标题恢复原样
                _uiState.update { it.copy(otaModuleBusy = false, otaModuleNote = previousNote) }
                toast(result.message)
            }
        }
    }

    // ------------------------------------------------------------ 杂项

    /**
     * 进设置页时的自检：重启后 iptables 规则会丢，开关却还是「开」。
     * 丢了就**只补规则**（不重跑脚本、不再重启桌面），并把提示写到状态行。
     */
    fun checkOtaState() {
        if (!repo.uiBlockUpdater || _uiState.value.blockUpdaterBusy) return
        viewModelScope.launch {
            val alive = withContext(Dispatchers.IO) { OtaBlockUpdater.isEffective(appCtx) }
            if (alive) return@launch
            val result = withContext(Dispatchers.IO) { OtaBlockUpdater.reassert(appCtx) }
            if (result.message.isNotBlank()) {
                _uiState.update { it.copy(blockUpdaterNote = result.message) }
            }
        }
    }

    private fun toast(message: String) {
        runCatching { Toast.makeText(appCtx, message, Toast.LENGTH_LONG).show() }
    }

    private companion object {
        /** 开关是「开」时设置页显示的那句话 */
        const val BLOCK_ON_NOTE = "更新提醒已清、更新器/设置已断网（关掉开关即恢复）"
    }
}
