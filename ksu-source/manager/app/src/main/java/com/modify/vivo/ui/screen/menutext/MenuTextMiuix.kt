package com.modify.vivo.ui.screen.menutext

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
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.modify.vivo.menutext.MenuTextStore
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
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 模块 → 菜单文字修改（Miuix 版） */
@Composable
fun MenuTextMiuix(state: MenuTextState) {
    val navigator = LocalNavigator.current
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val barColor = if (backdrop != null) Color.Transparent else colorScheme.surface

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                TopAppBar(
                    color = barColor,
                    title = "菜单文字修改",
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

                        SmallTitle(text = "顶部标题 / 搜索提示")
                        OtherTextCardMiuix(state)

                        SmallTitle(text = "一级菜单（设置首页 · " + MenuTextStore.HOME_ITEMS.size + " 项）")
                        HomeCardMiuix(state)

                        SmallTitle(text = "二级 / 三级页面（添加条目）")
                        state.config.extras.forEachIndexed { index, extra ->
                            ExtraCardMiuix(index = index, extra = extra, state = state)
                        }
                        Card(modifier = Modifier.fillMaxWidth()) {
                            TextButton(
                                text = "＋ 添加条目",
                                onClick = state::addExtra,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.textButtonColorsPrimary(),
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
private fun IntroCardMiuix(state: MenuTextState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "设置 · 一级菜单改名",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "只改文字；留空＝保持原文，点「应用」才生效。已填 " + state.homeCount + " 项。",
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
private fun OtherTextCardMiuix(state: MenuTextState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FieldMiuix(
                label = "左上角大标题（默认：设置）",
                value = state.config.toolbarTitle,
                onValueChange = state::applyToolbarTitle,
            )
            FieldMiuix(
                label = "搜索框提示（默认：搜索设置项）",
                value = state.config.searchHint,
                onValueChange = state::applySearchHint,
            )
        }
    }
}

@Composable
private fun HomeCardMiuix(state: MenuTextState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MenuTextStore.HOME_ITEMS.forEach { original ->
                FieldMiuix(
                    label = original,
                    value = state.config.homeOf(original),
                    onValueChange = { state.applyHome(original, it) },
                )
            }
        }
    }
}

@Composable
private fun ExtraCardMiuix(index: Int, extra: MenuTextStore.Extra, state: MenuTextState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "第 " + (index + 1) + " 条",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "删除",
                    onClick = { state.removeExtra(index) },
                )
            }
            FieldMiuix(
                label = "页面标题（进该页后顶部那行字；留空＝任意页面）",
                value = extra.page,
                onValueChange = { state.applyExtraPage(index, it) },
            )
            FieldMiuix(
                label = "原文（页面上现在显示的完整文字）",
                value = extra.from,
                onValueChange = { state.applyExtraFrom(index, it) },
            )
            FieldMiuix(
                label = "新文字",
                value = extra.to,
                onValueChange = { state.applyExtraTo(index, it) },
            )
        }
    }
}

@Composable
private fun ActionCardMiuix(state: MenuTextState) {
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
private fun FieldMiuix(
    label: String,
    value: String,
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
            maxLines = 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}