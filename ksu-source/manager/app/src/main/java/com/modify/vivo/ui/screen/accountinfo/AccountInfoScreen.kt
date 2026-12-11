package com.modify.vivo.ui.screen.accountinfo

import androidx.compose.runtime.Composable
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode

/** 模块 → 账号区文字与头像：按界面风格分发 */
@Composable
fun AccountInfoScreen() {
    val state = rememberAccountInfoState()
    when (LocalUiMode.current) {
        UiMode.Miuix -> AccountInfoMiuix(state)
        UiMode.Material -> AccountInfoMaterial(state)
    }
}