package com.modify.vivo.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.R
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.util.SettingsLauncher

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

            MaterialGroup {
                MaterialSwitchRow(
                    title = "强制截屏",
                    summary = "允许截图/录屏包含 FLAG_SECURE 窗口，重开目标应用生效",
                    checked = uiState.noShot,
                    onCheckedChange = actions.onSetNoShot,
                )
                MaterialSwitchRow(
                    title = "禁止系统升级联网",
                    summary = "断掉升级器的网络，查不到新版本就不会有红点",
                    checked = uiState.blockUpdater,
                    onCheckedChange = actions.onSetBlockUpdater,
                )
                MaterialSwitchRow(
                    title = "暂停全部注入",
                    summary = "开启后所有 Hook 停止工作，重开目标应用生效",
                    checked = uiState.allPaused,
                    onCheckedChange = actions.onSetAllPaused,
                )
            }

            MaterialGroup {
                MaterialClickRow(
                    title = "打开原生 Android 设置",
                    summary = "跳转到系统原生设置界面",
                    onClick = { runCatching { SettingsLauncher.open(context) } },
                )
            }

            MaterialGroup {
                MaterialClickRow(
                    title = "界面风格",
                    summary = if (uiState.uiMode == UiMode.Material.value) "Material" else "Miuix",
                    onClick = {
                        actions.onSetUiModeIndex(if (uiState.uiMode == UiMode.Material.value) 0 else 1)
                    },
                )
                MaterialClickRow(
                    title = "主题设置",
                    summary = "配色、深色模式与 AMOLED",
                    onClick = actions.onOpenTheme,
                )
            }

            MaterialGroup {
                MaterialSwitchRow(
                    title = "背景模糊",
                    summary = "顶栏与底栏使用实时模糊（较吃性能）",
                    checked = uiState.enableBlur,
                    onCheckedChange = actions.onSetEnableBlur,
                )
                MaterialSwitchRow(
                    title = "悬浮底栏",
                    summary = "底栏变胶囊样式，适合手势导航",
                    checked = uiState.enableFloatingBottomBar,
                    onCheckedChange = actions.onSetFloatingBottomBar,
                )
                MaterialSwitchRow(
                    title = "悬浮底栏模糊",
                    summary = "悬浮底栏也做模糊背景",
                    checked = uiState.enableFloatingBottomBarBlur,
                    onCheckedChange = actions.onSetFloatingBottomBarBlur,
                )
                MaterialClickRow(
                    title = "界面缩放",
                    summary = PageScaleLabels.getOrElse(pageScaleIndexOf(uiState.pageScale)) { "100%" },
                    onClick = {
                        val next = (pageScaleIndexOf(uiState.pageScale) + 1) % PageScaleOptions.size
                        actions.onSetPageScaleIndex(next)
                    },
                )
            }

            MaterialGroup {
                MaterialClickRow(
                    title = "关于",
                    summary = "版本信息与开源许可",
                    onClick = actions.onOpenAbout,
                )
            }

            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}

@Composable
private fun MaterialGroup(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun MaterialSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MaterialClickRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(summary, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onClick) { Text("设置") }
    }
}
