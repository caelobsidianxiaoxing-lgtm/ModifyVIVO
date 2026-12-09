package com.modify.vivo.detection

import com.modify.vivo.util.RootShell

/**
 * LSP 权限检测（只检测，不注入）。
 *
 * 本版本虽然登记成了 LSPosed 模块，但注入入口什么都不做，
 * 所以「有没有拿到 LSP 权限」不能靠自己进程被注入来判断，而是**直接读 LSPosed 的配置库**：
 *
 *   /data/adb/lspd/config/modules_config.db
 *     modules 表：本模块有没有被 LSPosed 登记
 *     scope   表：本模块勾了几个作用域
 *
 * 需要 root 才能读。没 root 时一律返回「未知/没有」。
 */
object LspDetector {

    private const val DB = "/data/adb/lspd/config/modules_config.db"
    private const val SQLITE = "/system/bin/sqlite3"
    private const val SELF = "com.modify.vivo"

    private val MANAGER_PACKAGES = listOf(
        "org.lsposed.manager",
        "com.lsposed.manager",
        "org.lsposed.lspatch",
    )

    /** LSPosed 管理器是否已安装（不需要 root） */
    fun isLspFrameworkInstalled(): Boolean = try {
        val pm = com.modify.vivo.appCtx.packageManager
        MANAGER_PACKAGES.any { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
    } catch (_: Throwable) {
        false
    }

    private fun query(sql: String): String =
        RootShell.exec("$SQLITE '$DB' \"$sql\" 2>/dev/null").trim()

    /** 本模块有没有被 LSPosed 登记成模块 */
    fun isModuleRegistered(): Boolean =
        query("select count(*) from modules where module_pkg_name='$SELF';").toIntOrNull() == 1

    /** 本模块勾了几个作用域（0 = 没授权任何应用） */
    fun scopeCount(): Int =
        query("select count(*) from scope where module_pkg_name='$SELF';").toIntOrNull() ?: 0

    /** 真正拿到 LSP 权限 = 已被登记 且 至少勾了一个作用域 */
    fun hasLspPermission(): Boolean =
        runCatching { isModuleRegistered() && scopeCount() > 0 }.getOrDefault(false)

    /** 守护进程在不在跑（只用于展示细节） */
    fun isDaemonRunning(): Boolean = runCatching {
        RootShell.exec("[ -d /data/adb/lspd ] && echo 1 || echo 0").trim() == "1" &&
            RootShell.exec("pidof lspd").trim().isNotEmpty()
    }.getOrDefault(false)
}
