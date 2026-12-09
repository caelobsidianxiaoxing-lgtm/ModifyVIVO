package com.modify.vivo.ui.screen.settings

import androidx.compose.runtime.Immutable
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.modify.vivo.ui.UiMode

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

    /** 以下三项直接写 /data/bbkcore/modifyvivo 下的开关文件 */
    val noShot: Boolean = false,
    val blockUpdater: Boolean = false,
    val allPaused: Boolean = false,
)

@Immutable
data class SettingsScreenActions(
    val onSetUiModeIndex: (Int) -> Unit,
    val onOpenTheme: () -> Unit,
    val onOpenAbout: () -> Unit,
    val onSetPageScaleIndex: (Int) -> Unit,
    val onSetEnableBlur: (Boolean) -> Unit,
    val onSetFloatingBottomBar: (Boolean) -> Unit,
    val onSetFloatingBottomBarBlur: (Boolean) -> Unit,
    val onSetNavigationBadge: (Boolean) -> Unit,
    val onSetNoShot: (Boolean) -> Unit,
    val onSetBlockUpdater: (Boolean) -> Unit,
    val onSetAllPaused: (Boolean) -> Unit,
)

val PageScaleOptions = listOf(0.9f, 1.0f, 1.1f, 1.2f)
val PageScaleLabels = listOf("90%", "100%", "110%", "120%")

fun pageScaleIndexOf(scale: Float): Int =
    PageScaleOptions.indexOfFirst { kotlin.math.abs(it - scale) < 0.01f }.takeIf { it >= 0 } ?: 1
