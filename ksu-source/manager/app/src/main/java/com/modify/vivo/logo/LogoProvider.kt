package com.modify.vivo.logo

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor

/**
 * 只读通道：给被注入的「设置」进程拿图和开关。
 *
 *   content://com.modify.vivo.logo/config  → 一行五列 enabled / blur / stamp / no_spread / no_crop
 *   content://com.modify.vivo.logo/image   → 原图 PNG（只能读）
 *
 * 写操作一律拒绝（返回 null / 0）。
 */
class LogoProvider : ContentProvider() {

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
        val enabled = if (LogoStore.isEnabled(ctx) && LogoStore.hasImage(ctx)) 1 else 0
        val cursor = MatrixCursor(COLUMNS)
        cursor.addRow(
            arrayOf<Any>(
                enabled,
                LogoStore.blur(ctx),
                LogoStore.stamp(ctx),
                if (LogoStore.noSpread(ctx)) 1 else 0,
                if (LogoStore.noCrop(ctx)) 1 else 0,
            ),
        )
        return cursor
    }

    override fun getType(uri: Uri): String? = when (uri.lastPathSegment) {
        PATH_IMAGE -> "image/png"
        PATH_CONFIG -> "vnd.android.cursor.item/vnd.com.modify.vivo.logo"
        else -> null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        if (uri.lastPathSegment != PATH_IMAGE) return null
        if (mode != MODE_READ) return null
        if (!LogoStore.hasImage(ctx)) return null
        return runCatching {
            ParcelFileDescriptor.open(LogoStore.imageFile(ctx), ParcelFileDescriptor.MODE_READ_ONLY)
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
        const val PATH_IMAGE = "image"
        const val MODE_READ = "r"
        val COLUMNS = arrayOf("enabled", "blur", "stamp", "no_spread", "no_crop")
    }
}
