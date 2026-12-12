package com.modify.vivo.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.R
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedDropdownItem
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.SegmentedSwitchItem
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.util.SettingsLauncher

/** 设置页（Material）：同样三块。 */
@Composable
fun SettingPagerMaterial(
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val context = LocalContext.current

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                colors = expressiveTopAppBarColors(),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            SegmentedColumn(
                content = listOf({
                    SegmentedSwitchItem(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "强制截屏",
                        summary = "允许截图录屏",
                        checked = uiState.noShot,
                        onCheckedChange = actions.onSetNoShot,
                    )
                }, {
                    SegmentedSwitchItem(
                        icon = Icons.Rounded.SystemUpdateAlt,
                        title = "禁止升级",
                        summary = blockUpdaterSummary(uiState),
                        checked = uiState.blockUpdater,
                        onCheckedChange = actions.onSetBlockUpdater,
                    )
                }, {
                    SegmentedListItem(
                        onClick = actions.onInstallOtaModule,
                        headlineContent = { Text("伪系统最高版本") },
                        supportingContent = { Text(otaModuleSummary(uiState)) },
                        leadingContent = { Icon(Icons.Rounded.Build, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        },
                    )
                }, {
                    SegmentedSwitchItem(
                        icon = Icons.Rounded.PauseCircle,
                        title = "暂停全部注入",
                        summary = "暂停全部 Hook",
                        checked = uiState.allPaused,
                        onCheckedChange = actions.onSetAllPaused,
                    )
                }, {
                    SegmentedListItem(
                        onClick = { runCatching { SettingsLauncher.open(context) } },
                        headlineContent = { Text("打开原生 Android 设置") },
                        supportingContent = { Text("跳转到系统原生设置界面") },
                        leadingContent = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        },
                    )
                }),
            )

            // 卸载模块：只有磁盘上真装着才显示（紧跟上面那张卡）
            if (uiState.otaModuleInstalled) {
                SegmentedColumn(
                    content = listOf({
                        SegmentedListItem(
                            onClick = actions.onUninstallOtaModule,
                            headlineContent = { Text("卸载模块") },
                            supportingContent = { Text("从 KSU 移出（重启后版本号恢复）") },
                            leadingContent = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                            trailingContent = {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                            },
                        )
                    }),
                )
            }

            // 系统升级区：只留一行小字提醒（详细结果走 Toast）
            Text(
                text = OTA_HINT,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            SegmentedColumn(
                content = listOf({
                    SegmentedDropdownItem(
                        icon = Icons.Rounded.DisplaySettings,
                        title = "界面风格",
                        summary = "Miuix 或 Material",
                        items = UiMode.entries.map { it.name },
                        selectedIndex = if (uiState.uiMode == UiMode.Material.value) 1 else 0,
                        onItemSelected = actions.onSetUiModeIndex,
                    )
                }, {
                    SegmentedListItem(
                        onClick = actions.onOpenTheme,
                        headlineContent = { Text("主题设置") },
                        supportingContent = { Text("配色、深色模式与 AMOLED") },
                        leadingContent = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        },
                    )
                }),
            )

            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        onClick = actions.onOpenAbout,
                        headlineContent = { Text("关于") },
                        supportingContent = { Text("版本信息与开源许可") },
                        leadingContent = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        },
                    )
                }),
            )

            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}
