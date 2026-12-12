package com.modify.vivo.menutext

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * 只读通道：给被注入的「设置」进程拿一级菜单改名配置。
 *
 *   content://com.modify.vivo.menutext/config → 一行三列 enabled / stamp / json
 *
 * 写操作一律拒绝（返回 null / 0）。
 */
class MenuTextProvider : ContentProvider() {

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
        val cursor = MatrixCursor(COLUMNS)
        cursor.addRow(
            arrayOf<Any>(
                if (MenuTextStore.isEnabled(ctx)) 1 else 0,
                MenuTextStore.stamp(ctx),
                MenuTextStore.encode(MenuTextStore.load(ctx)),
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String? =
        if (uri.lastPathSegment == PATH_CONFIG) {
            "vnd.android.cursor.item/vnd.com.modify.vivo.menutext"
        } else {
            null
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
        val COLUMNS = arrayOf("enabled", "stamp", "json")
    }
}