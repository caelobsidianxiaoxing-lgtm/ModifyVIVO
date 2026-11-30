package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.ImageMapHook
import com.modify.vivo.mod.WindowBgHook

/** 指纹弹窗（支付液态小弹窗）背景 */
object FingerprintModule : FeatureModule {
    override val id = "fingerprint"
    override val scopes = setOf(
        "com.android.systemui",
        "com.vivo.fingerprintui",
        "com.vivo.fingerprintservice",
    )

    override fun install() {
        WindowBgHook.install(id)
        ImageMapHook.install(id)
    }
}
