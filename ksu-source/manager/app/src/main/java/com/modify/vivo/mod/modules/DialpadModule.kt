package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 电话拨号界面 */
object DialpadModule : FeatureModule {
    override val id = "dialpad"
    override val scopes = setOf("com.android.contacts", "com.android.phone", "com.android.dialer", "com.vivo.dialer")
    override val windowBackground = true
    override val iconIds = setOf("image_bottom", "dialpad", "dial", "keypad")
    override val textIds = setOf("dial_title")
}
