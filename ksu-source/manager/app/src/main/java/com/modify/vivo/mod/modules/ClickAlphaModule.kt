package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 点击框透明度 */
object ClickAlphaModule : FeatureModule {
    override val id = "click_alpha"
    override val scopes = setOf("com.android.settings")
    override val alphaIds = setOf("section_view", "section_header", "click", "card")
}
