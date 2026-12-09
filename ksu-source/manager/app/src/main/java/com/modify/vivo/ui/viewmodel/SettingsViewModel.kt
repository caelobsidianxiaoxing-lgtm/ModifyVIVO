package com.modify.vivo.ui.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import com.modify.vivo.data.repository.SettingsRepository
import com.modify.vivo.data.repository.SettingsRepositoryImpl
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
    )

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

    fun setBlockUpdater(value: Boolean) {
        repo.uiBlockUpdater = value
        _uiState.update { it.copy(blockUpdater = value) }
    }

    fun setAllPaused(value: Boolean) {
        repo.uiAllPaused = value
        _uiState.update { it.copy(allPaused = value) }
    }
}
