package com.modify.vivo.menuicon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 「设置一级菜单 → 左侧图标 / 右侧箭头」的本地配置（管理器 App 侧）。
 *
 * 只落 App 私有目录：
 *  - `SharedPreferences("menu_icon")`：JSON（**全部 commit()**）
 *  - `files/menuicon/left_<序号>.png`、`files/menuicon/arrow_<序号>.png`：原图
 *
 * 一个条目（按一级菜单原文）可以同时有：左图标、箭头样式（无 / 文字 / 图标）。
 */
object MenuIconStore {

    const val AUTHORITY = "com.modify.vivo.menuicon"

    const val MODE_NONE = "none"
    const val MODE_TEXT = "text"
    const val MODE_ICON = "icon"

    /** 左图标形状 */
    const val SHAPE_SQUARE = "square"
    const val SHAPE_ROUND = "round"
    const val SHAPE_CIRCLE = "circle"

    const val MAX_SIDE = 1024

    private const val TAG = "ModifyVIVO-MenuIcon"
    private const val PREFS = "menu_icon"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STAMP = "stamp"
    private const val KEY_JSON = "json"

    /** 一级菜单原文（真机实抓，从上到下 23 项） */
    val HOME_ITEMS: List<String> = listOf(
        "飞行模式",
        "WLAN",
        "蓝牙",
        "双卡与移动网络",
        "更多连接",
        "通知与状态栏",
        "声音与振动",
        "显示、亮度与护眼",
        "桌面、锁屏与壁纸",
        "应用",
        "指纹、面部与密码",
        "安全",
        "隐私",
        "运存与存储",
        "电池",
        "蓝心智能",
        "游戏魔盒",
        "健康使用设备",
        "钱包与支付",
        "快捷与辅助",
        "系统管理与升级",
        "关于手机",
        "用户与账号",
    )

    /** 右侧是开关、本来就没有箭头的行（不给箭头设置项） */
    val NO_ARROW_ITEMS: List<String> = listOf("飞行模式")

    fun hasArrow(original: String): Boolean = !NO_ARROW_ITEMS.contains(original)

    data class Item(
        val arrowMode: String = MODE_NONE,
        val arrowText: String = "",
        /** 0 = 没有自定义左图标 */
        val leftStamp: Long = 0L,
        /** 0 = 没有自定义箭头图标 */
        val arrowStamp: Long = 0L,
        /** 左图标形状：方形 / 圆角 / 圆形 */
        val leftShape: String = SHAPE_SQUARE,
        /** 箭头图标形状：方形 / 圆角 / 圆形 */
        val arrowShape: String = SHAPE_SQUARE,
        /** 箭头图标大小（% of 行高，默认 100） */
        val arrowScale: Int = 100,
    ) {
        /**
         * 只有「什么都没设」才丢。
         *
         * 注意：选了「文字」但还没输入文字，也**不能**当空丢掉 ——
         * 否则模式会被抹回「无」，用户就永远改不了箭头（真机踩过）。
         */
        fun isEmpty(): Boolean =
            leftStamp == 0L && arrowStamp == 0L && arrowMode == MODE_NONE && arrowText.isBlank()
    }

    data class Config(val items: Map<String, Item> = emptyMap()) {
        fun itemOf(original: String): Item = items[original] ?: Item()

        fun withItem(original: String, item: Item): Config {
            val updated = HashMap(items)
            if (item.isEmpty()) updated.remove(original) else updated[original] = item
            return copy(items = updated)
        }
    }

    fun indexOf(original: String): Int = HOME_ITEMS.indexOf(original)

    // ---------------------------------------------------------------- 读写

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    fun load(context: Context): Config = runCatching {
        decode(prefs(context).getString(KEY_JSON, "").orEmpty())
    }.getOrDefault(Config())

    fun save(context: Context, config: Config): Boolean {
        val committed = prefs(context).edit()
            .putBoolean(KEY_ENABLED, true)
            .putLong(KEY_STAMP, System.currentTimeMillis())
            .putString(KEY_JSON, encode(config))
            .commit()
        if (!committed) Log.w(TAG, "写配置失败（commit=false）")
        return committed
    }

    fun reset(context: Context) {
        HOME_ITEMS.forEachIndexed { index, _ ->
            runCatching { leftFile(context, index).delete() }
            runCatching { arrowFile(context, index).delete() }
        }
        prefs(context).edit().clear().commit()
    }

    // ---------------------------------------------------------------- 图片

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, "menuicon").apply { mkdirs() }

    fun leftFile(context: Context, index: Int): File = File(dir(context), "left_$index.png")

    fun arrowFile(context: Context, index: Int): File = File(dir(context), "arrow_$index.png")

    fun hasImage(file: File): Boolean = file.isFile && file.length() > 0L

    fun loadImage(file: File): Bitmap? = runCatching {
        if (!hasImage(file)) null else BitmapFactory.decodeFile(file.absolutePath)
    }.onFailure { Log.w(TAG, "读图失败：" + file.absolutePath, it) }.getOrNull()

    fun saveImage(file: File, bitmap: Bitmap): Boolean {
        file.parentFile?.mkdirs()
        val ok = runCatching {
            FileOutputStream(file).use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                out.fd.sync()
                compressed
            }
        }.onFailure { Log.w(TAG, "存图失败：" + file.absolutePath, it) }.getOrDefault(false)
        return ok && hasImage(file)
    }

    fun decodeSelected(context: Context, uri: android.net.Uri, maxSide: Int = MAX_SIDE): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.onFailure { Log.w(TAG, "解码图片失败 uri=" + uri, it) }.getOrNull()

    // ---------------------------------------------------------------- JSON

    fun encode(config: Config): String = runCatching {
        val items = JSONObject()
        config.items.forEach { (original, item) ->
            if (item.isEmpty()) return@forEach
            items.put(
                original,
                JSONObject()
                    .put("mode", item.arrowMode)
                    .put("text", item.arrowText)
                    .put("left", item.leftStamp)
                    .put("arrow", item.arrowStamp)
                    .put("shape", item.leftShape)
                    .put("arrowShape", item.arrowShape)
                    .put("arrowScale", item.arrowScale),
            )
        }
        JSONObject().put("items", items).toString()
    }.getOrElse { "" }

    fun decode(json: String): Config {
        if (json.isBlank()) return Config()
        return runCatching {
            val root = JSONObject(json)
            val items = HashMap<String, Item>()
            root.optJSONObject("items")?.let { itemsJson ->
                for (original in HOME_ITEMS) {
                    val item = itemsJson.optJSONObject(original) ?: continue
                    val parsed = Item(
                        arrowMode = item.optString("mode").ifBlank { MODE_NONE },
                        arrowText = item.optString("text"),
                        leftStamp = item.optLong("left"),
                        arrowStamp = item.optLong("arrow"),
                        leftShape = item.optString("shape").ifBlank { SHAPE_SQUARE },
                        arrowShape = item.optString("arrowShape").ifBlank { SHAPE_SQUARE },
                        arrowScale = item.optInt("arrowScale", 100).coerceIn(40, 100),
                    )
                    if (!parsed.isEmpty()) items[original] = parsed
                }
            }
            Config(items = items)
        }.getOrDefault(Config())
    }
}