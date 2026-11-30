package com.modify.vivo.ui.screen.module

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private const val DETAIL_TITLE = "自定义文本"
private const val DETAIL_BODY = "这里是二级界面的占位内容，后续再替换成真实功能。"

@Composable
fun ModuleDetailPlaceholderScreen(title: String) {
    val navigator = LocalNavigator.current
    val onBack: () -> Unit = { navigator.pop() }

    when (LocalUiMode.current) {
        UiMode.Miuix -> ModuleDetailMiuix(title = title, onBack = onBack)
        UiMode.Material -> ModuleDetailMaterial(title = title, onBack = onBack)
    }
}

@Composable
private fun ModuleDetailMaterial(
    title: String,
    onBack: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title) },
                navigationIcon = { TopBarBackButton(onClick = onBack) },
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
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        headlineContent = { Text(DETAIL_TITLE) },
                        supportingContent = { Text(DETAIL_BODY) },
                        leadingContent = { Icon(Icons.Filled.Extension, contentDescription = null) },
                    )
                })
            )
            SegmentedColumn(
                content = listOf({
                    SegmentedListItem(
                        headlineContent = { Text("占位条目二") },
                        supportingContent = { Text("后续可以放开关、输入框或者列表。") },
                    )
                })
            )
        }
    }
}

@Composable
private fun ModuleDetailMiuix(
    title: String,
    onBack: () -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = title,
                scrollBehavior = scrollBehavior,
                color = colorScheme.surface,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        MiuixIcon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = null,
                            tint = colorScheme.onBackground,
                        )
                    }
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
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = DETAIL_TITLE,
                    summary = DETAIL_BODY,
                )
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                BasicComponent(
                    title = "占位条目二",
                    summary = "后续可以放开关、输入框或者列表。",
                )
            }
        }
    }
}
