package com.modify.vivo.ui.screen.deviceinfo

import androidx.compose.runtime.Composable
import com.modify.vivo.ui.LocalUiMode
import com.modify.vivo.ui.UiMode

/** 模块 → 关于本机信息：按界面风格分发 */
@Composable
fun DeviceInfoScreen() {
    val state = rememberDeviceInfoState()
    when (LocalUiMode.current) {
        UiMode.Miuix -> DeviceInfoMiuix(state)
        UiMode.Material -> DeviceInfoMaterial(state)
    }
}