package com.modify.vivo.hook

import android.app.Application
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File

/**
 * LSPosed 入口（assets/xposed_init 里指向 com.modify.vivo.hook.HookEntry）。
 *
 * 两种加载：
 *  1. 注入本模块自己（com.modify.vivo）→ 写一个 pid 标记文件，管理器据此判断「到底有没有被注入」；
 *  2. 注入目标包 → 交给 Engine。
 */
class HookEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        try {
            when {
                lpparam.packageName == MODULE_PKG -> installSelfMarker(lpparam)
                Scope.isEnabled(lpparam.packageName) -> Engine.install(lpparam)
            }
        } catch (t: Throwable) {
            XposedBridge.log("${Engine.TAG} handleLoadPackage 失败：$t")
        }
    }

    /** 注入到管理器自己时，把当前 pid 写进 files/lsp_injected.pid */
    private fun installSelfMarker(lpparam: XC_LoadPackage.LoadPackageParam) {
        XposedBridge.hookAllMethods(
            Application::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    runCatching {
                        val app = param.thisObject as? Application ?: return
                        val file = File(app.filesDir, MARKER_NAME)
                        file.writeText(android.os.Process.myPid().toString())
                        XposedBridge.log("${Engine.TAG} 标记已写入 ${file.absolutePath}")
                    }
                }
            },
        )
        XposedBridge.log("${Engine.TAG} 已注入管理器自身")
    }

    private companion object {
        const val MODULE_PKG = "com.modify.vivo"
        const val MARKER_NAME = "lsp_injected.pid"
    }
}
