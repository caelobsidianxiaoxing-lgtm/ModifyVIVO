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
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.luminance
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
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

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

/**
 * 改名用的编辑弹窗（基础一级菜单文字 / 修改右侧小字 共用）。
 *
 * - Miuix 风格：用 Miuix 自己的 OverlayDialog，底色就是软件的弹窗底色（不是死白）
 * - Material 风格：AlertDialog，底色取页面的 surfaceContainer
 * - 原文只作为上面一行小字显示，不能改；需要新增条目时才出现原文输入框
 */
@Composable
private fun modEditDialog(
    title: String,
    fixedOrigin: String?,
    originField: Boolean,
    origin: String,
    value: String,
    onOriginChange: (String) -> Unit,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        OverlayDialog(
            show = true,
            onDismissRequest = onDismiss,
            content = {
                // 用 Miuix 自己的 Text：Material 的 Text 在 Miuix 主题下拿不到颜色，深色模式会变黑字
                MiuixText(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 20.dp, bottom = 8.dp),
                )
                if (fixedOrigin != null) {
                    MiuixText(
                        text = "原文：$fixedOrigin",
                        fontSize = 12.sp,
                        color = colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 2.dp),
                    )
                }
                if (originField) {
                    MiuixTextField(
                        value = origin,
                        onValueChange = onOriginChange,
                        label = "原文（准确文本）",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                MiuixTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = "改成（留空=不改）",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MiuixTextButton(
                        text = "取消",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    MiuixTextButton(
                        text = "确定",
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (fixedOrigin != null) {
                        Text(
                            text = "原文：$fixedOrigin",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (originField) {
                        OutlinedTextField(
                            value = origin,
                            onValueChange = onOriginChange,
                            label = { Text("原文（准确文本）") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = value,
                        onValueChange = onValueChange,
                        label = { Text("改成（留空=不改）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirm) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("取消") }
            },
        )
    }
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
    /** 背景不透明度：100 = 不透明，0 = 完全透明（写 window_alpha.txt） */
    var winAlpha by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "win_alpha", 100f)) }
    var level2 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level2", 30f)) }

    // 预览实时套用：裁切比例跟真机屏幕一致（和「应用」时写出的 bg.png 同一个比例），
    // 效果 + 纵向位置 + 整体透明度都直接作用在这张预览上。
    val metrics = ksuApp.resources.displayMetrics
    val screenW = metrics.widthPixels.coerceAtLeast(1)
    val screenH = metrics.heightPixels.coerceAtLeast(1)
    val previewAspect = screenW.toFloat() / screenH.toFloat()
    val preview = remember(base, mode, offset, alpha, screenW, screenH) {
        base?.let {
            ImageProcessor.process(it, screenW / 2, screenH / 2, offset, mode, alpha.toInt())
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveSource(moduleId, uri)) "已选择，效果会实时预览" else "图片保存失败"
            reloadSource()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val hasImage = base != null

        if (hasImage) {
            modHeader("预览")
            // 预览的透明度跟着「背景不透明度」走，拖动就能看到变化
            modPreview(preview, previewAspect, alpha = (winAlpha / 100f).coerceIn(0f, 1f))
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

            // ① 真正决定「背景透不透」的滑条：写 window_alpha.txt（0-255）
            modSliderRow(
                title = "背景不透明度",
                summary = if (winAlpha >= 99.5f) {
                    "100%（完全不透明）"
                } else {
                    "${winAlpha.toInt()}%（越低背景越淡，字越清楚）"
                },
                value = winAlpha,
                range = 0f..100f,
                onValueChange = { winAlpha = it },
                onValueChangeFinished = { UiPrefs.put(moduleId, "win_alpha", winAlpha) },
            )

            // ② 图片自身的透明度，只有选「整体透明」效果时才出现
            if (mode == 2) {
                modSliderRow(
                    title = "图片整体透明",
                    summary = "${alpha.toInt()}%",
                    value = alpha,
                    range = 0f..100f,
                    onValueChange = { alpha = it },
                    onValueChangeFinished = { UiPrefs.put(moduleId, "alpha", alpha) },
                )
            }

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
        val RANGE_KEYS = listOf(
            "settings_home", "settings_sub", "updater",
            "dialer", "contacts", "sms_list", "sms_chat", "more_apps",
        )
        val ranges = remember {
            mutableStateMapOf<String, Boolean>().apply {
                RANGE_KEYS.forEach { put(it, UiPrefs.bool(moduleId, it, true)) }
            }
        }
        listOf(
            "settings_home" to "设置首页",
            "settings_sub" to "设置二级 / 三级页面",
            "updater" to "系统升级页",
            "dialer" to "拨号界面（含底部拨号栏）",
            "contacts" to "联系人全部界面",
            "sms_list" to "短信列表",
            "sms_chat" to "短信会话（含底部输入栏）",
            "more_apps" to "更多系统应用",
        ).forEach { (key, label) ->
            modSwitchRow(label, "应用后该界面使用同一张背景", ranges[key] ?: true) {
                ranges[key] = it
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
                        // 背景不透明度：这才是真正让背景变透的那个值（0-255）
                        ok = ModConfigRepo.write(
                            moduleId, "window_alpha.txt",
                            (winAlpha.coerceIn(0f, 100f) * 255f / 100f).toInt().toString(),
                        ) && ok
                        ModConfigRepo.write(moduleId, "click_alpha.txt", "${level1.toInt()}\n${level2.toInt()}")
                        // 覆盖范围写到目标进程能读的文件，否则开关不生效
                        ModConfigRepo.write(
                            moduleId, "ranges.txt",
                            RANGE_KEYS.filter { key -> ranges[key] == true }.joinToString("\n"),
                        )
                        status = if (ok) "已应用（需要重启目标应用）" else "应用失败（检查 root）"
                    }
                }
            },
            onReset = {
                mode = 0; offset = 0.5f; alpha = 0f; level1 = 30f; level2 = 30f; winAlpha = 100f
                UiPrefs.put(moduleId, "mode", 0)
                UiPrefs.put(moduleId, "offset", 0.5f)
                UiPrefs.put(moduleId, "alpha", 0f)
                UiPrefs.put(moduleId, "level1", 30f)
                UiPrefs.put(moduleId, "level2", 30f)
                UiPrefs.put(moduleId, "win_alpha", 100f)
                scope.launch {
                    // 「恢复默认」只把**参数**写回默认，不删背景图。
                    // 以前这里连 bg.png / ranges.txt / window_alpha.txt 一起删，
                    // 结果重置完整个模块看起来「什么都没了」（用户真机上真踩到了）。
                    ModConfigRepo.delete(moduleId, "src.png")
                    ModConfigRepo.write(moduleId, "alpha.txt", "0")
                    ModConfigRepo.write(moduleId, "window_alpha.txt", "255")
                    ModConfigRepo.write(moduleId, "click_alpha.txt", "30\n30")
                    ModConfigRepo.write(
                        moduleId, "ranges.txt",
                        listOf(
                            "settings_home", "settings_sub", "updater", "dialer",
                            "contacts", "sms_list", "sms_chat", "more_apps",
                        ).joinToString("\n"),
                    )
                    reloadSource()
                }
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modHeader("账号区")
        modNote("顶部两行文字 · 左边头像（自动裁圆）")
        // 头像入口放右侧
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            modAvatarPreview(avatar)
        }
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
    val summaryOverrides = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(moduleId) {
        overrides.clear()
        UiPrefs.str(moduleId, "menu_map").lineSequence().forEach { line ->
            val idx = line.indexOf("==>")
            if (idx > 0) overrides[line.substring(0, idx)] = line.substring(idx + 3)
        }
        summaryOverrides.clear()
        UiPrefs.str(moduleId, "summary_map").lineSequence().forEach { line ->
            val idx = line.indexOf("==>")
            if (idx > 0) summaryOverrides[line.substring(0, idx)] = line.substring(idx + 3)
        }
    }

    var editingKey by remember { mutableStateOf<String?>(null) }
    var editOrigin by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }
    var editSummary by remember { mutableStateOf("") }
    var originLocked by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                val currentSummary = summaryOverrides[original].orEmpty()
                modActionRow(
                    title = original,
                    summary = buildString {
                        append(if (current.isNotEmpty()) "→ $current" else "未修改")
                        if (current.isEmpty() && note.isNotEmpty()) append("（$note）")
                    },
                    onClick = {
                        // 默认条目：原文固定，不许改（原来这里没锁，才让你又填一遍「飞行模式」）
                        editingKey = original
                        editOrigin = original
                        editValue = current
                        editSummary = currentSummary
                        originLocked = true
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
                    editSummary = summaryOverrides[origin].orEmpty()
                    originLocked = true
                },
            )
        }
        modActionRow("添加一条", "输入准确文本 → 替换内容", {
            editingKey = ""
            editOrigin = ""
            editValue = ""
            editSummary = ""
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
                UiPrefs.put(
                    moduleId,
                    "summary_map",
                    summaryOverrides.entries.joinToString("\n") { "${it.key}==>${it.value}" },
                )
                UiPrefs.put(moduleId, "top_title", topTitle)
                UiPrefs.put(moduleId, "search_hint", searchHint)
                UiPrefs.put(moduleId, "text_opacity", opacity)
                scope.launch {
                    ModConfigRepo.write(moduleId, "texts.txt", lines.joinToString("\n"))
                    ModConfigRepo.write(
                        moduleId, "row_summary.txt",
                        summaryOverrides.entries.joinToString("\n") { "${it.key}==>${it.value}" },
                    )
                    ModConfigRepo.write(moduleId, "text_alpha.txt", opacity.toInt().toString())
                }
                status = "已应用：重启设置后生效"
            },
            onReset = {
                overrides.clear()
                summaryOverrides.clear()
                topTitle = "设置"
                searchHint = "搜索设置项"
                opacity = 100f
                UiPrefs.put(moduleId, "menu_map", "")
                UiPrefs.put(moduleId, "summary_map", "")
                UiPrefs.put(moduleId, "top_title", "设置")
                UiPrefs.put(moduleId, "search_hint", "搜索设置项")
                UiPrefs.put(moduleId, "text_opacity", 100f)
                scope.launch {
                    ModConfigRepo.write(moduleId, "texts.txt", "")
                    ModConfigRepo.write(moduleId, "row_summary.txt", "")
                    ModConfigRepo.write(moduleId, "text_alpha.txt", "100")
                }
                status = "已全部恢复"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }

    editingKey?.let { key ->
        modEditDialog(
            title = if (key.isBlank()) "添加条目" else "修改「$key」",
            fixedOrigin = if (originLocked) editOrigin else null,
            originField = !originLocked,
            origin = editOrigin,
            value = editValue,
            onOriginChange = { editOrigin = it },
            onValueChange = { editValue = it },
            onConfirm = {
                val origin = editOrigin.trim()
                if (origin.isNotEmpty()) {
                    if (editValue.isBlank()) overrides.remove(origin)
                    else overrides[origin] = editValue.trim()
                }
                editingKey = null
            },
            onDismiss = { editingKey = null },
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
    var cropEnabled by remember { mutableStateOf(UiPrefs.bool(moduleId, "crop", true)) }
    var status by remember { mutableStateOf("") }

    val pickerA = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val okA = if (cropEnabled) {
                // 蔓延不再烘焙进 png：改成运行期按 spread.txt 画，避免叠加两次
                // 真机卡片 A（vv_origin_ocean_card_view）实测约 1241×725 ≈ 1.71:1，
                // 以前按 1242×1166（1.066）裁，宽度对、高度多裁了一大截 → 看着就是「裁剪不对」。
                ModConfigRepo.saveCroppedImage(moduleId, uri, "card_a.png", 1242f, 726f, spreadPercent = 0)
            } else {
                ModConfigRepo.saveImageAs(moduleId, uri, "card_a.png")
            }
            ModConfigRepo.write(moduleId, "spread.txt", spread.toInt().toString())
            status = if (okA) "卡片 A 已选择" else "保存失败"
            reloadA()
        }
    }
    val pickerB = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val okB = if (cropEnabled) {
                ModConfigRepo.saveCroppedImage(moduleId, uri, "card_b.png", 1242f, 1860f, spreadPercent = 0)
            } else {
                ModConfigRepo.saveImageAs(moduleId, uri, "card_b.png")
            }
            status = if (okB) "卡片 B 已选择" else "保存失败"
            reloadB()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("两处都能单独换，应用后重进对应页面查看")
        modSwitchRow(
            title = "启用裁剪",
            summary = "关闭后使用原图，不按卡片比例裁切",
            checked = cropEnabled,
        ) {
            cropEnabled = it
            UiPrefs.put(moduleId, "crop", it)
        }
        modHeader("卡片 A · 关于本机顶部图")
        modPreview(cardA, 1242f / 726f)
        modActionRow("选择图片", "按 1242×726 居中裁切（真机卡片 A 实际比例 1.71:1）", { pickerA.launch("image/*") })
        modSliderRow(
            title = "蔓延浓度",
            summary = "${spread.toInt()}%",
            value = spread,
            range = 0f..100f,
            onValueChange = { spread = it },
            onValueChangeFinished = {
                UiPrefs.put(moduleId, "spread", spread)
                // 运行期按这个值画，改完重进「关于手机」页即可看到，不用重选图片
                scope.launch {
                    ModConfigRepo.write(moduleId, "spread.txt", spread.toInt().toString())
                }
            },
        )
        modActionRow("恢复原图", "删除自定义顶部图", {
            scope.launch { ModConfigRepo.delete(moduleId, "card_a.png"); reloadA() }
        })

        modHeader("卡片 B · 系统升级页大卡片")
        modPreview(cardB, 1242f / 1860f)
        modActionRow("选择图片", "按 1242×1860 竖向裁切（贴合升级页大卡片）", { pickerB.launch("image/*") })
        modActionRow("恢复原图", "删除自定义升级卡片", {
            scope.launch { ModConfigRepo.delete(moduleId, "card_b.png"); reloadB() }
        })

        modApplyBar(
            restartPackages = listOf("com.android.settings", "com.bbk.updater"),
            onApply = {
                scope.launch {
                    ModConfigRepo.write(moduleId, "spread.txt", spread.toInt().toString())
                }
                status = "已应用，目标应用会自动重启"
            },
            onReset = {
                // 只重置参数，**不删用户选的图**（以前连 card_a/card_b 一起删，
                // 用户以为"恢复默认"只是复位滑块，结果图没了）
                scope.launch {
                    ModConfigRepo.write(moduleId, "spread.txt", "0")
                }
                spread = 0f
                UiPrefs.put(moduleId, "spread", 0f)
                reloadA()
                reloadB()
                status = "已恢复默认参数（自定义图保留，可用「恢复原图」单独删）"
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                scope.launch {
                    // 只复位圆角，不删指纹背景图
                    ModConfigRepo.write(moduleId, "radius.txt", "1")
                }
                reload()
                status = "已恢复默认参数（背景图保留）"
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
    var radius by remember { mutableIntStateOf(UiPrefs.int(moduleId, "radius", 2)) }
    var status by remember { mutableStateOf("") }

    // 一张图自动裁成键区 + 底部，不再让用户分开选
    val pickerAll = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveDialpadCombined(moduleId, uri)) {
                "已自动裁切：键区 + 底部底图已生成"
            } else {
                "保存失败"
            }
            reloadKeypad()
            reloadBottom()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("选一张图，自动按 1440×1170 裁切，上半给键区、下半给底部，两块自然衔接")

        modHeader("整块底图")
        modPreview(rememberImage(moduleId, "bg.png").first, 1440f / 1170f)
        modPreview(keypad, 0.9f, cornerRadius = (8 * radius).dp)
        modActionRow("选择图片", "自动裁成键区 + 底部两块", { pickerAll.launch("image/*") })

        modHeader("底部预览")
        modPreview(bottom, 3f)

        modHeader("圆角")
        modChoiceRow("圆角", listOf("直角", "小圆角", "中圆角", "大圆角"), radius) {
            radius = it
            UiPrefs.put(moduleId, "radius", it)
        }

        modActionRow("恢复默认图片", "删除键区与底部自定义图", {
            scope.launch {
                ModConfigRepo.delete(moduleId, "keypad.png")
                ModConfigRepo.delete(moduleId, "bottom.png")
                ModConfigRepo.delete(moduleId, "bg.png")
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
                scope.launch {
                    // 只复位圆角；键区/底部/背景图保留（要删请用上面的「恢复原图」）
                    ModConfigRepo.write(moduleId, "radius.txt", "0")
                }
                status = "圆角已重置（底图保留）"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 超级卡包底图


@Composable
fun SuperCardPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }

    val (panel, reloadPanel) = rememberImage(moduleId, "bg.png")
    val (payCard, reloadPay) = rememberImage(moduleId, "bg_paycard.png")
    val (cameraCard, reloadCamera) = rememberImage(moduleId, "bg_camera_card.png")
    val (memoryCard, reloadMemory) = rememberImage(moduleId, "bg_memory_card.png")

    val pickPanel = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bg.png")) "面板背景已选图" else "保存失败"
            reloadPanel()
        }
    }
    val pickPay = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bg_paycard.png")) "支付卡底图已选图" else "保存失败"
            reloadPay()
        }
    }
    val pickCamera = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bg_camera_card.png")) "相机卡底图已选图" else "保存失败"
            reloadCamera()
        }
    }
    val pickMemory = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            status = if (ModConfigRepo.saveImageAs(moduleId, uri, "bg_memory_card.png")) "记忆卡底图已选图" else "保存失败"
            reloadMemory()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("桌面右下角划出卡包查看效果；记忆卡只在卡包管理页显示，不在这里改")

        modHeader("卡包面板背景")
        modPreview(panel, 0.6f)
        modActionRow(if (panel == null) "默认 · 点这里换图" else "已自定义 · 点这里换图", "整个卡包面板的底图", {
            pickPanel.launch("image/*")
        })
        modActionRow("恢复默认", "删除面板底图", {
            scope.launch { ModConfigRepo.delete(moduleId, "bg.png"); reloadPanel() }
        })

        modHeader("支付卡底图")
        modPreview(payCard, 1152f / 1864f)
        modActionRow(if (payCard == null) "默认 · 点这里换图" else "已自定义 · 点这里换图", "划出卡包后看到的支付卡", {
            pickPay.launch("image/*")
        })
        modActionRow("恢复默认", "删除支付卡底图", {
            scope.launch { ModConfigRepo.delete(moduleId, "bg_paycard.png"); reloadPay() }
        })

        modHeader("相机卡底图")
        modPreview(cameraCard, 1152f / 1864f)
        modActionRow(if (cameraCard == null) "默认 · 点这里换图" else "已自定义 · 点这里换图", "卡包里的相机快捷卡", {
            pickCamera.launch("image/*")
        })
        modActionRow("恢复默认", "删除相机卡底图", {
            scope.launch { ModConfigRepo.delete(moduleId, "bg_camera_card.png"); reloadCamera() }
        })

        modHeader("小V记忆卡底图")
        modPreview(memoryCard, 1152f / 1864f)
        modActionRow(if (memoryCard == null) "默认 · 点这里换图" else "已自定义 · 点这里换图", "卡包管理页里的记忆卡", {
            pickMemory.launch("image/*")
        })
        modActionRow("恢复默认", "删除记忆卡底图", {
            scope.launch { ModConfigRepo.delete(moduleId, "bg_memory_card.png"); reloadMemory() }
        })

        modApplyBar(
            applyText = "应用并重启卡包",
            resetText = "恢复全部默认",
            restartPackages = listOf("com.vivo.card", "com.vivo.upslide", "com.vivo.cardstore"),
            onApply = { status = "已应用，卡包进程会自动重启" },
            onReset = {
                // 不再删用户选的卡面图；只提示去各自的「恢复默认」单独删
                reloadPanel()
                reloadPay()
                reloadCamera()
                reloadMemory()
                status = "卡面图已保留；需要删某一张请用那一项的「恢复默认」"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}
// ---------------------------------------------------------------- 点击框透明度

@Composable
fun ClickAlphaPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var level1 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level1", 30f)) }
    var level2 by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "level2", 30f)) }
    var status by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            restartPackages = listOf("com.android.settings", "com.android.mms",
                "com.android.contacts", "com.android.phone"),
            onApply = {
                scope.launch {
                    ModConfigRepo.write(
                        "background", "click_alpha.txt",
                        "${level1.toInt()}\n${level2.toInt()}",
                    )
                }
                status = "已保存，目标应用会自动重启"
            },
            onReset = {
                level1 = 30f; level2 = 30f
                UiPrefs.put(moduleId, "level1", 30f)
                UiPrefs.put(moduleId, "level2", 30f)
                scope.launch {
                    ModConfigRepo.write("background", "click_alpha.txt", "30\n30")
                }
                status = "已恢复默认"
            },
        )
        if (status.isNotEmpty()) modNote(status)
    }
}

// ---------------------------------------------------------------- 游戏侧边栏

/**
 * 游戏侧边栏：按用户要求先回到「待开发」。
 * 原来的实现保留在下方的 Legacy 函数里，等要做时把这里换回去即可。
 */
@Composable
fun GameSidebarPageContent(moduleId: String) {
    ComingSoonPage(
        title = "游戏侧边栏",
        subtitle = "侧边栏背景与图标将在这里配置",
    )
}

@Composable
private fun GameSidebarPageContentLegacy(moduleId: String) {
    val scope = rememberCoroutineScope()
    val (left, reloadLeft) = rememberImage(moduleId, "left.png")
    val (right, reloadRight) = rememberImage(moduleId, "right.png")
    val (whole, reloadWhole) = rememberImage(moduleId, "bg.png")
    var invert by remember { mutableStateOf(UiPrefs.bool(moduleId, "invert", false)) }
    var status by remember { mutableStateOf("") }

    val pickerLeft = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val ok = ModConfigRepo.savePanelImage(moduleId, uri, "left.png", invertColors = invert)
            status = if (ok) "左侧面板图已保存" else "保存失败（检查 root）"
            reloadLeft()
        }
    }
    val pickerRight = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val ok = ModConfigRepo.savePanelImage(moduleId, uri, "right.png", invertColors = invert)
            status = if (ok) "右侧面板图已保存" else "保存失败（检查 root）"
            reloadRight()
        }
    }
    val pickerWhole = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val ok = ModConfigRepo.savePanelImage(moduleId, uri, "bg.png", invertColors = invert)
            status = if (ok) "通用面板图已保存" else "保存失败（检查 root）"
            reloadWhole()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("侧边栏是悬浮面板：从左边滑出用 left.png，从右边滑出用 right.png，都没配时用 bg.png。改完重开游戏生效。")
        modSwitchRow(
            title = "反色（颜色反转）",
            summary = "面板本来是黑的、素材也是黑的看不清时打开它，保存时把颜色反过来",
            checked = invert,
        ) {
            invert = it
            UiPrefs.put(moduleId, "invert", it)
        }

        modHeader("左侧滑出的面板")
        // 浅灰底预览：黑底素材在深色主题里贴在黑底上根本看不见
        modPreviewOnLight(left, 0.7f)
        modActionRow("选择图片", "不裁比例，最长边压到 1600", { pickerLeft.launch("image/*") })
        if (left != null) {
            modActionRow("清除", "恢复默认左侧面板", {
                scope.launch { ModConfigRepo.delete(moduleId, "left.png"); reloadLeft() }
            })
        }

        modHeader("右侧滑出的面板")
        modPreviewOnLight(right, 0.7f)
        modActionRow("选择图片", "不裁比例，最长边压到 1600", { pickerRight.launch("image/*") })
        if (right != null) {
            modActionRow("清除", "恢复默认右侧面板", {
                scope.launch { ModConfigRepo.delete(moduleId, "right.png"); reloadRight() }
            })
        }

        modHeader("两侧通用兜底")
        modPreviewOnLight(whole, 0.7f)
        modActionRow("选择图片", "left / right 都没配时用这张", { pickerWhole.launch("image/*") })
        if (whole != null) {
            modActionRow("清除", "恢复默认兜底图", {
                scope.launch { ModConfigRepo.delete(moduleId, "bg.png"); reloadWhole() }
            })
        }

        if (status.isNotEmpty()) modNote(status)

        modApplyBar(
            restartPackages = listOf("com.vivo.gamecube"),
            onApply = { status = "已应用，侧边栏进程会自动重启" },
            onReset = {
                scope.launch {
                    ModConfigRepo.delete(moduleId, "left.png")
                    ModConfigRepo.delete(moduleId, "right.png")
                    ModConfigRepo.delete(moduleId, "bg.png")
                }
                UiPrefs.put(moduleId, "invert", false)
                invert = false
                reloadLeft()
                reloadRight()
                reloadWhole()
                status = "已恢复默认"
            },
        )
    }
}

/**
 * 统一的“待开发”占位页。
 * 上方是发光四角星，下方是功能名与说明，末尾一枚“待开发”胶囊标签。
 */
@Composable
private fun ComingSoonPage(title: String, subtitle: String) {
    val scheme = MaterialTheme.colorScheme
    // 配色反转：深色主题用白色，浅色主题用黑色，避免出现紫色
    val isDark = scheme.background.luminance() < 0.5f
    val accent = if (isDark) androidx.compose.ui.graphics.Color.White
        else androidx.compose.ui.graphics.Color.Black

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 72.dp, bottom = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.material3.Icon(
            imageVector = Icons.Filled.AutoAwesome,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(92.dp).alpha(0.92f),
        )
        Text(
            text = title,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = subtitle,
            fontSize = 13.sp,
            color = scheme.onSurfaceVariant,
        )
        Text(
            text = "待开发",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = accent.copy(alpha = 0.72f),
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun framePreview(label: String, alpha: Float) {
    // 卡片是 Miuix 的 Card，文字也得用 Miuix 的 Text，否则深色模式下是黑字
    Card(modifier = Modifier.alpha(alpha.coerceIn(0f, 1f))) {
        Column(modifier = Modifier.padding(12.dp)) {
            MiuixText(text = label, fontSize = 13.sp, color = colorScheme.onSurface)
            MiuixText(
                text = "点击卡片区域",
                fontSize = 12.sp,
                color = colorScheme.onSurfaceVariantSummary,
            )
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        modEditDialog(
            title = if (key.isBlank()) "自定义条目" else "修改「$key」",
            fixedOrigin = if (key.isBlank()) null else key,
            originField = key.isBlank(),
            origin = key,
            value = editValue,
            onOriginChange = { editingKey = it },
            onValueChange = { editValue = it },
            onConfirm = {
                val k = key.trim()
                if (k.isNotEmpty() && editValue.isNotBlank()) values[k] = editValue.trim()
                editingKey = null
            },
            onDismiss = { editingKey = null },
        )
    }
}

// ---------------------------------------------------------------- 后台任务卡片

/**
 * 后台任务卡片（多任务）。
 *
 * 真机实现位置（反编译 com.eta.iosrecents 得到的类名，vivo QuickstepPlugin）：
 *   com.vivo.recents.views.TaskView / TaskHeaderView / TaskLabelView / TaskThumbnailView
 *   com.vivo.recents.util.TaskCornerRadius#getRadius        卡片圆角
 *   com.vivo.recents.recents.layoutalg.TaskStackLayoutAlgorithm   层叠
 *   字段 mCleanTaskContainer / mCleanTasksBtn                底部「清除全部」
 */
@Composable
fun RecentsPageContent(moduleId: String) {
    val scope = rememberCoroutineScope()
    var hideAppName by remember { mutableStateOf(UiPrefs.bool(moduleId, "hide_app_name", false)) }
    var hideLock by remember { mutableStateOf(UiPrefs.bool(moduleId, "hide_lock", false)) }
    var hideClear by remember { mutableStateOf(UiPrefs.bool(moduleId, "hide_clear", false)) }
    var bigCorner by remember { mutableStateOf(UiPrefs.bool(moduleId, "big_corner", false)) }
    var cornerDp by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "corner_dp", 28f)) }
    var flat by remember { mutableStateOf(UiPrefs.bool(moduleId, "flat", false)) }
    var headerClick by remember { mutableStateOf(UiPrefs.bool(moduleId, "header_click", false)) }
    var status by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("后台任务卡片：改完重新上滑一次后台生效，不用重启手机。")

        modSwitchRow(
            title = "隐藏应用名",
            summary = "去掉卡片上的应用名和名字旁的 ▽",
            checked = hideAppName,
        ) {
            hideAppName = it
            UiPrefs.put(moduleId, "hide_app_name", it)
        }

        modSwitchRow(
            title = "隐藏锁图标",
            summary = "去掉卡片上的小锁头",
            checked = hideLock,
        ) {
            hideLock = it
            UiPrefs.put(moduleId, "hide_lock", it)
        }

        modSwitchRow(
            title = "隐藏清除栏",
            summary = "去掉多任务底部的「清除全部 / ×」",
            checked = hideClear,
        ) {
            hideClear = it
            UiPrefs.put(moduleId, "hide_clear", it)
        }

        modSwitchRow(
            title = "卡片大圆角",
            summary = "圆角加大到 iOS 风格（hook TaskCornerRadius）",
            checked = bigCorner,
        ) {
            bigCorner = it
            UiPrefs.put(moduleId, "big_corner", it)
        }

        if (bigCorner) {
            modSliderRow(
                title = "圆角半径",
                summary = "${cornerDp.toInt()} dp",
                value = cornerDp,
                range = 8f..48f,
                onValueChange = { cornerDp = it },
                onValueChangeFinished = { UiPrefs.put(moduleId, "corner_dp", cornerDp) },
            )
        }

        modSwitchRow(
            title = "扁平层叠",
            summary = "邻卡同尺寸、不变暗、无阴影高度",
            checked = flat,
        ) {
            flat = it
            UiPrefs.put(moduleId, "flat", it)
        }

        modSwitchRow(
            title = "关卡片头点击",
            summary = "点图标/名字区不再弹锁定·分屏·小窗菜单，点卡片头直接进应用",
            checked = headerClick,
        ) {
            headerClick = it
            UiPrefs.put(moduleId, "header_click", it)
        }

        if (status.isNotEmpty()) modNote(status)

        modApplyBar(
            restartPackages = listOf("com.vivo.recents"),
            onApply = {
                scope.launch {
                    if (hideAppName) ModConfigRepo.write(moduleId, "hide_app_name.on", "1")
                    else ModConfigRepo.delete(moduleId, "hide_app_name.on")
                    if (hideLock) ModConfigRepo.write(moduleId, "hide_lock.on", "1")
                    else ModConfigRepo.delete(moduleId, "hide_lock.on")
                    if (hideClear) ModConfigRepo.write(moduleId, "hide_clear.on", "1")
                    else ModConfigRepo.delete(moduleId, "hide_clear.on")
                    if (flat) ModConfigRepo.write(moduleId, "flat.on", "1")
                    else ModConfigRepo.delete(moduleId, "flat.on")
                    if (headerClick) ModConfigRepo.write(moduleId, "header_click.on", "1")
                    else ModConfigRepo.delete(moduleId, "header_click.on")
                    ModConfigRepo.write(
                        moduleId, "corner_dp.txt",
                        if (bigCorner) cornerDp.toInt().toString() else "0",
                    )
                }
                status = "已应用：重新上滑后台生效"
            },
            onReset = {
                hideAppName = false; hideLock = false; hideClear = false
                bigCorner = false; flat = false; headerClick = false
                cornerDp = 28f
                listOf(
                    "hide_app_name", "hide_lock", "hide_clear",
                    "big_corner", "flat", "header_click",
                ).forEach {
                    UiPrefs.put(moduleId, it, false)
                }
                UiPrefs.put(moduleId, "corner_dp", 28f)
                scope.launch {
                    listOf(
                        "hide_app_name.on", "hide_lock.on", "hide_clear.on",
                        "flat.on", "header_click.on",
                    ).forEach {
                        ModConfigRepo.delete(moduleId, it)
                    }
                    ModConfigRepo.write(moduleId, "corner_dp.txt", "0")
                }
                status = "已恢复默认"
            },
        )
    }
}

// ---------------------------------------------------------------- 搜索坞（SearchDock）

/**
 * 搜索坞：多任务底部那条「搜索胶囊」。
 *
 * 选项照 SearchDock 1.1 的设置页：总开关 / 模糊 / 图标上方间距 / 面板颜色 /
 * 不透明度 / 搜索图标 / 搜索文字 / 重置设置。
 * 这一页只做界面，参数只存在本地（不改系统配置）。
 */
@Composable
fun SearchDockPageContent(moduleId: String) {
    var enabled by remember { mutableStateOf(UiPrefs.bool(moduleId, "enabled", true)) }
    var blur by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "blur", 0f)) }
    var gapDp by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "gap_dp", 6f)) }
    var panelColor by remember { mutableIntStateOf(UiPrefs.int(moduleId, "panel_color", 0)) }
    var opacity by remember { mutableFloatStateOf(UiPrefs.float(moduleId, "opacity", 40f)) }
    var iconStyle by remember { mutableIntStateOf(UiPrefs.int(moduleId, "icon_style", 1)) }
    var textStyle by remember { mutableIntStateOf(UiPrefs.int(moduleId, "text_style", 0)) }
    var customText by remember { mutableStateOf(UiPrefs.str(moduleId, "text_custom", "")) }
    var status by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        modNote("搜索坞：改完重新上滑一次后台生效，不用重启手机。")

        modSwitchRow(
            title = "SearchDock",
            summary = "在多任务底部显示搜索坞",
            checked = enabled,
        ) {
            enabled = it
            UiPrefs.put(moduleId, "enabled", it)
        }

        modHeader("外观")
        modSliderRow(
            title = "模糊",
            summary = "${blur.toInt()}%",
            value = blur,
            range = 0f..100f,
            onValueChange = { blur = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "blur", blur) },
        )
        modSliderRow(
            title = "图标上方间距",
            summary = "${gapDp.toInt()} dp",
            value = gapDp,
            range = 0f..24f,
            onValueChange = { gapDp = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "gap_dp", gapDp) },
        )
        modChoiceRow(
            title = "面板颜色",
            options = listOf("跟随系统", "自定义"),
            selected = panelColor,
            summary = "跟随系统就跟桌面主题一致；自定义可以自己指定面板颜色",
        ) {
            panelColor = it
            UiPrefs.put(moduleId, "panel_color", it)
        }
        modSliderRow(
            title = "不透明度",
            summary = "${opacity.toInt()}%",
            value = opacity,
            range = 0f..100f,
            onValueChange = { opacity = it },
            onValueChangeFinished = { UiPrefs.put(moduleId, "opacity", opacity) },
        )
        modChoiceRow(
            title = "搜索图标",
            options = listOf("标准图标", "浏览器图标"),
            selected = iconStyle,
            summary = "标准图标是放大镜；浏览器图标用浏览器的 logo",
        ) {
            iconStyle = it
            UiPrefs.put(moduleId, "icon_style", it)
        }
        modChoiceRow(
            title = "搜索文字",
            options = listOf("搜索", "天气", "自定义文字"),
            selected = textStyle,
            summary = "搜索坞上显示的文字，选「自定义文字」可以自己填",
        ) {
            textStyle = it
            UiPrefs.put(moduleId, "text_style", it)
        }

        if (textStyle == 2) {
            modTextFieldRow("自定义文字", customText, "例如：搜索") {
                customText = it
                UiPrefs.put(moduleId, "text_custom", it)
            }
        }

        if (status.isNotEmpty()) modNote(status)

        modApplyBar(
            applyText = "保存",
            resetText = "重置设置",
            restartPackages = listOf("com.bbk.launcher2"),
            onApply = { status = "已保存（本页只做界面，不接实际功能）" },
            onReset = {
                enabled = true
                blur = 0f
                gapDp = 6f
                panelColor = 0
                opacity = 40f
                iconStyle = 1
                textStyle = 0
                customText = ""
                UiPrefs.put(moduleId, "enabled", true)
                UiPrefs.put(moduleId, "blur", 0f)
                UiPrefs.put(moduleId, "gap_dp", 6f)
                UiPrefs.put(moduleId, "panel_color", 0)
                UiPrefs.put(moduleId, "opacity", 40f)
                UiPrefs.put(moduleId, "icon_style", 1)
                UiPrefs.put(moduleId, "text_style", 0)
                UiPrefs.put(moduleId, "text_custom", "")
                status = "已重置为默认值"
            },
        )
    }
}