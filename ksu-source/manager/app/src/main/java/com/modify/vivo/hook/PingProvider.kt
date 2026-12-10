package com.modify.vivo.hook

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri

/**
 * 注入回执。
 *
 * 注入入口（[HookEntry]）在被 LSPosed 加载到某个进程里时，会往这里 insert 一次。
 * 被注入的进程通常读不到我们的私有目录，但可以访问这个 exported 的 provider，
 * 于是管理器就能确凿地知道「注入是真的发生了」，而不是靠猜。
 */
class PingProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.modify.vivo.lsp_ping"
        const val PREFS = "lsp_ping"
        const val LAST_KEY = "__last"
        const val LAST_PKG_KEY = "__last_pkg"

        fun uri(pkg: String): Uri = Uri.parse("content://$AUTHORITY/$pkg")
    }

    override fun onCreate(): Boolean = true

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val ctx: Context = context ?: return null
        val pkg = uri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "(unknown)"
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(pkg, System.currentTimeMillis())
                .putLong(LAST_KEY, System.currentTimeMillis())
                .putString(LAST_PKG_KEY, pkg)
                .commit()
        }
        return null
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun getType(uri: Uri): String? = null
}
