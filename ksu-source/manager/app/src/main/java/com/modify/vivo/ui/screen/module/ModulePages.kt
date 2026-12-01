package com.modify.vivo.ui.screen.module

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.modify.vivo.ksuApp
import com.modify.vivo.mod.config.ImageProcessor
import com.modify.vivo.mod.config.ModConfigRepo
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card

private object UiPrefs {
    private val sp by lazy { ksuApp.getSharedPreferences("modifyvivo_ui", Context.MODE_PRIVATE) }

    fun str(module: String, key: String, def: String = ""): String =
        sp.getString("$module.$key", def) ?: def

    fun int(module: String, key: String, def: Int = 0): Int = sp.getInt("$module.$key", def)

    fun bool(module: String, key: String, def: Boolean = false): Boolean =
        sp.getBoolean("$module.$key", def)

    fun float(module: String, key: String, def: Float = 0f): Float = sp.getFloat("$module.$key", def)

    fun put(module: String, key: String, value: Any) {
        val edit = sp.edit()
        when (value) {
            is String -> edit.putString("$module.$key", value)
            is Int -> edit.putInt("$module.$key", value)
            is Boolean -> edit.putBoolean("$module.$key", value)
            is Float -> edit.putFloat("$module.$key", value)
        }
        edit.apply()
    }
}

@Composable
private fun rememberImage(moduleId: String, name: String): Pair<Bitmap?, () -> Unit> {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    val scope = rememberCoroutineScope()
    val reload: () -> Unit = {
        scope.launch { bitmap = ModConfigRepo.loadImage(moduleId, name) }
    }
    LaunchedEffect(moduleId, name) { reload() }
    return bitmap to reload
}

// ---------------------------------------------------------------- 背景自定义

@Composable
fun BackgroundPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (bitmap, reload) = rememberImage(moduleId, "bg.png")
    var status by remember { mutableStateOf("") }
    var alpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "alpha", 100f)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveProcessedBackground(moduleId, uri, 0.5f, ImageProcessor.MODE_NONE, 0)) {
                reload(); "背景图已保存"
            } else "保存失败"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modHeader("预览")
        modPreview(bitmap, 0.5f, "尚未选择背景图")
        modActionRow("选择背景图片", "自动裁切为屏幕比例", { picker.launch("image/*") })
        modActionRow("清除背景图", "删除当前背景", {
            scope.launch { ModConfigRepo.delete(moduleId, "bg.png"); reload() }
        })
        modSliderRow(
            title = "背景透明度",
            summary = "${alpha.toInt()}%",
            value = alpha,
            range = 0f..100f,
            onValueChange = { alpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "alpha", alpha) },
        )
        modHeader("背景覆盖范围")
        listOf(
            "settings_home" to "设置首页",
            "settings_sub" to "设置二级 / 三级页面",
            "updater" to "系统升级页",
            "phone" to "电话",
            "sms" to "短信",
            "contacts" to "联系人",
            "supercard" to "超级卡包",
        ).forEach { (key, label) ->
            var checked by remember { mutableStateOf(UiPrefs.bool(moduleId, key, true)) }
            modSwitchRow(label, "应用后该界面使用同一张背景", checked) {
                checked = it
                UiPrefs.put(moduleId, key, it)
            }
        }
        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = {
                alpha = 100f
                UiPrefs.put(moduleId, "alpha", 100f)
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 背景图与效果

@Composable
fun BackgroundEffectPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (bitmap, reload) = rememberImage(moduleId, "bg.png")
    var status by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(UiPrefs.int(moduleId, "mode", 0)) }
    var offset by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "offset", 0.5f)) }
    var alpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "alpha", 0f)) }
    var pending by remember { mutableStateOf<android.net.Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pending = uri
        if (uri != null) {
            scope.launch {
                ModConfigRepo.saveProcessedBackground(moduleId, uri, offset, mode, alpha.toInt())
                reload()
                status = "已选择，点「应用」生效"
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modHeader("预览")
        modPreview(bitmap, 0.5f, "未选择")
        modActionRow("选择图片", "选一张图，选效果，预览后点应用", { picker.launch("image/*") })

        modHeader("图片效果")
        modChoiceRow("效果", listOf("原图直用", "顶部渐变", "整体透明"), mode) {
            mode = it
            UiPrefs.put(moduleId, "mode", it)
        }

        modHeader("纵向位置")
        modSliderRow(
            title = "裁切位置",
            summary = when {
                offset < 0.34f -> "顶部 ${(offset * 100).toInt()}%"
                offset > 0.66f -> "底部 ${(offset * 100).toInt()}%"
                else -> "居中 ${(offset * 100).toInt()}%"
            },
            value = offset,
            range = 0f..1f,
            onValueChange = { offset = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "offset", offset) },
        )

        modSliderRow(
            title = "整体透明度",
            summary = "${alpha.toInt()}%（0 = 原图完全显示）",
            value = alpha,
            range = 0f..100f,
            onValueChange = { alpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "alpha", alpha) },
        )

        modApplyBar(
            applyText = "应用（需要 root）",
            onApply = {
                val uri = pending
                if (uri == null) {
                    status = "请先选择一张图片"
                } else {
                    scope.launch {
                        val ok = ModConfigRepo.saveProcessedBackground(moduleId, uri, offset, mode, alpha.toInt())
                        reload()
                        status = if (ok) "已应用（UI 预览阶段，未注入）" else "保存失败"
                    }
                }
            },
            onReset = {
                mode = 0; offset = 0.5f; alpha = 0f
                UiPrefs.put(moduleId, "mode", 0)
                UiPrefs.put(moduleId, "offset", 0.5f)
                UiPrefs.put(moduleId, "alpha", 0f)
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 账号区文字与头像

@Composable
fun AccountPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (avatar, reload) = rememberImage(moduleId, "avatar.png")
    var title by remember { mutableStateOf(UiPrefs.str(moduleId, "title")) }
    var subtitle by remember { mutableStateOf(UiPrefs.str(moduleId, "subtitle")) }
    var status by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveAvatar(moduleId, uri)) "已选择，自动裁成圆形" else "头像保存失败"
            reload()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modHeader("账号区")
        modNote("顶部两行文字 · 左边头像（自动裁圆）")
        modPreview(avatar, 1f, "未选择头像")
        modActionRow("选择头像", "选一张图，自动裁成圆形", { picker.launch("image/*") })
        modActionRow("恢复原头像", "删除自定义头像", {
            scope.launch { ModConfigRepo.delete(moduleId, "avatar.png"); reload() }
        })

        modHeader("文字")
        modTextFieldRow("标题", title, "留空则恢复系统原文") {
            title = it; UiPrefs.put(moduleId, "title", it)
        }
        modTextFieldRow("副标题", subtitle, "留空则恢复系统原文") {
            subtitle = it; UiPrefs.put(moduleId, "subtitle", it)
        }

        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            resetText = "清除文字",
            onReset = {
                title = ""; subtitle = ""
                UiPrefs.put(moduleId, "title", "")
                UiPrefs.put(moduleId, "subtitle", "")
                status = "已清除，恢复系统原文"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 整个菜单文字

@Composable
fun MenuTextPageContent(moduleId: String) {
    var tab by remember { mutableIntStateOf(0) }
    var menuTitle by remember { mutableStateOf(UiPrefs.str(moduleId, "menu_title")) }
    var searchHint by remember { mutableStateOf(UiPrefs.str(moduleId, "search_hint")) }
    var status by remember { mutableStateOf("") }

    val entries = remember { mutableStateListOf<Pair<String, String>>() }
    LaunchedEffect(moduleId) {
        entries.clear()
        ModConfigRepo.read(moduleId, "texts.txt").lineSequence().forEach { line ->
            val t = line.trim()
            if (t.isEmpty() || !t.contains("==>")) return@forEach
            val i = t.indexOf("==>")
            entries.add(t.substring(0, i).trim() to t.substring(i + 3).trim())
        }
    }
    var editing by remember { mutableStateOf<Pair<Int, Pair<String, String>>?>(null) }
    var editKey by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modChoiceRow("页签", listOf("一级（首页条目改名）", "添加条目（子页面标题小字）", "状态文字"), tab) { tab = it }
        modNote("一级 = 设置首页条目；添加条目 = 子页面里的标题和小字")

        modTextFieldRow("标题", menuTitle, "首页左上角，留空=设置") {
            menuTitle = it; UiPrefs.put(moduleId, "menu_title", it)
        }
        modTextFieldRow("搜索框提示", searchHint, "留空=搜索设置项") {
            searchHint = it; UiPrefs.put(moduleId, "search_hint", it)
        }

        modHeader("文本条目")
        if (LocalUiMode.current == UiMode.Miuix) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    entries.forEachIndexed { index, pair ->
                        modActionRow(pair.first, "→ ${pair.second}") {
                            editKey = pair.first; editValue = pair.second
                            editing = index to pair
                        }
                    }
                }
            }
        } else {
            SegmentedColumn {
                entries.forEachIndexed { index, pair ->
                    item {
                        SegmentedListItem(
                            onClick = {
                                editKey = pair.first; editValue = pair.second
                                editing = index to pair
                            },
                            headlineContent = { Text(pair.first) },
                            supportingContent = { Text("→ ${pair.second}") },
                            trailingContent = {
                                IconButton(onClick = { entries.removeAt(index) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "删除")
                                }
                            },
                        )
                    }
                }
            }
        }
        modActionRow("添加一条", "原文字 → 改成", {
            editKey = ""; editValue = ""; editing = -1 to ("" to "")
        })

        modApplyBar(
            applyText = "应用",
            resetText = "全部恢复",
            onApply = {
                entries.joinToString("\n") { "${it.first}==>${it.second}" }
                status = "已保存（UI 预览阶段，未注入）"
            },
            onReset = { entries.clear(); status = "已全部恢复" },
        )
        if (status.isNotEmpty()) modNote(status)
    }

    editing?.let { (index, _) ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (index < 0) "添加条目" else "编辑条目") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editKey, { editKey = it }, label = { Text("原文字") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(editValue, { editValue = it }, label = { Text("改成") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (editKey.isNotBlank()) {
                        val row = editKey.trim() to editValue.trim()
                        if (index < 0) entries.add(row) else entries[index] = row
                    }
                    editing = null
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }
}

// ---------------------------------------------------------------- 关于本机信息

private val aboutFields = listOf(
    "dev_name" to "设备名称",
    "model" to "型号名称",
    "cpu" to "处理器",
    "ram" to "运行内存",
    "storage" to "手机存储",
    "compress" to "存储压缩",
    "chip" to "芯片",
    "battery" to "电池容量",
)

@Composable
fun DeviceInfoPageContent(moduleId: String) {
    var status by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("只替换显示文字，不改设备真实信息；每项填左侧小字与右侧大字，留空表示不改")
        aboutFields.forEach { (key, label) ->
            var small by remember { mutableStateOf(UiPrefs.str(moduleId, "${key}_small")) }
            var big by remember { mutableStateOf(UiPrefs.str(moduleId, "${key}_big")) }
            modHeader(label)
            modTextFieldRow("左侧小字", small, "留空则不改") {
                small = it; UiPrefs.put(moduleId, "${key}_small", it)
            }
            modTextFieldRow("右侧大字", big, "留空则不改") {
                big = it; UiPrefs.put(moduleId, "${key}_big", it)
            }
        }
        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            resetText = "恢复原样",
            onReset = {
                aboutFields.forEach { (key, _) ->
                    UiPrefs.put(moduleId, "${key}_small", "")
                    UiPrefs.put(moduleId, "${key}_big", "")
                }
                status = "已恢复原样"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 系统卡片修改

@Composable
fun SystemCardPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (cardA, reloadA) = rememberImage(moduleId, "card_a.png")
    val (cardB, reloadB) = rememberImage(moduleId, "card_b.png")
    var spread by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "spread", 50f)) }
    var status by remember { mutableStateOf("") }

    val pickerA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "card_a.png")) "卡片 A 已选择" else "保存失败"
            reloadA()
        }
    }
    val pickerB = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "card_b.png")) "卡片 B 已选择" else "保存失败"
            reloadB()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("两处都能单独换，应用后重进对应页面查看")
        modHeader("卡片 A · 关于本机顶部图")
        modPreview(cardA, 1.78f, "未选择")
        modActionRow("选择图片", "按顶部区域 1440×810 居中裁切", { pickerA.launch("image/*") })
        modSliderRow(
            title = "蔓延浓度",
            summary = "${spread.toInt()}%",
            value = spread,
            range = 0f..100f,
            onValueChange = { spread = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "spread", spread) },
        )
        modActionRow("恢复原图", "删除自定义顶部图", {
            scope.launch { ModConfigRepo.delete(moduleId, "card_a.png"); reloadA() }
        })

        modHeader("卡片 B · 系统升级页大卡片")
        modPreview(cardB, 1.2f, "未选择")
        modActionRow("选择图片", "1242×780 圆角裁切", { pickerB.launch("image/*") })
        modActionRow("恢复原图", "删除自定义升级卡片", {
            scope.launch { ModConfigRepo.delete(moduleId, "card_b.png"); reloadB() }
        })

        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = {
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 指纹弹窗背景

@Composable
fun FingerprintPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (bitmap, reload) = rememberImage(moduleId, "bg.png")
    var radius by remember { mutableIntStateOf(UiPrefs.int(moduleId, "radius", 1)) }
    var status by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bg.png")) "已选择" else "保存失败"
            reload()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("支付时那个液态小弹窗的背景图")
        modPreview(bitmap, 1f, "未选择")
        modActionRow("选择图片", "选一张图作为指纹验证弹窗背景", { picker.launch("image/*") })
        modChoiceRow("圆角", listOf("直角", "小圆角", "中圆角", "大圆角"), radius) {
            radius = it
            UiPrefs.put(moduleId, "radius", it)
        }
        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = { radius = 1; UiPrefs.put(moduleId, "radius", 1); status = "已恢复默认" },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 电话拨号界面

@Composable
fun DialpadPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (keypad, reloadKeypad) = rememberImage(moduleId, "keypad.png")
    val (bottom, reloadBottom) = rememberImage(moduleId, "bottom.png")
    var alpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "alpha", 100f)) }
    var radius by remember { mutableIntStateOf(UiPrefs.int(moduleId, "radius", 2)) }
    var status by remember { mutableStateOf("") }

    val pickerKeypad = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "keypad.png")) "键区底图已选择" else "保存失败"
            reloadKeypad()
        }
    }
    val pickerBottom = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bottom.png")) "底部底图已选择" else "保存失败"
            reloadBottom()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("应用后重新打开电话即可看到（号码/数字由系统绘制，位置不变）")
        modHeader("拨号键区")
        modPreview(keypad, 0.9f, "未选择")
        modActionRow("选择图片", "1-9 面板底图", { pickerKeypad.launch("image/*") })
        modSliderRow(
            title = "透明度",
            summary = "${alpha.toInt()}%",
            value = alpha,
            range = 0f..100f,
            onValueChange = { alpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "alpha", alpha) },
        )
        modChoiceRow("圆角", listOf("直角", "小圆角", "中圆角", "大圆角"), radius) {
            radius = it
            UiPrefs.put(moduleId, "radius", it)
        }

        modHeader("拨号底部背景")
        modPreview(bottom, 3f, "未选择")
        modActionRow("选择图片", "「愿得一人心」按钮下面那块白底", { pickerBottom.launch("image/*") })

        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = { status = "已恢复默认" },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 超级卡包底图

private val cardSlots = listOf("支付卡", "记忆卡", "暂存卡", "相机包")

@Composable
fun SuperCardPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(-1) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val slot = picking
        if (uri != null && slot >= 0) scope.launch {
            val name = "card_${slot}.png"
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, name)) {
                "${cardSlots[slot]} 已选图"
            } else "保存失败"
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("先在下面逐张选图（居中裁成 1152×1864），选完点「应用下面修改的全部」一次性写入")
        cardSlots.forEachIndexed { index, label ->
            val (bitmap, reload) = rememberImage(moduleId, "card_${index}.png")
            modHeader(label)
            modPreview(bitmap, 1.6f, "默认 · 点这里换图")
            modActionRow(if (bitmap == null) "默认 · 点这里换图" else "已自定义 · 点这里换图", "", {
                picking = index
                picker.launch("image/*")
            })
            modActionRow("恢复默认", "删除该卡片底图", {
                scope.launch { ModConfigRepo.delete(moduleId, "card_${index}.png"); reload() }
            })
        }
        modApplyBar(
            applyText = "应用下面修改的全部",
            resetText = "恢复全部默认",
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = {
                scope.launch {
                    cardSlots.indices.forEach { ModConfigRepo.delete(moduleId, "card_${it}.png") }
                    status = "已恢复全部默认"
                }
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 点击框透明度

@Composable
fun ClickAlphaPageContent(moduleId: String) {
    var level1 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level1", 30f)) }
    var level2 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level2", 30f)) }
    var status by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("0 = 完全透明（只剩背景图） · 100 = 完全不透明")
        modHeader("预览 · 卡片底色")
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("一级界面卡片示例")
            }
        }
        modSliderRow(
            title = "一级界面",
            summary = "${level1.toInt()}%",
            value = level1,
            range = 0f..100f,
            onValueChange = { level1 = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "level1", level1) },
        )
        modSliderRow(
            title = "二级 / 三级界面",
            summary = "${level2.toInt()}%",
            value = level2,
            range = 0f..100f,
            onValueChange = { level2 = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "level2", level2) },
        )
        modApplyBar(
            applyText = "完成",
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = {
                level1 = 30f; level2 = 30f
                UiPrefs.put(moduleId, "level1", 30f)
                UiPrefs.put(moduleId, "level2", 30f)
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 游戏侧边栏

@Composable
fun GameSidebarPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (left, reloadLeft) = rememberImage(moduleId, "left.png")
    val (right, reloadRight) = rememberImage(moduleId, "right.png")
    var leftAlpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "left_alpha", 100f)) }
    var rightAlpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "right_alpha", 100f)) }
    var status by remember { mutableStateOf("") }

    val pickLeft = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "left.png")) "左侧已选图" else "保存失败"
            reloadLeft()
        }
    }
    val pickRight = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "right.png")) "右侧已选图" else "保存失败"
            reloadRight()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modHeader("左侧")
        modPreview(left, 0.6f, "未选择")
        modActionRow("选择左侧图片", "", { pickLeft.launch("image/*") })
        modSliderRow(
            title = "左侧透明度",
            summary = "${leftAlpha.toInt()}%",
            value = leftAlpha,
            range = 0f..100f,
            onValueChange = { leftAlpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "left_alpha", leftAlpha) },
        )

        modHeader("右侧")
        modPreview(right, 0.6f, "未选择")
        modActionRow("选择右侧图片", "", { pickRight.launch("image/*") })
        modSliderRow(
            title = "右侧透明度",
            summary = "${rightAlpha.toInt()}%",
            value = rightAlpha,
            range = 0f..100f,
            onValueChange = { rightAlpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "right_alpha", rightAlpha) },
        )

        modApplyBar(
            onApply = { status = "已保存（UI 预览阶段，未注入）" },
            onReset = { status = "已恢复默认" },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}
