package com.modify.vivo.ui.navigation3

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

/**
 * 只保留管理器自己用到的几个页面。
 * KSU 那套（模块、脚本、WebUI、Superuser、刷机…）已经全部移除。
 */
@Serializable
sealed interface Route : NavKey, Parcelable {

    @Parcelize
    @Serializable
    data object Main : Route

    /** 某个功能模块的配置页（moduleId 同时是 /data/bbkcore/modifyvivo 下的目录名） */
    @Parcelize
    @Serializable
    data class ModuleConfig(val moduleId: String, val title: String) : Route

    @Parcelize
    @Serializable
    data object About : Route

    @Parcelize
    @Serializable
    data object ColorPalette : Route

    @Parcelize
    @Serializable
    data object Settings : Route
}
