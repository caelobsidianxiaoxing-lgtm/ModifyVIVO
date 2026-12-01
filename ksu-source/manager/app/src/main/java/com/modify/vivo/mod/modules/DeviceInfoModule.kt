package com.modify.vivo.mod.modules

import com.modify.vivo.mod.FeatureModule

/** 关于本机信息 */
object DeviceInfoModule : FeatureModule {
    override val id = "device_info"
    override val scopes = setOf("com.android.settings")
    override val textIds = setOf("summary", "summary_ex", "about_value")
}
