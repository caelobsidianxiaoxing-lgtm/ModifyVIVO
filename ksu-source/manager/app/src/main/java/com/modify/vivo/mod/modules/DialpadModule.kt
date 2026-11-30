package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook
import com.modify.vivo.mod.TextMapHook
import com.modify.vivo.mod.WindowBgHook

/** 电话拨号界面：拨号键区与底部背景 */
object DialpadModule : FeatureModule {
    override val id = "dialpad"
    override val scopes = setOf(
        "com.android.phone",
        "com.android.dialer",
        "com.vivo.dialer",
    )

    override fun install() {
        WindowBgHook.install(id)
        ImageMapHook.install(id)
        TextMapHook.install(id)
    }
}
