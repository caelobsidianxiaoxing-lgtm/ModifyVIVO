package com.modify.vivo.ota

import android.content.Context

/**
 * 「系统升级」两项功能的状态存储（只落 App 自己的 SharedPreferences，全部 commit()）。
 *
 * 「禁止升级」要记住的是**断网规则本身**：开关关掉、或下次启动自检时，
 * 必须能精确地把当初插进去的那几条 iptables 规则删掉，而不是清空别人的规则。
 */
internal object OtaStore {

    private const val PREFS = "ota"

    private const val KEY_BLOCKED = "block_enabled"
    private const val KEY_UIDS = "block_uids"
    private const val KEY_PM_DISABLED = "block_pm_disabled"

    private const val KEY_MODULE_ID = "module_id"
    private const val KEY_MODULE_VERSION = "module_version"
    private const val KEY_MODULE_TIME = "module_time"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ 禁止升级

    fun isBlocked(context: Context): Boolean = prefs(context).getBoolean(KEY_BLOCKED, false)

    /** 被断网的 uid 清单（空 = 没断过） */
    fun blockedUids(context: Context): List<Int> =
        prefs(context).getString(KEY_UIDS, "").orEmpty()
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .distinct()

    /** 是否动过「禁用更新器」这条兜底路径 */
    fun isPmDisabled(context: Context): Boolean = prefs(context).getBoolean(KEY_PM_DISABLED, false)

    fun saveBlocked(context: Context, uids: List<Int>, pmDisabled: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_BLOCKED, true)
            .putString(KEY_UIDS, uids.distinct().joinToString(","))
            .putBoolean(KEY_PM_DISABLED, pmDisabled)
            .commit()
    }

    fun clearBlocked(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_BLOCKED, false)
            .putString(KEY_UIDS, "")
            .putBoolean(KEY_PM_DISABLED, false)
            .commit()
    }

    // ------------------------------------------------------------ 伪系统最高版本

    fun moduleVersion(context: Context): String = prefs(context).getString(KEY_MODULE_VERSION, "").orEmpty()

    fun moduleId(context: Context): String = prefs(context).getString(KEY_MODULE_ID, "").orEmpty()

    fun moduleInstalledAt(context: Context): Long = prefs(context).getLong(KEY_MODULE_TIME, 0L)

    fun saveModule(context: Context, id: String, version: String) {
        prefs(context).edit()
            .putString(KEY_MODULE_ID, id)
            .putString(KEY_MODULE_VERSION, version)
            .putLong(KEY_MODULE_TIME, System.currentTimeMillis())
            .commit()
    }
}