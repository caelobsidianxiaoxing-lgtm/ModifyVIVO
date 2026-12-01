package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 指纹弹窗背景 */
object FingerprintModule : FeatureModule {
    override val id = "fingerprint"
    override val scopes = setOf("com.android.systemui", "com.vivo.fingerprintui", "com.vivo.fingerprintservice")
    override val windowBackground = true
    override val iconIds = setOf("finger", "fp")
}
