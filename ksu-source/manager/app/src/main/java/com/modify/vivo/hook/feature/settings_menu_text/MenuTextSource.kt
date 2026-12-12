package com.modify.vivo.hook.feature.settings_menu_text

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * 一级菜单改名的配置来源（注入端）。
 *
 * content://com.modify.vivo.menutext/config → enabled / stamp / json（org.json 解析，不加依赖）
 */
internal object MenuTextSource {

    const val AUTHORITY = "com.modify.vivo.menutext"

    private val CONFIG_URI: Uri = Uri.parse("content://" + AUTHORITY + "/config")
    private val COLUMNS = arrayOf("enabled", "stamp", "json")

    /** 二级 / 三级页面的一条规则 */
    data class Extra(val page: String, val from: String, val to: String)

    data class Config(
        val enabled: Boolean,
        val stamp: Long,
        val home: Map<String, String>,
        val extras: List<Extra>,
        val toolbarTitle: String,
        val searchHint: String,
    )

    fun config(context: Context): Config? = runCatching {
        context.contentResolver.query(CONFIG_URI, COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val json = cursor.getString(2).orEmpty()
            val root = if (json.isBlank()) {
                JSONObject()
            } else {
                runCatching { JSONObject(json) }.getOrElse { JSONObject() }
            }
            val home = HashMap<String, String>()
            root.optJSONObject("home")?.let { homeJson ->
                val keys = homeJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = homeJson.optString(key)
                    if (key.isNotBlank() && value.isNotBlank()) home[key] = value
                }
            }
            val extras = ArrayList<Extra>()
            root.optJSONArray("extras")?.let { array ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val from = item.optString("from")
                    val to = item.optString("to")
                    if (from.isBlank() || to.isBlank()) continue
                    extras.add(Extra(page = item.optString("page"), from = from, to = to))
                }
            }
            Config(
                enabled = cursor.getInt(0) == 1,
                stamp = cursor.getLong(1),
                home = home,
                extras = extras,
                toolbarTitle = root.optString("toolbarTitle"),
                searchHint = root.optString("searchHint"),
            )
        }
    }.getOrNull()
}