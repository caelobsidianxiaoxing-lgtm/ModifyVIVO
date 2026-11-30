package com.modify.vivo.mod.modules

import com.modify.vivo.mod.AlphaMapHook
import com.modify.vivo.mod.FeatureModule

/** 点击框透明度：一级与二三级界面分开配置 */
object ClickAlphaModule : FeatureModule {
    override val id = "click_alpha"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        AlphaMapHook.install(id)
    }
}
