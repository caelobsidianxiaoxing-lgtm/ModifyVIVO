package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 设置界面背景 + 覆盖范围 */
object BackgroundModule : FeatureModule {
    override val id = "background"
    override val scopes = setOf("com.android.settings")
    override val windowBackground = true
    override val alphaIds = setOf("section_view", "section_header")
}
