package com.modify.vivo.hook.feature.settings_about_device

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.modify.vivo.hook.core.ModuleApk
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.json.JSONObject
import java.util.zip.ZipFile

/**
 * 管理器的配置来源（注入端）。
 *
 * 优先级：管理器 App 的只读 ContentProvider（`com.modify.vivo.device`）
 *        → 模块 APK 里 assets 的兜底图标（可选，没放就跳过）。
 *
 * JSON 用 Android 自带的 org.json 解析，不给注入进程加任何依赖。
 */
internal object DeviceSource {

    const val AUTHORITY = "com.modify.vivo.device"

    private val CONFIG_URI: Uri = Uri.parse("content://" + AUTHORITY + "/config")
    private val ICON_URI: Uri = Uri.parse("content://" + AUTHORITY + "/icon")
    private val COLUMNS = arrayOf("enabled", "stamp", "icon_stamp", "has_icon", "json")

    /** 兜底图标（可选）：assets/device/android_icon.png */
    private const val FALLBACK_ASSET = "device/android_icon.png"

    /** 一行文字：summary = 真机的 `#summary`，title = 真机的 `#title` */
    data class RowText(val summary: String, val title: String)

    data class Config(
        val enabled: Boolean,
        val stamp: Long,
        val iconStamp: Long,
        val hasIcon: Boolean,
        val hideBrand: Boolean,
        val modelText: String,
        val androidText: String,
        val rows: Map<String, RowText>,
        val tipStorage: String,
        val tipRam: String,
        /** 开＝Android 字标图隐藏，整行用自填文字；关＝只替换版本号 */
        val replaceWordmark: Boolean,
        val iconCrop: Boolean,
    )

    private var cached: Bitmap? = null
    private var cachedStamp: Long = Long.MIN_VALUE

    fun config(context: Context): Config? = runCatching {
        context.contentResolver.query(CONFIG_URI, COLUMNS, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val json = cursor.getString(4).orEmpty()
            val root = if (json.isBlank()) {
                JSONObject()
            } else {
                runCatching { JSONObject(json) }.getOrElse { JSONObject() }
            }
            val rows = HashMap<String, RowText>()
            val rowJson = root.optJSONObject("rows")
            if (rowJson != null) {
                val keys = rowJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val row = rowJson.optJSONObject(key) ?: continue
                    rows[key] = RowText(
                        summary = row.optString("summary"),
                        title = row.optString("title"),
                    )
                }
            }
            Config(
                enabled = cursor.getInt(0) == 1,
                stamp = cursor.getLong(1),
                iconStamp = cursor.getLong(2),
                hasIcon = cursor.getInt(3) == 1,
                hideBrand = root.optBoolean("hideBrand", false),
                modelText = root.optString("modelText"),
                androidText = root.optString("androidText"),
                rows = rows,
                tipStorage = root.optString("tipStorage"),
                tipRam = root.optString("tipRam"),
                replaceWordmark = root.optBoolean("replaceWordmark", false),
                iconCrop = root.optBoolean("iconCrop", true),
            )
        }
    }.getOrNull()

    fun image(context: Context, lpparam: XC_LoadPackage.LoadPackageParam, stamp: Long): Bitmap? {
        if (cached != null && cachedStamp == stamp) return cached
        val fromProvider = runCatching {
            context.contentResolver.openInputStream(ICON_URI)?.use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull()
        val bitmap = fromProvider ?: asset(context, lpparam)
        if (bitmap != null) {
            cached = bitmap
            cachedStamp = stamp
        }
        return cached
    }

    fun invalidate() {
        cached = null
        cachedStamp = Long.MIN_VALUE
    }

    private fun asset(context: Context, lpparam: XC_LoadPackage.LoadPackageParam): Bitmap? {
        val path = ModuleApk.path(context, lpparam) ?: return null
        return runCatching {
            ZipFile(path).use { zip ->
                val entry = zip.getEntry("assets/" + FALLBACK_ASSET) ?: return@use null
                zip.getInputStream(entry).use { input -> BitmapFactory.decodeStream(input) }
            }
        }.getOrNull()
    }
}