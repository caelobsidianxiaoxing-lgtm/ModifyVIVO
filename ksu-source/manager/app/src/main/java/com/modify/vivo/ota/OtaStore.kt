package com.modify.vivo.ota

import android.content.Context

/**
 * 「系统升级」两项功能的状态存储（只落 App 自己的 SharedPreferences，全部 commit()）。
 *
 * 「禁止升级」要记住的是**改动本身**：开关关掉、或重启后自检时，
 * 必须能精确恢复（`pm enable/unsuspend` + 逐条删 iptables 规则），而不是清空别人的规则。
 */
internal object OtaStore {

    private const val PREFS = "ota"

    private const val KEY_BLOCKED = "block_enabled"
    private const val KEY_UIDS = "block_uids"
    private const val KEY_UPDATER_MODE = "block_updater_mode"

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

    /** 更新器被怎么处理了："" / "disabled" / "suspended" */
    fun updaterMode(context: Context): String =
        prefs(context).getString(KEY_UPDATER_MODE, "").orEmpty()

    fun saveBlocked(context: Context, uids: List<Int>, updaterMode: String) {
        prefs(context).edit()
            .putBoolean(KEY_BLOCKED, true)
            .putString(KEY_UIDS, uids.distinct().joinToString(","))
            .putString(KEY_UPDATER_MODE, updaterMode)
            .commit()
    }

    fun clearBlocked(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_BLOCKED, false)
            .putString(KEY_UIDS, "")
            .putString(KEY_UPDATER_MODE, "")
            .commit()
    }

    // ------------------------------------------------------------ 伪系统最高版本

    fun moduleVersion(context: Context): String =
        prefs(context).getString(KEY_MODULE_VERSION, "").orEmpty()

    fun moduleId(context: Context): String =
        prefs(context).getString(KEY_MODULE_ID, "").orEmpty()

    fun moduleInstalledAt(context: Context): Long = prefs(context).getLong(KEY_MODULE_TIME, 0L)

    fun saveModule(context: Context, id: String, version: String) {
        prefs(context).edit()
            .putString(KEY_MODULE_ID, id)
            .putString(KEY_MODULE_VERSION, version)
            .putLong(KEY_MODULE_TIME, System.currentTimeMillis())
            .commit()
    }

    /** 卸载后清掉记录（界面上"已安装"判断走磁盘，这里只清我们自己记的版本/时间） */
    fun clearModule(context: Context) {
        prefs(context).edit()
            .putString(KEY_MODULE_ID, "")
            .putString(KEY_MODULE_VERSION, "")
            .putLong(KEY_MODULE_TIME, 0L)
            .commit()
    }
}