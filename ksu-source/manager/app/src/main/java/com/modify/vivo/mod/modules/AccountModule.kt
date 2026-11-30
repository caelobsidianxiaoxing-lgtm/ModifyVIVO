package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook
import com.modify.vivo.mod.TextMapHook

/** 账号区文字（两行）与头像 */
object AccountModule : FeatureModule {
    override val id = "account"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        TextMapHook.install(id)
        ImageMapHook.install(id)
    }
}
