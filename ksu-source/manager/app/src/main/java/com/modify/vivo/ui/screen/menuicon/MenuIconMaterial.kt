package com.modify.vivo.ui.screen.menuicon

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.modify.vivo.menuicon.MenuIconStore
import com.modify.vivo.ui.component.material.ExpressiveScaffold
import com.modify.vivo.ui.component.material.TonalCard
import com.modify.vivo.ui.component.material.TopBarBackButton
import com.modify.vivo.ui.component.material.expressiveTopAppBarColors
import com.modify.vivo.ui.navigation3.LocalNavigator

/** 模块 → 一级菜单图标与箭头（Material 版） */
@Composable
fun MenuIconMaterial(state: MenuIconState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.finishPick(uri)
    }
    val launchPicker: () -> Unit = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    ExpressiveScaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("一级菜单图标与箭头") },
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

            SectionTitle("一级菜单（设置首页 · " + MenuIconStore.HOME_ITEMS.size + " 项）")
            MenuIconStore.HOME_ITEMS.forEachIndexed { index, original ->
                ItemCardMaterial(
                    index = index,
                    original = original,
                    state = state,
                    onPickLeft = {
                        state.beginPick(original, isArrow = false)
                        launchPicker()
                    },
                    onPickArrow = {
                        state.beginPick(original, isArrow = true)
                        launchPicker()
                    },
                )
            }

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
private fun IntroCardMaterial(state: MenuIconState) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 · 一级菜单图标与箭头",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "左侧只能换图标；右侧箭头可以换成文字或自定义图标。已设 " + state.configuredCount + " 项。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.applied) "已应用（改完再点一次应用）" else "未应用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ItemCardMaterial(
    index: Int,
    original: String,
    state: MenuIconState,
    onPickLeft: () -> Unit,
    onPickArrow: () -> Unit,
) {
    val item = state.config.itemOf(original)
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = original,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "左图标",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PreviewMaterial(state.leftPreviews[index], item.leftShape)
                TextButton(onClick = onPickLeft) { Text("选择") }
                TextButton(onClick = { state.clearLeft(original) }) { Text("清除") }
            }

            if (item.leftStamp > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "形状",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ModeButtonMaterial("方形", item.leftShape == MenuIconStore.SHAPE_SQUARE) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_SQUARE)
                    }
                    ModeButtonMaterial("圆角", item.leftShape == MenuIconStore.SHAPE_ROUND) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_ROUND)
                    }
                    ModeButtonMaterial("圆形", item.leftShape == MenuIconStore.SHAPE_CIRCLE) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_CIRCLE)
                    }
                }
            }

            if (!MenuIconStore.hasArrow(original)) {
                Text(
                    text = "这一行右侧是开关，没有箭头可改",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "右箭头",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ModeButtonMaterial("无", item.arrowMode == MenuIconStore.MODE_NONE) {
                        state.applyArrowMode(original, MenuIconStore.MODE_NONE)
                    }
                    ModeButtonMaterial("文字", item.arrowMode == MenuIconStore.MODE_TEXT) {
                        state.applyArrowMode(original, MenuIconStore.MODE_TEXT)
                    }
                    ModeButtonMaterial("图标", item.arrowMode == MenuIconStore.MODE_ICON) {
                        state.applyArrowMode(original, MenuIconStore.MODE_ICON)
                    }
                }
            }

            if (item.arrowMode == MenuIconStore.MODE_TEXT) {
                OutlinedTextField(
                    value = item.arrowText,
                    onValueChange = { state.applyArrowText(original, it) },
                    label = { Text("箭头文字") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (item.arrowMode == MenuIconStore.MODE_ICON) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "箭头图标",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PreviewMaterial(state.arrowPreviews[index], item.arrowShape)
                    TextButton(onClick = onPickArrow) { Text("选择") }
                    TextButton(onClick = { state.clearArrow(original) }) { Text("清除") }
                }

                if (item.arrowStamp > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "形状",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ModeButtonMaterial("方形", item.arrowShape == MenuIconStore.SHAPE_SQUARE) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_SQUARE)
                        }
                        ModeButtonMaterial("圆角", item.arrowShape == MenuIconStore.SHAPE_ROUND) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_ROUND)
                        }
                        ModeButtonMaterial("圆形", item.arrowShape == MenuIconStore.SHAPE_CIRCLE) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_CIRCLE)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "大小",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = item.arrowScale.toString() + "%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val sizeState = rememberSliderState(
                        value = item.arrowScale.toFloat(),
                        trackRange = 40f..100f,
                    )
                    LaunchedEffect(sizeState.value.roundToInt()) {
                        state.applyArrowScale(original, sizeState.value.roundToInt())
                    }
                    Slider(state = sizeState, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun PreviewMaterial(bitmap: Bitmap?, shape: String = MenuIconStore.SHAPE_SQUARE) {
    if (bitmap == null) {
        Text(
            text = "—",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "预览",
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(28.dp)
            .clip(
                when (shape) {
                    MenuIconStore.SHAPE_CIRCLE -> CircleShape
                    MenuIconStore.SHAPE_ROUND -> RoundedCornerShape(8.dp)
                    else -> RoundedCornerShape(3.dp)
                },
            ),
    )
}

@Composable
private fun ModeButtonMaterial(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(text) }
    } else {
        OutlinedButton(onClick = onClick) { Text(text) }
    }
}

@Composable
private fun ActionCardMaterial(state: MenuIconState) {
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