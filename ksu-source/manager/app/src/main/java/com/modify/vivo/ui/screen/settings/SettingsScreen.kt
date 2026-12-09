package com.modify.vivo.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LifecycleResumeEffect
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
    isCurrentPage: Boolean = true,
) {
    val viewModel = viewModel<SettingsViewModel>()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val latestIsCurrentPage by rememberUpdatedState(isCurrentPage)
    val initialResumeHandled = rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(isCurrentPage) {
        if (isCurrentPage) viewModel.refresh()
    }

    LifecycleResumeEffect(Unit) {
        if (initialResumeHandled.value && latestIsCurrentPage) viewModel.refresh()
        initialResumeHandled.value = true
        onPauseOrDispose { }
    }

    val actions = SettingsScreenActions(
        onSetUiModeIndex = viewModel::setUiModeIndex,
        onOpenTheme = { navigator.push(Route.ColorPalette) },
        onOpenAbout = { navigator.push(Route.About) },
        onSetPageScaleIndex = viewModel::setPageScaleIndex,
        onSetEnableBlur = viewModel::setEnableBlur,
        onSetFloatingBottomBar = viewModel::setFloatingBottomBar,
        onSetFloatingBottomBarBlur = viewModel::setFloatingBottomBarBlur,
        onSetNavigationBadge = viewModel::setNavigationBadge,
        onSetNoShot = viewModel::setNoShot,
        onSetBlockUpdater = viewModel::setBlockUpdater,
        onSetAllPaused = viewModel::setAllPaused,
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> SettingPagerMiuix(uiState, actions, bottomInnerPadding)
        UiMode.Material -> SettingPagerMaterial(uiState, actions, bottomInnerPadding)
    }
}
