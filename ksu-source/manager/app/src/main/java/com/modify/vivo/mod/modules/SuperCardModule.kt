package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook

/** 超级卡包底图 */
object SuperCardModule : FeatureModule {
    override val id = "super_card"
    override val scopes = setOf(
        "com.android.systemui",
        "com.vivo.supercard",
        "com.bbk.launcher2",
    )

    override fun install() {
        ImageMapHook.install(id)
    }
}
