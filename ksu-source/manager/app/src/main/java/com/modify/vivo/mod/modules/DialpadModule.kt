package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 拨号界面。
 *
 * 真机没有独立 com.vivo.dialer，拨号在 com.android.phone 内。
 * 数字键的图片在不同 ROM 上名不同，这里一起注册：
 *   dialpad_key / dial_key / keypad_key / key_0..key_9
 */
object DialpadModule : FeatureModule {
    override val id = "dialpad"
    override val scopes = setOf(
        "com.android.phone",
        "com.android.contacts",
        "com.android.dialer",
        "com.vivo.dialer",
    )
    override val windowBackground = true
    override val iconIds = setOf(
        "dialpad_key",
        "dial_key",
        "keypad_key",
        "key_0", "key_1", "key_2", "key_3", "key_4",
        "key_5", "key_6", "key_7", "key_8", "key_9",
        "dialpad", "dial", "keypad", "image_bottom",
    )
    override val textIds = setOf("dial_title")
}
