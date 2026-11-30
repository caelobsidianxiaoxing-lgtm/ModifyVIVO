package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.TextMapHook
import com.modify.vivo.mod.WindowBgHook

/** 设置界面背景与文字样式 */
object BackgroundModule : FeatureModule {
    override val id = "background"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        WindowBgHook.install(id)
        TextMapHook.install(id)
    }
}
