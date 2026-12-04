package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 系统卡片。
 *
 * 真机实测：
 *  卡片 A  设置 → 关于手机顶部
 *          #vv_origin_ocean_card_view（FrameLayout，卡片本体）
 *          子 #origin_logo_image（ORIGIN OS7 标识）
 *  卡片 B  设置 → 系统升级页顶部
 *          #wallpaper_layout_parent（RelativeLayout，卡片本体）
 *          子 #product_market_name（显示机型，如 15）
 */
object SystemCardModule : FeatureModule {
    override val id = "system_card"
    override val scopes = setOf("com.android.settings", "com.bbk.updater")
    override val iconIds = setOf(
        // 卡片本体
        "vv_origin_ocean_card_view",
        "wallpaper_layout_parent",
        // 兼容旧资源名
        "banner", "img_card", "upd_card", "origin_logo", "product_model", "iv_origin",
    )
}
