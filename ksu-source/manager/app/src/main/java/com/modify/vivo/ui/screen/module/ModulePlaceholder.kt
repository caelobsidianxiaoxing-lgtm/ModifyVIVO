package com.modify.vivo.ui.screen.module

/**
 * “模块”页（纯 UI）：竖排列表，一行一个功能入口。
 *
 * 条目结构是 [ModuleEntry]（id + 图标 + 标题 + 说明），目前点按不接任何功能；
 * 以后要接真实页面时，在 [ModulePager] 的 onRowClick 里按 id 分发即可。
 */

import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import com.modify.vivo.ui.navigation3.Route
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private const val MODULE_PAGE_TITLE = "模块"

/** 会真正跳转的条目 id（其余条目仍是占位） */
private const val ENTRY_SYSTEM_CARD = "system_card"
private const val ENTRY_DEVICE_INFO = "device_info"
private const val ENTRY_ACCOUNT = "account"
private const val ENTRY_MENU_TEXT = "menu_text"
private const val ENTRY_STATUS_TEXT = "status_text"

private data class ModuleEntry(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val summary: String,
)

private val moduleEntries = listOf(
    ModuleEntry(
        id = "background",
        icon = Icons.Filled.Brush,
        title = "背景自定义",
        summary = "背景、效果与点击框透明度",
    ),
    ModuleEntry(
        id = "game_sidebar",
        icon = Icons.Filled.SportsEsports,
        title = "游戏侧边栏背景",
        summary = "待开发",
    ),
    ModuleEntry(
        id = "account",
        icon = Icons.Filled.AccountCircle,
        title = "账号区文字与头像",
        summary = "顶部两行文字与头像",
    ),
    ModuleEntry(
        id = "status_text",
        icon = Icons.Filled.Subtitles,
        title = "一级菜单图标与箭头",
        summary = "左侧图标 / 右侧箭头（文字或图标）",
    ),
    ModuleEntry(
        id = "menu_text",
        icon = Icons.Filled.TextFields,
        title = "菜单文字修改",
        summary = "首页 23 项 / 顶部标题 / 搜索提示",
    ),
    ModuleEntry(
        id = "device_info",
        icon = Icons.Filled.Info,
        title = "关于本机信息",
        summary = "型号、处理器、内存等参数",
    ),
    ModuleEntry(
        id = "system_card",
        icon = Icons.Filled.CardGiftcard,
        title = "系统卡片修改",
        summary = "顶部图片与升级页卡片",
    ),
    ModuleEntry(
        id = "super_card",
        icon = Icons.Filled.Layers,
        title = "超级卡包底图",
        summary = "卡片面板底图",
    ),
    ModuleEntry(
        id = "fingerprint",
        icon = Icons.Filled.Fingerprint,
        title = "指纹弹窗背景",
        summary = "支付弹窗背景图",
    ),
    ModuleEntry(
        id = "dialpad",
        icon = Icons.Filled.PhoneAndroid,
        title = "电话拨号界面更改",
        summary = "键区与底部底图、圆角",
    ),
    ModuleEntry(
        id = "recents",
        icon = Icons.Filled.Layers,
        title = "后台任务卡片",
        summary = "应用名 / 锁图标 / 清除栏 / 圆角 / 层叠",
    ),
    ModuleEntry(
        id = "searchdock",
        icon = Icons.Filled.Search,
        title = "搜索坞",
        summary = "搜索坞开关、模糊、间距、图标与文字",
    ),
)

@Composable
fun ModulePager(
    bottomInnerPadding: Dp,
) {
    val navigator = LocalNavigator.current
    val onRowClick: (String, String) -> Unit = { id, _ ->
        when (id) {
            ENTRY_SYSTEM_CARD -> navigator.push(Route.SystemCard)
            ENTRY_DEVICE_INFO -> navigator.push(Route.DeviceInfo)
            ENTRY_ACCOUNT -> navigator.push(Route.AccountInfo)
            ENTRY_MENU_TEXT -> navigator.push(Route.MenuText)
            ENTRY_STATUS_TEXT -> navigator.push(Route.MenuIcon)
        }
    }
    when (LocalUiMode.current) {
        UiMode.Miuix -> ModulePlaceholderMiuix(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = onRowClick,
        )

        UiMode.Material -> ModulePlaceholderMaterial(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = onRowClick,
        )
    }
}

@Composable
private fun ModulePlaceholderMaterial(
    bottomInnerPadding: Dp,
    onRowClick: (String, String) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(MODULE_PAGE_TITLE) },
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
            moduleEntries.forEach { entry ->
                SegmentedColumn(
                    content = listOf({
                        SegmentedListItem(
                            onClick = { onRowClick(entry.id, entry.title) },
                            headlineContent = { Text(entry.title) },
                            supportingContent = { Text(entry.summary) },
                            leadingContent = {
                                MaterialIcon(entry.icon, contentDescription = null)
                            },
                            trailingContent = {
                                MaterialIcon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                )
                            },
                        )
                    })
                )
            }
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}

@Composable
private fun ModulePlaceholderMiuix(
    bottomInnerPadding: Dp,
    onRowClick: (String, String) -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()

    Scaffold(
        topBar = {
            TopAppBar(
                title = MODULE_PAGE_TITLE,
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
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            moduleEntries.forEach { entry ->
                Card(modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)) {
                    ArrowPreference(
                        title = entry.title,
                        summary = entry.summary,
                        startAction = {
                            MiuixIcon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 6.dp),
                                tint = colorScheme.onBackground,
                            )
                        },
                        onClick = { onRowClick(entry.id, entry.title) },
                    )
                }
            }
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}
