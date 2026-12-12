package com.modify.vivo.ui.navigation3

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

/**
 * 只保留管理器自己用到的几个可跳转页面。
 * 四个 tab（首页 / 模块 / 更多 / 设置）都在 [com.modify.vivo.ui.MainScreen] 的 Pager 里，
 * 不占路由；这里只有压在 Pager 上面的三个二级页。
 */
@Serializable
sealed interface Route : NavKey, Parcelable {

    /** 根页面：四 tab Pager */
    @Parcelize
    @Serializable
    data object Main : Route

    @Parcelize
    @Serializable
    data object About : Route

    @Parcelize
    @Serializable
    data object ColorPalette : Route

    /** 模块 → 系统卡片修改 */
    @Parcelize
    @Serializable
    data object SystemCard : Route

    /** 模块 → 关于本机信息 */
    @Parcelize
    @Serializable
    data object DeviceInfo : Route

    /** 模块 → 账号区文字与头像 */
    @Parcelize
    @Serializable
    data object AccountInfo : Route

    /** 模块 → 基础一级菜单文字 */
    @Parcelize
    @Serializable
    data object MenuText : Route

    /** 模块 → 一级菜单图标与箭头 */
    @Parcelize
    @Serializable
    data object MenuIcon : Route
}
