package com.modify.vivo.hook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * 配置读取：一律从 /data/bbkcore/modifyvivo/<模块>/ 读普通文件。
 *
 * 之所以用「文件」而不是 SharedPreferences / ContentProvider：
 * 目标进程（设置、桌面、systemui…）不是 root，也不能跨 App 读私有数据，
 * 但 /data/bbkcore 是 0755、文件 0644，谁都能读。
 */
object Cfg {

    const val ROOT = "/data/bbkcore/modifyvivo"
    private const val DISABLE = "$ROOT/disable"

    /** 所有模块目录名（同时也是管理器里每个功能页的 id） */
    val MODULES = listOf(
        "background", "bg_effect", "account", "status_text", "menu_text",
        "device_info", "system_card", "super_card", "fingerprint",
        "dialpad", "recents", "searchdock", "game_sidebar", "click_alpha",
    )

    private data class BmpEntry(val mtime: Long, val bitmap: Bitmap)
    private val bmpCache = HashMap<String, BmpEntry>()
    private var scopeCache: Set<String> = emptySet()
    private var scopeStamp = 0L

    /** 文本类配置的短 TTL 缓存：注入层每个布局回调都会读，不能每次都碰磁盘 */
    private data class TextEntry(val at: Long, val value: String)
    private val textCache = HashMap<String, TextEntry>()
    private const val TEXT_TTL_MS = 400L

    fun file(module: String, name: String) = File(ROOT, "$module/$name")

    fun exists(module: String, name: String): Boolean = file(module, name).isFile

    @Synchronized
    fun text(module: String, name: String): String {
        val key = "$module/$name"
        val now = System.currentTimeMillis()
        textCache[key]?.let { if (now - it.at < TEXT_TTL_MS) return it.value }
        val value = runCatching { file(module, name).readText().trim() }.getOrDefault("")
        textCache[key] = TextEntry(now, value)
        return value
    }

    fun int(module: String, name: String, def: Int): Int =
        text(module, name).lineSequence().firstOrNull()?.trim()?.toIntOrNull() ?: def

    fun lines(module: String, name: String): List<String> = text(module, name)
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toList()

    /** texts.txt / icons.txt / alpha_map.txt 统一格式：原值==>新值 */
    fun map(module: String, name: String): Map<String, String> = lines(module, name)
        .mapNotNull { line ->
            val i = line.indexOf("==>")
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 3).trim()
        }
        .filter { it.second.isNotEmpty() }
        .toMap()

    /** 图片带 mtime 缓存，避免每帧解码 */
    @Synchronized
    fun bitmap(module: String, name: String): Bitmap? {
        val f = file(module, name)
        if (!f.isFile) return null
        val mtime = f.lastModified()
        bmpCache[f.path]?.let { if (it.mtime == mtime) return it.bitmap }
        val bmp = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return null
        bmpCache[f.path] = BmpEntry(mtime, bmp)
        return bmp
    }

    /** 背景图：优先 bg.png，其次 light.png / dark.png（跟随深色模式） */
    fun background(module: String, dark: Boolean): Bitmap? =
        bitmap(module, "bg.png")
            ?: bitmap(module, if (dark) "dark.png" else "light.png")
            ?: bitmap(module, "light.png")
            ?: bitmap(module, "dark.png")

    /** 全局暂停开关：/data/bbkcore/modifyvivo/disable 存在就全部不干 */
    val paused: Boolean get() = File(DISABLE).isFile

    /** 某个模块被哪些包使用（scope.txt 每行一个包名），缓存 2 秒 */
    fun scopes(module: String): Set<String> {
        val now = System.currentTimeMillis()
        if (now - scopeStamp > 2000) {
            scopeStamp = now
            scopeCache = MODULES
                .flatMap { lines(it, "scope.txt") }
                .toSet()
        }
        return scopeCache
    }
}
