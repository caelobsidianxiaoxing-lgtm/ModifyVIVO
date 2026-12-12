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

    // ---- 系统升级区（这两项真的会动系统，见 com.modify.vivo.ota）----
    /** 「禁止升级」正在执行脚本 / 断网 / 恢复联网 */
    val blockUpdaterBusy: Boolean = false,
    /** 「禁止升级」上次执行结果（显示在开关下方） */
    val blockUpdaterNote: String = "",
    /** 「伪系统最高版本」正在刷入模块 */
    val otaModuleBusy: Boolean = false,
    /** 「伪系统最高版本」上次执行结果 */
    val otaModuleNote: String = "",
    /** 磁盘上确实装着模块（决定要不要显示「卸载模块」那一行） */
    val otaModuleInstalled: Boolean = false,
)

@Immutable
data class SettingsScreenActions(
    val onSetUiModeIndex: (Int) -> Unit,
    val onOpenTheme: () -> Unit,
    val onOpenAbout: () -> Unit,
    val onSetNoShot: (Boolean) -> Unit,
    val onSetBlockUpdater: (Boolean) -> Unit,
    val onSetAllPaused: (Boolean) -> Unit,
    /** 把内置的「伪系统最高版本」模块刷进 /data/adb/modules */
    val onInstallOtaModule: () -> Unit,
    /** 把已装的模块挪出 /data/adb/modules（等于卸载） */
    val onUninstallOtaModule: () -> Unit,
)

/** 「禁止升级」那行的副标题（两套 UI 共用，避免文案分叉；详细结果走 Toast） */
internal fun blockUpdaterSummary(state: SettingsUiState): String = when {
    state.blockUpdaterBusy -> "正在处理…"
    state.blockUpdater -> "已断网 · 关掉开关即恢复设置联网"
    else -> "清更新提醒与红点，并断掉升级器网络"
}

/** 「伪系统最高版本」那行的副标题（两套 UI 共用） */
internal fun otaModuleSummary(state: SettingsUiState): String = when {
    state.otaModuleBusy -> "正在刷入模块…"
    state.otaModuleNote.isNotBlank() -> state.otaModuleNote
    else -> "刷入模块把系统版本伪装成最高版本，软重启后生效"
}

/** 系统升级区常驻的小字提醒（只在两卡之间显示一行，不占地方） */
internal const val OTA_HINT = "以上两项需要 root；「禁止升级」关掉开关即恢复设置联网"
