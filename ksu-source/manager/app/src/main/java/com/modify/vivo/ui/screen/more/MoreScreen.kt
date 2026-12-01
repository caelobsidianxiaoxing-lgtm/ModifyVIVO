package com.modify.vivo.ui.screen.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.LocalMainPagerState
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import com.modify.vivo.ui.navigation3.Route
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private data class MoreRowData(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val onClick: (() -> Unit)? = null,
)

private val pendingFeatures = listOf(
    Icons.Filled.Storefront to "主题商店",
    Icons.Filled.Extension to "图标包",
    Icons.Filled.TextFields to "字体替换",
    Icons.Filled.BatteryFull to "电池图标",
    Icons.Filled.Wifi to "状态栏图标",
    Icons.Filled.Tune to "控制中心",
    Icons.Filled.Lock to "锁屏样式",
    Icons.Filled.Palette to "原子岛",
    Icons.Filled.Article to "日志导出",
    Icons.Filled.CloudUpload to "备份与恢复",
)

@Composable
fun MorePager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val navigator = LocalNavigator.current
    val mainState = LocalMainPagerState.current
    val uiMode = LocalUiMode.current

    val rows = listOf(
        MoreRowData(
            icon = Icons.Filled.Settings,
            title = "设置",
            summary = "外观、日志与重启选项",
            onClick = { mainState.animateToPage(3) },
        ),
        MoreRowData(
            icon = Icons.Filled.Tune,
            title = "自定义设置",
            summary = "背景、文字、图标与透明度",
            onClick = { navigator.push(Route.Customize) },
        ),
        MoreRowData(
            icon = Icons.Filled.Security,
            title = "超级用户",
            summary = "查看与管理 Root 授权",
            onClick = { navigator.push(Route.SuperUserPage) },
        ),
    )

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (uiMode == UiMode.Miuix) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            if (uiMode == UiMode.Miuix) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        rows.forEachIndexed { index, row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { row.onClick?.invoke() }
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiuixIcon(
                                    imageVector = row.icon,
                                    contentDescription = null,
                                    tint = colorScheme.onBackground,
                                    modifier = Modifier.padding(end = 12.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = row.title,
                                        fontWeight = FontWeight.Medium,
                                        color = colorScheme.onSurface,
                                    )
                                    Text(
                                        text = row.summary,
                                        fontSize = 13.sp,
                                        color = colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                MiuixIcon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = colorScheme.onBackground,
                                )
                            }
                        }
                    }
                }
            } else {
                SegmentedColumn {
                    rows.forEach { row ->
                        item {
                            SegmentedListItem(
                                onClick = { row.onClick?.invoke() },
                                headlineContent = { Text(row.title) },
                                supportingContent = { Text(row.summary) },
                                leadingContent = { Icon(row.icon, contentDescription = null) },
                                trailingContent = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            SmallTitle(text = "待完成功能", modifier = Modifier.padding(top = 6.dp))

            if (uiMode == UiMode.Miuix) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        pendingFeatures.forEachIndexed { index, (icon, title) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiuixIcon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = colorScheme.onBackground,
                                    modifier = Modifier.padding(end = 12.dp),
                                )
                                Text(
                                    text = title,
                                    modifier = Modifier.weight(1f),
                                    color = colorScheme.onSurface,
                                )
                                Text("待完成", fontSize = 13.sp, color = colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
            } else {
                SegmentedColumn {
                    pendingFeatures.forEach { (icon, title) ->
                        item {
                            SegmentedListItem(
                                headlineContent = { Text(title) },
                                supportingContent = { Text("待完成") },
                                leadingContent = { Icon(icon, contentDescription = null) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(bottomInnerPadding + 16.dp))
        }
    }

    when (uiMode) {
        UiMode.Miuix -> {
            val scrollBehavior = MiuixScrollBehavior()
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = "更多",
                        color = colorScheme.surface,
                        scrollBehavior = scrollBehavior,
                    )
                },
                contentWindowInsets = WindowInsets.systemBars
                    .add(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Horizontal),
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                ) {
                    content()
                }
            }
        }

        UiMode.Material -> {
            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
            ExpressiveScaffold(
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { Text("更多") },
                        colors = expressiveTopAppBarColors(),
                        scrollBehavior = scrollBehavior,
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun CustomizeScreen() {
    val navigator = LocalNavigator.current
    val uiMode = LocalUiMode.current
    val scrollBehavior = MiuixScrollBehavior()

    val rows = listOf(
        Icons.Filled.Brush to "背景与文字",
        Icons.Filled.Extension to "图标与卡片",
        Icons.Filled.Tune to "透明度与动效",
        Icons.Filled.Security to "作用域与权限",
    )

    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (uiMode == UiMode.Miuix) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            if (uiMode == UiMode.Miuix) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        rows.forEachIndexed { index, (icon, title) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MiuixIcon(icon, null, tint = colorScheme.onBackground)
                                Text(
                                    title,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp),
                                )
                                Text("待完成", fontSize = 13.sp)
                            }
                        }
                    }
                }
            } else {
                SegmentedColumn {
                    rows.forEach { (icon, title) ->
                        item {
                            SegmentedListItem(
                                headlineContent = { Text(title) },
                                supportingContent = { Text("待完成") },
                                leadingContent = { Icon(icon, contentDescription = null) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    when (uiMode) {
        UiMode.Miuix -> Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = "自定义设置",
                    scrollBehavior = scrollBehavior,
                    color = colorScheme.surface,
                    navigationIcon = {
                        MiuixIcon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = null,
                            tint = colorScheme.onBackground,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .clickable { navigator.pop() },
                        )
                    },
                )
            },
            contentWindowInsets = WindowInsets.systemBars
                .add(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Horizontal),
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
            ) { body() }
        }

        UiMode.Material -> {
            val materialScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
            ExpressiveScaffold(
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { Text("自定义设置") },
                        navigationIcon = { TopBarBackButton(onClick = { navigator.pop() }) },
                        colors = expressiveTopAppBarColors(),
                        scrollBehavior = materialScroll,
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .nestedScroll(materialScroll.nestedScrollConnection),
                ) { body() }
            }
        }
    }
}
