package com.modify.vivo.ui.screen.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolunteerActivism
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
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.theme.isInDarkTheme

private const val LEARN_URL = "https://github.com/"

@Composable
fun HomePagerMaterial(
    state: HomeUiState,
    actions: HomeActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    var showDonate by remember { mutableStateOf(false) }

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
            MaterialEnvCard(state)
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        onClick = { actions.onOpenUrl(LEARN_URL) },
                        headlineContent = { Text("了解 ModifyVIVO") },
                        supportingContent = { Text("如何安装、界面怎么改") },
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null) },
                    )
                }),
            )
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        onClick = { showDonate = true },
                        headlineContent = { Text("打赏") },
                        supportingContent = { Text("请我喝杯咖啡") },
                        leadingContent = { Icon(Icons.Rounded.VolunteerActivism, contentDescription = null) },
                    )
                }),
            )
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }

    if (showDonate) {
        DonateDialog(onDismiss = { showDonate = false })
    }
}

@Composable
private fun MaterialStatusCard(state: HomeUiState) {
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
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.30f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(state.statusTitle, color = fg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text(state.statusSummary, color = fg.copy(alpha = 0.85f), fontSize = 13.sp)
            }
            Icon(
                big,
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
private fun MaterialInfoCard(state: HomeUiState) {
    val info = state.systemInfo
    val rows = listOf(
        Triple(Icons.Rounded.Tag, "管理器版本", info.managerVersion),
        Triple(Icons.Rounded.Memory, "内核版本", info.kernelVersion),
        Triple(Icons.Rounded.Smartphone, "设备型号", info.deviceModel),
        Triple(Icons.Rounded.Fingerprint, "系统指纹", info.fingerprint),
    )
    SegmentedColumn(
        content = rows.map { (icon, title, value) ->
            {
                SegmentedListItem(
                    onClick = null,
                    headlineContent = { Text(title) },
                    supportingContent = { Text(value.ifBlank { "—" }) },
                    leadingContent = { Icon(icon, contentDescription = null) },
                )
            }
        },
    )
}

@Composable
private fun MaterialEnvCard(state: HomeUiState) {
    val rows = listOf(
        Triple(Icons.Rounded.Security, "SELinux 状态", state.systemInfo.selinuxStatus),
        Triple(Icons.Rounded.Terminal, "LSP 权限", state.lspSummary),
        Triple(
            Icons.Rounded.Tune,
            "Root 状态",
            if (state.rootAvailable) "已获取 root" else "未获取 root",
        ),
    )
    SegmentedColumn(
        content = rows.map { (icon, title, value) ->
            {
                SegmentedListItem(
                    onClick = null,
                    headlineContent = { Text(title) },
                    supportingContent = { Text(value.ifBlank { "—" }) },
                    leadingContent = { Icon(icon, contentDescription = null) },
                )
            }
        },
    )
}
