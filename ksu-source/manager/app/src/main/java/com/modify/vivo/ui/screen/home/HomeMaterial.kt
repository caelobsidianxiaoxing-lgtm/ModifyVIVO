package com.modify.vivo.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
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
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.theme.isInDarkTheme

@Composable
fun HomePagerMaterial(
    state: HomeUiState,
    actions: HomeActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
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
            MaterialStatusCard(state)
            MaterialInfoCard(state)
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        onClick = { actions.onOpenUrl("https://github.com/") },
                        headlineContent = { Text("了解 ModifyVIVO") },
                        supportingContent = { Text("如何安装、如何自己写一个注入模块") },
                        leadingContent = {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null)
                        },
                    )
                })
            )
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}

@Composable
private fun MaterialStatusCard(state: HomeUiState) {
    val dark = isInDarkTheme()
    val bg: Color
    val fg: Color
    val icon: ImageVector
    val title: String
    val summary: String
    when (state.level) {
        SystemStatusLevel.Active -> {
            bg = if (dark) Color(0xFF1A3825) else Color(0xFFDFFAE4)
            fg = if (dark) Color(0xFF7DE89A) else Color(0xFF1B5E33)
            icon = Icons.Rounded.CheckCircleOutline
            title = "正常工作"
            summary = "Root 可用，LSP 注入正常"
        }
        SystemStatusLevel.Limited -> {
            bg = if (dark) Color(0xFF3A2E12) else Color(0xFFFFF4D6)
            fg = if (dark) Color(0xFFF3C969) else Color(0xFF7A5B00)
            icon = Icons.Rounded.WarningAmber
            title = if (state.rootAvailable) "仅Root" else "仅LSP"
            summary = if (state.rootAvailable) {
                "Root 可用，但本模块没有被 LSP 注入"
            } else {
                "LSP 已注入，但没有 root 写不了配置"
            }
        }
        SystemStatusLevel.Inactive -> {
            bg = if (dark) Color(0xFF3B1D1D) else Color(0xFFFFE3E3)
            fg = if (dark) Color(0xFFFF9B9B) else Color(0xFF8C1D18)
            icon = Icons.Rounded.ErrorOutline
            title = "未生效"
            summary = "既没有 root，也没有被 LSP 注入"
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = fg.copy(alpha = 0.85f), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MaterialInfoCard(state: HomeUiState) {
    val info = state.systemInfo
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            MaterialInfoRow(Icons.Rounded.Tag, "管理器版本", info.managerVersion)
            MaterialInfoRow(Icons.Rounded.Memory, "内核版本", info.kernelVersion)
            MaterialInfoRow(Icons.Rounded.Smartphone, "设备型号", info.deviceModel)
            MaterialInfoRow(Icons.Rounded.Fingerprint, "系统指纹", info.fingerprint)
            MaterialInfoRow(Icons.Rounded.Security, "SELinux 状态", info.selinuxStatus)
            MaterialInfoRow(Icons.Rounded.Payments, "配置目录", if (state.configDirReady) "已就绪（0755）" else "不存在或权限不对")
            MaterialInfoRow(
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
private fun MaterialInfoRow(icon: ImageVector, title: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                value.ifBlank { "—" },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
