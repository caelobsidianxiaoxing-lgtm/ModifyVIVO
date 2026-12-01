package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 账号区文字与头像 */
object AccountModule : FeatureModule {
    override val id = "account"
    override val scopes = setOf("com.android.settings")
    override val textIds = setOf("account_title", "summary_ex")
    override val iconIds = setOf("avatar", "account_avatar", "account_icon")
}
