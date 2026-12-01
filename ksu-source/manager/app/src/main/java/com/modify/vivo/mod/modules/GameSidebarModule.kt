package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 游戏侧边栏背景 */
object GameSidebarModule : FeatureModule {
    override val id = "game_sidebar"
    override val scopes = setOf("com.vivo.gamecube", "com.vivo.gameassist", "com.bbk.gamecube")
    override val windowBackground = true
    override val iconIds = setOf("backdrop", "game")
}
