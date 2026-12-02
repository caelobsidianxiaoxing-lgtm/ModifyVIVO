package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule
import com.modify.vivo.mod.engine.Engine

/** 强制截屏：去 FLAG_SECURE，所有进程生效（受开关文件控制） */
object NoShotModule : FeatureModule {
    override val id = "noshot"
    override val scopes = setOf("*")
    override val needsMonitors = false

    override fun install() {
        Engine.installNoShot()
    }
}
