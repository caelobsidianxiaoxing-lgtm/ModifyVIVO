package com.modify.vivo.menuicon

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * 只读通道：给被注入的「设置」进程拿一级菜单的图标 / 箭头配置与图片。
 *
 *   content://com.modify.vivo.menuicon/config        → 一行三列 enabled / stamp / json
 *   content://com.modify.vivo.menuicon/left/<序号>   → 左侧图标 PNG（只读）
 *   content://com.modify.vivo.menuicon/arrow/<序号>  → 箭头图标 PNG（只读）
 *
 * 写操作一律拒绝（返回 null / 0）。
 */
class MenuIconProvider : ContentProvider() {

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
                if (MenuIconStore.isEnabled(ctx)) 1 else 0,
                MenuIconStore.stamp(ctx),
                MenuIconStore.encode(MenuIconStore.load(ctx)),
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String? = when (uri.pathSegments.firstOrNull()) {
        PATH_LEFT, PATH_ARROW -> "image/png"
        PATH_CONFIG -> "vnd.android.cursor.item/vnd.com.modify.vivo.menuicon"
        else -> null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (mode != MODE_READ) return null
        val segments = uri.pathSegments
        if (segments.size != 2) return null
        val index = segments[1].toIntOrNull() ?: return null
        if (index !in MenuIconStore.HOME_ITEMS.indices) return null
        val file: File = when (segments[0]) {
            PATH_LEFT -> MenuIconStore.leftFile(ctx, index)
            PATH_ARROW -> MenuIconStore.arrowFile(ctx, index)
            else -> return null
        }
        if (!MenuIconStore.hasImage(file)) return null
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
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
        const val PATH_LEFT = "left"
        const val PATH_ARROW = "arrow"
        const val MODE_READ = "r"
        val COLUMNS = arrayOf("enabled", "stamp", "json")
    }
}