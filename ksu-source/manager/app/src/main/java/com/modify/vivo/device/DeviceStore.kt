package com.modify.vivo.device

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 「设置 → 关于手机」自定义内容的本地存储（管理器 App 侧）。
 *
 * 只落 App 私有目录：
 *  - `SharedPreferences("device")`：开关 / 时间戳 / 一整份 JSON 配置（**全部 commit()**）
 *  - `files/device/android_icon.png`：底部 Android 版本行的自定义图标（存原图，不预裁剪）
 *
 * 注入端不读这个类，只通过只读 provider（[DeviceProvider]）拿 JSON 和图。
 */
object DeviceStore {

    const val AUTHORITY = "com.modify.vivo.device"

    /** 生成位图的最大边长，防 OOM */
    const val MAX_SIDE = 2400

    private const val TAG = "ModifyVIVO-Device"
    private const val PREFS = "device"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STAMP = "stamp"
    private const val KEY_ICON_STAMP = "icon_stamp"
    private const val KEY_JSON = "json"
    private const val ICON_NAME = "android_icon.png"

    /**
     * 一行可自定义的文字：
     * [summary] 对应真机里的 `#summary`，[title] 对应 `#title`；
     * 留空串 = 保持系统原文。
     */
    data class RowText(
        val summary: String = "",
        val title: String = "",
    )

    /** 一个参数行的说明（id 名 + 界面上给用户看的名字 + 两个输入框的标签） */
    data class RowSpec(
        val key: String,
        val name: String,
        val summaryLabel: String,
        val titleLabel: String,
    )

    /** 参数行：左大字（值）在 `#summary`，右小字（名称）在 `#title` */
    val INFO_ROWS: List<RowSpec> = listOf(
        RowSpec("ll_device_name", "设备名称", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_cpu", "处理器", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_storage", "手机存储", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_ram", "运行内存", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_storage_compress", "存储压缩", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_chip", "芯片", "左大字（值）", "右小字（名称）"),
        RowSpec("device_info_battery", "电池容量", "左大字（值）", "右小字（名称）"),
    )

    /** 二级入口：标题在上（`#title`）、说明在下（`#summary`） */
    val ENTRY_ROWS: List<RowSpec> = listOf(
        RowSpec("version_info", "版本信息", "下方小字", "标题"),
        RowSpec("status_info", "状态信息", "下方小字", "标题"),
        RowSpec("legal_info", "法律信息", "下方小字", "标题"),
        RowSpec("user_advisor_plan", "用户顾问计划", "下方小字", "标题"),
    )

    /** 全部可改文字的容器 id 名（注入端按这个清单找 View） */
    val ALL_ROW_KEYS: List<String> = (INFO_ROWS + ENTRY_ROWS).map { it.key }

    /** 一整份配置（点和「应用」时序列化进 prefs） */
    data class Config(
        val hideBrand: Boolean = false,
        val modelText: String = "",
        val androidText: String = "",
        val rows: Map<String, RowText> = emptyMap(),
        val tipStorage: String = "",
        val tipRam: String = "",
        val iconBoth: Boolean = false,
        val iconCrop: Boolean = true,
    ) {
        fun summaryOf(key: String): String = rows[key]?.summary.orEmpty()

        fun titleOf(key: String): String = rows[key]?.title.orEmpty()

        fun withRow(key: String, isSummary: Boolean, value: String): Config {
            val old = rows[key] ?: RowText()
            val updated = if (isSummary) old.copy(summary = value) else old.copy(title = value)
            return copy(rows = rows + (key to updated))
        }
    }

    // ---------------------------------------------------------------- 读写

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    fun iconStamp(context: Context): Long = prefs(context).getLong(KEY_ICON_STAMP, 0L)

    fun load(context: Context): Config = runCatching {
        decode(prefs(context).getString(KEY_JSON, "").orEmpty())
    }.getOrDefault(Config())

    /** 应用：换 stamp + 打开开关 + 落盘（commit，防冻结吞异步写） */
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
        runCatching { iconFile(context).delete() }
        prefs(context).edit().clear().commit()
    }

    // ---------------------------------------------------------------- JSON

    fun encode(config: Config): String = runCatching {
        val root = JSONObject()
        root.put("hideBrand", config.hideBrand)
        root.put("modelText", config.modelText)
        root.put("androidText", config.androidText)
        root.put("iconBoth", config.iconBoth)
        root.put("iconCrop", config.iconCrop)
        root.put("tipStorage", config.tipStorage)
        root.put("tipRam", config.tipRam)
        val rows = JSONObject()
        config.rows.forEach { (key, text) ->
            if (text.summary.isBlank() && text.title.isBlank()) return@forEach
            rows.put(
                key,
                JSONObject()
                    .put("summary", text.summary)
                    .put("title", text.title),
            )
        }
        root.put("rows", rows)
        root.toString()
    }.getOrElse { "" }

    fun decode(json: String): Config {
        if (json.isBlank()) return Config()
        return runCatching {
            val root = JSONObject(json)
            val rows = HashMap<String, RowText>()
            val rowJson = root.optJSONObject("rows")
            if (rowJson != null) {
                for (key in ALL_ROW_KEYS) {
                    val row = rowJson.optJSONObject(key) ?: continue
                    rows[key] = RowText(
                        summary = row.optString("summary"),
                        title = row.optString("title"),
                    )
                }
            }
            Config(
                hideBrand = root.optBoolean("hideBrand", false),
                modelText = root.optString("modelText"),
                androidText = root.optString("androidText"),
                rows = rows,
                tipStorage = root.optString("tipStorage"),
                tipRam = root.optString("tipRam"),
                iconBoth = root.optBoolean("iconBoth", false),
                iconCrop = root.optBoolean("iconCrop", true),
            )
        }.getOrDefault(Config())
    }

    // ---------------------------------------------------------------- 图标

    fun iconFile(context: Context): File =
        File(context.applicationContext.filesDir, "device/$ICON_NAME")

    fun hasIcon(context: Context): Boolean {
        val file = iconFile(context)
        return file.isFile && file.length() > 0L
    }

    fun loadIcon(context: Context): Bitmap? = runCatching {
        val file = iconFile(context)
        if (!file.isFile || file.length() <= 0L) null else BitmapFactory.decodeFile(file.absolutePath)
    }.onFailure { Log.w(TAG, "读图标失败", it) }.getOrNull()

    fun saveIcon(context: Context, bitmap: Bitmap): Boolean {
        val file = iconFile(context)
        file.parentFile?.mkdirs()
        val ok = runCatching {
            FileOutputStream(file).use { out ->
                val compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
                out.fd.sync()
                compressed
            }
        }.onFailure { Log.w(TAG, "存图标失败：" + file.absolutePath, it) }.getOrDefault(false)
        val usable = file.isFile && file.length() > 0L
        if (!ok || !usable) Log.w(TAG, "存图标结果 ok=" + ok + " size=" + file.length())
        if (ok && usable) {
            prefs(context).edit().putLong(KEY_ICON_STAMP, System.currentTimeMillis()).commit()
        }
        return ok && usable
    }

    fun clearIcon(context: Context) {
        runCatching { iconFile(context).delete() }
        prefs(context).edit().putLong(KEY_ICON_STAMP, System.currentTimeMillis()).commit()
    }

    // ---------------------------------------------------------------- 选图

    /** 解码用户选的图（限制最长边，避免内存吃紧的机型 OOM）。**不做裁剪**，存原图。 */
    fun decodeIcon(context: Context, uri: Uri, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            Log.w(TAG, "解码取尺寸失败 uri=" + uri)
            return@runCatching null
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.onFailure { Log.w(TAG, "解码图标失败 uri=" + uri, it) }.getOrNull()
}