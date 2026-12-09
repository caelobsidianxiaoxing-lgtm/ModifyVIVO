package com.modify.vivo.hook

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri

/**
 * 注入回执。
 *
 * 被注入的进程（设置、systemui、桌面…）没有权限读/写我们的私有目录，
 * 但可以往一个 **exported 的 ContentProvider** 里 insert。
 * 于是每个进程注入成功后写一次回执，管理器读自己的 SharedPreferences 就知道：
 *   - 我们到底有没有在工作
 *   - 注入了几个进程、最后一个是哪
 *
 * 这样首页就不必再依赖「模块有没有注入自己」这种别扭的判定了。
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
                .apply()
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
