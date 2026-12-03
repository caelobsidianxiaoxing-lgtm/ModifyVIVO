package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 超级卡包底图（修正版）
 *
 * 修复点：
 * 1. 面板真实进程是 com.vivo.upslide，不是 com.vivo.supercard；
 * 2. 面板背景 id 是 screenShotBgView；
 * 3. 卡包底图资源名是 bg_paycard* / bg_camera_card*。
 */
object SuperCardModule : FeatureModule {
    override val id = "super_card"
    override val scopes = setOf(
        "com.vivo.upslide",
        "com.vivo.card",
        "com.android.systemui",
        "com.bbk.launcher2",
    )
    override val iconIds = setOf(
        "card",
        "img_card",
        "super_card",
        "screenShotBgView",
        "bg_paycard",
        "bg_camera_card",
    )
}
