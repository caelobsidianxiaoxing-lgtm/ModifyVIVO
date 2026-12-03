package com.modify.vivo.hook

/**
 * LSPosed 模块入口。
 *
 * 职责：
 *  1. 自身进程被注入时写 pid 标记，供 App 判断“LSP 已注入”；
 *  2. 把当前进程交给 ModuleRegistry，按包名分发到各 FeatureModule。
 *
 * 注意：所有模块安装都包在 runCatching 中，任何异常都不会让目标进程崩溃。
 */

import android.content.Context
import android.os.Process
import com.modify.vivo.mod.ModLog
import com.modify.vivo.mod.ModuleRegistry
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File

/**
 * LSPosed / LSPatch 模块入口。
 *
 * 1. 被注入到 ModifyVIVO 自身进程时，写 pid 标记，供 App 内检测“LSP 已注入”。
 * 2. 按进程分发到各个 FeatureModule，每个功能一个模块、各自安装 Hook，
 *    单个模块失败不会影响其他模块（见 ModuleRegistry）。
 */
class ModifyVivoHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == TARGET_PACKAGE) {
            runCatching { writeInjectionMarker() }
        }

        runCatching {
            ModuleRegistry.installFor(
                lpparam.packageName,
                lpparam.processName ?: lpparam.packageName,
                lpparam.classLoader,
            )
        }.onFailure {
            ModLog.e("模块调度失败: ${lpparam.packageName}", it)
        }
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
