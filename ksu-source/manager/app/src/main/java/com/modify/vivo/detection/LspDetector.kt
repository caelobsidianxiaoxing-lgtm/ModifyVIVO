package com.modify.vivo.detection

import android.os.Process
import android.util.Log
import com.modify.vivo.ksuApp
import java.io.File

/**
 * LSP 框架检测工具类（注入层已删，但检测逻辑保留）
 *
 * 「可用」只认一件事：LSPosed/LSPatch 真的把模块注入到了本应用进程里 ——
 * 判定方式是注入入口在注入时把当前 pid 写进 files/lsp_injected.pid，
 * 本类读取该文件并比对进程 pid。没注入时永远对不上，不会误报。
 *
 * 注意：本版本没有注入层（mod/、hook/ 已删），所以正常情况下恒为 false，
 * 这套逻辑留着是为了以后接回注入层时直接可用。
 */
object LspDetector {
    private const val TAG = "LspDetector"

    /** 与注入层约定的标记文件名（原 ModifyVivoHook.MARKER_NAME） */
    const val MARKER_NAME = "lsp_injected.pid"

    private val MANAGER_PACKAGES = listOf(
        "org.lsposed.manager",
        "com.lsposed.manager",
        "org.lsposed.lspatch",
    )

    /** 标记文件内容 == 当前进程 pid，说明模块已注入本进程 */
    fun isLspInjected(): Boolean {
        return try {
            val file = File(ksuApp.filesDir, MARKER_NAME)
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
