package com.modify.vivo.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.modify.vivo.data.repository.SettingsRepository
import com.modify.vivo.data.repository.SettingsRepositoryImpl
import com.modify.vivo.mod.config.ModConfigRepo
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.screen.settings.PageScaleOptions
import com.modify.vivo.ui.screen.settings.SettingsUiState
import com.modify.vivo.ui.theme.ColorMode

class SettingsViewModel : ViewModel() {

    private val repo: SettingsRepository = SettingsRepositoryImpl()

    private val _uiState = MutableStateFlow(readUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            val noShot = withContext(Dispatchers.IO) { ModConfigRepo.isNoShotEnabled() }
            val blocked = withContext(Dispatchers.IO) { ModConfigRepo.isUpdaterBlocked() }
            val paused = withContext(Dispatchers.IO) { ModConfigRepo.isAllPaused() }
            _uiState.update {
                readUiState().copy(noShot = noShot, blockUpdater = blocked, allPaused = paused)
            }
        }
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
    )

    // ------------------------------------------------------------ 界面风格 / 主题
    //
    // 这几个函数必须和原版逻辑一致：改「界面风格」或「Monet」时**同时**改写 color_mode，
    // 否则主题不会重建（color_mode 才是 MainActivity 监听的那个键）。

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

    /** 开关 Monet 时必须同步把 color_mode 在 MONET_* / 非 MONET_* 之间搬移，否则界面不会重建 */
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

    fun setPageScaleIndex(index: Int) {
        setPageScale(PageScaleOptions.getOrElse(index) { 1.0f })
    }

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

    // ------------------------------------------------------------ 注入开关

    fun setNoShot(value: Boolean) {
        _uiState.update { it.copy(noShot = value) }
        viewModelScope.launch(Dispatchers.IO) { ModConfigRepo.setNoShot(value) }
    }

    fun setBlockUpdater(value: Boolean) {
        _uiState.update { it.copy(blockUpdater = value) }
        viewModelScope.launch(Dispatchers.IO) { ModConfigRepo.setBlockUpdater(value) }
    }

    fun setAllPaused(value: Boolean) {
        _uiState.update { it.copy(allPaused = value) }
        viewModelScope.launch(Dispatchers.IO) {
            ModConfigRepo.setAllPaused(value)
            if (!value) ModConfigRepo.ensureRootDir()
        }
    }
}
