package com.modify.vivo.account

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * 只读通道：给被注入的「设置」进程拿账号区的自定义内容与头像。
 *
 *   content://com.modify.vivo.account/config → 一行六列 enabled / stamp / avatar_stamp / has_avatar / name / subtitle
 *   content://com.modify.vivo.account/avatar → 头像 PNG（只能读）
 *
 * 写操作一律拒绝（返回 null / 0）。
 */
class AccountProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != PATH_CONFIG) return null
        val config = AccountStore.load(ctx)
        val cursor = MatrixCursor(COLUMNS)
        cursor.addRow(
            arrayOf<Any>(
                if (AccountStore.isEnabled(ctx)) 1 else 0,
                AccountStore.stamp(ctx),
                AccountStore.avatarStamp(ctx),
                if (AccountStore.hasAvatar(ctx)) 1 else 0,
                config.name,
                config.subtitle,
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String? = when (uri.lastPathSegment) {
        PATH_AVATAR -> "image/png"
        PATH_CONFIG -> "vnd.android.cursor.item/vnd.com.modify.vivo.account"
        else -> null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != PATH_AVATAR) return null
        if (mode != MODE_READ) return null
        if (!AccountStore.hasAvatar(ctx)) return null
        return runCatching {
            ParcelFileDescriptor.open(AccountStore.avatarFile(ctx), ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object {
        const val PATH_CONFIG = "config"
        const val PATH_AVATAR = "avatar"
        const val MODE_READ = "r"
        val COLUMNS = arrayOf("enabled", "stamp", "avatar_stamp", "has_avatar", "name", "subtitle")
    }
}