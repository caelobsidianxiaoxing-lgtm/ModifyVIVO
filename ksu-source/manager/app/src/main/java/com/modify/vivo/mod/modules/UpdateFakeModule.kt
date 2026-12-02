package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 系统升级伪装：版本号 999.99 + 隐藏红点 */
object UpdateFakeModule : FeatureModule {
    override val id = "update_fake"
    override val scopes = setOf("com.bbk.updater", "com.android.settings")
}
