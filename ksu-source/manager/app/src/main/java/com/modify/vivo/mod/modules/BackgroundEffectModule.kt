package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 背景图与效果：素材由 UI 生成 bg.png，这里只负责窗口层 */
object BackgroundEffectModule : FeatureModule {
    override val id = "bg_effect"
    override val scopes = setOf("com.android.settings")
    override val windowBackground = true
}
