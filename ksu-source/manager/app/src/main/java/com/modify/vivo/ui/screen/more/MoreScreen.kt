package com.modify.vivo.ui.screen.more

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.theme.LocalEnableBlur
import com.modify.vivo.ui.util.BlurredBar
import com.modify.vivo.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 一个功能板块：标题 + 若干待完成条目 */
private data class FeatureGroup(
    val title: String,
    val items: List<Pair<ImageVector, String>>,
)

private val featureGroups = listOf(
    FeatureGroup(
        title = "外观",
        items = listOf(
            Icons.Filled.Storefront to "主题商店",
            Icons.Filled.Extension to "图标包",
            Icons.Filled.TextFields to "字体替换",
        ),
    ),
    FeatureGroup(
        title = "状态栏与快捷",
        items = listOf(
            Icons.Filled.BatteryFull to "电池图标",
            Icons.Filled.Wifi to "状态栏图标",
            Icons.Filled.Tune to "控制中心",
        ),
    ),
    FeatureGroup(
        title = "锁屏与原子岛",
        items = listOf(
            Icons.Filled.Lock to "锁屏样式",
            Icons.Filled.Palette to "原子岛",
        ),
    ),
    FeatureGroup(
        title = "工具",
        items = listOf(
            Icons.Filled.Article to "日志导出",
            Icons.Filled.CloudUpload to "备份与恢复",
        ),
    ),
)

@Composable
fun MorePager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    when (LocalUiMode.current) {
        UiMode.Miuix -> MoreMiuix(bottomInnerPadding)
        UiMode.Material -> MoreMaterial(bottomInnerPadding)
    }
}

@Composable
private fun MoreMiuix(bottomInnerPadding: Dp) {
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    title = "更多",
                    color = barColor,
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars
            .add(WindowInsets.displayCutout)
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
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        featureGroups.forEach { group ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SmallTitle(text = group.title)
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column {
                                        group.items.forEach { (icon, title) ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                MiuixIcon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = colorScheme.onBackground,
                                                    modifier = Modifier.padding(end = 12.dp),
                                                )
                                                MiuixText(
                                                    text = title,
                                                    modifier = Modifier.weight(1f),
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colorScheme.onBackground,
                                                )
                                                MiuixText(
                                                    text = "待完成",
                                                    fontSize = 13.sp,
                                                    color = colorScheme.onBackground.copy(alpha = 0.5f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(bottomInnerPadding))
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreMaterial(bottomInnerPadding: Dp) {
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
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            featureGroups.forEach { group ->
                SegmentedColumn(
                    title = group.title,
                    content = group.items.map { (icon, title) ->
                        {
                            SegmentedListItem(
                                onClick = null,
                                headlineContent = { Text(title) },
                                supportingContent = { Text("待完成") },
                                leadingContent = { Icon(icon, contentDescription = null) },
                            )
                        }
                    },
                )
            }
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}
