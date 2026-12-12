package com.modify.vivo.ui.screen.menutext

import androidx.compose.runtime.Composable
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode

/** 模块 → 菜单文字修改：按界面风格分发 */
@Composable
fun MenuTextScreen() {
    val state = rememberMenuTextState()
    when (LocalUiMode.current) {
        UiMode.Miuix -> MenuTextMiuix(state)
        UiMode.Material -> MenuTextMaterial(state)
    }
}