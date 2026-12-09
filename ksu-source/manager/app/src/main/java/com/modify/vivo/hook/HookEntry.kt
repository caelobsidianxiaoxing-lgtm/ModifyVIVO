package com.modify.vivo.hook

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed 模块入口 —— **本版本什么注入都不做**。
 *
 * 存在的意义只有一个：让本应用在 LSPosed 里能被识别成一个模块，
 * 从而可以给它「LSP 权限」（启用 + 勾作用域）。管理器再读 LSPosed 的配置库
 * 来判断这份权限到底有没有拿到。
 *
 * 所以这里的 handleLoadPackage 直接返回，不 hook 任何方法、不改目标进程的任何东西。
 */
class HookEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // 不注入：只留一行日志，方便排查「模块有没有被 LSPosed 加载」
        runCatching {
            XposedBridge.log("[ModifyVIVO] 模块已加载进程：${lpparam.packageName}（本版本不做任何注入）")
        }
    }
}
