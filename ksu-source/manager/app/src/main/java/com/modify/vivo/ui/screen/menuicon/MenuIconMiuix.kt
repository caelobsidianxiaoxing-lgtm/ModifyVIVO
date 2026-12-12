package com.modify.vivo.ui.screen.menuicon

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlin.math.roundToInt
import com.modify.vivo.menuicon.MenuIconStore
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
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 模块 → 一级菜单图标与箭头（Miuix 版） */
@Composable
fun MenuIconMiuix(state: MenuIconState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        state.finishPick(uri)
    }
    val launchPicker: () -> Unit = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = barColor,
                    title = "一级菜单图标与箭头",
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

                        SmallTitle(text = "一级菜单（设置首页 · " + MenuIconStore.HOME_ITEMS.size + " 项）")
                        MenuIconStore.HOME_ITEMS.forEachIndexed { index, original ->
                            ItemCardMiuix(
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
}

@Composable
private fun IntroCardMiuix(state: MenuIconState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 · 一级菜单图标与箭头",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "左侧只能换图标；右侧箭头可以换成文字或自定义图标。已设 " + state.configuredCount + " 项。",
                fontSize = 12.sp,
                color = colorScheme.onBackground.copy(alpha = 0.6f),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.applied) "已应用（改完再点一次应用）" else "未应用",
                fontSize = 12.sp,
                color = colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ItemCardMiuix(
    index: Int,
    original: String,
    state: MenuIconState,
    onPickLeft: () -> Unit,
    onPickArrow: () -> Unit,
) {
    val item = state.config.itemOf(original)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = original,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )

            // 左图标
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "左图标",
                    fontSize = 12.sp,
                    color = colorScheme.onBackground.copy(alpha = 0.6f),
                )
                PreviewMiuix(state.leftPreviews[index], item.leftShape)
                TextButton(text = "选择", onClick = onPickLeft)
                TextButton(text = "清除", onClick = { state.clearLeft(original) })
            }

            // 左图标形状（有图才显示）
            if (item.leftStamp > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "形状",
                        fontSize = 12.sp,
                        color = colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    ModeButtonMiuix("方形", item.leftShape == MenuIconStore.SHAPE_SQUARE) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_SQUARE)
                    }
                    ModeButtonMiuix("圆角", item.leftShape == MenuIconStore.SHAPE_ROUND) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_ROUND)
                    }
                    ModeButtonMiuix("圆形", item.leftShape == MenuIconStore.SHAPE_CIRCLE) {
                        state.applyLeftShape(original, MenuIconStore.SHAPE_CIRCLE)
                    }
                }
            }

            // 右箭头模式（飞行模式那行右侧是开关，没有箭头）
            if (!MenuIconStore.hasArrow(original)) {
                Text(
                    text = "这一行右侧是开关，没有箭头可改",
                    fontSize = 12.sp,
                    color = colorScheme.onBackground.copy(alpha = 0.4f),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "右箭头",
                        fontSize = 12.sp,
                        color = colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    ModeButtonMiuix("无", item.arrowMode == MenuIconStore.MODE_NONE) {
                        state.applyArrowMode(original, MenuIconStore.MODE_NONE)
                    }
                    ModeButtonMiuix("文字", item.arrowMode == MenuIconStore.MODE_TEXT) {
                        state.applyArrowMode(original, MenuIconStore.MODE_TEXT)
                    }
                    ModeButtonMiuix("图标", item.arrowMode == MenuIconStore.MODE_ICON) {
                        state.applyArrowMode(original, MenuIconStore.MODE_ICON)
                    }
                }
            }

            if (item.arrowMode == MenuIconStore.MODE_TEXT) {
                TextField(
                    value = item.arrowText,
                    onValueChange = { state.applyArrowText(original, it) },
                    maxLines = 1,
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
                        fontSize = 12.sp,
                        color = colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    PreviewMiuix(state.arrowPreviews[index], item.arrowShape)
                    TextButton(text = "选择", onClick = onPickArrow)
                    TextButton(text = "清除", onClick = { state.clearArrow(original) })
                }

                if (item.arrowStamp > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "形状",
                            fontSize = 12.sp,
                            color = colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                        ModeButtonMiuix("方形", item.arrowShape == MenuIconStore.SHAPE_SQUARE) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_SQUARE)
                        }
                        ModeButtonMiuix("圆角", item.arrowShape == MenuIconStore.SHAPE_ROUND) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_ROUND)
                        }
                        ModeButtonMiuix("圆形", item.arrowShape == MenuIconStore.SHAPE_CIRCLE) {
                            state.applyArrowShape(original, MenuIconStore.SHAPE_CIRCLE)
                        }
                    }

                    // 大小
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "大小",
                            fontSize = 12.sp,
                            color = colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                        Text(
                            text = item.arrowScale.toString() + "%",
                            fontSize = 12.sp,
                            color = colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                    }
                    var sizeValue by remember(original, item.arrowScale) {
                        mutableFloatStateOf(item.arrowScale.toFloat())
                    }
                    Slider(
                        value = sizeValue,
                        onValueChange = {
                            sizeValue = it
                            state.applyArrowScale(original, it.roundToInt())
                        },
                        valueRange = 40f..100f,
                        showKeyPoints = true,
                        keyPoints = listOf(40f, 70f, 100f),
                        magnetThreshold = 0.02f,
                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewMiuix(bitmap: android.graphics.Bitmap?, shape: String = MenuIconStore.SHAPE_SQUARE) {
    if (bitmap == null) {
        Text(
            text = "—",
            fontSize = 12.sp,
            color = colorScheme.onBackground.copy(alpha = 0.4f),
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
private fun ModeButtonMiuix(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        TextButton(
            text = text,
            onClick = onClick,
            colors = ButtonDefaults.textButtonColorsPrimary(),
        )
    } else {
        TextButton(text = text, onClick = onClick)
    }
}

@Composable
private fun ActionCardMiuix(state: MenuIconState) {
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