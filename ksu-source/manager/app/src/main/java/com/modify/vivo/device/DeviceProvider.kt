package com.modify.vivo.device

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * 只读通道：给被注入的「设置」进程拿「关于手机」的自定义配置和图标。
 *
 *   content://com.modify.vivo.device/config → 一行五列 enabled / stamp / icon_stamp / has_icon / json
 *   content://com.modify.vivo.device/icon   → 图标 PNG（只能读）
 *
 * 写操作一律拒绝（返回 null / 0）。
 */
class DeviceProvider : ContentProvider() {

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
                if (DeviceStore.isEnabled(ctx)) 1 else 0,
                DeviceStore.stamp(ctx),
                DeviceStore.iconStamp(ctx),
                if (DeviceStore.hasIcon(ctx)) 1 else 0,
                DeviceStore.encode(DeviceStore.load(ctx)),
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String? = when (uri.lastPathSegment) {
        PATH_ICON -> "image/png"
        PATH_CONFIG -> "vnd.android.cursor.item/vnd.com.modify.vivo.device"
        else -> null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != PATH_ICON) return null
        if (mode != MODE_READ) return null
        if (!DeviceStore.hasIcon(ctx)) return null
        return runCatching {
            ParcelFileDescriptor.open(DeviceStore.iconFile(ctx), ParcelFileDescriptor.MODE_READ_ONLY)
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
        const val PATH_ICON = "icon"
        const val MODE_READ = "r"
        val COLUMNS = arrayOf("enabled", "stamp", "icon_stamp", "has_icon", "json")
    }
}