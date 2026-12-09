package com.modify.vivo.ui.screen.settings

import androidx.compose.runtime.Immutable
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.modify.vivo.ui.UiMode

/**
 * 纯 UI 版本：这里只有「界面偏好」。
 * 不再有任何配置写入 / 注入开关。
 */
@Immutable
data class SettingsUiState(
    val uiMode: String = UiMode.DEFAULT_VALUE,

    // ---- 主题 ----
    val themeMode: Int = 0,
    val miuixMonet: Boolean = false,
    val keyColor: Int = 0,
    val colorStyle: String = PaletteStyle.TonalSpot.name,
    val colorSpec: String = ColorSpec.SpecVersion.SPEC_2025.name,

    // ---- 交互与外观 ----
    val pageScale: Float = 1.0f,
    val enableBlur: Boolean = false,
    val enableFloatingBottomBar: Boolean = false,
    val enableFloatingBottomBarBlur: Boolean = false,
    val enableNavigationBadge: Boolean = true,
    val enablePredictiveBack: Boolean = false,
    val enableSwipeDismiss: Boolean = true,
    val pagerInterceptionMode: Int = 1,
    val moduleDescriptionMaxLines: Int = 4,

    // ---- 纯 UI 开关（只记偏好，点了不会有系统改动）----
    val noShot: Boolean = false,
    val blockUpdater: Boolean = false,
    val allPaused: Boolean = false,
)

@Immutable
data class SettingsScreenActions(
    val onSetUiModeIndex: (Int) -> Unit,
    val onOpenTheme: () -> Unit,
    val onOpenAbout: () -> Unit,
    val onSetNoShot: (Boolean) -> Unit,
    val onSetBlockUpdater: (Boolean) -> Unit,
    val onSetAllPaused: (Boolean) -> Unit,
)
