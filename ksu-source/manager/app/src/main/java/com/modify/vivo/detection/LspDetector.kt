package com.modify.vivo.detection

import android.util.Log
import com.modify.vivo.ksuApp
import com.modify.vivo.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils

/**
 * LSP 框架检测工具类
 *
 * 同时兼容 LSPosed 的两种安装方式：
 *  - Zygisk 版（/data/adb/modules/zygisk_lsposed）
 *  - Riru 版（/data/adb/modules/riru_lsposed）
 * 并额外检测 LSPosed 管理器 App，即使应用暂时拿不到 root 也能判断“已安装”。
 */
object LspDetector {
    private const val TAG = "LspDetector"

    private val MANAGER_PACKAGES = listOf(
        "org.lsposed.manager",
        "com.lsposed.manager",
        "org.lsposed.lspatch",
    )

    private val INSTALL_DIRS = listOf(
        "/data/adb/lspd",
        "/data/adb/lsposed",
        "/data/adb/modules/zygisk_lsposed",
        "/data/adb/modules/riru_lsposed",
        "/data/adb/modules/lsposed",
    )

    /**
     * 框架是否已安装：优先用 root 检查安装目录，拿不到 root 时退化为检测管理器 App
     */
    fun isLspFrameworkInstalled(): Boolean {
        val shell = runCatching { getRootShell() }.getOrNull()
        if (shell != null) {
            val cmd = INSTALL_DIRS.joinToString(" ") { "[ -d $it ] && echo YES" }
            val out = runCatching {
                ShellUtils.fastCmd(shell, "$cmd 2>/dev/null || true")
            }.getOrDefault("")
            if (out.contains("YES")) return true
        }
        return isManagerInstalled()
    }

    /**
     * lspd 守护进程是否正在运行
     */
    fun isLspFrameworkActive(): Boolean {
        val shell = runCatching { getRootShell() }.getOrNull() ?: return false
        val out = runCatching {
            ShellUtils.fastCmd(shell, "ps -A 2>/dev/null | grep -q '[l]spd' && echo ACTIVE || true")
        }.getOrDefault("")
        return out.contains("ACTIVE")
    }

    private fun isManagerInstalled(): Boolean {
        return try {
            val pm = ksuApp.packageManager
            MANAGER_PACKAGES.any { pkg ->
                runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
            }
        } catch (e: Exception) {
            Log.w(TAG, "package check failed", e)
            false
        }
    }

    /**
     * LSP 框架是否可用：已安装即视为可用（进程检测只是补充判断）
     */
    fun isLspAvailable(): Boolean {
        val installed = isLspFrameworkInstalled()
        if (!installed) return false
        return true
    }
}
