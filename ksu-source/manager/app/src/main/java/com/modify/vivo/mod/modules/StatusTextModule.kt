package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 设置里的状态小字：已开启 / 已关闭 / 已连接 / 未连接 等 */
object StatusTextModule : FeatureModule {
    override val id = "status_text"
    override val scopes = setOf("com.android.settings")
    override val textIds = setOf("subtitle", "summary", "description", "state", "status")
}
