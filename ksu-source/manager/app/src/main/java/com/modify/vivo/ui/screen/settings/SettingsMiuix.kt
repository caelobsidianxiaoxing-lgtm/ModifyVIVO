package com.modify.vivo.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.R
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.theme.LocalEnableBlur
import com.modify.vivo.ui.util.BlurredBar
import com.modify.vivo.ui.util.SettingsLauncher
import com.modify.vivo.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 设置页（Miuix）。三块：
 *   ① 强制截屏 / 禁止升级 / 暂停全部注入 / 打开原生 Android 设置
 *   ② 界面风格 / 主题设置
 *   ③ 关于
 */
@Composable
fun SettingPagerMiuix(
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val context = LocalContext.current
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(R.string.settings),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        popupHost = { },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding,
                overscrollEffect = null,
            ) {
                item {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // ---------------- 板块 1
                        Card(modifier = Modifier.fillMaxWidth()) {
                            SwitchPreference(
                                title = "强制截屏",
                                summary = "允许截图录屏",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.VisibilityOff,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                checked = uiState.noShot,
                                onCheckedChange = actions.onSetNoShot,
                            )
                            SwitchPreference(
                                title = "禁止升级",
                                summary = blockUpdaterSummary(uiState),
                                startAction = {
                                    Icon(
                                        Icons.Rounded.SystemUpdateAlt,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                checked = uiState.blockUpdater,
                                onCheckedChange = actions.onSetBlockUpdater,
                            )
                            ArrowPreference(
                                title = "伪系统最高版本",
                                summary = otaModuleSummary(uiState),
                                startAction = {
                                    Icon(
                                        Icons.Rounded.Build,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = actions.onInstallOtaModule,
                            )
                            SwitchPreference(
                                title = "暂停全部注入",
                                summary = "暂停全部 Hook",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.PauseCircle,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                checked = uiState.allPaused,
                                onCheckedChange = actions.onSetAllPaused,
                            )
                            ArrowPreference(
                                title = "打开原生 Android 设置",
                                summary = "跳转到系统原生设置界面",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.Tune,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = { runCatching { SettingsLauncher.open(context) } },
                            )
                        }

                        // ---------------- 卸载模块：只有磁盘上真装着才显示（紧跟上面这张卡）
                        if (uiState.otaModuleInstalled) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                ArrowPreference(
                                    title = "卸载模块",
                                    summary = "把「伪系统最高版本」从 KSU 里移出（重启后版本号恢复）",
                                    startAction = {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            modifier = Modifier.padding(end = 6.dp),
                                            contentDescription = null,
                                            tint = colorScheme.onBackground,
                                        )
                                    },
                                    onClick = actions.onUninstallOtaModule,
                                )
                            }
                        }

                        // ---------------- 系统升级区：只留一行小字提醒（详细结果走 Toast）
                        Text(
                            text = OTA_HINT,
                            fontSize = 12.sp,
                            color = colorScheme.onBackground.copy(alpha = 0.6f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                        )

                        // ---------------- 板块 2
                        Card(modifier = Modifier.fillMaxWidth()) {
                            OverlayDropdownPreference(
                                title = "界面风格",
                                summary = "Miuix 或 Material",
                                items = UiMode.entries.map { it.name },
                                startAction = {
                                    Icon(
                                        Icons.Rounded.DisplaySettings,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                selectedIndex = if (uiState.uiMode == UiMode.Material.value) 1 else 0,
                                onSelectedIndexChange = actions.onSetUiModeIndex,
                            )
                            ArrowPreference(
                                title = "主题设置",
                                summary = "配色、深色模式与 AMOLED",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.Palette,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = actions.onOpenTheme,
                            )
                        }

                        // ---------------- 板块 3
                        Card(modifier = Modifier.fillMaxWidth()) {
                            ArrowPreference(
                                title = "关于",
                                summary = "版本信息与开源许可",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.Info,
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = actions.onOpenAbout,
                            )
                        }

                        Spacer(Modifier.height(bottomInnerPadding))
                    }
                }
            }
        }
    }
}
