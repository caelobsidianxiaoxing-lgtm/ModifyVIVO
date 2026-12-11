package com.modify.vivo.ui.screen.deviceinfo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.modify.vivo.device.DeviceStore
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedSwitchItem
import com.modify.vivo.ui.component.material.TonalCard
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator

/** 模块 → 关于本机信息（Material 版）：编辑「设置 → 关于手机」上的文字、图标与问号气泡 */
@Composable
fun DeviceInfoMaterial(state: DeviceInfoState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.pick(uri)
    }
    val openPicker: () -> Unit = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("关于本机信息") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            IntroCardMaterial(state)
            ModelCardMaterial(state)

            SectionTitle("参数行")
            DeviceStore.INFO_ROWS.forEach { spec -> TextRowCardMaterial(spec, state) }

            SectionTitle("二级入口")
            DeviceStore.ENTRY_ROWS.forEach { spec -> TextRowCardMaterial(spec, state) }

            TipsCardMaterial(state)
            AndroidCardMaterial(state, openPicker)
            AndroidSwitchCardMaterial(state)
            ActionCardMaterial(state)

            state.status?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    ModelEditorMaterial(state)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun IntroCardMaterial(state: DeviceInfoState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 → 关于手机",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "这里改的是「关于手机」页上的文字、底部图标和问号气泡；每一项留空都等于保持系统原文，只改你填了的那几项。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.applied) "当前状态：已应用（改完记得再点一次应用）" else "当前状态：未应用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ModelCardMaterial(state: DeviceInfoState) {
    SegmentedColumn(
        content = listOf({
            SegmentedSwitchItem(
                title = "隐藏型号前的品牌大标",
                summary = "只把 iQOO / vivo 那张大标隐藏，型号文字照常显示",
                checked = state.config.hideBrand,
                onCheckedChange = state::applyHideBrand,
            )
        }),
    )
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "型号文字", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = state.modelSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = { state.openModelEditor() }) { Text("修改") }
        }
    }
}

@Composable
private fun TextRowCardMaterial(spec: DeviceStore.RowSpec, state: DeviceInfoState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = spec.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            spec.fields.forEach { field ->
                Spacer(Modifier.height(10.dp))
                FieldMaterial(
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
private fun TipsCardMaterial(state: DeviceInfoState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "问号气泡",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { state.toggleTipNote() }) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "说明",
                    )
                }
            }
            if (state.tipNoteOpen) {
                Text(
                    text = "仅高版本设备才有此功能：只有这类系统的「关于手机」页里，存储压缩、运行内存右侧才有可点的问号气泡；低版本点不出来，这里填了也不会有变化。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = "只改气泡里的那段正文，气泡形状和关闭按钮保持系统原样。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FieldMaterial(
                label = "存储压缩（点问号弹出的正文）",
                value = state.config.tipStorage,
                minLines = 3,
                onValueChange = state::applyTipStorage,
            )
            Spacer(Modifier.height(10.dp))
            FieldMaterial(
                label = "运行内存（点问号弹出的正文）",
                value = state.config.tipRam,
                minLines = 3,
                onValueChange = state::applyTipRam,
            )
        }
    }
}

@Composable
private fun AndroidCardMaterial(state: DeviceInfoState, onPick: () -> Unit) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "底部 Android 行",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "就是「关于手机」最下面那行：「小图标 + Android 字标 + 版本号」。图片只换最左边那个小图标，" +
                    "文字默认只替换版本号；打开下面的开关后字标图会隐藏，整行由你填的文字决定。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FieldMaterial(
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPick, modifier = Modifier.weight(1f)) { Text("选择图标") }
                OutlinedButton(onClick = state::clearIcon, modifier = Modifier.weight(1f)) {
                    Text("清除图标")
                }
            }
        }
    }
}

@Composable
private fun AndroidSwitchCardMaterial(state: DeviceInfoState) {
    SegmentedColumn(
        content = listOf(
            {
                SegmentedSwitchItem(
                    title = "用文字替换 Android 字标",
                    summary = "关＝保留 Android 字标图，只替换后面的版本号；开＝字标图隐藏，整行直接用你填的文字（例如 Android 18）",
                    checked = state.config.replaceWordmark,
                    onCheckedChange = state::applyReplaceWordmark,
                )
            },
            {
                SegmentedSwitchItem(
                    title = "图标铺满裁剪",
                    summary = "开＝等比放大铺满后居中裁剪；关＝完整显示、四周留透明",
                    checked = state.config.iconCrop,
                    onCheckedChange = state::applyIconCrop,
                )
            },
        ),
    )
}

@Composable
private fun ActionCardMaterial(state: DeviceInfoState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = state::resetToDefault,
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text("恢复默认")
            }
            Button(
                onClick = state::apply,
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.busy) "处理中…" else "应用")
            }
        }
    }
}

@Composable
private fun ModelEditorMaterial(state: DeviceInfoState) {
    if (!state.editingModel) return
    var draft by remember { mutableStateOf(state.config.modelText) }
    AlertDialog(
        onDismissRequest = { state.closeModelEditor() },
        title = { Text("型号文字") },
        text = {
            Column {
                Text(
                    text = "留空＝保留系统原文（例如 15）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    state.applyModelText(draft)
                    state.closeModelEditor()
                },
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = { state.closeModelEditor() }) { Text("取消") }
        },
    )
}

@Composable
private fun FieldMaterial(
    label: String,
    value: String,
    minLines: Int = 1,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = minLines <= 1,
        minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
    )
}