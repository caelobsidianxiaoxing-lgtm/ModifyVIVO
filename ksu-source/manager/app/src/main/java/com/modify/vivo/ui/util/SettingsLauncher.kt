package com.modify.vivo.ui.util

import android.content.Context
import android.content.Intent

/**
 * 打开“设置”界面。
 *
 * 优先尝试真正的 AOSP Settings（如果设备装了移植包），
 * 其次退回 vivo 设置的入口，最后用系统 ACTION_SETTINGS。
 */
object SettingsLauncher {

    private val candidates = listOf(
        "com.aosp.settings" to "com.aosp.settings.Settings",
        "org.lineageos.settings" to "org.lineageos.settings.MainSettings",
        "com.android.settings" to "com.android.settings.Settings",
        "com.android.settings" to "com.android.settings.homepage.SettingsHomepageActivity",
    )

    fun open(context: Context) {
        for ((pkg, cls) in candidates) {
            val intent = Intent().apply {
                component = android.content.ComponentName(pkg, cls)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val resolved = runCatching {
                context.packageManager.resolveActivity(intent, 0)
            }.getOrNull()
            if (resolved != null) {
                runCatching { context.startActivity(intent) }
                return
            }
        }
        runCatching {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
