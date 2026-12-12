package com.modify.vivo.hook.feature.settings_menu_icon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONObject

/**
 * 一级菜单图标 / 箭头配置来源（注入端）。
 *
 * content://com.modify.vivo.menuicon/config        → enabled / stamp / json
 * content://com.modify.vivo.menuicon/left/<序号>   → 左侧图标 PNG
 * content://com.modify.vivo.menuicon/arrow/<序号>  → 箭头图标 PNG
 */
internal object MenuIconSource {

    const val AUTHORITY = "com.modify.vivo.menuicon"
    const val MODE_NONE = "none"
    const val MODE_TEXT = "text"
    const val MODE_ICON = "icon"

    const val SHAPE_SQUARE = "square"
    const val SHAPE_ROUND = "round"
    const val SHAPE_CIRCLE = "circle"

    private val CONFIG_URI: Uri = Uri.parse("content://" + AUTHORITY + "/config")
    private val COLUMNS = arrayOf("enabled", "stamp", "json")

    data class Item(
        val arrowMode: String,
        val arrowText: String,
        val leftStamp: Long,
        val arrowStamp: Long,
        val leftShape: String,
        val arrowShape: String,
        val arrowScale: Int,
    )

    data class Config(
        val enabled: Boolean,
        val stamp: Long,
        val items: Map<String, Item>,
    )

    private val cache = HashMap<String, Bitmap>()

    fun config(context: Context): Config? = runCatching {
        context.contentResolver.query(CONFIG_URI, COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val json = cursor.getString(2).orEmpty()
            val root = if (json.isBlank()) {
                JSONObject()
            } else {
                runCatching { JSONObject(json) }.getOrElse { JSONObject() }
            }
            val items = HashMap<String, Item>()
            root.optJSONObject("items")?.let { itemsJson ->
                val keys = itemsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = itemsJson.optJSONObject(key) ?: continue
                    items[key] = Item(
                        arrowMode = item.optString("mode").ifBlank { MODE_NONE },
                        arrowText = item.optString("text"),
                        leftStamp = item.optLong("left"),
                        arrowStamp = item.optLong("arrow"),
                        leftShape = item.optString("shape").ifBlank { SHAPE_SQUARE },
                        arrowShape = item.optString("arrowShape").ifBlank { SHAPE_SQUARE },
                        arrowScale = item.optInt("arrowScale", 100).coerceIn(40, 100),
                    )
                }
            }
            Config(
                enabled = cursor.getInt(0) == 1,
                stamp = cursor.getLong(1),
                items = items,
            )
        }
    }.getOrNull()

    /** kind = "left" / "arrow" */
    fun image(context: Context, kind: String, index: Int, stamp: Long): Bitmap? {
        val key = kind + "-" + index + "-" + stamp
        cache[key]?.let { if (!it.isRecycled) return it }
        val uri = Uri.parse("content://" + AUTHORITY + "/" + kind + "/" + index)
        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull() ?: return null
        cache[key] = bitmap
        return bitmap
    }

    fun invalidate() {
        cache.clear()
    }
}