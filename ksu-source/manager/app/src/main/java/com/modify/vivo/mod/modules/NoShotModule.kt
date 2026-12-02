package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.engine.Engine

/** 强制截屏：去 FLAG_SECURE，所有进程生效（受开关文件控制） */
object NoShotModule : FeatureModule {
    override val id = "noshot"
    override val scopes = setOf("*")
    override val needsMonitors = false

    override fun install() {
        // 不要在 ModifyVIVO 自己进程里装，否则会把自己的窗口/对话框 Hook 坏掉
        if (Engine.packageName == "com.modify.vivo") return
        Engine.installNoShot()
    }
}
