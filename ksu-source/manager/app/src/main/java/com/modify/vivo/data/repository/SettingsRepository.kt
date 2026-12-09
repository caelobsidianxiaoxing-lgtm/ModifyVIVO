package com.modify.vivo.data.repository

/**
 * 管理器自身的界面偏好（不含任何 root / KSU 能力开关）。
 * 这些值只影响这个 App 怎么显示；注入用的配置一律走 /data/bbkcore/modifyvivo。
 */
interface SettingsRepository {
    var uiMode: String
    var themeMode: Int
    var miuixMonet: Boolean
    var keyColor: Int
    var colorStyle: String
    var colorSpec: String
    var enablePredictiveBack: Boolean
    var enableSwipeDismiss: Boolean
    var pagerInterceptionMode: Int
    var enableBlur: Boolean
    var enableFloatingBottomBar: Boolean
    var enableFloatingBottomBarBlur: Boolean
    var enableNavigationBadge: Boolean
    var navigationRailExpanded: Boolean
    var pageScale: Float
    var moduleDescriptionMaxLines: Int

    // ---- 纯 UI 开关（不做任何系统改动，只记本地偏好）----
    var uiNoShot: Boolean
    var uiBlockUpdater: Boolean
    var uiAllPaused: Boolean
}
