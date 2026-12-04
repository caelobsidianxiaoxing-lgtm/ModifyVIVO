package com.modify.vivo.ui.screen.module

/**
 * 各功能的具体配置页。
 *
 * 全部是“UI + 写配置”的组合：
 *  - 背景页：原图/效果/透明度/覆盖范围
 *  - 账号页：头像 + 两行文字
 *  - 菜单文字页：基础一级菜单 + 添加条目
 *  - 状态小字页：已开启/已连接等批量替换
 *  - 关于本机页：型号、左侧大字/右侧小字、隐藏标识
 *  - 系统卡片 / 卡包 / 指纹 / 拨号 / 侧边栏
 */

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val navigator = com.modify.vivo.ui.navigation3.LocalNavigator.current
    val (source, reloadSource) = rememberImage(moduleId, "src.png")
    // 兼容只存过成品 bg.png 的情况：用它当预览底图
    val (savedBg, _) = rememberImage(moduleId, "bg.png")
    val base = source ?: savedBg
    var status by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(UiPrefs.int(moduleId, "mode", 0)) }
    var offset by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "offset", 0.5f)) }
    var alpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "alpha", 0f)) }
    var level1 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level1", 30f)) }
    var level2 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level2", 30f)) }

    // 预览实时套用：效果 + 纵向位置 + 整体透明度
    val preview = remember(base, mode, offset, alpha) {
        base?.let {
            ImageProcessor.process(it, 720, 1440, offset, mode, alpha.toInt())
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveSource(moduleId, uri)) "已选择，效果会实时预览" else "图片保存失败"
            reloadSource()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val hasImage = base != null

        if (hasImage) {
            modHeader("预览")
            modPreview(preview, 0.5f)
        }

        modActionRow(
            title = if (hasImage) "更换背景图片" else "选择背景图片",
            summary = if (hasImage) "已设置原图，自动裁切为屏幕比例" else "选一张图，自动裁切为屏幕比例",
            onClick = { picker.launch("image/*") },
        )

        if (hasImage) {
            modActionRow("清除背景图", "删除当前背景", {
                scope.launch {
                    ModConfigRepo.delete(moduleId, "src.png")
                    ModConfigRepo.delete(moduleId, "bg.png")
                    reloadSource()
                }
            })

            modHeader("图片效果")
            modChoiceRow("效果", listOf("原图直用", "顶部渐变", "整体透明", "顶部渐变(深色)"), mode) {
                mode = it
                UiPrefs.put(moduleId, "mode", it)
            }

            modSliderRow(
                title = "纵向位置",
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
                summary = "${alpha.toInt()}%",
                value = alpha,
                range = 0f..100f,
                onValueChange = { alpha = it },
                onValueChangeFinished = { UiPrefs.put(moduleId, "alpha", alpha) },
            )

            modHeader("点击框透明度")
            modNote("0 = 完全透明（只剩背景图） · 100 = 完全不透明")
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

            modHeader("卡片效果预览")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                framePreview("一级", level1 / 100f)
                framePreview("二 / 三级", level2 / 100f)
            }
        }

        modActionRow(
            title = "背景覆盖应用",
            summary = "勾选需要换背景的系统应用（可全选）",
            onClick = { navigator.push(com.modify.vivo.ui.navigation3.Route.BackgroundApps) },
        )

        modHeader("背景覆盖范围")
        listOf(
            "settings_home" to "设置首页",
            "settings_sub" to "设置二级 / 三级页面",
            "updater" to "系统升级页",
            "phone" to "电话",
            "sms" to "短信",
            "contacts" to "联系人",
            "more_apps" to "更多系统应用",
        ).forEach { (key, label) ->
            var checked by remember { mutableStateOf(UiPrefs.bool(moduleId, key, true)) }
            modSwitchRow(label, "应用后该界面使用同一张背景", checked) {
                checked = it
                UiPrefs.put(moduleId, key, it)
            }
        }

        modApplyBar(
            applyText = "应用背景",
            onApply = {
                scope.launch {
                    if (base == null) {
                        status = "请先选择一张图片"
                    } else {
                        var ok = ModConfigRepo.applyBackgroundFromSource(
                            moduleId, offset, mode, alpha.toInt(),
                        )
                        ok = ModConfigRepo.write(moduleId, "alpha.txt", alpha.toInt().toString()) && ok
                        ModConfigRepo.write(moduleId, "click_alpha.txt", "$level1\n$level2")
                        status = if (ok) "已应用（需要重启目标应用）" else "应用失败（检查 root）"
                    }
                }
            },
            onReset = {
                mode = 0; offset = 0.5f; alpha = 0f; level1 = 30f; level2 = 30f
                UiPrefs.put(moduleId, "mode", 0)
                UiPrefs.put(moduleId, "offset", 0.5f)
                UiPrefs.put(moduleId, "alpha", 0f)
                UiPrefs.put(moduleId, "level1", 30f)
                UiPrefs.put(moduleId, "level2", 30f)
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
        modChoiceRow("效果", listOf("原图直用", "顶部渐变", "整体透明", "顶部渐变(深色)"), mode) {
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
        modAvatarPreview(avatar)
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
            onApply = {
                scope.launch {
                    ModConfigRepo.write(moduleId, "account_title.txt", title)
                    ModConfigRepo.write(moduleId, "summary_ex.txt", subtitle)
                }
                status = "已应用，重启设置后生效"
            },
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

private val baseMenuGroups: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "第一组（网络与连接）" to listOf(
        "飞行模式" to "",
        "WLAN" to "",
        "蓝牙" to "",
        "双卡与移动网络" to "",
        "更多连接" to "",
    ),
    "第二组（设备与显示）" to listOf(
        "通知与状态栏" to "",
        "声音与振动" to "",
        "显示、亮度与护眼" to "",
        "桌面、锁屏与壁纸" to "",
    ),
    "第三组（应用与安全）" to listOf(
        "应用" to "",
        "指纹、面部与密码" to "",
        "安全" to "",
        "隐私" to "",
        "运存与存储" to "",
        "电池" to "",
    ),
    "第四组（特色功能）" to listOf(
        "蓝心智能" to "",
        "游戏魔盒" to "",
        "健康使用设备" to "",
        "钱包与支付" to "",
        "快捷与辅助" to "",
    ),
    "第五组（系统）" to listOf(
        "系统管理与升级" to "右侧有红点",
        "关于手机" to "",
        "用户与账号" to "",
    ),
)

@Composable
fun MenuTextPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var topTitle by remember { mutableStateOf(UiPrefs.str(moduleId, "top_title", "设置")) }
    var searchHint by remember { mutableStateOf(UiPrefs.str(moduleId, "search_hint", "搜索设置项")) }
    var opacity by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "text_opacity", 100f)) }

    val overrides = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(moduleId) {
        overrides.clear()
        UiPrefs.str(moduleId, "menu_map").lineSequence().forEach { line ->
            val idx = line.indexOf("==>")
            if (idx > 0) overrides[line.substring(0, idx)] = line.substring(idx + 3)
        }
    }

    var editingKey by remember { mutableStateOf<String?>(null) }
    var editOrigin by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }
    var originLocked by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("基础一级菜单文字：点任意一条改成你想要的名字，留空则用系统原文")

        modHeader("顶部标题")
        modTextFieldRow("标题", topTitle, "默认：设置") {
            topTitle = it
            UiPrefs.put(moduleId, "top_title", it)
        }

        baseMenuGroups.forEach { (group, items) ->
            modHeader(group)
            items.forEach { (original, note) ->
                val current = overrides[original].orEmpty()
                modActionRow(
                    title = original,
                    summary = when {
                        current.isNotEmpty() -> "→ $current"
                        note.isNotEmpty() -> note
                        else -> "未修改"
                    },
                    onClick = {
                        editingKey = original
                        editValue = current
                    },
                )
            }
        }

        modHeader("底部悬浮栏")
        modTextFieldRow("搜索框提示", searchHint, "默认：搜索设置项") {
            searchHint = it
            UiPrefs.put(moduleId, "search_hint", it)
        }

        modHeader("文字透明度")
        modSliderRow(
            title = "菜单文字透明度",
            summary = "${opacity.toInt()}%",
            value = opacity,
            range = 0f..100f,
            onValueChange = { opacity = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "text_opacity", opacity) },
        )

        modHeader("添加条目")
        modNote("填写设置里能看到的准确文字，替换成你要的内容；留空的新文字表示删除该条")

        overrides.forEach { (origin, target) ->
            modActionRow(
                title = origin,
                summary = if (target.isBlank()) "→ （清空）" else "→ $target",
                onClick = {
                    editingKey = origin
                    editOrigin = origin
                    editValue = target
                    originLocked = true
                },
            )
        }
        modActionRow("添加一条", "输入准确文本 → 替换内容", {
            editingKey = ""
            editOrigin = ""
            editValue = ""
            originLocked = false
        })

        modApplyBar(
            applyText = "应用",
            resetText = "全部恢复",
            onApply = {
                val lines = mutableListOf<String>()
                overrides.forEach { (k, v) -> if (v.isNotBlank()) lines.add("$k==>$v") }
                if (topTitle.isNotBlank() && topTitle != "设置") lines.add("设置==>$topTitle")
                if (searchHint.isNotBlank() && searchHint != "搜索设置项") {
                    lines.add("搜索设置项==>$searchHint")
                }
                UiPrefs.put(
                    moduleId,
                    "menu_map",
                    overrides.entries.joinToString("\n") { "${it.key}==>${it.value}" },
                )
                UiPrefs.put(moduleId, "top_title", topTitle)
                UiPrefs.put(moduleId, "search_hint", searchHint)
                UiPrefs.put(moduleId, "text_opacity", opacity)
                scope.launch {
                    ModConfigRepo.write(moduleId, "texts.txt", lines.joinToString("\n"))
                    ModConfigRepo.write(moduleId, "text_alpha.txt", opacity.toInt().toString())
                }
                status = "已应用：重启设置后生效"
            },
            onReset = {
                overrides.clear()
                topTitle = "设置"
                searchHint = "搜索设置项"
                opacity = 100f
                UiPrefs.put(moduleId, "menu_map", "")
                UiPrefs.put(moduleId, "top_title", "设置")
                UiPrefs.put(moduleId, "search_hint", "搜索设置项")
                UiPrefs.put(moduleId, "text_opacity", 100f)
                scope.launch {
                    ModConfigRepo.write(moduleId, "texts.txt", "")
                    ModConfigRepo.write(moduleId, "text_alpha.txt", "100")
                }
                status = "已全部恢复"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }

    editingKey?.let { key ->
        // 跟随系统深色模式：Miuix 主题下没有 MaterialTheme，这里显式套一层配色，避免弹窗死白
        val dark = androidx.compose.foundation.isSystemInDarkTheme()
        val scheme = if (dark) {
            androidx.compose.material3.darkColorScheme(
                primary = androidx.compose.ui.graphics.Color(0xFFE6E6E6),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF1A1A1A),
                background = androidx.compose.ui.graphics.Color(0xFF141414),
                onBackground = androidx.compose.ui.graphics.Color(0xFFEDEDED),
                surface = androidx.compose.ui.graphics.Color(0xFF1F1F1F),
                onSurface = androidx.compose.ui.graphics.Color(0xFFEDEDED),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFF2A2A2A),
                onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFFBDBDBD),
                outline = androidx.compose.ui.graphics.Color(0xFF5A5A5A),
            )
        } else {
            androidx.compose.material3.lightColorScheme(
                primary = androidx.compose.ui.graphics.Color(0xFF2F6FED),
                surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                onSurface = androidx.compose.ui.graphics.Color(0xFF1A1A1A),
                outline = androidx.compose.ui.graphics.Color(0xFFC4C4C4),
            )
        }
        androidx.compose.material3.MaterialTheme(colorScheme = scheme) {
        AlertDialog(
            onDismissRequest = { editingKey = null },
            title = { Text(if (key.isBlank()) "添加条目" else "修改「$key」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (originLocked) {
                        Text("原文：$editOrigin", fontWeight = FontWeight.Medium)
                    } else {
                        OutlinedTextField(
                            value = editOrigin,
                            onValueChange = { editOrigin = it },
                            label = { Text("设置里的原文（准确文本）") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        label = { Text("改成（留空=删除该条）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val origin = editOrigin.trim()
                    if (origin.isNotEmpty()) {
                        if (editValue.isBlank()) overrides.remove(origin)
                        else overrides[origin] = editValue.trim()
                    }
                    editingKey = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { editingKey = null }) { Text("取消") }
            },
        )
        }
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

private val deviceFields = listOf(
    "设备名称",
    "处理器",
    "运行内存",
    "手机存储",
    "存储压缩",
    "芯片",
    "电池容量",
)

@Composable
fun DeviceInfoPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var hideLogo by remember { mutableStateOf(UiPrefs.bool(moduleId, "hide_logo", false)) }
    val values = remember { mutableStateMapOf<String, String>() }
    val labels = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(moduleId) {
        values.clear()
        labels.clear()
        ModConfigRepo.read(moduleId, "rows.txt").lineSequence().forEach { line ->
            val i = line.indexOf("==>")
            if (i > 0) values[line.substring(0, i).trim()] = line.substring(i + 3).trim()
        }
        ModConfigRepo.read(moduleId, "labels.txt").lineSequence().forEach { line ->
            val i = line.indexOf("==>")
            if (i > 0) labels[line.substring(0, i).trim()] = line.substring(i + 3).trim()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("左侧大字是这一行的标签，右侧小字是内容；留空保持系统原值")

        // 型号名称置顶，只有一项
        modHeader("型号名称")
        modTextFieldRow(
            label = "顶部大字",
            value = values["型号名称"].orEmpty(),
            placeholder = "留空则不改",
        ) { values["型号名称"] = it }

        modSwitchRow(
            title = "隐藏 VIVO / iQOO 标识",
            summary = "隐藏关于本机页顶部的品牌 logo",
            checked = hideLogo,
        ) {
            hideLogo = it
            UiPrefs.put(moduleId, "hide_logo", it)
        }

        deviceFields.forEach { field ->
            modHeader(field)
            modTextFieldRow(
                label = "左侧大字",
                value = values[field].orEmpty(),
                placeholder = "留空则不改",
            ) { values[field] = it }
            modTextFieldRow(
                label = "右侧小字",
                value = labels[field].orEmpty(),
                placeholder = "默认：$field",
            ) { labels[field] = it }
        }

        modApplyBar(
            onApply = {
                scope.launch {
                    val valueLines = values.entries
                        .filter { it.value.isNotBlank() }
                        .joinToString("\n") { "${it.key}==>${it.value}" }
                    val labelLines = labels.entries
                        .filter { it.value.isNotBlank() }
                        .joinToString("\n") { "${it.key}==>${it.value}" }
                    ModConfigRepo.write(moduleId, "rows.txt", valueLines)
                    ModConfigRepo.write(moduleId, "labels.txt", labelLines)
                    ModConfigRepo.write(moduleId, "device_name.txt", values["设备名称"].orEmpty())
                    ModConfigRepo.setIqooHidden(hideLogo)
                    values["型号名称"]?.takeIf { it.isNotBlank() }?.let { ModConfigRepo.setModelName(it) }
                    if (hideLogo) {
                        ModConfigRepo.write(moduleId, "hide_logo.on", "1")
                    } else {
                        ModConfigRepo.delete(moduleId, "hide_logo.on")
                    }
                    status = "已应用，设置会自动重启"
                }
            },
            resetText = "恢复原样",
            onReset = {
                values.clear()
                labels.clear()
                hideLogo = false
                UiPrefs.put(moduleId, "hide_logo", false)
                scope.launch {
                    ModConfigRepo.delete(moduleId, "rows.txt")
                    ModConfigRepo.delete(moduleId, "labels.txt")
                    ModConfigRepo.delete(moduleId, "device_name.txt")
                    ModConfigRepo.delete(moduleId, "hide_logo.on")
                    ModConfigRepo.restoreModelName()
                    ModConfigRepo.setIqooHidden(false)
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
    var spread by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "spread", 0f)) }
    var status by remember { mutableStateOf("") }

    val pickerA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveCroppedImage(moduleId, uri, "card_a.png", 1440f, 810f, fadePercent = 0)) "卡片 A 已选择（已裁切）" else "保存失败"
            reloadA()
        }
    }
    val pickerB = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveCroppedImage(moduleId, uri, "card_b.png", 1242f, 780f)) "卡片 B 已选择（已裁切）" else "保存失败"
            reloadB()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("两处都能单独换，应用后重进对应页面查看")
        modHeader("卡片 A · 关于本机顶部图")
        modPreview(cardA, 1440f / 810f)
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
        modPreview(cardB, 1242f / 780f)
        modActionRow("选择图片", "1242×780 圆角裁切", { pickerB.launch("image/*") })
        modActionRow("恢复原图", "删除自定义升级卡片", {
            scope.launch { ModConfigRepo.delete(moduleId, "card_b.png"); reloadB() }
        })

        modApplyBar(
            restartPackages = listOf("com.android.settings", "com.bbk.updater"),
            onApply = { status = "已应用，目标应用会自动重启" },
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
            status = if (ModConfigRepo.saveCroppedImage(moduleId, uri, "bg.png", 1f, 1f, 1080)) "已选择（已裁切）" else "保存失败"
            reload()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("支付时那个液态小弹窗的背景图")
        modPreview(bitmap, 1f, cornerRadius = (8 * radius).dp)
        modActionRow("选择图片", "选一张图作为指纹验证弹窗背景", { picker.launch("image/*") })
        modChoiceRow("圆角", listOf("直角", "小圆角", "中圆角", "大圆角"), radius) {
            radius = it
            UiPrefs.put(moduleId, "radius", it)
        }
        modApplyBar(
            restartPackages = listOf("com.android.systemui"),
            onApply = {
                scope.launch { ModConfigRepo.write(moduleId, "radius.txt", radius.toString()) }
                status = "已应用，SystemUI 会自动重启"
            },
            onReset = {
                radius = 1
                UiPrefs.put(moduleId, "radius", 1)
                scope.launch { ModConfigRepo.write(moduleId, "radius.txt", "1") }
                status = "已恢复默认"
            },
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

        var useCropped by remember { mutableStateOf(UiPrefs.bool(moduleId, "use_cropped_keypad", true)) }
        modSwitchRow(
            title = "默认使用裁剪后的拨号键区图片",
            summary = "关闭后使用原图，不做裁切",
            checked = useCropped,
        ) {
            useCropped = it
            UiPrefs.put(moduleId, "use_cropped_keypad", it)
        }
        modHeader("拨号键区")
        modPreview(keypad, 0.9f, alpha = alpha / 100f, cornerRadius = (8 * radius).dp)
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
        modPreview(bottom, 3f)
        modActionRow("选择图片", "电话 1 / 电话 2 按钮下的那块白板", { pickerBottom.launch("image/*") })

        modActionRow("恢复默认图片", "删除键区与底部自定义图", {
            scope.launch {
                ModConfigRepo.delete(moduleId, "keypad.png")
                ModConfigRepo.delete(moduleId, "bottom.png")
                reloadKeypad()
                reloadBottom()
                status = "已恢复默认图片"
            }
        })

        modApplyBar(
            restartPackages = listOf("com.android.contacts", "com.android.phone"),
            onApply = {
                scope.launch { ModConfigRepo.write(moduleId, "radius.txt", radius.toString()) }
                status = "已应用，电话会自动重启"
            },
            onReset = {
                scope.launch { ModConfigRepo.write(moduleId, "radius.txt", "0") }
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 超级卡包底图

private val cardSlots = listOf("支付卡", "相机包")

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
            modPreview(bitmap, 1152f / 1864f)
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
            restartPackages = listOf("com.android.systemui"),
            onApply = { status = "已应用，SystemUI 会自动重启" },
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
            status = if (ModConfigRepo.saveCroppedImage(moduleId, uri, "left.png", 6f, 10f)) "左侧已选图（已裁切）" else "保存失败"
            reloadLeft()
        }
    }
    val pickRight = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveCroppedImage(moduleId, uri, "right.png", 6f, 10f)) "右侧已选图（已裁切）" else "保存失败"
            reloadRight()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modHeader("左侧")
        modPreview(left, 0.6f, alpha = leftAlpha / 100f)
        modActionRow("选择左侧图片", "", { pickLeft.launch("image/*") })
        modActionRow("删除左侧图片", "", {
            scope.launch { ModConfigRepo.delete(moduleId, "left.png"); reloadLeft(); status = "已删除左侧图片" }
        })
        modSliderRow(
            title = "左侧透明度",
            summary = "${leftAlpha.toInt()}%",
            value = leftAlpha,
            range = 0f..100f,
            onValueChange = { leftAlpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "left_alpha", leftAlpha) },
        )

        modHeader("右侧")
        modPreview(right, 0.6f, alpha = rightAlpha / 100f)
        modActionRow("选择右侧图片", "", { pickRight.launch("image/*") })
        modActionRow("删除右侧图片", "", {
            scope.launch { ModConfigRepo.delete(moduleId, "right.png"); reloadRight(); status = "已删除右侧图片" }
        })
        modSliderRow(
            title = "右侧透明度",
            summary = "${rightAlpha.toInt()}%",
            value = rightAlpha,
            range = 0f..100f,
            onValueChange = { rightAlpha = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "right_alpha", rightAlpha) },
        )

        modApplyBar(
            restartPackages = listOf("com.vivo.gamecube"),
            onApply = { status = "已应用，游戏魔盒会自动重启" },
            onReset = { status = "已恢复默认" },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

@Composable
private fun framePreview(label: String, alpha: Float) {
    Card(modifier = Modifier.alpha(alpha.coerceIn(0f, 1f))) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, fontSize = 13.sp)
            Text("点击卡片区域", fontSize = 12.sp)
        }
    }
}

private val statusPresets = listOf(
    "已开启", "已关闭", "已连接", "未连接", "已配对", "未配对",
    "已启用", "已停用", "已保存", "未设置",
)

@Composable
fun StatusTextPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    val values = remember { mutableStateMapOf<String, String>() }
    var editingKey by remember { mutableStateOf<String?>(null) }
    var editValue by remember { mutableStateOf("") }

    LaunchedEffect(moduleId) {
        values.clear()
        ModConfigRepo.read(moduleId, "texts.txt").lineSequence().forEach { line ->
            val i = line.indexOf("==>")
            if (i > 0) values[line.substring(0, i).trim()] = line.substring(i + 3).trim()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        modNote("把状态类小字统一改成同一个值，例如全部改成「已开启」")

        modHeader("常用状态")
        statusPresets.forEach { preset ->
            modActionRow(
                title = preset,
                summary = values[preset]?.let { "→ $it" } ?: "未修改",
                onClick = {
                    editingKey = preset
                    editValue = values[preset].orEmpty()
                },
            )
        }

        modActionRow("自定义条目", "输入任意状态原文 → 新文字", {
            editingKey = ""
            editValue = ""
        })

        modApplyBar(
            onApply = {
                scope.launch {
                    val lines = values.entries
                        .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                        .joinToString("\n") { "${it.key}==>${it.value}" }
                    ModConfigRepo.write(moduleId, "texts.txt", lines)
                    status = "已应用，设置会自动重启"
                }
            },
            resetText = "全部恢复",
            onReset = {
                values.clear()
                scope.launch { ModConfigRepo.write(moduleId, "texts.txt", "") }
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }

    editingKey?.let { key ->
        AlertDialog(
            onDismissRequest = { editingKey = null },
            title = { Text(if (key.isBlank()) "自定义条目" else "修改「$key」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { editingKey = it },
                        label = { Text("原文") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        label = { Text("改成（留空=不改）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val k = key.trim()
                    if (k.isNotEmpty() && editValue.isNotBlank()) values[k] = editValue.trim()
                    editingKey = null
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { editingKey = null }) { Text("取消") } },
        )
    }
}
