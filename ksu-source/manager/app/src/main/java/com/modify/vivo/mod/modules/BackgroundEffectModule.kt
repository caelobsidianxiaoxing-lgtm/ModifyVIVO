package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.WindowBgHook

/** 背景图片、顶部渐隐、整体透明度 */
object BackgroundEffectModule : FeatureModule {
    override val id = "bg_effect"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        WindowBgHook.install(id)
    }
}
