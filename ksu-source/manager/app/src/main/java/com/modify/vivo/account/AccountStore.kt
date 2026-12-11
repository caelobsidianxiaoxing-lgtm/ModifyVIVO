package com.modify.vivo.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * 「设置首页 → 账号区」自定义内容的本地存储（管理器 App 侧）。
 *
 * 只落 App 私有目录：
 *  - `SharedPreferences("account")`：开关 / 时间戳 / 主名字 / 小标题（**全部 commit()**）
 *  - `files/account/avatar.png`：头像原图（不预裁剪，圆形裁剪在显示时做）
 *
 * 注入端不读这个类，只通过只读 provider（[AccountProvider]）取。
 */
object AccountStore {

    const val AUTHORITY = "com.modify.vivo.account"

    /** 头像位图最大边长，防 OOM */
    const val MAX_SIDE = 2048

    private const val TAG = "ModifyVIVO-Account"
    private const val PREFS = "account"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STAMP = "stamp"
    private const val KEY_AVATAR_STAMP = "avatar_stamp"
    private const val KEY_NAME = "name"
    private const val KEY_SUBTITLE = "subtitle"
    private const val AVATAR_NAME = "avatar.png"

    /** 账号区可改的两段文字（空串 = 保持系统原文） */
    data class Config(
        val name: String = "",
        val subtitle: String = "",
    )

    // ---------------------------------------------------------------- 读写

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    fun avatarStamp(context: Context): Long = prefs(context).getLong(KEY_AVATAR_STAMP, 0L)

    fun load(context: Context): Config = Config(
        name = prefs(context).getString(KEY_NAME, "").orEmpty(),
        subtitle = prefs(context).getString(KEY_SUBTITLE, "").orEmpty(),
    )

    /** 应用：打开开关 + 写两段文字 + 换 stamp（commit，防冻结吞异步写） */
    fun save(context: Context, config: Config): Boolean {
        val committed = prefs(context).edit()
            .putBoolean(KEY_ENABLED, true)
            .putLong(KEY_STAMP, System.currentTimeMillis())
            .putString(KEY_NAME, config.name)
            .putString(KEY_SUBTITLE, config.subtitle)
            .commit()
        if (!committed) Log.w(TAG, "写配置失败（commit=false）")
        return committed
    }

    fun reset(context: Context) {
        runCatching { avatarFile(context).delete() }
        prefs(context).edit().clear().commit()
    }

    // ---------------------------------------------------------------- 头像

    fun avatarFile(context: Context): File =
        File(context.applicationContext.filesDir, "account/$AVATAR_NAME")

    fun hasAvatar(context: Context): Boolean {
        val file = avatarFile(context)
        return file.isFile && file.length() > 0L
    }

    fun loadAvatar(context: Context): Bitmap? = runCatching {
        val file = avatarFile(context)
        if (!file.isFile || file.length() <= 0L) null else BitmapFactory.decodeFile(file.absolutePath)
    }.onFailure { Log.w(TAG, "读头像失败", it) }.getOrNull()

    fun saveAvatar(context: Context, bitmap: Bitmap): Boolean {
        val file = avatarFile(context)
        file.parentFile?.mkdirs()
        val ok = runCatching {
            FileOutputStream(file).use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                out.fd.sync()
                compressed
            }
        }.onFailure { Log.w(TAG, "存头像失败：" + file.absolutePath, it) }.getOrDefault(false)
        val usable = file.isFile && file.length() > 0L
        if (!ok || !usable) Log.w(TAG, "存头像结果 ok=" + ok + " size=" + file.length())
        if (ok && usable) {
            prefs(context).edit().putLong(KEY_AVATAR_STAMP, System.currentTimeMillis()).commit()
        }
        return ok && usable
    }

    fun clearAvatar(context: Context) {
        runCatching { avatarFile(context).delete() }
        prefs(context).edit().putLong(KEY_AVATAR_STAMP, System.currentTimeMillis()).commit()
    }

    // ---------------------------------------------------------------- 选图

    /** 解码用户选的图（限制最长边）。**不做裁剪**，存原图。 */
    fun decodeAvatar(context: Context, uri: Uri, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.w(TAG, "解码取尺寸失败 uri=" + uri)
            return@runCatching null
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.onFailure { Log.w(TAG, "解码头像失败 uri=" + uri, it) }.getOrNull()
}