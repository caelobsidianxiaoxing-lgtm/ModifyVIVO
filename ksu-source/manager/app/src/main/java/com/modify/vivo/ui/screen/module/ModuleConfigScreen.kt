package com.modify.vivo.ui.screen.module

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.mod.config.ModConfigRepo
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private const val HINT = "修改后需重新打开目标应用才会生效（部分界面需重启进程）。"

@Composable
fun ModuleConfigScreen(moduleId: String, title: String) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()

    var alpha by remember { mutableFloatStateOf(255f) }
    var texts by remember { mutableStateOf("") }
    var icons by remember { mutableStateOf("") }
    var scopeList by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var hasBg by remember { mutableStateOf(false) }

    fun refreshState() {
        scope.launch {
            alpha = ModConfigRepo.read(moduleId, "alpha.txt").trim().toIntOrNull()?.toFloat() ?: 255f
            texts = ModConfigRepo.read(moduleId, "texts.txt")
            icons = ModConfigRepo.read(moduleId, "icons.txt")
            scopeList = ModConfigRepo.read(moduleId, "scope.txt")
            hasBg = ModConfigRepo.exists(moduleId, "bg.png")
        }
    }

    LaunchedEffect(moduleId) { refreshState() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                status = if (ModConfigRepo.saveImage(moduleId, uri)) "背景图已保存" else "背景图保存失败（检查 root 授权）"
                refreshState()
            }
        }
    }

    fun saveAll() {
        scope.launch {
            var ok = true
            ok = ModConfigRepo.write(moduleId, "texts.txt", texts) && ok
            ok = ModConfigRepo.write(moduleId, "icons.txt", icons) && ok
            ok = ModConfigRepo.write(moduleId, "scope.txt", scopeList) && ok
            ok = ModConfigRepo.write(moduleId, "alpha.txt", alpha.toInt().toString()) && ok
            status = if (ok) "已保存 · $HINT" else "保存失败（检查 root 授权）"
            refreshState()
        }
    }

    when (LocalUiMode.current) {
        UiMode.Miuix -> ConfigMiuix(
            title = title,
            alpha = alpha,
            onAlphaChange = { alpha = it },
            texts = texts,
            onTextsChange = { texts = it },
            icons = icons,
            onIconsChange = { icons = it },
            scopeText = scopeList,
            onScopeChange = { scopeList = it },
            status = status,
            hasBg = hasBg,
            onPickImage = { picker.launch("image/*") },
            onClearBg = {
                scope.launch {
                    ModConfigRepo.delete(moduleId, "bg.png")
                    hasBg = false
                    status = "背景图已清除"
                }
            },
            onSave = { saveAll() },
            onBack = { navigator.pop() },
        )

        UiMode.Material -> ConfigMaterial(
            title = title,
            alpha = alpha,
            onAlphaChange = { alpha = it },
            texts = texts,
            onTextsChange = { texts = it },
            icons = icons,
            onIconsChange = { icons = it },
            scopeText = scopeList,
            onScopeChange = { scopeList = it },
            status = status,
            hasBg = hasBg,
            onPickImage = { picker.launch("image/*") },
            onClearBg = {
                scope.launch {
                    ModConfigRepo.delete(moduleId, "bg.png")
                    hasBg = false
                    status = "背景图已清除"
                }
            },
            onSave = { saveAll() },
            onBack = { navigator.pop() },
        )
    }
}

@Composable
private fun ConfigMaterial(
    title: String,
    alpha: Float,
    onAlphaChange: (Float) -> Unit,
    texts: String,
    onTextsChange: (String) -> Unit,
    icons: String,
    onIconsChange: (String) -> Unit,
    scopeText: String,
    onScopeChange: (String) -> Unit,
    status: String,
    hasBg: Boolean,
    onPickImage: () -> Unit,
    onClearBg: () -> Unit,
    onSave: () -> Unit,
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
            SegmentedColumn {
                item {
                    SegmentedListItem(
                        onClick = onPickImage,
                        headlineContent = { Text("选择背景图片") },
                        supportingContent = { Text(if (hasBg) "已设置背景图" else "未设置") },
                        leadingContent = { Icon(Icons.Filled.Image, contentDescription = null) },
                    )
                }
                item {
                    SegmentedListItem(
                        onClick = onClearBg,
                        enabled = hasBg,
                        headlineContent = { Text("清除背景图") },
                    )
                }
            }

            Text("背景透明度：${alpha.toInt()}")
            Slider(value = alpha, onValueChange = onAlphaChange, valueRange = 0f..255f)

            OutlinedTextField(
                value = texts,
                onValueChange = onTextsChange,
                label = { Text("文本替换（原文本==>新文本，一行一个）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
            )
            OutlinedTextField(
                value = icons,
                onValueChange = onIconsChange,
                label = { Text("图片替换（资源名==>图片文件名）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )
            OutlinedTextField(
                value = scopeText,
                onValueChange = onScopeChange,
                label = { Text("额外作用域（包名，一行一个）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )

            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) {
                Text("保存配置")
            }

            if (status.isNotEmpty()) {
                Text(status, fontSize = 13.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ConfigMiuix(
    title: String,
    alpha: Float,
    onAlphaChange: (Float) -> Unit,
    texts: String,
    onTextsChange: (String) -> Unit,
    icons: String,
    onIconsChange: (String) -> Unit,
    scopeText: String,
    onScopeChange: (String) -> Unit,
    status: String,
    hasBg: Boolean,
    onPickImage: () -> Unit,
    onClearBg: () -> Unit,
    onSave: () -> Unit,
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
                ArrowPreference(
                    title = "选择背景图片",
                    summary = if (hasBg) "已设置背景图" else "未设置",
                    onClick = onPickImage,
                )
                ArrowPreference(
                    title = "清除背景图",
                    summary = if (hasBg) "点击删除当前背景" else "当前没有背景图",
                    onClick = { if (hasBg) onClearBg() },
                )
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "背景透明度：${alpha.toInt()}",
                        fontWeight = FontWeight.Medium,
                    )
                    Slider(value = alpha, onValueChange = onAlphaChange, valueRange = 0f..255f)
                }
            }

            OutlinedTextField(
                value = texts,
                onValueChange = onTextsChange,
                label = { Text("文本替换（原文本==>新文本）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
            )
            OutlinedTextField(
                value = icons,
                onValueChange = onIconsChange,
                label = { Text("图片替换（资源名==>图片文件名）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )
            OutlinedTextField(
                value = scopeText,
                onValueChange = onScopeChange,
                label = { Text("额外作用域（包名）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )

            TextButton(
                text = "保存配置",
                onClick = onSave,
                modifier = Modifier.fillMaxWidth(),
            )

            if (status.isNotEmpty()) {
                Text(status, fontSize = 13.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
