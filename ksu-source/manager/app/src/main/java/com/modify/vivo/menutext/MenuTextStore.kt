package com.modify.vivo.menutext

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「设置一级菜单文字」的本地配置（管理器 App 侧）。
 *
 * 只落 App 私有目录：`SharedPreferences("menu_text")`，一个 JSON（**全部 commit()**）。
 *
 * 配置内容：
 *  - [Config.home]：一级菜单「原文 → 新文字」，只在设置首页生效
 *  - [Config.extras]：二级 / 三级页面「页面标题 + 原文 → 新文字」，页面留空＝任意页面
 */
object MenuTextStore {

    const val AUTHORITY = "com.modify.vivo.menutext"

    private const val TAG = "ModifyVIVO-MenuText"
    private const val PREFS = "menu_text"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_STAMP = "stamp"
    private const val KEY_JSON = "json"

    /**
     * 设置首页一级菜单的原文（真机实抓，从上到下 23 项）。
     * 这里只用来在界面上列出条目名，不做任何写操作。
     */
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

    /** 「添加条目」：一个二级 / 三级页面的替换规则 */
    data class Extra(
        val page: String = "",
        val from: String = "",
        val to: String = "",
    )

    data class Config(
        val home: Map<String, String> = emptyMap(),
        val extras: List<Extra> = emptyList(),
        /** 设置首页左上角的大标题（默认「设置」） */
        val toolbarTitle: String = "",
        /** 设置首页底部搜索框的提示文字（默认「搜索设置项」） */
        val searchHint: String = "",
    ) {
        fun homeOf(original: String): String = home[original].orEmpty()

        fun withHome(original: String, value: String): Config {
            val updated = HashMap(home)
            if (value.isBlank()) updated.remove(original) else updated[original] = value
            return copy(home = updated)
        }

        fun withExtra(index: Int, extra: Extra): Config {
            if (index !in extras.indices) return this
            val list = ArrayList(extras)
            list[index] = extra
            return copy(extras = list)
        }

        fun plusExtra(): Config = copy(extras = extras + Extra())

        fun minusExtra(index: Int): Config {
            if (index !in extras.indices) return this
            val list = ArrayList(extras)
            list.removeAt(index)
            return copy(extras = list)
        }
    }

    // ---------------------------------------------------------------- 读写

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun stamp(context: Context): Long = prefs(context).getLong(KEY_STAMP, 0L)

    fun load(context: Context): Config = runCatching {
        decode(prefs(context).getString(KEY_JSON, "").orEmpty())
    }.getOrDefault(Config())

    /** 应用：打开开关 + 换 stamp + 落盘（commit，防冻结吞异步写） */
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
        prefs(context).edit().clear().commit()
    }

    // ---------------------------------------------------------------- JSON

    fun encode(config: Config): String = runCatching {
        val root = JSONObject()
        val home = JSONObject()
        config.home.forEach { (original, value) ->
            if (original.isNotBlank() && value.isNotBlank()) home.put(original, value)
        }
        root.put("home", home)
        val extras = JSONArray()
        config.extras.forEach { extra ->
            if (extra.from.isBlank() || extra.to.isBlank()) return@forEach
            extras.put(
                JSONObject()
                    .put("page", extra.page)
                    .put("from", extra.from)
                    .put("to", extra.to),
            )
        }
        root.put("extras", extras)
        root.put("toolbarTitle", config.toolbarTitle)
        root.put("searchHint", config.searchHint)
        root.toString()
    }.getOrElse { "" }

    fun decode(json: String): Config {
        if (json.isBlank()) return Config()
        return runCatching {
            val root = JSONObject(json)
            val home = HashMap<String, String>()
            root.optJSONObject("home")?.let { homeJson ->
                for (original in HOME_ITEMS) {
                    val value = homeJson.optString(original)
                    if (value.isNotBlank()) home[original] = value
                }
            }
            val extras = ArrayList<Extra>()
            root.optJSONArray("extras")?.let { array ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    extras.add(
                        Extra(
                            page = item.optString("page"),
                            from = item.optString("from"),
                            to = item.optString("to"),
                        ),
                    )
                }
            }
            Config(
                home = home,
                extras = extras,
                toolbarTitle = root.optString("toolbarTitle"),
                searchHint = root.optString("searchHint"),
            )
        }.getOrDefault(Config())
    }
}