package com.modify.vivo.ui.screen.module

/**
 * 配置页通用组件（两种风格共用）：
 *  - modHeader / modNote：分组标题与说明
 *  - modSwitchRow / modSliderRow / modActionRow / modTextFieldRow
 *  - modPreview / modAvatarPreview：按真实比例预览
 *  - modApplyBar：应用按钮（应用后自动强停相关目标应用）
 *  - modChoiceRow：多选一
 */

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.ui.LocalUiMode
import kotlinx.coroutines.launch
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.component.material.ExpressiveToggleButton
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle

import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

@Composable
fun modHeader(text: String) {
    // 小标题（「预览」「图片效果」这类）原来上下各留 12dp/2dp，跟下面的按钮离得太远，
    // 这里把上下间距压短：上 12dp → 2dp，下 2dp → 0dp（卡片间距仍是页面统一的 12dp）。
    if (LocalUiMode.current == UiMode.Miuix) {
        SmallTitle(text = text, modifier = Modifier.padding(top = 2.dp, bottom = 0.dp))
    } else {
        Text(
            text = text,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 2.dp, bottom = 0.dp, start = 4.dp),
        )
    }
}

@Composable
fun modNote(text: String) {
    // Miuix 主题不提供 Material3 的 LocalContentColor，直接写 Material 的 Text 在深色模式下会变黑字；
    // 所以 Miuix 风格改用 Miuix 自己的 Text，颜色跟着主题走。
    if (LocalUiMode.current == UiMode.Miuix) {
        MiuixText(
            text = text,
            fontSize = 13.sp,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    } else {
        Text(
            text = text,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun modSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = title,
                summary = summary,
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    } else {
        SegmentedColumn {
            item {
                SegmentedListItem(
                    headlineContent = { Text(title) },
                    supportingContent = { Text(summary) },
                    trailingContent = {
                        Switch(checked = checked, onCheckedChange = onCheckedChange)
                    },
                )
            }
        }
    }
}

@Composable
fun modSliderRow(
    title: String,
    summary: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            SliderPreference(
                title = title,
                summary = summary,
                value = value,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = range,
            )
        }
    } else {
        SegmentedColumn {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(title, fontWeight = FontWeight.Medium)
                    Text(summary, fontSize = 13.sp)
                    Slider(
                        value = value,
                        onValueChange = onValueChange,
                        valueRange = range,
                        onValueChangeFinished = onValueChangeFinished,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
fun modActionRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            ArrowPreference(title = title, summary = summary, onClick = onClick)
        }
    } else {
        SegmentedColumn {
            item {
                SegmentedListItem(
                    onClick = onClick,
                    headlineContent = { Text(title) },
                    supportingContent = { if (summary.isNotEmpty()) Text(summary) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    },
                )
            }
        }
    }
}

@Composable
fun modTextFieldRow(
    label: String,
    value: String,
    placeholder: String = "",
    onValueChange: (String) -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                MiuixTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = if (placeholder.isNotEmpty()) "$label（$placeholder）" else label,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else {
        // 深色模式下必须显式配色，否则输入框会是白底（在 Miuix 风格里尤其明显）
        val dark = androidx.compose.foundation.isSystemInDarkTheme()
        val fieldColors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = if (dark) Color(0xFFEDEDED) else Color(0xFF1A1A1A),
            unfocusedTextColor = if (dark) Color(0xFFEDEDED) else Color(0xFF1A1A1A),
            focusedContainerColor = if (dark) Color(0xFF1F1F1F) else Color(0xFFFFFFFF),
            unfocusedContainerColor = if (dark) Color(0xFF1F1F1F) else Color(0xFFFFFFFF),
            focusedLabelColor = if (dark) Color(0xFFBDBDBD) else Color(0xFF5A5A5A),
            unfocusedLabelColor = if (dark) Color(0xFFBDBDBD) else Color(0xFF5A5A5A),
            cursorColor = if (dark) Color(0xFFE6E6E6) else Color(0xFF2F6FED),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(if (placeholder.isNotEmpty()) "$label（$placeholder）" else label) },
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 反色底预览。
 *
 * 黑底素材在深色主题下贴在黑色预览框里会完全看不见（游戏侧边栏就踩过这个坑），
 * 这里垫一块浅灰底，图和底永远有对比。
 */
@Composable
fun modPreviewOnLight(bitmap: Bitmap?, aspect: Float = 0.6f) {
    if (bitmap == null) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFECECEC)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "预览",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
fun modPreview(
    bitmap: Bitmap?,
    aspect: Float = 0.5f,
    emptyText: String = "",
    alpha: Float = 1f,
    cornerRadius: androidx.compose.ui.unit.Dp = 16.dp,
) {    // 没有选图就完全不渲染：不占位置，也不显示占位文字
    if (bitmap == null) return

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(cornerRadius))
            .then(Modifier.alpha(alpha.coerceIn(0f, 1f))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "预览",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

/** 圆形头像预览 */
@Composable
fun modAvatarPreview(bitmap: Bitmap?, size: androidx.compose.ui.unit.Dp = 96.dp) {
    if (bitmap == null) return
    Box(
        modifier = Modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "头像预览",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}
@Composable
fun modApplyBar(
    applyText: String = "应用",
    resetText: String = "恢复默认",
    restartPackages: List<String> = listOf("com.android.settings"),
    onApply: () -> Unit,
    onReset: () -> Unit,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // 恢复默认同样要重启目标应用，否则页面不会刷新
    val doReset: () -> Unit = {
        onReset()
        scope.launch {
            com.modify.vivo.mod.config.ModConfigRepo.restartApps(*restartPackages.toTypedArray())
        }
        Unit
    }
    val doApply: () -> Unit = {
        onApply()
        scope.launch {
            com.modify.vivo.mod.config.ModConfigRepo.restartApps(*restartPackages.toTypedArray())
        }
        Unit
    }
    if (LocalUiMode.current == UiMode.Miuix) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MiuixTextButton(text = applyText, onClick = doApply, modifier = Modifier.fillMaxWidth().height(48.dp))
            MiuixTextButton(text = resetText, onClick = doReset, modifier = Modifier.fillMaxWidth().height(48.dp))
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = doApply, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(applyText) }
            TextButton(onClick = doReset, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(resetText) }
        }
    }
}

/**
 * 多选一：按钮式（点一个，其它的自动取消）。
 *
 * 外观全部用软件自己已有的按钮，不另造样式：
 *  - Material 风格：ToggleButton 连体按钮组（和「设置 → 颜色模式」那排一样）
 *  - Miuix 风格：Miuix 自己的 TextButton，选中的用主色（textButtonColorsPrimary）
 * 4 个选项时自动排成两行，保证原来的长文字（如「顶部渐变(深色)」）不被截断。
 * 文字颜色全部走主题，深色模式下是白字。
 */
@Composable
fun modChoiceRow(
    title: String,
    options: List<String>,
    selected: Int,
    summary: String = "",
    onSelect: (Int) -> Unit,
) {
    val chunkSize = if (options.size <= 3) options.size.coerceAtLeast(1) else 2
    val isMiuix = LocalUiMode.current == UiMode.Miuix
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isMiuix) {
            MiuixText(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
                modifier = Modifier.padding(start = 4.dp),
            )
        } else {
            Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))
        }
        options.chunked(chunkSize).forEachIndexed { rowIndex, rowOptions ->
            val startIndex = rowIndex * chunkSize
            if (isMiuix) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    rowOptions.forEachIndexed { i, label ->
                        val index = startIndex + i
                        choiceButtonMiuix(
                            label = label,
                            selected = index == selected,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelect(index) },
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    rowOptions.forEachIndexed { i, label ->
                        val index = startIndex + i
                        ExpressiveToggleButton(
                            checked = index == selected,
                            onCheckedChange = { checked -> if (checked) onSelect(index) },
                            modifier = Modifier.weight(1f),
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                rowOptions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                        ) {
                            Text(text = label, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        // 按钮组下面那行说明小字
        if (summary.isNotEmpty()) {
            if (isMiuix) {
                MiuixText(
                    text = summary,
                    fontSize = 12.sp,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            } else {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
        }
    }
}

/** Miuix 风格的按钮：就是软件自己的 TextButton，选中的用主色 */
@Composable
private fun choiceButtonMiuix(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (selected) {
        MiuixTextButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
    } else {
        MiuixTextButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
        )
    }
}