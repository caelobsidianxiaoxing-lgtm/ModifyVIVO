package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 基础一级菜单文字 + 文字透明度 */
object MenuTextModule : FeatureModule {
    override val id = "menu_text"
    override val scopes = setOf("com.android.settings")
    override val textIds = setOf("title", "summary", "subtitle", "search")
}
