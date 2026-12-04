package com.modify.vivo.ui.screen.module

/**
 * “模块”页：竖排列表，一行一个功能入口。
 *
 * 每个条目带 id（对应配置目录）与标题/说明；
 * 点击后跳到 Route.ModuleConfig，由 ModuleConfigScreen 分发到具体页面。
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
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PhoneAndroid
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
        summary = "设置界面的背景与文字样式",
    ),
    ModuleEntry(
        id = "game_sidebar",
        icon = Icons.Filled.SportsEsports,
        title = "游戏侧边栏背景",
        summary = "支持左右两侧独立调节透明度",
    ),
    ModuleEntry(
        id = "account",
        icon = Icons.Filled.AccountCircle,
        title = "账号区文字与头像",
        summary = "自定义顶部两行文字，以及左侧头像（上传后自动裁切为圆形）。",
    ),
    ModuleEntry(
        id = "status_text",
        icon = Icons.Filled.Subtitles,
        title = "修改右侧小字",
        summary = "已开启 / 已连接 / 已关闭 等状态文字统一替换。",
    ),
    ModuleEntry(
        id = "menu_text",
        icon = Icons.Filled.TextFields,
        title = "基础一级菜单文字",
        summary = "设置首页一级菜单改名，另带文字透明度调节。",
    ),
    ModuleEntry(
        id = "device_info",
        icon = Icons.Filled.Info,
        title = "关于本机信息",
        summary = "查看或修改本机的型号、处理器、内存、存储等硬件参数。",
    ),
    ModuleEntry(
        id = "system_card",
        icon = Icons.Filled.CardGiftcard,
        title = "系统卡片修改",
        summary = "自定义“关于本机”顶部的图片，以及系统升级页的大卡片背景。",
    ),
    ModuleEntry(
        id = "super_card",
        icon = Icons.Filled.Layers,
        title = "超级卡包底图",
        summary = "修改右下角划出的卡片面板背景，可通过指定资源名称来替换底图。",
    ),
    ModuleEntry(
        id = "fingerprint",
        icon = Icons.Filled.Fingerprint,
        title = "指纹弹窗背景",
        summary = "自定义支付时出现的液态小弹窗背景图。",
    ),
    ModuleEntry(
        id = "dialpad",
        icon = Icons.Filled.PhoneAndroid,
        title = "电话拨号界面更改",
        summary = "修改拨号键区与底部背景图，支持选图、调节透明度及设置圆角。",
    ),
    ModuleEntry(
        id = "bg_effect",
        icon = Icons.Filled.Image,
        title = "背景图与效果",
        summary = "单独调节裁切位置、顶部渐隐与整体透明度。",
    ),
    ModuleEntry(
        id = "click_alpha",
        icon = Icons.Filled.Opacity,
        title = "点击框透明度",
        summary = "一级与二三级界面的点击框透明度分开调节。",
    ),
)

@Composable
fun ModulePager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val navigator = LocalNavigator.current

    when (LocalUiMode.current) {
        UiMode.Miuix -> ModulePlaceholderMiuix(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = { id, title -> navigator.push(Route.ModuleConfig(id, title)) },
        )

        UiMode.Material -> ModulePlaceholderMaterial(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = { id, title -> navigator.push(Route.ModuleConfig(id, title)) },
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
                Card(modifier = Modifier.fillMaxWidth()) {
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
