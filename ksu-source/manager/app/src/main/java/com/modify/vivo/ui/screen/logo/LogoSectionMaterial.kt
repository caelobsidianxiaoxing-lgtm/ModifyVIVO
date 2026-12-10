package com.modify.vivo.ui.screen.logo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.modify.vivo.ui.component.material.SegmentedColumn
import com.modify.vivo.ui.component.material.SegmentedListItem
import com.modify.vivo.ui.component.material.TonalCard
import kotlin.math.roundToInt

/** 「系统版本图片」板块 —— Material 版。默认收起，选了图自动展开。 */
@Composable
fun LogoSectionMaterial(state: LogoSectionState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.onPicked(uri)
    }

    LaunchedEffect(state.hasImage) {
        if (state.hasImage) expanded = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SegmentedColumn(
            content = listOf({
                SegmentedListItem(
                    onClick = { expanded = !expanded },
                    headlineContent = { Text("系统版本图片") },
                    supportingContent = {
                        Text(
                            if (state.hasImage) {
                                "已替换 · 模糊 " + state.blurPercent + "%"
                            } else {
                                "替换「关于手机」顶部的 OS 图"
                            },
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.Wallpaper, contentDescription = null) },
                    trailingContent = {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                        )
                    },
                )
            }),
        )

        if (expanded) {
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        Text(
                            text = "还没有图片，选一张图会自动按卡片比例裁剪",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val sliderState = rememberSliderState(value = state.blurPercent.toFloat(), trackRange = 0f..100f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "蔓延 / 模糊",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = sliderState.value.roundToInt().toString() + "%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Slider(
                        state = sliderState,
                        onValueChangeFinished = { state.setBlur(sliderState.value.roundToInt()) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("选择图片")
                        }
                        OutlinedButton(onClick = state::clearImage, modifier = Modifier.weight(1f)) {
                            Text("清除图片")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = state::resetToDefault, modifier = Modifier.weight(1f)) {
                            Text("恢复默认")
                        }
                        Button(onClick = state::apply, modifier = Modifier.weight(1f)) {
                            Text("应用")
                        }
                    }

                    state.status?.let { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

private const val PREVIEW_RATIO = 720f / 476f
