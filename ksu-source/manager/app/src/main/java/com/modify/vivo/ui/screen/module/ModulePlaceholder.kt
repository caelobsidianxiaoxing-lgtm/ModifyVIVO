package com.modify.vivo.ui.screen.module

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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/**
 * 模块页的第一版占位 UI：竖排、一行一个可点击条目，点进去是二级占位页。
 */
private val placeholderIcons = listOf(
    Icons.Filled.Extension,
    Icons.Filled.Palette,
    Icons.Filled.Security,
    Icons.Filled.Tune,
    Icons.Filled.Build,
    Icons.Filled.Memory,
)

private const val PLACEHOLDER_TITLE = "自定义文本"
private const val PLACEHOLDER_SUMMARY = "这里是小字说明"
private const val MODULE_PAGE_TITLE = "模块"

@Composable
fun ModulePager(
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val navigator = LocalNavigator.current

    when (LocalUiMode.current) {
        UiMode.Miuix -> ModulePlaceholderMiuix(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = { navigator.push(Route.ModuleDetail(PLACEHOLDER_TITLE)) },
        )

        UiMode.Material -> ModulePlaceholderMaterial(
            bottomInnerPadding = bottomInnerPadding,
            onRowClick = { navigator.push(Route.ModuleDetail(PLACEHOLDER_TITLE)) },
        )
    }
}

@Composable
private fun ModulePlaceholderMaterial(
    bottomInnerPadding: Dp,
    onRowClick: () -> Unit,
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
            placeholderIcons.forEach { icon ->
                SegmentedColumn(
                    content = listOf({
                        SegmentedListItem(
                            onClick = onRowClick,
                            headlineContent = { Text(PLACEHOLDER_TITLE) },
                            supportingContent = { Text(PLACEHOLDER_SUMMARY) },
                            leadingContent = { androidx.compose.material3.Icon(icon, contentDescription = null) },
                            trailingContent = {
                                androidx.compose.material3.Icon(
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
    onRowClick: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = MODULE_PAGE_TITLE,
                scrollBehavior = scrollBehavior,
                color = colorScheme.surface,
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
            placeholderIcons.forEach { icon ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = PLACEHOLDER_TITLE,
                        summary = PLACEHOLDER_SUMMARY,
                        startAction = {
                            MiuixIcon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 6.dp),
                                tint = colorScheme.onBackground,
                            )
                        },
                        onClick = onRowClick,
                    )
                }
            }
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}
