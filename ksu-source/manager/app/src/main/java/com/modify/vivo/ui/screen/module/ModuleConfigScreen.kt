package com.modify.vivo.ui.screen.module

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.mod.config.ImageProcessor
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
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private data class MappingRow(val key: String, val value: String)

private data class EditTarget(
    val section: ConfigSection,
    val index: Int,
    val keyLabel: String,
    val valueLabel: String?,
)

@Composable
fun ModuleConfigScreen(moduleId: String, title: String) {
    val navigator = LocalNavigator.current
    val uiMode = LocalUiMode.current
    val scope = rememberCoroutineScope()
    val spec = remember(moduleId) { specFor(moduleId) }

    var status by remember { mutableStateOf("") }

    // 背景
    var bgBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var bgOffset by remember { mutableFloatStateOf(0.5f) }
    var bgMode by remember { mutableIntStateOf(ImageProcessor.MODE_NONE) }
    var bgAlpha by remember { mutableIntStateOf(0) }
    var pendingUri by remember { mutableStateOf<android.net.Uri?>(null) }

    // 头像
    var avatar by remember { mutableStateOf<Bitmap?>(null) }

    val texts = remember { mutableStateListOf<MappingRow>() }
    val icons = remember { mutableStateListOf<MappingRow>() }
    val alphaMap = remember { mutableStateListOf<MappingRow>() }
    val scopes = remember { mutableStateListOf<String>() }

    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var editKey by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }

    fun loadMappings(target: ConfigSection, list: MutableList<MappingRow>, fileName: String) {
        scope.launch {
            val raw = ModConfigRepo.read(moduleId, fileName)
            list.clear()
            raw.lineSequence().forEach { line ->
                val t = line.trim()
                if (t.isEmpty() || t.startsWith("#")) return@forEach
                val idx = t.indexOf("==>")
                if (idx <= 0) return@forEach
                list.add(MappingRow(t.substring(0, idx).trim(), t.substring(idx + 3).trim()))
            }
        }
    }

    fun reload() {
        scope.launch {
            bgBitmap = ModConfigRepo.loadBackground(moduleId)
            avatar = ModConfigRepo.loadAvatar(moduleId)
            bgAlpha = ModConfigRepo.read(moduleId, "alpha.txt").trim().toIntOrNull() ?: 0
        }
        loadMappings(ConfigSection.TEXT_MAP, texts, "texts.txt")
        loadMappings(ConfigSection.ICON_MAP, icons, "icons.txt")
        loadMappings(ConfigSection.ALPHA_MAP, alphaMap, "alpha_map.txt")
        scope.launch {
            scopes.clear()
            ModConfigRepo.read(moduleId, "scope.txt").lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { scopes.add(it) }
        }
    }

    LaunchedEffect(moduleId) { reload() }

    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingUri = uri
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                status = if (ModConfigRepo.saveAvatar(moduleId, uri)) "头像已保存（自动裁切为圆形）" else "头像保存失败"
                avatar = ModConfigRepo.loadAvatar(moduleId)
            }
        }
    }

    fun saveBackground() {
        val uri = pendingUri
        if (uri == null) {
            status = "请先选择一张背景图片"
            return
        }
        scope.launch {
            val ok = ModConfigRepo.saveProcessedBackground(moduleId, uri, bgOffset, bgMode, bgAlpha)
            status = if (ok) "背景已保存：自动裁切为屏幕比例" else "背景保存失败"
            if (ok) bgBitmap = ModConfigRepo.loadBackground(moduleId)
        }
    }

    fun saveMappings() {
        scope.launch {
            var ok = true
            suspend fun write(list: List<MappingRow>, name: String) {
                val content = list.joinToString("\n") { "${it.key}==>${it.value}" }
                ok = ModConfigRepo.write(moduleId, name, content) && ok
            }
            if (ConfigSection.TEXT_MAP in spec.sections) write(texts, "texts.txt")
            if (ConfigSection.ICON_MAP in spec.sections) write(icons, "icons.txt")
            if (ConfigSection.ALPHA_MAP in spec.sections) write(alphaMap, "alpha_map.txt")
            if (ConfigSection.SCOPE in spec.sections) {
                ok = ModConfigRepo.write(moduleId, "scope.txt", scopes.joinToString("\n")) && ok
            }
            ok = ModConfigRepo.write(moduleId, "alpha.txt", bgAlpha.toString()) && ok
            status = if (ok) "已保存，重启目标应用后生效" else "保存失败（检查 root 授权）"
        }
    }

    val listFor: (ConfigSection) -> MutableList<MappingRow> = { section ->
        when (section) {
            ConfigSection.TEXT_MAP -> texts
            ConfigSection.ICON_MAP -> icons
            ConfigSection.ALPHA_MAP -> alphaMap
            else -> texts
        }
    }

    fun startEdit(section: ConfigSection, index: Int) {
        val list = listFor(section)
        val row = if (index < 0) MappingRow("", "") else list[index]
        editKey = row.key
        editValue = row.value
        editing = EditTarget(
            section = section,
            index = index,
            keyLabel = when (section) {
                ConfigSection.TEXT_MAP -> "原文本"
                ConfigSection.ICON_MAP -> "资源名（如 com.android.settings:drawable/xxx）"
                else -> "资源名"
            },
            valueLabel = when (section) {
                ConfigSection.TEXT_MAP -> "新文本"
                ConfigSection.ICON_MAP -> "图片文件名（放在模块目录）"
                ConfigSection.ALPHA_MAP -> "透明度 0-255"
                else -> null
            },
        )
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (uiMode == UiMode.Miuix) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (spec.subtitle.isNotEmpty()) {
                Text(spec.subtitle, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }

            if (ConfigSection.BACKGROUND in spec.sections) {
                BackgroundSection(
                    bitmap = bgBitmap,
                    alpha = bgAlpha,
                    offset = bgOffset,
                    mode = bgMode,
                    onAlpha = { bgAlpha = it },
                    onOffset = { bgOffset = it },
                    onMode = { bgMode = it },
                    onPick = { bgPicker.launch("image/*") },
                    onClear = {
                        scope.launch {
                            ModConfigRepo.delete(moduleId, "bg.png")
                            bgBitmap = null
                            pendingUri = null
                            status = "背景图已清除"
                        }
                    },
                    onSave = { saveBackground() },
                )
            }

            if (ConfigSection.AVATAR in spec.sections) {
                AvatarSection(
                    bitmap = avatar,
                    onPick = { avatarPicker.launch("image/*") },
                    onClear = {
                        scope.launch {
                            ModConfigRepo.delete(moduleId, "avatar.png")
                            avatar = null
                            status = "头像已清除"
                        }
                    },
                )
            }

            if (ConfigSection.TEXT_MAP in spec.sections) {
                MappingSection(
                    title = "文本替换",
                    rows = texts,
                    keyLabel = "原文本",
                    onAdd = { startEdit(ConfigSection.TEXT_MAP, -1) },
                    onEdit = { startEdit(ConfigSection.TEXT_MAP, it) },
                    onDelete = { texts.removeAt(it) },
                )
            }

            if (ConfigSection.ICON_MAP in spec.sections) {
                MappingSection(
                    title = "图片替换",
                    rows = icons,
                    keyLabel = "资源名",
                    onAdd = { startEdit(ConfigSection.ICON_MAP, -1) },
                    onEdit = { startEdit(ConfigSection.ICON_MAP, it) },
                    onDelete = { icons.removeAt(it) },
                )
            }

            if (ConfigSection.ALPHA_MAP in spec.sections) {
                MappingSection(
                    title = "点击框透明度",
                    rows = alphaMap,
                    keyLabel = "资源名",
                    onAdd = { startEdit(ConfigSection.ALPHA_MAP, -1) },
                    onEdit = { startEdit(ConfigSection.ALPHA_MAP, it) },
                    onDelete = { alphaMap.removeAt(it) },
                )
            }

            if (ConfigSection.SCOPE in spec.sections) {
                ScopeSection(
                    scopes = scopes,
                    onAdd = {
                        editKey = ""
                        editing = EditTarget(ConfigSection.SCOPE, -1, "包名", null)
                    },
                    onDelete = { scopes.removeAt(it) },
                )
            }

            if (uiMode == UiMode.Miuix) {
                MiuixTextButton(
                    text = "保存配置",
                    onClick = { saveMappings() },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Button(onClick = { saveMappings() }, modifier = Modifier.fillMaxWidth()) {
                    Text("保存配置")
                }
            }

            if (status.isNotEmpty()) {
                Text(status, fontSize = 13.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    when (uiMode) {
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
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    Column(modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)) {
                        Spacer(Modifier.height(12.dp))
                        content()
                    }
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
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    Column(modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)) {
                        content()
                    }
                }
            }
        }
    }

    // 编辑弹窗
    editing?.let { target ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (target.index < 0) "添加" else "编辑") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (target.section == ConfigSection.SCOPE) {
                        OutlinedTextField(
                            value = editKey,
                            onValueChange = { editKey = it },
                            label = { Text(target.keyLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        OutlinedTextField(
                            value = editKey,
                            onValueChange = { editKey = it },
                            label = { Text(target.keyLabel) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        target.valueLabel?.let { label ->
                            OutlinedTextField(
                                value = editValue,
                                onValueChange = { editValue = it },
                                label = { Text(label) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (target.section) {
                        ConfigSection.SCOPE -> {
                            if (editKey.isNotBlank()) {
                                if (target.index < 0) scopes.add(editKey.trim())
                                else scopes[target.index] = editKey.trim()
                            }
                        }

                        else -> {
                            val list = listFor(target.section)
                            val row = MappingRow(editKey.trim(), editValue.trim())
                            if (row.key.isNotEmpty()) {
                                if (target.index < 0) list.add(row) else list[target.index] = row
                            }
                        }
                    }
                    editing = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun BackgroundSection(
    bitmap: Bitmap?,
    alpha: Int,
    offset: Float,
    mode: Int,
    onAlpha: (Int) -> Unit,
    onOffset: (Float) -> Unit,
    onMode: (Int) -> Unit,
    onPick: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit,
) {
    val miuix = LocalUiMode.current == UiMode.Miuix

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (miuix) {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(title = "选择背景图片", summary = "选择后自动裁切为屏幕比例", onClick = onPick)
                ArrowPreference(title = "清除背景图", summary = "删除当前背景", onClick = onClear)
            }
        } else {
            SegmentedColumn {
                item {
                    SegmentedListItem(
                        onClick = onPick,
                        headlineContent = { Text("选择背景图片") },
                        supportingContent = { Text("选择后自动裁切为屏幕比例") },
                        leadingContent = { Icon(Icons.Filled.Image, contentDescription = null) },
                    )
                }
                item {
                    SegmentedListItem(
                        onClick = onClear,
                        headlineContent = { Text("清除背景图") },
                    )
                }
            }
        }

        // 预览：按真实屏幕比例显示裁切后的效果
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.5f)
                .clip(RoundedCornerShape(16.dp))
                .then(
                    if (miuix) Modifier else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "背景预览",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text("尚未选择背景图", fontSize = 13.sp)
            }
        }

        Text("裁切位置：${(offset * 100).toInt()}%", fontSize = 13.sp)
        Slider(value = offset, onValueChange = onOffset, valueRange = 0f..1f)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip("原图", mode == ImageProcessor.MODE_NONE) { onMode(ImageProcessor.MODE_NONE) }
            ModeChip("顶部渐隐", mode == ImageProcessor.MODE_GRADIENT) { onMode(ImageProcessor.MODE_GRADIENT) }
            ModeChip("整体透明", mode == ImageProcessor.MODE_ALPHA) { onMode(ImageProcessor.MODE_ALPHA) }
        }

        if (mode == ImageProcessor.MODE_ALPHA) {
            Text("整体透明度：$alpha", fontSize = 13.sp)
            Slider(
                value = alpha.toFloat(),
                onValueChange = { onAlpha(it.toInt()) },
                valueRange = 0f..100f,
            )
        }

        if (miuix) {
            MiuixTextButton(text = "保存背景", onClick = onSave, modifier = Modifier.fillMaxWidth())
        } else {
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("保存背景") }
        }
    }
}

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(text) })
}

@Composable
private fun AvatarSection(
    bitmap: Bitmap?,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    val miuix = LocalUiMode.current == UiMode.Miuix

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "头像预览",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            Column {
                if (miuix) {
                    MiuixTextButton(text = "选择头像", onClick = onPick)
                    MiuixTextButton(text = "清除头像", onClick = onClear)
                } else {
                    TextButton(onClick = onPick) { Text("选择头像") }
                    TextButton(onClick = onClear) { Text("清除头像") }
                }
            }
        }
    }
}

@Composable
private fun MappingSection(
    title: String,
    rows: List<MappingRow>,
    keyLabel: String,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
) {
    val miuix = LocalUiMode.current == UiMode.Miuix

    Text(title, fontWeight = FontWeight.SemiBold)

    if (miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                rows.forEachIndexed { index, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEdit(index) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.key, fontWeight = FontWeight.Medium)
                            if (row.value.isNotEmpty()) {
                                Text(row.value, fontSize = 13.sp)
                            }
                        }
                        MiuixIconButton(onClick = { onDelete(index) }) {
                            MiuixIcon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除",
                                tint = colorScheme.onBackground,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAdd() }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("添加$keyLabel", fontWeight = FontWeight.Medium)
                }
            }
        }
    } else {
        SegmentedColumn {
            rows.forEachIndexed { index, row ->
                item {
                    SegmentedListItem(
                        onClick = { onEdit(index) },
                        headlineContent = { Text(row.key) },
                        supportingContent = { if (row.value.isNotEmpty()) Text(row.value) },
                        trailingContent = {
                            IconButton(onClick = { onDelete(index) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除")
                            }
                        },
                    )
                }
            }
            item {
                SegmentedListItem(
                    onClick = onAdd,
                    headlineContent = { Text("添加$keyLabel") },
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun ScopeSection(
    scopes: List<String>,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
) {
    val miuix = LocalUiMode.current == UiMode.Miuix
    Text("额外作用域", fontWeight = FontWeight.SemiBold)

    if (miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column {
                scopes.forEachIndexed { index, pkg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pkg, modifier = Modifier.weight(1f))
                        MiuixIconButton(onClick = { onDelete(index) }) {
                            MiuixIcon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除",
                                tint = colorScheme.onBackground,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onAdd() }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("添加包名", fontWeight = FontWeight.Medium)
                }
            }
        }
    } else {
        SegmentedColumn {
            scopes.forEachIndexed { index, pkg ->
                item {
                    SegmentedListItem(
                        headlineContent = { Text(pkg) },
                        trailingContent = {
                            IconButton(onClick = { onDelete(index) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除")
                            }
                        },
                    )
                }
            }
            item {
                SegmentedListItem(
                    onClick = onAdd,
                    headlineContent = { Text("添加包名") },
                    leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                )
            }
        }
    }
}
