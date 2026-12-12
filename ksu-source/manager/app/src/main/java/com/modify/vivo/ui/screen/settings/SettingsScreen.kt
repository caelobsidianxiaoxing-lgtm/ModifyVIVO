package com.modify.vivo.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.navigation3.Navigator
import com.modify.vivo.ui.navigation3.Route
import com.modify.vivo.ui.viewmodel.SettingsViewModel

@Composable
fun SettingPager(
    navigator: Navigator,
    bottomInnerPadding: Dp,
) {
    val viewModel = viewModel<SettingsViewModel>()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // 进页面做两个自检：① 重启后 iptables 规则会丢（开关是开的才查）② KSU 里到底有没有模块
    LaunchedEffect(Unit) {
        viewModel.checkOtaState()
        viewModel.checkOtaModule()
    }

    val actions = SettingsScreenActions(
        onSetUiModeIndex = viewModel::setUiModeIndex,
        onOpenTheme = { navigator.push(Route.ColorPalette) },
        onOpenAbout = { navigator.push(Route.About) },
        onSetNoShot = viewModel::setNoShot,
        onSetBlockUpdater = viewModel::setBlockUpdater,
        onSetAllPaused = viewModel::setAllPaused,
        onInstallOtaModule = viewModel::installOtaModule,
        onUninstallOtaModule = viewModel::uninstallOtaModule,
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> SettingPagerMiuix(uiState, actions, bottomInnerPadding)
        UiMode.Material -> SettingPagerMaterial(uiState, actions, bottomInnerPadding)
    }
}
