package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook

/** 关于本机顶部图片、系统升级页大卡片背景 */
object SystemCardModule : FeatureModule {
    override val id = "system_card"
    override val scopes = setOf(
        "com.android.settings",
        "com.bbk.updater",
    )

    override fun install() {
        ImageMapHook.install(id)
    }
}
