package com.modify.vivo.ui.screen.module

/**
 * 配置页通用组件（Material / Miuix 两种风格共用，统一「紧致」排版）：
 *  - modGroup：一组行放进同一张卡片（不再一行一张卡，卡片间距 8dp）
 *  - modHeader / modNote / modStatusText：分组标题与说明
 *  - modSwitchRow / modSliderRow / modActionRow / modTextFieldRow / modChoiceRow
 *  - modPreview / modPreviewOnLight / modAvatarPreview：限高预览（默认最高 220dp），
 *    选完图立刻出图，参数变化实时刷新
 *  - modApplyBar：「恢复默认 / 应用」并排一行
 *  - modHintRow：提示条（例如「模块未启用」）
 */

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode
import com.modify.vivo.ui.theme.isInDarkTheme
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

// ---------------------------------------------------------------- 配色（两套主题都能看）

@Composable
private fun inkColor(): Color = if (isInDarkTheme()) Color(0xFFEDEDED) else Color(0xFF1F1F1F)

@Composable
private fun mutedColor(): Color = if (isInDarkTheme()) Color(0xFFB4B4B4) else Color(0xFF6E6E6E)

@Composable
private fun previewBackdrop(): Color = if (isInDarkTheme()) Color(0xFF1C1C1C) else Color(0xFFECECEC)

// ---------------------------------------------------------------- 分组卡片

/**
 * 一组的若干行放进同一张卡片。
 *
 * 原来每一行都是一张独立卡片（卡片之间还有 12dp 空档），所以整页看起来又空又长；
 * 现在同一组共用一张卡，组与组之间 8dp。
 */
@Composable
fun modGroup(content: @Composable ColumnScope.() -> Unit) {
    when (LocalUiMode.current) {
        UiMode.Miuix -> Card(modifier = Modifier.fillMaxWidth()) {
            Column { content() }
        }

        UiMode.Material -> Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceBright,
        ) {
            Column(modifier = Modifier.padding(vertical = 2.dp)) { content() }
        }
    }
}

@Composable
fun modHeader(text: String) {
    if (LocalUiMode.current == UiMode.Miuix) {
        SmallTitle(text = text, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    } else {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp, start = 6.dp),
        )
    }
}

@Composable
fun modNote(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 状态/日志类小字（应用成功、读取时间之类） */
@Composable
fun modStatusText(text: String) {
    if (text.isEmpty()) return
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = mutedColor(),
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** 提示条：左侧一个感叹号，右侧说明（对应原 App 顶部的「模块未启用」） */
@Composable
fun modHintRow(text: String) {
    modGroup {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "!", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = mutedColor())
            Spacer(Modifier.width(10.dp))
            Text(text = text, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

// ---------------------------------------------------------------- 基础行

/** Material 风格的基础行（Miuix 风格直接用官方 Preference 组件） */
@Composable
private fun modRow(
    title: String,
    summary: String = "",
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 15.sp)
            if (summary.isNotEmpty()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = mutedColor(),
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

// ---------------------------------------------------------------- 开关 / 滑条 / 跳转 / 输入

@Composable
fun modSwitchRow(
    title: String,
    summary: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        SwitchPreference(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    } else {
        modRow(
            title = title,
            summary = summary,
            trailing = { Switch(checked = checked, onCheckedChange = onCheckedChange) },
        )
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
        SliderPreference(
            title = title,
            summary = summary,
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(text = summary, fontSize = 12.sp, color = mutedColor())
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = range,
                onValueChangeFinished = onValueChangeFinished,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun modActionRow(
    title: String,
    summary: String = "",
    onClick: () -> Unit,
) {
    if (LocalUiMode.current == UiMode.Miuix) {
        ArrowPreference(title = title, summary = summary, onClick = onClick)
    } else {
        modRow(
            title = title,
            summary = summary,
            onClick = onClick,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = mutedColor(),
                )
            },
        )
    }
}

@Composable
fun modTextFieldRow(
    label: String,
    value: String,
    placeholder: String = "",
    onValueChange: (String) -> Unit,
) {
    val fieldLabel = if (placeholder.isNotEmpty()) "$label（$placeholder）" else label
    if (LocalUiMode.current == UiMode.Miuix) {
        MiuixTextField(
            value = value,
            onValueChange = onValueChange,
            label = fieldLabel,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    } else {
        // 深色模式下必须显式配色，否则输入框会是白底
        val dark = isInDarkTheme()
        val fieldColors = OutlinedTextFieldDefaults.colors(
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
            label = { Text(fieldLabel) },
            colors = fieldColors,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

// ---------------------------------------------------------------- 单选（对应原 App 的 RadioButton 行）

@Composable
private fun modDot(selected: Boolean, size: Dp = 18.dp) {
    val ink = inkColor()
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(
                width = 1.5.dp,
                color = if (selected) ink else ink.copy(alpha = 0.35f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(size / 2.4f)
                    .clip(CircleShape)
                    .background(ink),
            )
        }
    }
}

/**
 * 多选一。
 *
 * 2~3 项横向排（和原 App 的 RadioButton 一样），4 项以上竖向紧凑排列，避免字被截断。
 */
@Composable
fun modChoiceRow(
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val horizontal = options.size <= 3
    modGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (title.isNotEmpty()) {
                Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
            }
            if (horizontal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    options.forEachIndexed { index, label ->
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(index) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            modDot(selected = index == selected)
                            Spacer(Modifier.width(7.dp))
                            Text(text = label, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    options.forEachIndexed { index, label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(index) }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            modDot(selected = index == selected)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 预览

/**
 * 图片预览：限高（默认 220dp），整图适配不裁切，选完图立刻显示。
 */
@Composable
fun modPreview(
    bitmap: Bitmap?,
    aspect: Float = 0.5f,
    emptyText: String = "",
    alpha: Float = 1f,
    cornerRadius: Dp = 14.dp,
    maxHeight: Dp = 220.dp,
    horizontalPadding: Dp = 12.dp,
) {
    if (bitmap == null) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 8.dp)
            .heightIn(max = maxHeight)
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(cornerRadius))
            .background(previewBackdrop())
            .alpha(alpha.coerceIn(0f, 1f)),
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

/**
 * 反色底预览。
 *
 * 黑底素材在深色主题下贴在黑色预览框里会完全看不见（游戏侧边栏就踩过这个坑），
 * 这里垫一块浅灰底，图和底永远有对比。
 */
@Composable
fun modPreviewOnLight(
    bitmap: Bitmap?,
    aspect: Float = 0.6f,
    maxHeight: Dp = 220.dp,
) {
    if (bitmap == null) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .heightIn(max = maxHeight)
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(14.dp))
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

/** 圆形头像预览 */
@Composable
fun modAvatarPreview(bitmap: Bitmap?, size: Dp = 72.dp) {
    if (bitmap == null) return
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape),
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

// ---------------------------------------------------------------- 底部按钮

/** 应用 / 恢复默认：并排一行（原来是上下两个 48dp 大按钮，很占地方） */
@Composable
fun modApplyBar(
    applyText: String = "应用",
    resetText: String = "恢复默认",
    restartPackages: List<String> = listOf("com.android.settings"),
    onApply: () -> Unit,
    onReset: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 恢复默认同样要重启目标应用，否则页面不会刷新
    val doReset: () -> Unit = {
        onReset()
        scope.launch {
            com.modify.vivo.mod.config.ModConfigRepo.restartApps(*restartPackages.toTypedArray())
        }
    }
    val doApply: () -> Unit = {
        onApply()
        scope.launch {
            com.modify.vivo.mod.config.ModConfigRepo.restartApps(*restartPackages.toTypedArray())
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (LocalUiMode.current == UiMode.Miuix) {
            MiuixTextButton(
                text = resetText,
                onClick = doReset,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
            )
            MiuixTextButton(
                text = applyText,
                onClick = doApply,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
            )
        } else {
            TextButton(
                onClick = doReset,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
            ) {
                Text(resetText, fontSize = 14.sp)
            }
            Button(
                onClick = doApply,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
            ) {
                Text(applyText, fontSize = 14.sp)
            }
        }
    }
}