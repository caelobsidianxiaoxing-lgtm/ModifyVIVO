package com.modify.vivo.hook.core

import android.content.Context
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * 在目标进程里定位「我们模块自己的 APK」。
 *
 * 两条路，都不需要 root：
 *  1. LSPosed 运行时的 `lpparam.modulePath`（工程里的 xposed-api 桩没有这个字段，所以反射读）；
 *  2. 退回到 PackageManager 查 `com.modify.vivo` 的 sourceDir（系统应用一般能查任意包）。
 */
object ModuleApk {

    private const val MODULE_PKG = "com.modify.vivo"
    private var cachedPath: String? = null

    fun path(context: Context, lpparam: XC_LoadPackage.LoadPackageParam): String? {
        cachedPath?.let { return it }
        val fromParams = runCatching {
            lpparam.javaClass.getField("modulePath").get(lpparam) as? String
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val resolved = fromParams ?: fromPm(context)
        if (resolved != null) cachedPath = resolved
        return resolved
    }

    private fun fromPm(context: Context): String? = runCatching {
        context.packageManager.getApplicationInfo(MODULE_PKG, 0).sourceDir
    }.onFailure {
        XposedBridge.log("[ModifyVIVO] 定位模块 APK 失败：$it")
    }.getOrNull()
}
