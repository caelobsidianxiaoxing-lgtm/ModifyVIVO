package com.modify.vivo.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.R
import com.modify.vivo.ui.theme.LocalEnableBlur
import com.modify.vivo.ui.theme.isInDarkTheme
import com.modify.vivo.ui.util.BlurredBar
import com.modify.vivo.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private const val SUPPORT_URL = "https://github.com/"

@Composable
fun HomePagerMiuix(
    state: HomeUiState,
    actions: HomeActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(R.string.app_name),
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
                        MiuixStatusCard(state)
                        MiuixInfoCard(state)
                        MiuixEnvCard(state)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            ArrowPreference(
                                title = "了解 ModifyVIVO",
                                summary = "如何安装、如何自己写一个注入模块",
                                startAction = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = { actions.onOpenUrl(SUPPORT_URL) },
                            )
                        }
                        Spacer(Modifier.height(bottomInnerPadding))
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixStatusCard(state: HomeUiState) {
    val dark = isInDarkTheme()
    val (bg, fg, icon, title, summary) = when (state.level) {
        SystemStatusLevel.Active -> StatusVisual(
            bg = if (dark) Color(0xFF1A3825) else Color(0xFFDFFAE4),
            fg = if (dark) Color(0xFF7DE89A) else Color(0xFF1B5E33),
            icon = Icons.Rounded.CheckCircleOutline,
            title = "正常工作",
            summary = "Root 可用，LSP 注入正常",
        )
        SystemStatusLevel.Limited -> StatusVisual(
            bg = if (dark) Color(0xFF3A2E12) else Color(0xFFFFF4D6),
            fg = if (dark) Color(0xFFF3C969) else Color(0xFF7A5B00),
            icon = Icons.Rounded.WarningAmber,
            title = if (state.rootAvailable) "仅Root" else "仅LSP",
            summary = if (state.rootAvailable) {
                "Root 可用，但本模块没有被 LSP 注入"
            } else {
                "LSP 已注入，但没有 root 写不了配置"
            },
        )
        SystemStatusLevel.Inactive -> StatusVisual(
            bg = if (dark) Color(0xFF3B1D1D) else Color(0xFFFFE3E3),
            fg = if (dark) Color(0xFFFF9B9B) else Color(0xFF8C1D18),
            icon = Icons.Rounded.ErrorOutline,
            title = "未生效",
            summary = "既没有 root，也没有被 LSP 注入",
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = bg),
        showIndication = false,
        pressFeedbackType = PressFeedbackType.Tilt,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, color = fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(text = summary, color = fg.copy(alpha = 0.85f), fontSize = 13.sp)
            }
        }
    }
}

private data class StatusVisual(
    val bg: Color,
    val fg: Color,
    val icon: ImageVector,
    val title: String,
    val summary: String,
)

@Composable
private fun MiuixInfoCard(state: HomeUiState) {
    val info = state.systemInfo
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            MiuixInfoRow(Icons.Rounded.Tag, "管理器版本", info.managerVersion)
            MiuixInfoRow(Icons.Rounded.Memory, "内核版本", info.kernelVersion)
            MiuixInfoRow(Icons.Rounded.Smartphone, "设备型号", info.deviceModel)
            MiuixInfoRow(Icons.Rounded.Fingerprint, "系统指纹", info.fingerprint)
        }
    }
}

@Composable
private fun MiuixEnvCard(state: HomeUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            MiuixInfoRow(Icons.Rounded.Security, "SELinux 状态", state.systemInfo.selinuxStatus)
            MiuixInfoRow(Icons.Rounded.Payments, "配置目录", if (state.configDirReady) "已就绪（0755）" else "不存在或权限不对")
            MiuixInfoRow(
                Icons.Rounded.BugReport,
                "注入状态",
                when {
                    state.injectedProcessCount > 0 -> "已注入 ${state.injectedProcessCount} 个进程（最近：${state.lastInjectedPackage}）"
                    state.lspInjected -> "已注入本进程"
                    state.lspFrameworkInstalled -> "框架已装，但没有进程回执：确认模块已启用并勾了作用域"
                    else -> "未装 LSP 框架"
                },
            )
        }
    }
}

@Composable
private fun MiuixInfoRow(icon: ImageVector, title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = colorScheme.onBackground,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colorScheme.onBackground)
            Text(
                text = value.ifBlank { "—" },
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
        }
    }
}
