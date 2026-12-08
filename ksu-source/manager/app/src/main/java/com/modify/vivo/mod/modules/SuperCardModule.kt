package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 超级卡包（SuperCard.apk 实测）。
 *
 * 面板背景：cardBgView / cardPanel / cardPageContainer / backgroundView / img_bg
 * 支付卡：pay_card / pay_container
 * 相机卡：camera_card
 *
 * 记忆卡只在卡包管理页显示，桌面划出的面板看不到，不处理。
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
        // 面板背景
        // 注意：screenShotBgView / fake_blur_* 是「模糊底 / 截图底」，**不是**面板背景，
        // 贴上去就是用户抱怨的「把模糊背景换掉了」。Engine/ExtraHooks 里也已拉黑。
        "cardBgView", "cardPanel", "cardPageContainer", "backgroundView",
        "img_bg", "backImage",
        // 支付卡 / 相机卡
        "pay_card", "pay_container", "bg_paycard",
        "camera_card", "bg_camera_card",
        // 兼容
        "card", "img_card", "super_card",
    )
}
