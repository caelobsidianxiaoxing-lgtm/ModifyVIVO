package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 指纹弹窗背景（修正版）
 *
 * 修复点：
 * 1. 指纹弹窗实际运行在 com.android.systemui；
 * 2. 卡片 id 是 vivo_global_auth_container，不是 finger/fp；
 * 3. WindowBg 需要允许 systemui 的生物识别窗口（见 Engine.kt 修改说明）。
 */
object FingerprintModule : FeatureModule {
    override val id = "fingerprint"
    override val scopes = setOf(
        "com.android.systemui",
        "com.vivo.fingerprintui",
        "com.vivo.fingerprintservice",
    )
    override val windowBackground = true
    override val iconIds = setOf(
        "finger",
        "fp",
        "vivo_global_auth_container",
    )
}
