package com.modify.vivo.ui.screen.systemcard

import androidx.compose.runtime.Composable
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode

/** 模块 → 系统卡片修改：按界面风格分发 */
@Composable
fun SystemCardScreen() {
    val state = rememberSystemCardState()
    when (LocalUiMode.current) {
        UiMode.Miuix -> SystemCardMiuix(state)
        UiMode.Material -> SystemCardMaterial(state)
    }
}
