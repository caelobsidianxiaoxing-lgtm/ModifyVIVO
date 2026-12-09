package com.modify.vivo.hook

import android.app.Application
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed 模块入口 —— **不修改任何目标应用**，只上报「自己被加载了」。
 *
 * 作用：
 *   1. 让本应用在 LSPosed 里能被识别成模块（可以给它 LSP 权限）；
 *   2. 被注入时往 [PingProvider] 写一条回执，管理器据此确认「注入确实生效」。
 *
 * 不做的事：不 hook 任何方法、不改任何 View / 资源 / 属性。
 */
class HookEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        runCatching {
            XposedBridge.log("[ModifyVIVO] 已加载到 ${lpparam.packageName}（仅回执，不注入）")
            // 只挂 Application.onCreate 拿一个合法 Context，用完立刻不做事
            XposedHelpers.findAndHookMethod(
                Application::class.java,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.thisObject as? Application ?: return
                        runCatching {
                            app.contentResolver.insert(PingProvider.uri(app.packageName), null)
                        }
                    }
                },
            )
        }
    }
}
