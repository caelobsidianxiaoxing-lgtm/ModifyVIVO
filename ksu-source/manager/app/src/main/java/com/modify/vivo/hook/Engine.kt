package com.modify.vivo.hook

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.ImageView
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap

/**
 * 注入主引擎。
 *
 * 设计原则（都是之前真机踩出来的）：
 *  1. 不换别人的 Drawable 类型 —— vivo 会强转 GradientDrawable / 自定义 Drawable，换类型直接 CCE 崩溃。
 *     透明化一律用「改原有 Drawable 的 alpha」，只有窗口背景和卡片图才换成我们自己的 Drawable。
 *  2. 页面级容器（宽高接近整屏）才清背景；卡片、行、小组件一律保留，否则文字浮在壁纸上。
 *  3. 滚动容器（RecyclerView/ListView/ScrollView…）绝不包 saveLayer，否则滑动重影/闪烁。
 *  4. 所有 hook 都 try/catch，任何异常只 log，不影响宿主。
 */
object Engine {

    const val TAG = "[ModifyVIVO] "
    /** 透明度类配置（window_alpha / click_alpha）只对设置生效，别的应用一律不套 */
    const val SETTINGS_PKG = "com.android.settings"

    private val APPLY_DELAYS_MS = longArrayOf(200L, 700L, 1500L)
    private const val THROTTLE_MS = 120L

    private val listenedDecors: MutableMap<View, Boolean> =
        Collections.synchronizedMap(WeakHashMap())

    private val lastApplyAt = Collections.synchronizedMap(WeakHashMap<View, Long>())

    // ------------------------------------------------------------ 安装

    fun install(lp: XC_LoadPackage.LoadPackageParam) {
        val pkg = lp.packageName
        try {
            hookLifecycle(pkg)
            hookWindowBackground(pkg)
            hookScreenshotFlag()
            PingBack.install()
            IconKit.installResourceHook(pkg)
            SpecialHooks.install(pkg, lp.classLoader)
            XposedBridge.log("$TAG 已注入 $pkg")
        } catch (t: Throwable) {
            XposedBridge.log("$TAG 注入 $pkg 失败：$t")
        }
    }

    private fun hookLifecycle(pkg: String) {
        val cb = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val act = param.thisObject as? Activity ?: return
                if (act.packageName != pkg) return
                schedule(act)
            }
        }
        XposedBridge.hookAllMethods(Activity::class.java, "onCreate", cb)
        XposedBridge.hookAllMethods(Activity::class.java, "onResume", cb)
    }

    /**
     * 窗口背景：应用自己在 onResume 之后会重设窗口底色（拨号页就是），
     * 所以这里拦 setBackgroundDrawable / setBackgroundDrawableResource，
     * 设完立刻把我们的背景补回去。
     */
    private fun hookWindowBackground(pkg: String) {
        val cb = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val win = param.thisObject ?: return
                val decor = runCatching {
                    XposedHelpers.callMethod(win, "getDecorView") as? View
                }.getOrNull() ?: return
                if (Cfg.paused) return
                val act = runCatching {
                    XposedHelpers.getObjectField(win, "mContext") as? Activity
                }.getOrNull()
                WindowBg.apply(decor, pkg, act, darkModeOf(decor))
            }
        }
        runCatching {
            XposedBridge.hookAllMethods(
                XposedHelpers.findClass("com.android.internal.policy.PhoneWindow", null),
                "setBackgroundDrawable",
                cb,
            )
        }
        runCatching {
            XposedBridge.hookAllMethods(
                XposedHelpers.findClass("com.android.internal.policy.PhoneWindow", null),
                "setBackgroundDrawableResource",
                cb,
            )
        }
    }

    /** 强制截屏：把 FLAG_SECURE 抹掉（开关文件随时可增删，所以在回调里实时判断） */
    private fun hookScreenshotFlag() {
        val cb = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                // noshot 写在根目录：/data/bbkcore/modifyvivo/noshot
                if (!java.io.File(Cfg.ROOT, "noshot").isFile) return
                val index = if (param.args.size >= 2) 0 else if (param.args.size == 1) 0 else -1
                if (index < 0) return
                val flags = param.args[index] as? Int ?: return
                if (flags and WindowManager.LayoutParams.FLAG_SECURE != 0) {
                    param.args[index] = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                }
            }
        }
        runCatching { XposedBridge.hookAllMethods(android.view.Window::class.java, "addFlags", cb) }
        runCatching { XposedBridge.hookAllMethods(android.view.Window::class.java, "setFlags", cb) }
    }

    // ------------------------------------------------------------ 应用

    fun schedule(act: Activity) {
        val decor = act.window?.decorView ?: return
        val run = Runnable { runCatching { applyAll(act) } }
        APPLY_DELAYS_MS.forEach { decor.postDelayed(run, it) }

        if (listenedDecors[decor] == null) {
            listenedDecors[decor] = true
            runCatching {
                decor.viewTreeObserver.addOnGlobalLayoutListener(object :
                    ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        runCatching { applyAll(act) }
                    }
                })
                decor.viewTreeObserver.addOnScrollChangedListener {
                    runCatching { applyAll(act) }
                }
            }
        }
    }

    fun applyAll(act: Activity) {
        if (Cfg.paused) return
        val decor = act.window?.decorView ?: return
        val now = System.currentTimeMillis()
        val last = lastApplyAt[decor] ?: 0L
        if (now - last < THROTTLE_MS) return
        lastApplyAt[decor] = now

        val pkg = act.packageName
        val dark = darkModeOf(decor)

        WindowBg.apply(decor, pkg, act, dark)
        TextKit.apply(decor, pkg, act)
        IconKit.apply(decor)
        AlphaKit.apply(decor, act)
        SpecialHooks.onActivityReady(act, decor)
    }

    fun darkModeOf(view: View): Boolean = runCatching {
        (view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }.getOrDefault(false)

    fun idName(view: View): String? = runCatching {
        if (view.id == View.NO_ID) null
        else view.resources.getResourceEntryName(view.id)
    }.getOrNull()
}

// ---------------------------------------------------------------- 窗口背景 / 清内容层

object WindowBg {

    private val appliedBg = Collections.synchronizedMap(WeakHashMap<View, String>())

    fun apply(decor: View, pkg: String, act: Activity?, dark: Boolean) {
        if (!Scope.supportsWindowBackground(pkg)) return
        if (act != null && !Ranges.allows(pkg, act)) return

        val module = if (Cfg.exists("bg_effect", "bg.png")) "bg_effect" else "background"
        val bitmap = Cfg.background(module, dark) ?: return

        // 背景不透明度只对「设置」生效：其他应用永远 100%，避免把它们的界面也弄透
        val alpha = if (pkg == Engine.SETTINGS_PKG) {
            Cfg.int("background", "window_alpha.txt", 100).coerceIn(0, 100)
        } else {
            100
        }
        val key = "${bitmap.hashCode()}:$alpha:$dark"
        if (appliedBg[decor] == key) {
            clearContent(decor, pkg)
            return
        }
        runCatching {
            decor.setBackgroundDrawable(WindowBgDrawable(bitmap, alpha))
            appliedBg[decor] = key
        }
        clearContent(decor, pkg)
    }

    /**
     * 清掉「整页级」不透明容器，让壁纸透上来。
     *
     * 两级策略：
     *  1. 先按真机抓到的页面级容器 id 精确清（[pageIdsOf]）—— 最可靠；
     *  2. 再按尺寸兜底：宽 ≥ 屏宽 80% 且高 ≥ 屏高 55%，防止某些 ROM 换了 id 就整页黑。
     */
    fun clearContent(root: View, pkg: String) {
        val decorW = root.width.takeIf { it > 0 } ?: return
        val decorH = root.height.takeIf { it > 0 } ?: return

        val known = pageIdsOf(pkg)
        if (known.isNotEmpty()) {
            runCatching { findAllByIds(root, known).forEach { clearBg(it) } }
        }
        clearOne(root, decorW, decorH, pkg, 0)
    }

    /** 某个包的真机页面链路（dumpsys activity top 抓的，见 Ids.PageIds） */
    private fun pageIdsOf(pkg: String): List<String> = when (pkg) {
        "com.android.settings" ->
            PageIds.SETTINGS_HOME + PageIds.SETTINGS_SUB + PageIds.SETTINGS_ABOUT
        "com.vivo.systemuiplugin" -> PageIds.SYSTEMUI_PLUGIN
        "com.bbk.theme" -> PageIds.THEME
        "com.iqoo.powersaving" -> PageIds.POWERSAVING
        "com.vivo.gamecube" -> PageIds.GAMECUBE
        "com.vivo.familycare.local" -> PageIds.FAMILYCARE
        "com.vivo.pay" -> PageIds.WALLET
        else -> emptyList()
    }

    /** 清一个容器的底色；我们自己的 drawable、卡片、滚动层都不动 */
    private fun clearBg(v: View) {
        if (AlphaKit.isOurs(v) || isCardView(v)) return
        runCatching {
            val bg = v.background ?: return
            if (bg is WindowBgDrawable || bg is RoundCardDrawable || bg is EdgeSpreadDrawable) return
            if (bg is ColorDrawable && bg.color == 0) return
            v.setBackgroundColor(0)
        }
    }

    private fun clearOne(v: View, w: Int, h: Int, pkg: String, depth: Int) {
        if (depth > 32) return
        if (v !== v.rootView) {
            val vw = v.width
            val vh = v.height
            val bigEnough = vw >= w * 0.8f && vh >= h * 0.55f
            val skip = v is ScrollView || v is ListView || v is AbsListView ||
                AlphaKit.isOurs(v) || isCardView(v)
            if (bigEnough && !skip) {
                val bg = v.background
                if (bg is ColorDrawable && bg.color != 0) {
                    runCatching { v.setBackgroundColor(0) }
                } else if (bg != null && !(bg is WindowBgDrawable)) {
                    runCatching { bg.mutate().alpha = 0; v.setBackground(bg) }
                }
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                clearOne(v.getChildAt(i), w, h, pkg, depth + 1)
            }
        }
    }

    private fun isCardView(v: View): Boolean {
        // 我们自己画上去的（窗口背景 / 卡片 / 蔓延光晕）一律不许被清
        when (v.background) {
            is WindowBgDrawable, is RoundCardDrawable, is EdgeSpreadDrawable -> return true
        }
        val name = Engine.idName(v) ?: return false
        return name in Ids.CARD_PANEL || name in Ids.CARD_IMAGE || name in Ids.CARD_SPREAD_ANCHOR || name in Ids.SYSTEM_CARD_B
    }
}

// ---------------------------------------------------------------- 覆盖范围

object Ranges {

    private val cache = Collections.synchronizedMap(WeakHashMap<Activity, Boolean>())

    fun allows(pkg: String, act: Activity): Boolean = cache[act] ?: compute(pkg, act).also { cache[act] = it }

    private fun compute(pkg: String, act: Activity): Boolean {
        val ranges = Cfg.lines("background", "ranges.txt").toSet()
        if (ranges.isEmpty()) return true
        val name = act.javaClass.name
        val key = when {
            pkg == "com.android.settings" && (name == "com.android.settings.Settings" || name.endsWith(".Settings")) -> "settings_home"
            pkg == "com.android.settings" -> "settings_sub"
            pkg == "com.bbk.updater" -> "updater"
            pkg == "com.android.phone" || pkg.contains("dialer") -> "dialer"
            pkg == "com.android.contacts" -> "contacts"
            pkg == "com.android.mms" -> if (name.contains("Conversation")) "sms_chat" else "sms_list"
            else -> "more_apps"
        }
        return key in ranges
    }
}

// ---------------------------------------------------------------- 文字替换

object TextKit {

    private val applied = Collections.synchronizedMap(WeakHashMap<TextView, String>())

    /** 合并所有模块的 texts.txt：后面的覆盖前面的 */
    fun buildMap(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        listOf("menu_text", "status_text", "background", "dialpad", "device_info", "account").forEach { module ->
            result.putAll(Cfg.map(module, "texts.txt"))
        }
        return result
    }

    fun apply(root: View, pkg: String, act: Activity) {
        val map = buildMap()
        if (map.isNotEmpty()) applyTexts(root, map)
        applyDeviceInfo(root)
        applyAccount(root)
    }

    private fun applyTexts(v: View, map: Map<String, String>, depth: Int = 0) {
        if (depth > 32) return
        if (v is TextView) {
            val current = v.text?.toString()?.trim().orEmpty()
            if (current.isNotEmpty()) {
                val mapped = map[current]
                if (mapped != null && applied[v] != mapped) {
                    runCatching {
                        v.text = mapped
                        applied[v] = mapped
                    }
                }
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) applyTexts(v.getChildAt(i), map, depth + 1)
        }
    }

    /**
     * 关于本机：rows.txt 是「字段名==>新值」。
     * 找到文字等于字段名的 TextView，把它同一个父容器里紧挨着的下一个 TextView 换成新值。
     */
    private fun applyDeviceInfo(root: View) {
        val rows = Cfg.map("device_info", "rows.txt")
        val labels = Cfg.map("device_info", "labels.txt")
        if (rows.isEmpty() && labels.isEmpty()) return
        walkTextView(root, 0) { tv ->
            val text = tv.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return@walkTextView
            labels[text]?.let { mapped ->
                if (applied[tv] != mapped) {
                    runCatching { tv.text = mapped; applied[tv] = mapped }
                }
                return@walkTextView
            }
            if (rows.containsKey(text)) {
                val sibling = nextTextViewSibling(tv)
                val mapped = rows[text]
                if (sibling != null && mapped != null && applied[sibling] != mapped) {
                    runCatching { sibling.text = mapped; applied[sibling] = mapped }
                }
            }
        }
    }

    /** 账号区：account_title.txt / summary_ex.txt 只改账号卡里的那两个 TextView */
    private fun applyAccount(root: View) {
        val title = Cfg.text("account", "account_title.txt")
        val summary = Cfg.text("account", "summary_ex.txt")
        if (title.isBlank() && summary.isBlank()) return

        val container = findByIds(root, Ids.ACCOUNT_CONTAINER) ?: return
        if (title.isNotBlank()) {
            val tv = findByIds(container, Ids.ACCOUNT_TITLE) as? TextView
            if (tv != null && applied[tv] != title) {
                runCatching { tv.text = title; applied[tv] = title }
            }
        }
        if (summary.isNotBlank()) {
            val tv = findByIds(container, Ids.ACCOUNT_SUMMARY) as? TextView
            if (tv != null && applied[tv] != summary) {
                runCatching { tv.text = summary; applied[tv] = summary }
            }
        }
        // 头像：账号卡里第一个「近似方形、宽 ≥ 屏宽 8%、在左半边」的 ImageView
        AvatarKit.apply(container)
    }

    private fun nextTextViewSibling(tv: TextView): TextView? {
        val parent = tv.parent as? ViewGroup ?: return null
        val index = parent.indexOfChild(tv)
        for (i in index + 1 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child is TextView && child.visibility == View.VISIBLE && child !== tv) return child
        }
        return null
    }

    private fun walkTextView(v: View, depth: Int, block: (TextView) -> Unit) {
        if (depth > 32) return
        if (v is TextView) block(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walkTextView(v.getChildAt(i), depth + 1, block)
        }
    }
}

// ---------------------------------------------------------------- 头像

object AvatarKit {

    private val applied = Collections.synchronizedMap(WeakHashMap<ImageView, Boolean>())

    fun apply(container: View) {
        val bitmap = Cfg.bitmap("account", "avatar.png") ?: return
        val screenW = runCatching { container.resources.displayMetrics.widthPixels }.getOrDefault(1080)
        val target = findAvatar(container, screenW) ?: return
        if (applied[target] == true) return
        runCatching {
            val d = android.graphics.drawable.BitmapDrawable(container.resources, bitmap)
            target.setImageDrawable(d)
            target.scaleType = ImageView.ScaleType.CENTER_CROP
            applied[target] = true
        }
    }

    /** 头像没有 id，只能按结构找：ImageView、近似正方形、够大、在左半边 */
    private fun findAvatar(root: View, screenW: Int): ImageView? {
        var found: ImageView? = null
        fun walk(v: View, depth: Int) {
            if (found != null || depth > 8) return
            if (v is ImageView && v.visibility == View.VISIBLE) {
                val w = v.width
                val h = v.height
                if (w > 0 && h > 0 && kotlin.math.abs(w - h) < w * 0.2f && w >= screenW * 0.08f) {
                    val loc = IntArray(2)
                    runCatching { v.getLocationOnScreen(loc) }
                    val centerX = loc[0] + w / 2
                    if (centerX < screenW * 0.42f) {
                        found = v
                        return
                    }
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
            }
        }
        walk(root, 0)
        return found
    }
}

// ---------------------------------------------------------------- 图标替换

object IconKit {

    private val applied = Collections.synchronizedMap(WeakHashMap<ImageView, String>())

    /** icons.txt 汇总：key（资源名或 package:drawable/name）→ (模块目录, 文件名) */
    private fun lookup(key: String): Pair<String, String>? {
        for (module in Cfg.MODULES) {
            val map = Cfg.map(module, "icons.txt")
            val file = map[key] ?: map.entries.firstOrNull { it.key.substringAfterLast('/') == key }?.value
            if (file != null) return module to file
        }
        return null
    }

    fun apply(root: View) {
        walk(root, 0)
    }

    private fun walk(v: View, depth: Int) {
        if (depth > 32) return
        if (v is ImageView) {
            val name = Engine.idName(v) ?: return@walk
            val hit = lookup(name) ?: return@walk
            val key = "${hit.first}/${hit.second}"
            if (applied[v] == key) return@walk
            val bmp = Cfg.bitmap(hit.first, hit.second) ?: return@walk
            runCatching {
                v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, bmp))
                applied[v] = key
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
        }
    }

    /**
     * 有些图不是我们 id 命中的，而是代码里 setImageResource(R.drawable.xxx) 设的
     * （卡包的记忆卡、关于本机的品牌 logo 都是这种）。
     */
    fun installResourceHook(pkg: String) {
        runCatching {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java,
                "setImageResource",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (Cfg.paused) return
                        val iv = param.thisObject as? ImageView ?: return
                        val resId = param.args[0] as? Int ?: return
                        val name = runCatching { iv.resources.getResourceEntryName(resId) }
                            .getOrNull() ?: return
                        val hit = lookupWithPackage(name, pkg) ?: return
                        val bmp = Cfg.bitmap(hit.first, hit.second) ?: return
                        runCatching {
                            param.result = null
                            iv.setImageDrawable(android.graphics.drawable.BitmapDrawable(iv.resources, bmp))
                            applied[iv] = "${hit.first}/${hit.second}"
                        }
                    }
                })
        }
    }

    private fun lookupWithPackage(name: String, pkg: String): Pair<String, String>? =
        lookup("$pkg:drawable/$name") ?: lookup(name)
}

// ---------------------------------------------------------------- 点击框透明度

object AlphaKit {

    private val ours = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val applied = Collections.synchronizedMap(WeakHashMap<View, Int>())

    fun isOurs(v: View): Boolean = ours[v] == true

    /**
     * click_alpha.txt 两行：一级界面 / 二三级界面。0 = 全透明，100 = 原样。
     *
     * 只对「设置」生效 —— 这个滑块就是调设置界面的点击框，别把它套到别的应用上。
     */
    fun apply(root: View, act: Activity) {
        if (act.packageName != Engine.SETTINGS_PKG) return
        val lines = Cfg.lines("background", "click_alpha.txt")
        if (lines.isEmpty()) return
        val level1 = lines.getOrNull(0)?.toIntOrNull() ?: 100
        val level2 = lines.getOrNull(1)?.toIntOrNull() ?: level1
        val pct = if (isFirstLevel(act)) level1 else level2
        if (pct >= 100) return
        val alpha = (pct.coerceIn(0, 100) * 255 / 100)

        val decorH = root.height.takeIf { it > 0 } ?: return
        walk(root, alpha, decorH, 0)
    }

    private fun isFirstLevel(act: Activity): Boolean {
        val name = act.javaClass.name
        return name == "com.android.settings.Settings" || name.endsWith(".Settings")
    }

    private fun walk(v: View, alpha: Int, decorH: Int, depth: Int) {
        if (depth > 32) return
        if (v is ViewGroup && shouldSkipContainer(v)) {
            // 滚动容器整棵跳过：包 saveLayer 会滑动重影
            return
        }
        val bg = v.background
        if (bg != null && !isOurs(v) && v.height > 0 && v.height < decorH * 0.55f) {
            if (applied[v] != alpha) {
                runCatching {
                    // 不换类型：直接改原 Drawable 的 alpha，vivo 强转也不会崩
                    val mutated = bg.mutate()
                    mutated.alpha = alpha
                    if (mutated !== v.background) v.background = mutated
                    v.invalidate()
                    runCatching { v.invalidateOutline() }
                    applied[v] = alpha
                }
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i), alpha, decorH, depth + 1)
        }
    }

    fun shouldSkipContainer(v: View): Boolean {
        val name = v.javaClass.simpleName
        return name == "RecyclerView" || name == "ScrollView" || name == "NestedScrollView" ||
            name == "ListView" || name == "GridView" || name == "ViewPager" ||
            name == "ViewPager2" || name == "HorizontalScrollView"
    }
}

// ---------------------------------------------------------------- 小工具

fun findByIds(root: View, names: List<String>): View? {
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            val name = Engine.idName(child)
            if (name != null && name in names) return child
            findByIds(child, names)?.let { return it }
        }
    }
    return null
}

fun findAllByIds(root: View, names: List<String>, depth: Int = 0, out: MutableList<View> = mutableListOf()): List<View> {
    if (depth > 32) return out
    val name = Engine.idName(root)
    if (name != null && name in names) out.add(root)
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) findAllByIds(root.getChildAt(i), names, depth + 1, out)
    }
    return out
}

fun drawableOf(drawable: Drawable?): Drawable? = drawable?.mutate()

/**
 * 注入回执：每个进程注入成功后 ping 一次管理器（见 PingProvider）。
 * 这样管理器不靠「自己有没有被注入」也能知道 hook 在不在工作。
 */
object PingBack {

    private val pinged = java.util.Collections.synchronizedSet(HashSet<String>())

    fun install() {
        runCatching {
            XposedBridge.hookAllMethods(
                android.app.Application::class.java,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.thisObject as? android.app.Application ?: return
                        val pkg = app.packageName
                        if (!pinged.add(pkg)) return
                        runCatching {
                            app.contentResolver.insert(
                                android.net.Uri.parse("content://com.modify.vivo.lsp_ping/$pkg"),
                                null,
                            )
                            XposedBridge.log("${Engine.TAG} 回执 $pkg")
                        }
                    }
                },
            )
        }
    }
}
