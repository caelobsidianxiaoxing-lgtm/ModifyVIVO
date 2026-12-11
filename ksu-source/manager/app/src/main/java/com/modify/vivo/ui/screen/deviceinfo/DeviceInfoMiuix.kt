package com.modify.vivo.ui.screen.deviceinfo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.device.DeviceStore
import com.modify.vivo.ui.navigation3.LocalNavigator
import com.modify.vivo.ui.theme.LocalEnableBlur
import com.modify.vivo.ui.util.BlurredBar
import com.modify.vivo.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 模块 → 关于本机信息（Miuix 版）：编辑「设置 → 关于手机」上的文字、图标与问号气泡 */
@Composable
fun DeviceInfoMiuix(state: DeviceInfoState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.pick(uri)
    }
    val openPicker: () -> Unit = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = barColor,
                    title = "关于本机信息",
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回",
                                tint = colorScheme.onBackground,
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        popupHost = { },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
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
                        modifier = Modifier.padding(top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IntroCardMiuix(state)
                        ModelCardMiuix(state)

                        SmallTitle(text = "参数行")
                        DeviceStore.INFO_ROWS.forEach { spec -> TextRowCardMiuix(spec, state) }

                        SmallTitle(text = "二级入口")
                        DeviceStore.ENTRY_ROWS.forEach { spec -> TextRowCardMiuix(spec, state) }

                        TipsCardMiuix(state)
                        AndroidCardMiuix(state, openPicker)
                        AndroidSwitchCardMiuix(state)
                        ActionCardMiuix(state)

                        state.status?.let { text ->
                            Text(
                                text = text,
                                fontSize = 12.sp,
                                color = colorScheme.onBackground.copy(alpha = 0.6f),
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    ModelEditorMiuix(state)
}

@Composable
private fun IntroCardMiuix(state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 → 关于手机",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "这里改的是「关于手机」页上的文字、底部图标和问号气泡；每一项留空都等于保持系统原文，只改你填了的那几项。",
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.applied) "当前状态：已应用（改完记得再点一次应用）" else "当前状态：未应用",
                fontSize = 12.sp,
                color = colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ModelCardMiuix(state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = "隐藏型号前的品牌大标",
            summary = "只把 iQOO / vivo 那张大标隐藏，型号文字照常显示",
            startAction = {
                Icon(
                    imageVector = Icons.Rounded.VisibilityOff,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colorScheme.onBackground,
                )
            },
            checked = state.config.hideBrand,
            onCheckedChange = state::applyHideBrand,
        )
        ArrowPreference(
            title = "型号文字",
            summary = state.modelSummary,
            onClick = { state.openModelEditor() },
        )
    }
}

@Composable
private fun TextRowCardMiuix(spec: DeviceStore.RowSpec, state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = spec.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )
            spec.fields.forEach { field ->
                Spacer(Modifier.height(10.dp))
                FieldMiuix(
                    label = field.label,
                    value = if (field.isSummary) {
                        state.config.summaryOf(spec.key)
                    } else {
                        state.config.titleOf(spec.key)
                    },
                    onValueChange = { state.applyRowText(spec.key, field.isSummary, it) },
                )
            }
        }
    }
}

@Composable
private fun TipsCardMiuix(state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "问号气泡",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { state.toggleTipNote() }) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "说明",
                        tint = colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (state.tipNoteOpen) {
                Text(
                    text = "仅高版本设备才有此功能：只有这类系统的「关于手机」页里，存储压缩、运行内存右侧才有可点的问号气泡；低版本点不出来，这里填了也不会有变化。",
                    fontSize = 12.sp,
                    color = colorScheme.onBackground.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = "只改气泡里的那段正文，气泡形状和关闭按钮保持系统原样。",
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(10.dp))
            FieldMiuix(
                label = "存储压缩（点问号弹出的正文）",
                value = state.config.tipStorage,
                maxLines = 4,
                onValueChange = state::applyTipStorage,
            )
            Spacer(Modifier.height(10.dp))
            FieldMiuix(
                label = "运行内存（点问号弹出的正文）",
                value = state.config.tipRam,
                maxLines = 4,
                onValueChange = state::applyTipRam,
            )
        }
    }
}

@Composable
private fun AndroidCardMiuix(state: DeviceInfoState, onPick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "底部 Android 行",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "就是「关于手机」最下面那行：「小图标 + Android 字标 + 版本号」。图片只换最左边那个小图标，" +
                    "文字默认只替换版本号；打开下面的开关后字标图会隐藏，整行由你填的文字决定。",
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(10.dp))
            FieldMiuix(
                label = if (state.config.replaceWordmark) {
                    "整行文字（字标已隐藏，例如 Android 18）"
                } else {
                    "版本号（保留字标，只换这里的 17）"
                },
                value = state.config.androidText,
                onValueChange = state::applyAndroidText,
            )
            Spacer(Modifier.height(12.dp))
            val preview = state.iconPreview
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = "图标预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Text(
                    text = if (state.hasIcon) "图标读取失败" else "还没有选图标",
                    fontSize = 12.sp,
                    color = colorScheme.onBackground.copy(alpha = 0.6f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = "选择图标",
                    onClick = onPick,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
                TextButton(
                    text = "清除图标",
                    onClick = state::clearIcon,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AndroidSwitchCardMiuix(state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = "用文字替换 Android 字标",
            summary = "关＝保留 Android 字标图，只替换后面的版本号；开＝字标图隐藏，整行直接用你填的文字（例如 Android 18）",
            startAction = {
                Icon(
                    imageVector = Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colorScheme.onBackground,
                )
            },
            checked = state.config.replaceWordmark,
            onCheckedChange = state::applyReplaceWordmark,
        )
        SwitchPreference(
            title = "图标铺满裁剪",
            summary = "开＝等比放大铺满后居中裁剪；关＝完整显示、四周留透明",
            startAction = {
                Icon(
                    imageVector = Icons.Rounded.Crop,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colorScheme.onBackground,
                )
            },
            checked = state.config.iconCrop,
            onCheckedChange = state::applyIconCrop,
        )
    }
}

@Composable
private fun ActionCardMiuix(state: DeviceInfoState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                text = "恢复默认",
                onClick = { if (!state.busy) state.resetToDefault() },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = if (state.busy) "处理中…" else "应用",
                onClick = { if (!state.busy) state.apply() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun ModelEditorMiuix(state: DeviceInfoState) {
    if (!state.editingModel) return
    var draft by remember { mutableStateOf(state.config.modelText) }
    OverlayDialog(
        show = true,
        title = "型号文字",
        summary = "留空＝保留系统原文（例如 15）",
        onDismissRequest = { state.closeModelEditor() },
        content = {
            TextField(
                modifier = Modifier.padding(bottom = 16.dp),
                value = draft,
                maxLines = 1,
                onValueChange = { draft = it },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = "取消",
                    onClick = { state.closeModelEditor() },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "确定",
                    onClick = {
                        state.applyModelText(draft)
                        state.closeModelEditor()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        },
    )
}

@Composable
private fun FieldMiuix(
    label: String,
    value: String,
    maxLines: Int = 1,
    onValueChange: (String) -> Unit,
) {
    Column {
        Text(
            text = label,
            fontSize = 12.sp,
            color = colorScheme.onBackground.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(6.dp))
        TextField(
            value = value,
            onValueChange = onValueChange,
            maxLines = maxLines,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}