package com.modify.vivo.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

private const val LEARN_URL = "https://github.com/"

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
    var showDonate by remember { mutableStateOf(false) }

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
                                summary = "如何安装、界面怎么改",
                                startAction = {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.MenuBook,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = { actions.onOpenUrl(LEARN_URL) },
                            )
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            ArrowPreference(
                                title = "打赏",
                                summary = "请我喝杯咖啡",
                                startAction = {
                                    Icon(
                                        Icons.Rounded.VolunteerActivism,
                                        contentDescription = null,
                                        modifier = Modifier.padding(end = 6.dp),
                                        tint = colorScheme.onBackground,
                                    )
                                },
                                onClick = { showDonate = true },
                            )
                        }
                        Spacer(Modifier.height(bottomInnerPadding))
                    }
                }
            }
        }
    }

    if (showDonate) {
        DonateDialog(onDismiss = { showDonate = false })
    }
}

/**
 * 状态卡：跟 KSU 原版一样 —— 左侧标题+副标题，右下角一个大勾（黄/红时换成感叹/叉）。
 */
@Composable
private fun MiuixStatusCard(state: HomeUiState) {
    val dark = isInDarkTheme()
    val bg: Color
    val fg: Color
    val big: ImageVector
    when (state.level) {
        SystemStatusLevel.Active -> {
            bg = if (dark) Color(0xFF1A3825) else Color(0xFFDFFAE4)
            fg = if (dark) Color(0xFF7DE89A) else Color(0xFF1B5E33)
            big = Icons.Rounded.CheckCircleOutline
        }
        SystemStatusLevel.Limited -> {
            bg = if (dark) Color(0xFF3A2E12) else Color(0xFFFFF4D6)
            fg = if (dark) Color(0xFFF3C969) else Color(0xFF7A5B00)
            big = Icons.Rounded.WarningAmber
        }
        SystemStatusLevel.Inactive -> {
            bg = if (dark) Color(0xFF3B1D1D) else Color(0xFFFFE3E3)
            fg = if (dark) Color(0xFFFF9B9B) else Color(0xFF8C1D18)
            big = Icons.Rounded.ErrorOutline
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(color = bg),
        showIndication = false,
        pressFeedbackType = PressFeedbackType.Tilt,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(text = state.statusTitle, color = fg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(text = state.statusSummary, color = fg.copy(alpha = 0.85f), fontSize = 13.sp)
            }
            Icon(
                imageVector = big,
                contentDescription = null,
                tint = fg.copy(alpha = 0.35f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 24.dp, y = 26.dp)
                    .size(120.dp),
            )
        }
    }
}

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
            MiuixInfoRow(Icons.Rounded.Terminal, "LSP 权限", state.lspSummary)
            MiuixInfoRow(
                Icons.Rounded.Tune,
                "Root 状态",
                if (state.rootAvailable) "已获取 root" else "未获取 root",
            )
        }
    }
}

@Composable
private fun MiuixInfoRow(icon: ImageVector, title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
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
            Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = colorScheme.onBackground)
            Text(
                text = value.ifBlank { "—" },
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
        }
    }
}
