package com.modify.vivo.hook.feature.settings_home_account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.modify.vivo.hook.core.ModuleApk
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.zip.ZipFile

/**
 * 账号区的配置来源（注入端）。
 *
 * 优先级：管理器 App 的只读 ContentProvider（`com.modify.vivo.account`）
 *        → 模块 APK 里 assets 的兜底头像（可选，没放就跳过）。
 */
internal object AccountSource {

    const val AUTHORITY = "com.modify.vivo.account"

    private val CONFIG_URI: Uri = Uri.parse("content://" + AUTHORITY + "/config")
    private val AVATAR_URI: Uri = Uri.parse("content://" + AUTHORITY + "/avatar")
    private val COLUMNS = arrayOf("enabled", "stamp", "avatar_stamp", "has_avatar", "name", "subtitle")

    /** 兜底头像（可选）：assets/account/avatar.png */
    private const val FALLBACK_ASSET = "account/avatar.png"

    data class Config(
        val enabled: Boolean,
        val stamp: Long,
        val avatarStamp: Long,
        val hasAvatar: Boolean,
        val name: String,
        val subtitle: String,
    )

    private var cached: Bitmap? = null
    private var cachedStamp: Long = Long.MIN_VALUE

    fun config(context: Context): Config? = runCatching {
        context.contentResolver.query(CONFIG_URI, COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            Config(
                enabled = cursor.getInt(0) == 1,
                stamp = cursor.getLong(1),
                avatarStamp = cursor.getLong(2),
                hasAvatar = cursor.getInt(3) == 1,
                name = cursor.getString(4).orEmpty(),
                subtitle = cursor.getString(5).orEmpty(),
            )
        }
    }.getOrNull()

    fun avatar(context: Context, lpparam: XC_LoadPackage.LoadPackageParam, stamp: Long): Bitmap? {
        if (cached != null && cachedStamp == stamp) return cached
        val fromProvider = runCatching {
            context.contentResolver.openInputStream(AVATAR_URI)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
        val bitmap = fromProvider ?: asset(context, lpparam)
        if (bitmap != null) {
            cached = bitmap
            cachedStamp = stamp
        }
        return cached
    }

    fun invalidate() {
        cached = null
        cachedStamp = Long.MIN_VALUE
    }

    private fun asset(context: Context, lpparam: XC_LoadPackage.LoadPackageParam): Bitmap? {
        val path = ModuleApk.path(context, lpparam) ?: return null
        return runCatching {
            ZipFile(path).use { zip ->
                val entry = zip.getEntry("assets/" + FALLBACK_ASSET) ?: return@use null
                zip.getInputStream(entry).use { input -> BitmapFactory.decodeStream(input) }
            }
        }.getOrNull()
    }
}