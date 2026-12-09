package com.modify.vivo.detection

import android.content.Context
import com.modify.vivo.hook.PingProvider
import com.modify.vivo.util.RootShell

/**
 * LSP 权限 / 注入检测（不做任何修改）。
 *
 * 三重信号，缺一不可：
 *   1. **已登记**：LSPosed 配置库里有没有本模块（`modules` 表）
 *   2. **已授权**：作用域表里有没有勾应用（`scope` 表）——推荐作用域是 `com.android.settings`
 *   3. **真的注入了**：注入入口跑起来后往 [PingProvider] 写的回执（最近 1 小时内）
 *
 * 第 1、2 步需要 root 读 /data/adb/lspd；第 3 步不需要。
 */
object LspDetector {

    private const val DB = "/data/adb/lspd/config/modules_config.db"
    private const val SQLITE = "/system/bin/sqlite3"
    private const val SELF = "com.modify.vivo"

    /** 推荐作用域（和 res/values/arrays.xml 保持一致） */
    const val RECOMMENDED_SCOPE = "com.android.settings"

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

    private fun query(sql: String): String =
        RootShell.exec("$SQLITE '$DB' \"$sql\" 2>/dev/null").trim()

    fun isModuleRegistered(): Boolean =
        query("select count(*) from modules where module_pkg_name='$SELF';").toIntOrNull() == 1

    fun scopeCount(): Int =
        query("select count(*) from scope where module_pkg_name='$SELF';").toIntOrNull() ?: 0

    fun hasScope(pkg: String): Boolean =
        query("select count(*) from scope where module_pkg_name='$SELF' and app_pkg_name='$pkg';")
            .toIntOrNull()
            ?.let { it > 0 } ?: false

    /** 回执：最近 [windowMs] 内有没有来自 pkg 的注入回执 */
    fun lastPing(pkg: String, windowMs: Long = 60L * 60 * 1000): Long {
        val prefs = com.modify.vivo.appCtx.getSharedPreferences(PingProvider.PREFS, Context.MODE_PRIVATE)
        val at = prefs.getLong(pkg, 0L)
        return if (System.currentTimeMillis() - at <= windowMs) at else 0L
    }

    /** 有回执就说明注入已经发生（最可靠的信号） */
    fun isInjected(): Boolean =
        listOf(RECOMMENDED_SCOPE, SELF).any { lastPing(it) > 0L }

    /** 完整的「可用」判定 */
    fun hasLspPermission(): Boolean =
        isModuleRegistered() && scopeCount() > 0

    fun isDaemonRunning(): Boolean = runCatching {
        RootShell.exec("[ -d /data/adb/lspd ] && echo 1 || echo 0").trim() == "1" &&
            RootShell.exec("pidof lspd").trim().isNotEmpty()
    }.getOrDefault(false)
}
