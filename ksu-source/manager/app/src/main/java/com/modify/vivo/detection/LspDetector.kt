package com.modify.vivo.detection

import android.os.Process
import android.util.Log
import com.modify.vivo.hook.ModifyVivoHook
import com.modify.vivo.ksuApp
import java.io.File

/**
 * LSP 框架检测工具类
 *
 * “可用”只认一件事：LSPosed/LSPatch 真的把模块注入到了本应用进程里。
 * 判定方式是模块入口 [ModifyVivoHook] 在注入时写入当前 pid，
 * 本类读取该文件并比对 pid —— 未启用模块时永远对不上，不会再误报。
 */
object LspDetector {
    private const val TAG = "LspDetector"

    private val MANAGER_PACKAGES = listOf(
        "org.lsposed.manager",
        "com.lsposed.manager",
        "org.lsposed.lspatch",
    )

    /** 标记文件内容 == 当前进程 pid，说明模块已注入本进程 */
    fun isLspInjected(): Boolean {
        return try {
            val file = File(ksuApp.filesDir, ModifyVivoHook.MARKER_NAME)
            if (!file.exists()) return false
            val recordedPid = file.readText().trim().toIntOrNull() ?: return false
            recordedPid == Process.myPid()
        } catch (e: Throwable) {
            Log.w(TAG, "read injection marker failed", e)
            false
        }
    }

    /** 框架本体是否已安装（只用于展示，不代表已注入） */
    fun isLspFrameworkInstalled(): Boolean = try {
        val pm = ksuApp.packageManager
        MANAGER_PACKAGES.any { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
    } catch (e: Exception) {
        false
    }

    /** 已注入才视为可用 */
    fun isLspAvailable(): Boolean = isLspInjected()
}
