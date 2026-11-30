package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.TextMapHook

/** 关于本机的型号、处理器、内存、存储等参数文本 */
object DeviceInfoModule : FeatureModule {
    override val id = "device_info"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        TextMapHook.install(id)
    }
}
