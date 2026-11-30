package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook
import com.modify.vivo.mod.WindowBgHook

/** 游戏侧边栏背景（左右两侧独立透明度由 alpha.txt / alpha_map.txt 控制） */
object GameSidebarModule : FeatureModule {
    override val id = "game_sidebar"
    override val scopes = setOf(
        "com.vivo.gamecube",
        "com.vivo.gameassist",
        "com.bbk.gamecube",
    )

    override fun install() {
        WindowBgHook.install(id)
        ImageMapHook.install(id)
    }
}
