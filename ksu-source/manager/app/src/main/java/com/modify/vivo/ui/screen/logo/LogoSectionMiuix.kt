package com.modify.vivo.ui.screen.logo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import kotlin.math.roundToInt

/** 「系统版本图片」板块 —— Miuix 版。默认收起，选了图自动展开。 */
@Composable
fun LogoSectionMiuix(state: LogoSectionState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.onPicked(uri)
    }

    LaunchedEffect(state.hasImage) {
        if (state.hasImage) expanded = true
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = "系统版本图片",
            summary = if (state.hasImage) {
                "已替换 · 模糊 " + state.blurPercent + "%"
            } else {
                "替换「关于手机」顶部的 OS 图"
            },
            startAction = {
                Icon(
                    Icons.Rounded.Wallpaper,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 6.dp),
                    tint = colorScheme.onBackground,
                )
            },
            onClick = { expanded = !expanded },
        )
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val preview = state.preview
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "预览",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(PREVIEW_RATIO)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    Text("还没有图片，选一张图会自动按卡片比例裁剪", fontSize = 13.sp, color = colorScheme.onBackground.copy(alpha = 0.6f))
                }

                var sliderValue by remember(state.blurPercent) {
                    mutableFloatStateOf(state.blurPercent.toFloat())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("蔓延 / 模糊", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colorScheme.onBackground)
                    Text(sliderValue.roundToInt().toString() + "%", fontSize = 14.sp, color = colorScheme.onBackground.copy(alpha = 0.6f))
                }
                Slider(
                    value = sliderValue,
                    onValueChange = { sliderValue = it },
                    onValueChangeFinished = { state.setBlur(sliderValue.roundToInt()) },
                    valueRange = 0f..100f,
                    showKeyPoints = true,
                    keyPoints = listOf(0f, 25f, 50f, 75f, 100f),
                    magnetThreshold = 0.02f,
                    hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        text = "选择图片",
                        onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                    TextButton(
                        text = "清除图片",
                        onClick = state::clearImage,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        text = "恢复默认",
                        onClick = state::resetToDefault,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "应用",
                        onClick = state::apply,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }

                state.status?.let { text ->
                    Text(text, fontSize = 12.sp, color = colorScheme.onBackground.copy(alpha = 0.6f))
                }
            }
        }
    }
}

private const val PREVIEW_RATIO = 720f / 476f
