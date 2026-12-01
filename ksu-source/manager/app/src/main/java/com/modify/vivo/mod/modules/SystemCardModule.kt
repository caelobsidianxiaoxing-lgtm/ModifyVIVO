package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 系统卡片修改 */
object SystemCardModule : FeatureModule {
    override val id = "system_card"
    override val scopes = setOf("com.android.settings", "com.bbk.updater")
    override val iconIds = setOf("banner", "img_card", "upd_card", "origin_logo", "product_model", "iv_origin")
}
