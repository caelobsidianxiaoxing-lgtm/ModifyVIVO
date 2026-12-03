package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 指纹弹窗 / 指纹界面背景。
 *
 * 真机安装的指纹相关包：
 *   com.android.systemui      生物识别弹窗（BiometricPrompt）宿主
 *   com.vivo.fingerprintui    指纹 UI
 *   com.vivo.fingerprint      指纹服务
 *   com.vivo.fingerprintvit   指纹设置/校验
 *
 * 卡片 id：vivo_global_auth_container（实测）
 */
object FingerprintModule : FeatureModule {
    override val id = "fingerprint"
    override val scopes = setOf(
        "com.android.systemui",
        "com.vivo.fingerprintui",
        "com.vivo.fingerprint",
        "com.vivo.fingerprintservice",
        "com.vivo.fingerprintvit",
    )
    override val windowBackground = true
    override val iconIds = setOf(
        "vivo_global_auth_container",
        "finger",
        "fp",
        "fingerprint",
        "auth",
    )
}
