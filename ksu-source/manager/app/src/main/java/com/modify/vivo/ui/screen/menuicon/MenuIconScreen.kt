package com.modify.vivo.ui.screen.menuicon

import androidx.compose.runtime.Composable
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode

/** 模块 → 一级菜单图标与箭头：按界面风格分发 */
@Composable
fun MenuIconScreen() {
    val state = rememberMenuIconState()
    when (LocalUiMode.current) {
        UiMode.Miuix -> MenuIconMiuix(state)
        UiMode.Material -> MenuIconMaterial(state)
    }
}