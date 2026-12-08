package com.modify.vivo.ui.screen.module

/**
 * 二级页外壳：根据 moduleId 分发到各功能页面。
 *
 * 两种 UI 风格各自提供顶部栏与滚动容器：
 *  - Miuix：SmallTopAppBar + Column
 *  - Material：LargeFlexibleTopAppBar + ExpressiveScaffold
 */

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

@Composable
fun ModuleConfigScreen(moduleId: String, title: String) {
    val navigator = LocalNavigator.current

    val page: @Composable () -> Unit = {
        when (moduleId) {
            "background" -> BackgroundPageContent(moduleId)
            "game_sidebar" -> GameSidebarPageContent(moduleId)
            "account" -> AccountPageContent(moduleId)
            "menu_text" -> MenuTextPageContent(moduleId)
            "status_text" -> StatusTextPageContent(moduleId)
            "device_info" -> DeviceInfoPageContent(moduleId)
            "system_card" -> SystemCardPageContent(moduleId)
            "click_alpha" -> ClickAlphaPageContent(moduleId)
            "super_card" -> SuperCardPageContent(moduleId)
            "fingerprint" -> FingerprintPageContent(moduleId)
            "dialpad" -> DialpadPageContent(moduleId)
            "recents" -> RecentsPageContent(moduleId)
            "searchdock" -> SearchDockPageContent(moduleId)
            else -> BackgroundPageContent(moduleId)
        }
    }

    when (LocalUiMode.current) {
        UiMode.Miuix -> {
            val scrollBehavior = MiuixScrollBehavior()
            Scaffold(
                topBar = {
                    SmallTopAppBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        color = colorScheme.surface,
                        navigationIcon = {
                            MiuixIconButton(onClick = { navigator.pop() }) {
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
                ) {
                    Spacer(Modifier.height(8.dp))
                    page()
                    Spacer(Modifier.height(40.dp))
                }
            }
        }

        UiMode.Material -> {
            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
            ExpressiveScaffold(
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { Text(title) },
                        navigationIcon = { TopBarBackButton(onClick = { navigator.pop() }) },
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
                ) {
                    page()
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }
}
