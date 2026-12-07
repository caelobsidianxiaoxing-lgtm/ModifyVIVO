package com.modify.vivo.ui.screen.module

/** 不同模块展示不同的配置区块，避免所有二级页长一样 */
enum class ConfigSection {
    BACKGROUND,
    AVATAR,
    TEXT_MAP,
    ICON_MAP,
    ALPHA_MAP,
    SCOPE,
}

data class ModuleSpec(
    val sections: List<ConfigSection>,
    val subtitle: String = "",
)

fun specFor(moduleId: String): ModuleSpec = when (moduleId) {
    "background" -> ModuleSpec(
        listOf(ConfigSection.BACKGROUND, ConfigSection.TEXT_MAP, ConfigSection.SCOPE),
        "设置界面的背景图与文字样式",
    )

    "bg_effect" -> ModuleSpec(
        listOf(ConfigSection.BACKGROUND, ConfigSection.SCOPE),
        "背景图裁切、顶部渐隐与整体透明度",
    )

    "game_sidebar" -> ModuleSpec(
        listOf(ConfigSection.BACKGROUND, ConfigSection.ICON_MAP, ConfigSection.SCOPE),
        "游戏侧边栏背景与图标",
    )

    "account" -> ModuleSpec(
        listOf(ConfigSection.AVATAR, ConfigSection.TEXT_MAP, ConfigSection.SCOPE),
        "账号区两行文字与头像",
    )

    "menu_text" -> ModuleSpec(
        listOf(ConfigSection.TEXT_MAP, ConfigSection.SCOPE),
        "一级条目、子页面小字、状态栏文字",
    )

    "device_info" -> ModuleSpec(
        listOf(ConfigSection.TEXT_MAP, ConfigSection.SCOPE),
        "型号、处理器、内存、存储等参数",
    )

    "system_card" -> ModuleSpec(
        listOf(ConfigSection.ICON_MAP, ConfigSection.SCOPE),
        "关于本机顶部图片与升级页卡片",
    )

    "click_alpha" -> ModuleSpec(
        listOf(ConfigSection.ALPHA_MAP, ConfigSection.SCOPE),
        "一级与二三级界面点击框透明度分开调节",
    )

    "super_card" -> ModuleSpec(
        listOf(ConfigSection.ICON_MAP, ConfigSection.SCOPE),
        "右下角划出的卡片面板底图",
    )

    "fingerprint" -> ModuleSpec(
        listOf(ConfigSection.BACKGROUND, ConfigSection.ICON_MAP, ConfigSection.SCOPE),
        "支付时液态小弹窗背景",
    )

    "dialpad" -> ModuleSpec(
        listOf(ConfigSection.BACKGROUND, ConfigSection.ICON_MAP, ConfigSection.TEXT_MAP, ConfigSection.SCOPE),
        "拨号键区与底部背景图",
    )

    "recents" -> ModuleSpec(
        listOf(ConfigSection.SCOPE),
        "后台任务卡片：应用名 / 锁 / 清除栏 / 圆角 / 层叠",
    )

    else -> ModuleSpec(listOf(ConfigSection.TEXT_MAP, ConfigSection.SCOPE))
}
