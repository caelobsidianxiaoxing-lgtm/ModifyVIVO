package com.modify.vivo.hook

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * LSPosed / LSPatch 模块入口。
 *
 * 目前只作为模块注册点存在：让 ModifyVIVO 出现在 LSPosed 的模块列表里，
 * 暂不向任何应用注入代码，避免影响系统稳定性。
 */
class ModifyVivoHook : IXposedHookLoadPackage {
    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // 预留：后续在这里按需注入设置/状态栏美化逻辑。
    }
}
