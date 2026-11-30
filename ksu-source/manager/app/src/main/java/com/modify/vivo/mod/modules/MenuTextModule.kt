package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.TextMapHook

/** 整个菜单文字更改（一级条目、子页面小字、状态栏文字） */
object MenuTextModule : FeatureModule {
    override val id = "menu_text"
    override val scopes = setOf("com.android.settings")

    override fun install() {
        TextMapHook.install(id)
    }
}
