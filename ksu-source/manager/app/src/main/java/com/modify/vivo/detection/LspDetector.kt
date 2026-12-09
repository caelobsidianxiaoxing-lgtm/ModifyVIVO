package com.modify.vivo.detection

import com.modify.vivo.util.RootShell

/**
 * LSP 框架检测（只检测，不注入）。
 *
 * 本版本不做任何 hook，所以「检测」只回答两个问题：
 *   1. LSPosed / LSPatch 管理器装了没（PackageManager 可查，不需要 root）
 *   2. 守护进程在不在跑（要读 /data/adb/lspd，必须 root）
 *
 * 原来那套「本进程是否被注入」依赖注入层写 pid 标记，本版本没有注入层，已移除。
 */
object LspDetector {

    private val MANAGER_PACKAGES = listOf(
        "org.lsposed.manager",
        "com.lsposed.manager",
        "org.lsposed.lspatch",
    )

    fun isLspFrameworkInstalled(): Boolean = try {
        val pm = com.modify.vivo.appCtx.packageManager
        MANAGER_PACKAGES.any { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
    } catch (_: Throwable) {
        false
    }

    fun isDaemonRunning(): Boolean = runCatching {
        val hasDir = RootShell.exec("[ -d /data/adb/lspd ] && echo 1 || echo 0").trim() == "1"
        if (!hasDir) return@runCatching false
        RootShell.exec("pidof lspd").trim().isNotEmpty()
    }.getOrDefault(false)

    fun isLspAvailable(): Boolean = isLspFrameworkInstalled() || isDaemonRunning()
}
