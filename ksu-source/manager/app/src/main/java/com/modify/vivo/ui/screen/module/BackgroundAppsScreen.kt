package com.modify.vivo.ui.screen.module

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.modify.vivo.ksuApp
import com.modify.vivo.mod.config.ModConfigRepo
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import androidx.compose.material3.LargeFlexibleTopAppBar
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private data class AppEntry(val pkg: String, val label: String)

/**
 * 背景覆盖白名单：列出系统应用，勾选后写到 background/allow.txt。
 * 空文件表示“全部允许”，写文件后只对列出的包生效。
 */
@Composable
fun BackgroundAppsScreen() {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val apps = remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    val checked = remember { mutableStateMapOf<String, Boolean>() }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) {
            val pm = ksuApp.packageManager
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
                .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString()) }
                .sortedBy { it.label }
        }
        apps.value = list
        val saved = ModConfigRepo.read("background", "allow.txt")
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        // 默认不勾选：用户只挑需要换背景的系统应用
        list.forEach { checked[it.pkg] = it.pkg in saved }
    }

    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(apps.value) { app ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(app.label) },
                        supportingContent = { Text(app.pkg) },
                        trailingContent = {
                            Switch(
                                checked = checked[app.pkg] == true,
                                onCheckedChange = { checked[app.pkg] = it },
                            )
                        },
                    )
                }
                item {
                    TextButton(
                        text = "保存并应用",
                        onClick = {
                            scope.launch {
                                val selected = checked.filterValues { it }.keys.toList().sorted()
                                // 一个都没勾 = 明确「不换任何应用」，写一行 "-" 当哨兵。
                                // 以前写空文件，而宿主把空文件当「全部允许」，
                                // 结果用户把勾全取消反而变成所有系统应用都套壁纸。
                                val content = if (selected.isEmpty()) "-" else selected.joinToString("\n")
                                val ok = ModConfigRepo.write("background", "allow.txt", content)
                                ModConfigRepo.restartApps("com.android.settings")
                                status = when {
                                    !ok -> "保存失败（检查 root）"
                                    selected.isEmpty() -> "已保存：不对任何应用换背景"
                                    else -> "已保存 ${selected.size} 个应用"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                    Text(status, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }
        }
    }

    if (LocalUiMode.current == UiMode.Miuix) {
        val scroll = MiuixScrollBehavior()
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = "背景覆盖应用",
                    scrollBehavior = scroll,
                    color = colorScheme.surface,
                    navigationIcon = {
                        TextButton(text = "返回", onClick = { navigator.pop() })
                    },
                )
            },
        ) { padding ->
            Column(modifier = Modifier.padding(padding)) { body() }
        }
    } else {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
        ExpressiveScaffold(
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text("背景覆盖应用") },
                    navigationIcon = { TopBarBackButton(onClick = { navigator.pop() }) },
                    colors = expressiveTopAppBarColors(),
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            Column(modifier = Modifier.padding(padding).nestedScroll(scroll.nestedScrollConnection)) { body() }
        }
    }
}
