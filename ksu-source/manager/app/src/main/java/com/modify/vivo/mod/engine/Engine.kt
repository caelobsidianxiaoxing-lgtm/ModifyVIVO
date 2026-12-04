package com.modify.vivo.mod.engine

/**
 * 注入引擎（核心）。
 *
 * 组成：
 *  - Monitors：Activity / attach / TextView / ImageView / background 五类监视器
 *  - 替换：文本（直接文件 → 映射表 → 行匹配）、图片、透明度、窗口背景
 *  - 特殊：强制截屏（FLAG_SECURE）、关于本机字段、升级伪装
 *  - Probe：资源名采集
 *
 * 约定：
 *  - 所有入口都经过 Guard.protect，防止 Hook 自身递归与异常外泄
 *  - 定位优先资源名，文字只做行语义判断
 */

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.modify.vivo.mod.ModFiles
import com.modify.vivo.mod.ModImages
import com.modify.vivo.mod.ModLog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.io.File
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** 当前加载的包名/进程名 */
object Engine {
    @Volatile var packageName: String = ""
    @Volatile var processName: String = ""
    @Volatile var windowBgEnabled: Boolean = false
    @Volatile var classLoader: ClassLoader? = null
    private var monitorsInstalled = false

    private val textHandlers = ConcurrentHashMap<String, MutableList<String>>()   // resName -> modules
    private val iconHandlers = ConcurrentHashMap<String, MutableList<String>>()
    private val alphaHandlers = ConcurrentHashMap<String, MutableList<String>>()

    private val textCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val iconCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val alphaCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    fun installMonitors(classLoader: ClassLoader?) {
        if (monitorsInstalled) return
        monitorsInstalled = true

        // 1) Activity 生命周期：窗口背景 + 全量扫描
        val activityCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                Guard.protect {
                    if (windowBgEnabled) WindowBg.apply(activity)
                    val root = activity.window?.decorView ?: return@protect
                    ViewKit.walk(root).forEach { onView(it) }
                    Probe.logActivity(activity)
                }
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(Activity::class.java, "onResume", activityCallback) }
        Guard.protect { XposedHelpers.findAndHookMethod(Activity::class.java, "onCreate", Bundle::class.java, activityCallback) }

        // 2) View attach：新出现的控件
        val attachCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val view = param.thisObject as? View ?: return
                Guard.protect { onView(view) }
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(View::class.java, "onAttachedToWindow", attachCallback) }

        // 3) TextView.setText / setHint（before 改写参数）
        val textCallback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val tv = param.thisObject as? TextView ?: return
                val original = param.args?.getOrNull(0) as? CharSequence ?: return
                Guard.protect {
                    Probe.logText(tv, original)
                    replaceText(tv, original)?.let { param.args[0] = it }
                }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(TextView::class.java, "setText", CharSequence::class.java, textCallback)
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(TextView::class.java, "setHint", CharSequence::class.java, textCallback)
        }

        val textResCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val tv = param.thisObject as? TextView ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                Guard.protect {
                    val origin = runCatching { tv.resources.getString(resId) }.getOrNull() ?: return@protect
                    replaceText(tv, origin)?.let { tv.text = it }
                }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(TextView::class.java, "setText", Int::class.javaPrimitiveType, textResCallback)
        }

        val textBufferCallback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val tv = param.thisObject as? TextView ?: return
                val original = param.args?.getOrNull(0) as? CharSequence ?: return
                Guard.protect {
                    replaceText(tv, original)?.let { param.args[0] = it }
                }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                TextView::class.java, "setText", CharSequence::class.java,
                android.widget.TextView.BufferType::class.java, textBufferCallback,
            )
        }

        // 4) ImageView.setImageResource（after 替换）
        val iconCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val iv = param.thisObject as? ImageView ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                Guard.protect { replaceIcon(iv, resId) }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java, "setImageResource", Int::class.javaPrimitiveType, iconCallback,
            )
        }

        // ImageView 用 setImageDrawable 设置的图标：按控件自身的资源名映射
        val drawableCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val iv = param.thisObject as? ImageView ?: return
                Guard.protect { replaceIconByViewId(iv) }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java, "setImageDrawable",
                android.graphics.drawable.Drawable::class.java, drawableCallback,
            )
        }

        // View.setBackgroundResource：卡片/面板背景图
        val backgroundCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                Guard.protect { replaceBackground(view, resId) }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                View::class.java, "setBackgroundResource", Int::class.javaPrimitiveType, backgroundCallback,
            )
        }
    }

    private fun applyDeviceName(tv: TextView) {
        if (ViewKit.idName(tv) != "title") return
        if (tv.text?.toString()?.trim() != "设备名称") return

        val name = ModFiles.readText("device_info", "device_name.txt")?.trim()
        if (name.isNullOrEmpty()) return

        val target = findSummaryView(tv) ?: return
        if (target.text?.toString() != name) {
            Guard.protect { target.text = name }
        }
    }

    private fun findTitleView(anchor: View): TextView? {
        var parent: View? = anchor
        repeat(6) {
            parent = parent?.parent as? View ?: return null
            val group = parent as? ViewGroup ?: return null
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is TextView && child !== anchor && ViewKit.idName(child) == "title") {
                    return child
                }
                if (child is ViewGroup) {
                    for (j in 0 until child.childCount) {
                        val inner = child.getChildAt(j)
                        if (inner is TextView && ViewKit.idName(inner) == "title") return inner
                    }
                }
            }
        }
        return null
    }

    private fun findSummaryView(anchor: View): TextView? {
        var parent: View? = anchor
        repeat(4) {
            parent = parent?.parent as? View ?: return null
            val group = parent as? ViewGroup ?: return null
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is TextView && child !== anchor &&
                    ViewKit.idName(child)?.contains("summary") == true
                ) return child
                if (child is ViewGroup) {
                    for (j in 0 until child.childCount) {
                        val inner = child.getChildAt(j)
                        if (inner is TextView &&
                            ViewKit.idName(inner)?.contains("summary") == true
                        ) return inner
                    }
                }
            }
        }
        return null
    }

    private fun replaceIconByViewId(iv: ImageView) {
        val resName = ViewKit.idName(iv) ?: return
        val module = candidates(iconHandlers, resName).firstOrNull() ?: return
        applyImage(iv, module, resName) { drawable -> iv.setImageDrawable(drawable) }
    }

    private fun replaceBackground(view: View, resId: Int) {
        // vivo_global_auth_container / screenShotBgView 这类是控件 id，不是资源名
        val resName = ViewKit.idName(view)
            ?: ViewKit.resName(view, resId)?.substringAfterLast('/')
            ?: return
        val module = candidates(iconHandlers, resName).firstOrNull() ?: return
        applyImage(view, module, resName) { drawable -> view.background = drawable }
    }

    private fun applyImage(view: View, module: String, key: String, set: (android.graphics.drawable.Drawable) -> Unit) {
        val map = iconMap(module)
        val target = map[key] ?: key
        val file = AssetLocator.find(module, target) ?: AssetLocator.find(module, "$target.png") ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        Guard.protect {
            set(BitmapDrawable(view.resources, bitmap))
            if (view is ImageView) view.imageTintList = null
        }
    }

    /** 强制截屏：去 FLAG_SECURE（0x2000） */
    fun installNoShot() {
        val classLoader = Engine.classLoader
        if (ModFiles.find("", "noshot") == null) {
            ModLog.i("noshot: 未开启")
            return
        }

        if (packageName == "android") {
            hookSystemSecure(classLoader)
        } else {
            hookAppSecure(classLoader)
        }
    }

    private fun hookAppSecure(cl: ClassLoader?) {
        val clearFlags = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val flags = param.args?.getOrNull(0) as? Int ?: return
                param.args[0] = flags and 0x2000.inv()
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(android.view.Window::class.java, "setFlags", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, clearFlags) }
        Guard.protect { XposedHelpers.findAndHookMethod(android.view.Window::class.java, "addFlags", Int::class.javaPrimitiveType, clearFlags) }

        val attrsCallback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val lp = param.args?.getOrNull(0) as? android.view.WindowManager.LayoutParams ?: return
                lp.flags = lp.flags and 0x2000.inv()
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(android.view.Window::class.java, "setAttributes", android.view.WindowManager.LayoutParams::class.java, attrsCallback) }

        val addViewCallback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val lp = param.args?.getOrNull(1) as? android.view.WindowManager.LayoutParams ?: return
                lp.flags = lp.flags and 0x2000.inv()
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                "android.view.WindowManagerImpl", cl, "addView",
                android.view.View::class.java, android.view.ViewGroup.LayoutParams::class.java, addViewCallback,
            )
        }

        val surfaceCallback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                param.args[0] = false
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(android.view.SurfaceView::class.java, "setSecure", Boolean::class.javaPrimitiveType, surfaceCallback) }

        val isSecureCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                if (param.result == true) param.result = false
            }
        }
        Guard.protect { XposedHelpers.findAndHookMethod(android.view.Window::class.java, "isSecure", isSecureCallback) }
        ModLog.i("noshot: app hooks installed")
    }

    private fun hookSystemSecure(cl: ClassLoader?) {
        if (cl == null) return
        val falseCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                if (param.result == true) param.result = false
            }
        }
        listOf("isSecureLocked", "isSecure", "isSecureVisible").forEach { method ->
            Guard.protect {
                XposedHelpers.findAndHookMethod("com.android.server.wm.WindowState", cl, method, falseCallback)
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod("com.android.server.wm.DisplayContent", cl, "isSecure", falseCallback)
        }
        val attrsCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val lp = param.result as? android.view.WindowManager.LayoutParams ?: return
                lp.flags = lp.flags and 0x2000.inv()
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod("com.android.server.wm.WindowState", cl, "getAttrs", attrsCallback)
        }
        ModLog.i("noshot: system hooks installed")
    }

    fun registerText(resName: String, module: String) {
        textHandlers.getOrPut(resName) { mutableListOf() }.add(module)
    }

    fun registerIcon(resName: String, module: String) {
        iconHandlers.getOrPut(resName) { mutableListOf() }.add(module)
    }

    fun registerAlpha(resName: String, module: String) {
        alphaHandlers.getOrPut(resName) { mutableListOf() }.add(module)
    }

    private fun candidates(map: Map<String, MutableList<String>>, resName: String): List<String> {
        val direct = map[resName].orEmpty()
        val fuzzy = map.entries.filter { resName.contains(it.key) }.flatMap { it.value }
        return (direct + fuzzy).distinct()
    }

    // ------------------------------------------------------------ 应用

    private fun onView(view: View) {
        RedDotHooks.onView(view)

        // 拨号数字键：无 id 的 Button，按文本 1-9/*/0/# 匹配素材
        if (packageName == "com.android.contacts") {
            Guard.protect { applyDialpadKey(view) }
        }

        // 卡包面板：com.vivo.card 的 cardBgView / backgroundView
        if (packageName == "com.vivo.card") {
            Guard.protect { applyCardPanel(view) }
        }

        // 指纹卡片圆角
        if (packageName.contains("fingerprint") || packageName == "com.android.systemui") {
            Guard.protect { applyFingerprintRadius(view) }
        }
        when (view) {
            is TextView -> {
                UpdateFakeState.restoreText(view)
                val text = view.text ?: return
                replaceText(view, text)?.let { view.text = it }
                applyDeviceName(view)
                applyTextAlpha(view)
            }
            is ImageView -> {
                if (view.id != View.NO_ID) replaceIcon(view, view.id)
                applyAvatar(view)
                applyAlpha(view)
            }
            else -> {
                if (view.id != View.NO_ID) applyAlpha(view)
            }
        }
        Probe.logView(view)
    }

    private fun replaceText(tv: TextView, original: CharSequence): CharSequence? {
        val resName = ViewKit.idName(tv) ?: return null

        // 系统升级：伪装版本号 9999
        if (packageName == "com.bbk.updater" &&
            UpdateFakeState.enabled()
        ) {
            val text = original.toString().trim()
            if (text.matches(Regex("\\d+\\.\\d+\\.\\d+([-_].*)?")) && text.length <= 24) {
                UpdateFakeState.rememberText(tv, original); return "9999"
            }
        }

        // 关于本机：左侧小字（title）替换，并同步刷新同一行的值
        if (resName == "title") {
            val labels = ModFiles.readMap("device_info", "labels.txt")
            val rows = ModFiles.readMap("device_info", "rows.txt")
            val key = original.toString().trim()
            val newLabel = labels[key]?.takeIf { it.isNotBlank() }
            if (newLabel != null) {
                rows[key]?.takeIf { it.isNotBlank() }?.let { value ->
                    Guard.protect { findSummaryView(tv)?.text = value }
                }
                return newLabel
            }
            rows[key]?.takeIf { it.isNotBlank() }?.let { value ->
                Guard.protect { findSummaryView(tv)?.text = value }
            }
        }

        // 关于本机：按同一行标题匹配（处理器、运行内存…）
        if (resName.contains("summary")) {
            val rows = ModFiles.readMap("device_info", "rows.txt")
            if (rows.isNotEmpty()) {
                val title = findTitleView(tv)?.text?.toString()?.trim()
                if (title != null) {
                    rows[title]?.takeIf { it.isNotEmpty() }?.let { return it }
                    // 标题可能已被 labels.txt 改名，反查原始字段名
                    val labels = ModFiles.readMap("device_info", "labels.txt")
                    val origin = labels.entries.firstOrNull { it.value == title }?.key
                    if (origin != null) {
                        rows[origin]?.takeIf { it.isNotEmpty() }?.let { return it }
                    }
                }
            }
        }

        val modules = candidates(textHandlers, resName)
        if (modules.isEmpty()) return null

        // 1) 直接覆盖文件：<资源名>.txt
        modules.forEach { module ->
            val direct = ModFiles.readText(module, "$resName.txt")
            if (!direct.isNullOrBlank()) return direct
        }

        // 2) 文本映射表
        modules.forEach { module ->
            val newText = textMap(module)[original.toString()]
            if (!newText.isNullOrEmpty()) return newText
        }
        return null
    }

    /** 卡包面板背景：super_card/bg.png → screenShotBgView.png */
    private fun applyCardPanel(view: View) {
        val id = ViewKit.idName(view)?.lowercase() ?: return
        if (!(id.contains("cardbgview") || id.contains("backgroundview") ||
                id.contains("cardpanel") || id.contains("screenshotbgview"))
        ) return
        val file = AssetLocator.find("super_card", "bg.png")
            ?: AssetLocator.find("super_card", "super_card.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        Guard.protect { view.background = BitmapDrawable(view.resources, bitmap) }
    }

    /** 指纹卡片圆角：radius.txt 0-3 → 0/8/16/24dp */
    private fun applyFingerprintRadius(view: View) {
        val id = ViewKit.idName(view)?.lowercase() ?: return
        if (!(id.contains("global_auth") || id.contains("finger") || id.contains("biometric"))) return
        val level = ModFiles.readInt("fingerprint", "radius.txt") ?: return
        val density = view.resources.displayMetrics.density
        val radiusPx = (level.coerceIn(0, 3) * 8 * density)
        if (radiusPx <= 0f) return
        Guard.protect {
            val drawable = view.background?.mutate()
            if (drawable is android.graphics.drawable.GradientDrawable) {
                drawable.cornerRadius = radiusPx
                view.background = drawable
            } else {
                view.clipToOutline = true
                view.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
                    }
                }
                view.invalidateOutline()
            }
        }
    }

    /** 拨号键：dialpad/key_<字符>.png → key.png */
    private fun applyDialpadKey(view: View) {
        val button = view as? android.widget.Button ?: return
        val key = button.text?.toString()?.trim().orEmpty()
        if (key.length != 1 || key !in "0123456789*#") return
        if (button.width <= 0 || button.height <= 0) return
        if (button.width > 400 || button.height > 400) return

        val file = AssetLocator.find("dialpad", "key_$key.png")
            ?: AssetLocator.find("dialpad", "key.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        val level = ModFiles.readInt("dialpad", "radius.txt") ?: 0
        Guard.protect {
            val drawable = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                .create(button.resources, bitmap)
                .apply { cornerRadius = (level.coerceIn(0, 3) * 8 * button.resources.displayMetrics.density) }
            button.background = drawable
        }
    }

    /** 账号头像：按控件 id 关键词替换 account/avatar.png */
    private fun applyAvatar(iv: ImageView) {
        if (packageName != "com.android.settings") return
        val id = ViewKit.idName(iv)?.lowercase() ?: return
        if (!ExtraHooks.inAccountArea(iv)) return
        if (!(id.contains("avatar") || id.contains("account_avatar") || id.contains("account_icon"))) return
        val file = AssetLocator.find("account", "avatar.png") ?: return
        val bitmap = ModImages.load(file) ?: return
        Guard.protect {
            iv.setImageDrawable(BitmapDrawable(iv.resources, bitmap))
            iv.imageTintList = null
        }
    }

    private fun applyTextAlpha(tv: TextView) {
        val resName = ViewKit.idName(tv) ?: return
        val module = candidates(textHandlers, resName).firstOrNull() ?: return
        val alpha = ModFiles.readInt(module, "text_alpha.txt") ?: return
        if (alpha >= 100) return
        Guard.protect {
            val color = tv.currentTextColor
            tv.setTextColor(
                Color.argb(
                    alpha.coerceIn(0, 100) * 255 / 100,
                    Color.red(color), Color.green(color), Color.blue(color),
                )
            )
        }
    }

    private fun replaceIcon(iv: ImageView, resId: Int) {
        val resName = ViewKit.resName(iv, resId) ?: return
        Probe.logIcon(iv, resName)
        val module = candidates(iconHandlers, resName).firstOrNull() ?: return
        val map = iconMap(module)
        val target = map[resName] ?: map[resName.substringAfterLast('/')] ?: resName.substringAfterLast('/')
        val file = AssetLocator.find(module, target)
            ?: AssetLocator.find(module, "$target.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        Guard.protect {
            Originals.save(iv, "drawable", iv.drawable)
            iv.setImageDrawable(BitmapDrawable(iv.resources, bitmap))
            iv.imageTintList = null
        }
    }

    private fun applyAlpha(view: View) {
        val resName = ViewKit.idName(view) ?: return
        val module = candidates(alphaHandlers, resName).firstOrNull() ?: return
        val value = alphaMap(module)[resName]?.toIntOrNull() ?: return
        Guard.protect { view.alpha = value.coerceIn(0, 255) / 255f }
    }

    // ------------------------------------------------------------ 配置

    private fun textMap(module: String): Map<String, String> = cached(module, "texts.txt", textCache)
    private fun iconMap(module: String): Map<String, String> = cached(module, "icons.txt", iconCache)
    private fun alphaMap(module: String): Map<String, String> =
        cached(module, "alpha_map.txt", alphaCache)

    private fun cached(
        module: String,
        name: String,
        cache: ConcurrentHashMap<String, Pair<Long, Map<String, String>>>,
    ): Map<String, String> {
        val mtime = ModFiles.mtime(module, name)
        cache[module]?.let { if (it.first == mtime) return it.second }
        val map = ModFiles.readMap(module, name)
        cache[module] = mtime to map
        return map
    }
}

/** 防重入：替换动作本身会再触发 setter */
object Guard {
    private val depth = ThreadLocal.withInitial { 0 }

    fun <T> protect(block: () -> T): T? {
        val d = depth.get()
        if (d > 2) return null
        depth.set(d + 1)
        return try {
            block()
        } catch (t: Throwable) {
            ModLog.e("hook failed", t)
            null
        } finally {
            depth.set(d)
        }
    }
}

/** 原值保存：关闭开关时可回滚 */
object Originals {
    private val store = WeakHashMap<View, MutableMap<String, Any?>>()

    fun save(view: View, key: String, value: Any?) {
        val map = store.getOrPut(view) { mutableMapOf() }
        if (!map.containsKey(key)) map[key] = value
    }

    fun get(view: View, key: String): Any? = store[view]?.get(key)
}

/** 控件定位：一切以资源名/类名为主，文本只做辅助 */
object ViewKit {
    fun idName(view: View): String? {
        if (view.id == View.NO_ID) return null
        return runCatching {
            view.resources.getResourceEntryName(view.id)
        }.getOrNull()
    }

    fun resName(view: View, resId: Int): String? = runCatching {
        view.resources.getResourceName(resId)
    }.getOrNull()

    fun className(view: View): String = view.javaClass.name

    fun walk(root: View, limit: Int = 3000): List<View> {
        val out = ArrayList<View>(64)
        fun visit(v: View, depth: Int) {
            if (depth > 40 || out.size >= limit) return
            out.add(v)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i), depth + 1)
            }
        }
        visit(root, 0)
        return out
    }

    fun isRightSide(icon: View, row: View): Boolean {
        val a = IntArray(2)
        val r = IntArray(2)
        icon.getLocationOnScreen(a)
        row.getLocationOnScreen(r)
        if (row.width <= 0) return false
        return a[0] + icon.width / 2f - r[0] > row.width * 0.45f
    }

}

/** 素材定位：统一 media 目录，支持模块目录与内嵌文件名 */
object AssetLocator {
    fun find(module: String, name: String): File? {
        ModFiles.find(module, name)?.let { return it }
        // 支持带扩展名的资源名：icon -> icon.png
        for (ext in listOf("png", "webp", "jpg")) {
            ModFiles.find(module, "$name.$ext")?.let { return it }
        }
        return null
    }
}

/** 窗口背景：带排除规则，避免污染支付/指纹等系统窗口 */
object WindowBg {
    private val excludedClasses = listOf(
        "finger", "biometric", "keyguard", "auth", "confirmdevice", "verify",
    )

    /** background/allow.txt 白名单；文件不存在则全部允许 */
    private fun allowPackage(pkg: String): Boolean {
        val list = ModFiles.readList("background", "allow.txt")
        if (list.isEmpty()) return true
        return list.any { pkg == it || pkg.startsWith("$it:") }
    }

    /** 包名 → 模块目录（供 ExtraHooks 的 PhoneWindow 拦截共用） */
    fun moduleFor(pkg: String, isBiometric: Boolean = false): String = when {
        isBiometric -> "fingerprint"
        pkg.contains("fingerprint") -> "fingerprint"
        pkg == "com.vivo.upslide" || pkg == "com.vivo.card" ||
            pkg == "com.vivo.cardstore" -> "super_card"
        pkg == "com.android.phone" || pkg.contains("dialer") -> "dialpad"
        pkg.contains("game") -> "game_sidebar"
        else -> "background"
    }

    /** 按模块目录找素材并生成 Drawable：bg.png → light.png → dark.png */
    fun buildDrawable(context: android.content.Context, module: String): android.graphics.drawable.Drawable? {
        val file = ModFiles.find(module, "bg.png")
            ?: ModFiles.find(module, "light.png")
            ?: ModFiles.find(module, "dark.png")
            ?: return null
        val bitmap = ModImages.load(file) ?: return null
        val drawable = BitmapDrawable(context.resources, bitmap)
        drawable.setGravity(android.view.Gravity.FILL)
        val winAlpha = ModFiles.readInt(module, "window_alpha.txt") ?: 255
        drawable.alpha = winAlpha.coerceIn(0, 255)
        return drawable
    }

    fun apply(activity: Activity) {
        val pkg = activity.packageName
        if (pkg == "android" || pkg == "com.modify.vivo") return
        if (pkg.contains("pay")) return

        val cn = activity.javaClass.name.lowercase()
        val isBiometric = excludedClasses.any { cn.contains(it) }

        // systemui 只放行生物识别窗口；桌面本体不套背景，但上滑面板 upslide 不是桌面
        if (pkg == "com.android.systemui" && !isBiometric) return
        // 桌面本体不套背景，但右下角划出的卡包面板要放行
        val isLauncherPanel = pkg.contains("launcher") && (
            cn.contains("panel") || cn.contains("card") || cn.contains("upslide") ||
                cn.contains("slide") || cn.contains("floating")
            )
        if (pkg.contains("launcher") && pkg != "com.vivo.upslide" && !isLauncherPanel) return

        // 可选白名单：background/allow.txt 存在时只对这些包换背景
        if (!allowPackage(pkg)) return

        val pkgName = activity.packageName
        val module = when {
            isBiometric -> "fingerprint"
            pkgName.contains("fingerprint") -> "fingerprint"
            pkgName == "com.vivo.upslide" || pkgName == "com.vivo.card" || pkgName == "com.vivo.cardstore" -> "super_card"
            pkgName == "com.android.phone" || pkgName.contains("dialer") -> "dialpad"
            pkgName.contains("game") -> "game_sidebar"
            else -> "background"
        }
        val file = ModFiles.find(module, "bg.png")
            ?: ModFiles.find(module, "light.png")
            ?: ModFiles.find(module, "dark.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        val drawable = BitmapDrawable(activity.resources, bitmap)
        drawable.setGravity(android.view.Gravity.FILL)
        // 不要用 alpha.txt（那是图片效果的 0-100），否则 0 会让窗口全透明、露出桌面
        val winAlpha = ModFiles.readInt(module, "window_alpha.txt") ?: 255
        drawable.alpha = winAlpha.coerceIn(0, 255)
        Guard.protect {
            Originals.save(activity.window.decorView, "background", activity.window.decorView.background)
            activity.window.setBackgroundDrawable(drawable)
            activity.window.decorView.post {
                Guard.protect {
                    activity.window.setBackgroundDrawable(drawable)
                    activity.window.decorView.setBackground(drawable)
                }
            }
        }
    }
}

/** 资源名采集：probe.on 存在时把命中的控件写进 _probe.log */
object Probe {
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private val enabled: Boolean by lazy { ModFiles.find("_probe", "on") != null }

    private fun write(line: String) {
        if (!enabled) return
        if (!seen.add(line)) return
        runCatching {
            File("/data/bbkcore/modifyvivo/_probe.log").appendText(line + "\n")
        }
    }

    fun logView(view: View) {
        if (!enabled) return
        val id = ViewKit.idName(view) ?: return
        val text = (view as? TextView)?.text?.toString().orEmpty()
        write("VIEW|${Engine.packageName}|${view.javaClass.name}|$id|$text".take(300))
    }

    fun logActivity(activity: Activity) {
        if (!enabled) return
        write("ACT|${Engine.packageName}|${activity.javaClass.name}")
    }

    fun logText(tv: TextView, text: CharSequence) {
        if (!enabled) return
        val id = ViewKit.idName(tv) ?: return
        write("TEXT|${Engine.packageName}|${tv.javaClass.name}|$id|${text.toString()}".take(300))
    }

    fun logIcon(iv: ImageView, resName: String) {
        if (!enabled) return
        write("ICON|${Engine.packageName}|${iv.javaClass.name}|$resName")
    }
}
