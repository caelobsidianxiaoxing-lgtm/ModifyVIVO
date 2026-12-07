package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/**
 * 后台任务卡片（多任务 / Recents）。
 *
 * 宿主是 com.vivo.recents（QuickstepPlugin.apk），真机 id：
 *   fan_task_recycler_view  任务列表
 *   snapshot                卡片截图
 *   item_label / item_title / label / task_description  卡片文字
 *   icon / icon_img / icon_frame                        卡片图标
 *   lock                                                卡片上的锁图标
 *
 * 具体处理在 Engine.applyRecents()，这里只声明作用域。
 * 开关文件：/data/bbkcore/modifyvivo/recents 目录下的 hide_app_name.on 等
 */
object RecentsModule : FeatureModule {
    override val id = "recents"
    override val scopes = setOf("com.vivo.recents")
    override val windowBackground = false
}
