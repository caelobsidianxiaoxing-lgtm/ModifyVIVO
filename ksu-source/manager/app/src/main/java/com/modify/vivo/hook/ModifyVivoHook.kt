package com.modify.vivo.hook

import android.content.Context
import android.os.Process
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File

/**
 * LSPosed / LSPatch 模块入口。
 *
 * 只做一件事：当框架真的把模块注入到 ModifyVIVO 自己的进程时，
 * 写一个带当前 pid 的标记文件。App 内的检测器只有在 pid 对得上时
 * 才认为“LSP 已注入”，因此未启用模块时不会再误报。
 */
class ModifyVivoHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PACKAGE) return
        runCatching { writeInjectionMarker() }
    }

    private fun writeInjectionMarker() {
        val filesDir = currentAppContext()?.filesDir
            ?: File("/data/user/0/$TARGET_PACKAGE/files")
        if (!filesDir.exists()) filesDir.mkdirs()
        File(filesDir, MARKER_NAME).writeText(Process.myPid().toString())
    }

    private fun currentAppContext(): Context? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getMethod("currentApplication").invoke(null) as? Context
    }.getOrNull()

    companion object {
        const val TARGET_PACKAGE = "com.modify.vivo"
        const val MARKER_NAME = "lsp_injected.pid"
    }
}
