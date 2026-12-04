package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 超级卡包 / 钱包卡包底图。
 *
 * 真机安装的相关包：
 *   com.vivo.upslide     桌面划出的卡包面板（实测存在）
 *   com.vivo.card        卡包应用
 *   com.vivo.cardstore   卡包存储/卡片渲染
 *
 * 面板背景 id：screenShotBgView（实测）
 * 卡包底图资源名：bg_paycard* / bg_camera_card*
 */
object SuperCardModule : FeatureModule {
    override val id = "super_card"
    override val scopes = setOf(
        "com.vivo.upslide",
        "com.vivo.card",
        "com.vivo.cardstore",
        "com.android.systemui",
        "com.bbk.launcher2",
    )
    override val iconIds = setOf(
        "backImage",
        "single_card",
        "card_top",
        "card_middle",
        "card_bottom",
        "screenShotBgView",
        "bg_paycard",
        "bg_camera_card",
        "cardBgView",
        "backgroundView",
        "cardPanel",
        "cardPageContainer",
        "card",
        "img_card",
        "super_card",
    )
}
