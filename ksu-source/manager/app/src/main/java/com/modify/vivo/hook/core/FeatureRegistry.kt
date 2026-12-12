package com.modify.vivo.hook.core

/**
 * 功能注册表。
 *
 * 这里**只有字符串类名，故意不 import 任何功能类**，好处是：
 *  - 删掉某个功能目录 → 顺手删掉这里一行字符串，其余功能照常编译、照常运行；
 *  - 只删目录忘了删这里 → 加载时 ClassNotFoundException 被吞掉（打一条日志），只丢这一个功能；
 *  - 加功能 → 只加一行字符串，不用改入口。
 */
object FeatureRegistry {

    val FEATURES: List<String> = listOf(
        // 关于手机 → 顶部「系统版本」图片替换 + 卡片内颜色蔓延
        "com.modify.vivo.hook.feature.settings_about_logo.SettingsAboutLogo",
        // 关于手机 → 型号 / 参数行文字、底部图标、问号气泡自定义
        "com.modify.vivo.hook.feature.settings_about_device.SettingsAboutDevice",
        // 设置首页 → 账号区名字 / 小标题 / 圆形头像
        "com.modify.vivo.hook.feature.settings_home_account.SettingsHomeAccount",
        // 设置一级菜单文字改名（+ 二级 / 三级页面按「页面 + 原文」替换）
        "com.modify.vivo.hook.feature.settings_menu_text.SettingsMenuText",
        // 设置一级菜单 → 左侧图标 / 右侧箭头（文字或图标）
        "com.modify.vivo.hook.feature.settings_menu_icon.SettingsMenuIcon",
    )
}
