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
    /** 防自触发：我们自己调 setImageDrawable/setBackground 时跳过 Hook */
    private val REPLACING = ThreadLocal.withInitial { false }

    private val textHandlers = ConcurrentHashMap<String, MutableList<String>>()   // resName -> modules
    private val iconHandlers = ConcurrentHashMap<String, MutableList<String>>()
    private val alphaHandlers = ConcurrentHashMap<String, MutableList<String>>()

    private val textCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val iconCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val alphaCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    fun installMonitors(classLoader: ClassLoader?) {
        if (monitorsInstalled) return
        // 成功后再置位，中途失败可重试

        // 1) Activity 生命周期：窗口背景 + 全量扫描
        //
        // 必须挂 performCreate / performResume，不能只挂 onCreate / onResume。
        // vivo 的 Settings$XxxActivity 重写了 onResume 且不调 super，
        // 只挂 onResume 的话二级界面完全收不到回调，背景自然出不来。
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
        Guard.protect {
            XposedHelpers.findAndHookMethod(Activity::class.java, "performCreate", Bundle::class.java, activityCallback)
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(Activity::class.java, "performResume", activityCallback)
        }
        // 兜底：窗口拿到焦点时再补一次，覆盖 performResume 之后才 inflate 的页面
        Guard.protect {
            XposedHelpers.findAndHookMethod(Activity::class.java, "onWindowFocusChanged", Boolean::class.javaPrimitiveType, activityCallback)
        }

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
            // 我们自己改文本时不要再进一次，避免来回套
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                if (REPLACING.get()) return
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
                if (REPLACING.get()) return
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
        // 全部装完才置位，中途失败可重试
        monitorsInstalled = true
    }

    /** 统一的文本写入：置位 REPLACING，避免触发自己的 setText Hook */
    private fun setTvText(tv: TextView, value: CharSequence) {
        if (tv.text?.toString() == value.toString()) return
        REPLACING.set(true)
        try {
            Guard.protect { tv.text = value }
        } finally {
            REPLACING.set(false)
        }
    }

    private fun applyDeviceName(tv: TextView) {
        if (ViewKit.idName(tv) != "title") return
        if (tv.text?.toString()?.trim() != "设备名称") return

        val name = ModFiles.readText("device_info", "device_name.txt")?.trim()
        if (name.isNullOrEmpty()) return

        val target = findSummaryView(tv) ?: return
        if (target.text?.toString() != name) {
            setTvText(target, name)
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
        // 优先用资源名（bg_paycard00 这类），控件 id 只作兜底
        val resName = ViewKit.resName(view, resId)?.substringAfterLast('/')
            ?: ViewKit.idName(view)
            ?: return

        val module = candidates(iconHandlers, resName).firstOrNull() ?: return

        // bg_paycard00 → bg_paycard，支持一张图管全部
        val key = resName.replace(Regex("[0-9]+$"), "").ifEmpty { resName }
        applyImage(view, module, key) { drawable -> view.background = drawable }
    }
    private fun applyImage(view: View, module: String, key: String, set: (android.graphics.drawable.Drawable) -> Unit) {
        val map = iconMap(module)
        val target = map[key] ?: key
        val file = AssetLocator.find(module, target) ?: AssetLocator.find(module, "$target.png") ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        Guard.protect {
            REPLACING.set(true)
            try {
                ExtraHooks.withoutHook { set(BitmapDrawable(view.resources, bitmap)) }
                if (view is ImageView) view.imageTintList = null
            } finally {
                REPLACING.set(false)
            }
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

    /** 拨号相关进程（真机拨号在 com.android.phone） */
    private fun isDialpadPkg(): Boolean =
        packageName == "com.android.phone" ||
            packageName == "com.android.contacts" ||
            packageName.contains("dialer")

    /** 卡包相关进程（面板在 upslide，卡片在 cardstore） */
    private fun isCardPkg(): Boolean =
        packageName == "com.vivo.upslide" ||
            packageName == "com.vivo.card" ||
            packageName == "com.vivo.cardstore"

    /** 游戏侧边栏 */
    private fun isGamePkg(): Boolean = packageName.contains("game")

    private fun onView(view: View) {
        RedDotHooks.onView(view)

        if (isDialpadPkg()) Guard.protect { applyDialpadKey(view) }
        if (isCardPkg()) Guard.protect { applyCardPanel(view) }

        // 指纹卡片圆角
        if (packageName.contains("fingerprint") || packageName == "com.android.systemui") {
            Guard.protect { applyFingerprintRadius(view) }
        }

        when (view) {
            is TextView -> {
                UpdateFakeState.restoreText(view)
                val text = view.text
                if (text != null) {
                    replaceText(view, text)?.let { setTvText(view, it) }
                    applyDeviceName(view)
                    applyTextAlpha(view)
                    applyAlpha(view)
                }
            }
            is ImageView -> {
                if (packageName == "com.android.settings" && hideLogoEnabled()) {
                    val lid = ViewKit.idName(view)?.lowercase().orEmpty()
                    // 只隐藏品牌 logo，不要碰顶部图片（iv_origin / banner / product_model）
                    if (lid in BRAND_LOGO_IDS) {
                        Guard.protect { view.visibility = View.GONE }
                    }
                }
                if (view.id != View.NO_ID) replaceIcon(view, view.id)
                applyAvatar(view)
                applyAlpha(view)
            }
            else -> {
                applyAlpha(view)
            }
        }
        Probe.logView(view)
    }

    /** 游戏侧边栏：左侧 left.png，右侧 right.png，兜底 bg.png */
    private fun applyGameSidebar(view: View) {
        if (view.width <= 0 || view.height <= 0) return
        val dm = view.resources.displayMetrics
        // 只处理占到一定面积的面板，避免小图标被换
        if (view.width < dm.widthPixels * 0.15f || view.height < dm.heightPixels * 0.15f) return

        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val centerX = loc[0] + view.width / 2f
        val isLeft = centerX < dm.widthPixels / 2f

        val file = if (isLeft) {
            AssetLocator.find("game_sidebar", "left.png")
        } else {
            AssetLocator.find("game_sidebar", "right.png")
        } ?: AssetLocator.find("game_sidebar", "bg.png") ?: return

        setBackground(view, file)
    }

    private var hideLogoCache: Pair<Long, Boolean>? = null

    /** device_info/hide_logo.on 存在则隐藏关于本机 logo（带 mtime 缓存） */
    /** 真正的品牌 logo，不含顶部图片 */
    private val BRAND_LOGO_IDS = setOf(
        "origin_logo", "vivo_logo", "iqoo_logo",
        "brand_logo", "logo_view", "logo_iv",
    )

    private fun hideLogoEnabled(): Boolean {
        val mtime = ModFiles.mtime("device_info", "hide_logo.on")
        hideLogoCache?.let { if (it.first == mtime) return it.second }
        val on = ModFiles.find("device_info", "hide_logo.on") != null
        hideLogoCache = mtime to on
        return on
    }

    /** 是否在关于本机页：title/summary 改名只在这里生效，避免污染设置首页 */
    private fun isAboutPhone(tv: TextView): Boolean {
        val cn = (tv.context as? Activity)?.javaClass?.name.orEmpty().lowercase()
        return cn.contains("deviceinfo") || cn.contains("about") ||
            cn.contains("device_info") || cn.contains("systeminfo") ||
            cn.contains("hardware")
    }

    private fun replaceText(tv: TextView, original: CharSequence): CharSequence? {
        val resName = ViewKit.idName(tv) ?: return null

        // 升级页的标题与“已是最新”文案由 RedDotHooks 负责，这里不要覆盖
        if (packageName == "com.bbk.updater" &&
            (resName == "card_up_title" || resName == "already_newest")
        ) return null
        // 关于本机：只在该页生效，避免污染设置首页的 title/summary
        val aboutPage = isAboutPhone(tv)



        if (aboutPage && resName == "title") {
            val labels = ModFiles.readMap("device_info", "labels.txt")
            val rows = ModFiles.readMap("device_info", "rows.txt")
            val key = original.toString().trim()
            val newLabel = labels[key]?.takeIf { it.isNotBlank() }
            if (newLabel != null) {
                rows[key]?.takeIf { it.isNotBlank() }?.let { value ->
                    findSummaryView(tv)?.let { setTvText(it, value) }
                }
                return newLabel
            }
            rows[key]?.takeIf { it.isNotBlank() }?.let { value ->
                findSummaryView(tv)?.let { setTvText(it, value) }
            }
        }

        // 关于本机：按同一行标题匹配（处理器、运行内存…）
        if (aboutPage && resName.contains("summary")) {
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
    /**
     * 卡包：面板用 super_card/bg.png，单张卡用 card_<slot>.png。
     * 真机面板在 com.vivo.upslide，卡包渲染在 com.vivo.cardstore。
     */
    /**
     * 卡包：只处理面板背景 + 支付卡 + 相机卡。
     *
     * 记忆卡只在卡包管理界面显示，桌面划出的面板看不到它，
     * 所以不做槽位替换，避免乱换。
     */
    /**
     * 卡包（SuperCard.apk 实测 id）：
     *   cardBgView / cardPanel / cardPageContainer / backgroundView / img_bg  面板背景
     *   pay_card / pay_container                                              支付卡
     *   camera_card                                                           相机卡
     *
     * 记忆卡只在卡包管理页出现，桌面划出的面板看不到，所以不处理。
     */
    /** 卡包面板背景（精确 id，不用 contains，避免误伤按钮） */
    private val CARD_PANEL_IDS = setOf(
        "cardbgview", "cardpanel", "cardpagecontainer", "backgroundview", "img_bg", "backimage",
    )

    /** 支付卡 / 相机卡（精确 id） */
    private val CARD_PAY_IDS = setOf("pay_card", "pay_container")
    private val CARD_CAMERA_IDS = setOf("camera_card")

    private fun applyCardPanel(view: View) {
        val id = ViewKit.idName(view)?.lowercase() ?: return

        // 只认精确 id：卡包本体背景
        if (id in CARD_PANEL_IDS) {
            AssetLocator.find("super_card", "bg.png")?.let { setBackground(view, it) }
            return
        }

        // 支付卡
        if (id in CARD_PAY_IDS) {
            AssetLocator.find("super_card", "bg_paycard")?.let { setBackground(view, it) }
            return
        }

        // 相机卡
        if (id in CARD_CAMERA_IDS) {
            AssetLocator.find("super_card", "bg_camera_card")?.let { setBackground(view, it) }
        }
    }
    private fun slotOf(view: View): Int {
        var cur: View? = view
        repeat(10) {
            val v = cur ?: return -1
            val p = v.parent as? ViewGroup ?: return -1
            val cn = p.javaClass.name
            if (cn.contains("Recycler") || cn.contains("CardPage") ||
                cn.contains("Container") || cn.contains("Adapter")
            ) {
                val idx = p.indexOfChild(v)
                if (idx >= 0) return idx
            }
            cur = p
        }
        return -1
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
                ExtraHooks.withoutHook { view.background = drawable }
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

    /**
     * 拨号界面：
     *   keypad.png   键区整体底图（id 含 keypad/dialpad/dial_key）
     *   bottom.png   底部条底图（id 含 bottom）
     *   key_<字符>.png / key.png   单个数字键
     *
     * 真机拨号在 com.android.phone，不是 contacts。
     */
    /**
     * 拨号界面（真机实测）：
     *   #dialpad_list          GridView，键区容器
     *   #dialpad_bottom_layout 底部条
     *   数字键：无 id 的 LinearLayout，子 TextView #text_1 是字符
     *
     * keypad.png / bottom.png / key_<字符>.png 分别对应键区、底部、单键。
     */
    /**
     * 拨号界面（真机实测）：
     *   #dialpad_view / #dialpad_list    键区（外层 + GridView）
     *   #dialpad_bottom_layout / #BottomRl / #dialpad_bottom_space  底部
     *   数字键：无 id 的 LinearLayout，子 TextView #text_1
     *
     * keypad.png 同时铺外层和 GridView，保证上方不留白；
     * bottom.png 同时铺底部三块；
     * radius.txt 对两者都生效。
     */
    /**
     * 拨号界面。
     *
     * 深色模式下最容易出错：dialpad_view 和 dialpad_list 是父子关系，
     * 两边都设图会叠成两层，另外系统还会给按钮和每个键单独加黑底。
     * 所以这里只认三处：dialpad_view（键区整块）、dialpad_bottom_layout（底部）、
     * 单独的数字键（只有存在 key_<字符>.png 时才动）。
     *
     * 整块图不加圆角，圆角只给单个键，避免出现上下半圆被裁掉的情况。
     */
    private fun applyDialpadKey(view: View) {
        val id = ViewKit.idName(view)?.lowercase().orEmpty()

        // 深色模式专用控件一律跳过
        if (id.contains("night") || id.contains("dark")) return

        if (id == "dialpad_view") {
            AssetLocator.find("dialpad", "keypad.png")?.let { setBackground(view, it) }
            return
        }

        if (id.startsWith("dialpad_bottom") || id == "bottomrl") {
            AssetLocator.find("dialpad", "bottom.png")?.let { setBackground(view, it) }
            return
        }

        // 单个数字键：只有专门配了 key_<字符>.png 才处理
        val group = view as? ViewGroup ?: return
        val key = findKeyLabel(group) ?: return
        if (key.length != 1 || key !in "0123456789*#") return
        if (group.width <= 0 || group.height <= 0) return
        if (group.width > 600 || group.height > 600) return

        val file = AssetLocator.find("dialpad", "key_$key.png") ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return

        val level = ModFiles.readInt("dialpad", "radius.txt") ?: 0
        val radPx = level.coerceIn(0, 3) * 8 * group.resources.displayMetrics.density

        Guard.protect {
            Originals.save(group, "background", group.background)
            if (radPx > 0f) {
                val rd = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                    .create(group.resources, bitmap)
                rd.cornerRadius = radPx
                ExtraHooks.withoutHook {
                    group.background = rd
                }
            } else {
                ExtraHooks.withoutHook {
                    group.background = BitmapDrawable(group.resources, bitmap)
                }
            }
        }
    }
    private fun setBackgroundRounded(view: View, file: File, radPx: Float) {
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        ExtraHooks.withoutHook {
            Guard.protect {
                Originals.save(view, "background", view.background)
                if (radPx > 0f) {
                    val rd = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                        .create(view.resources, bitmap)
                    rd.cornerRadius = radPx
                    view.background = rd
                } else {
                    view.background = BitmapDrawable(view.resources, bitmap)
                }
            }
        }
    }
    private fun findKeyLabel(group: ViewGroup): String? {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c is TextView && ViewKit.idName(c) == "text_1") {
                return c.text?.toString()?.trim()
            }
        }
        return null
    }

    /** 统一的设背景入口，带原值保存 */
    private fun setBackground(view: View, file: File) {
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        ExtraHooks.withoutHook {
            Guard.protect {
                Originals.save(view, "background", view.background)
                view.background = BitmapDrawable(view.resources, bitmap)
            }
        }
    }

    /** 账号头像：按控件 id 关键词替换 account/avatar.png */
    /**
     * 账号头像。
     *
     * 真机实测：账号区容器是 #account_category，
     * 头像 ImageView 本身没有 id，所以不能靠 id 匹配，
     * 改成「在账号容器内 + 尺寸够大」就替换。
     */
    private fun applyAvatar(iv: ImageView) {
        if (packageName != "com.android.settings") return
        val file = AssetLocator.find("account", "avatar") ?: return

        val id = ViewKit.idName(iv)?.lowercase().orEmpty()
        val byId = id.contains("avatar") || id.contains("account_avatar") ||
            id.contains("account_icon")
        val inAccount = ExtraHooks.inAccountArea(iv)
        if (!byId && !inAccount) return

        // 过滤掉行尾小箭头之类的图标
        val minPx = (44 * iv.resources.displayMetrics.density).toInt()
        if (iv.width in 1 until minPx || iv.height in 1 until minPx) return

        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return

        Guard.protect {
            REPLACING.set(true)
            try {
                iv.setImageDrawable(BitmapDrawable(iv.resources, bitmap))
                iv.imageTintList = null
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
            } finally {
                REPLACING.set(false)
            }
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
        if (!alphaScopeAllowed()) return

        // 有 id 的先查精确 alpha_map.txt；没有 id 的直接走 click_alpha
        val resName = ViewKit.idName(view)
        if (resName != null) {
            val module = candidates(alphaHandlers, resName).firstOrNull()
            if (module != null) {
                val v = alphaMap(module)[resName]?.toIntOrNull()
                if (v != null) {
                    Guard.protect { view.alpha = v.coerceIn(0, 255) / 255f }
                    return
                }
            }
        }

        // click_alpha.txt：一级 / 二三级
        applyClickAlphaNow(view)
    }

    /** 立即应用一次 click_alpha（不依赖绘制回调，避免残影） */
    /**
     * 应用点击框透明度。
     *
     * 关键：只调**背景 Drawable 的 alpha**，不要动 view.alpha。
     * 之前用 view.alpha，父容器和子控件层层相乘，
     * 结果整页发白、文字看不清，滑动时还会因为重绘不同步出现残影。
     */
    private fun applyClickAlphaNow(view: View) {
        val target = clickAlphaFor(view) ?: return
        if (appliedAlpha[view] == target) return
        appliedAlpha[view] = target

        val a = (target.coerceIn(0f, 1f) * 255).toInt()
        Guard.protect {
            view.background?.mutate()?.alpha = a
            view.foreground?.mutate()?.alpha = a
        }
    }


    /**
     * 读取 click_alpha.txt：两行，一级 / 二三级，0-100。
     *
     * 注意：UI 写进来的是浮点字符串（如 "61.951836"），
     * 所以必须用 toFloatOrNull 再转 Int，用 toIntOrNull 会全部解析失败。
     */
    private var lastAlphaCheck = 0L
    private var cachedLevels: Pair<Int, Int>? = null

    private fun clickAlphaLevels(): Pair<Int, Int>? {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastAlphaCheck < 500) return cachedLevels
        lastAlphaCheck = now

        val lines = ModFiles.readText("background", "click_alpha.txt")
            ?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toList()
        cachedLevels = if (lines != null && lines.size >= 2) {
            val a = lines[0].toFloatOrNull()?.toInt()
            val b = lines[1].toFloatOrNull()?.toInt()
            if (a != null && b != null) a to b else null
        } else null
        return cachedLevels
    }

    /**
     * 点击框透明度。
     *
     * 一级界面：设置首页、短信列表、拨号盘、联系人列表
     * 二三级：SubSettings、明细页、会话页
     */
    /** 记录已经设过的 alpha，避免每帧重复写 */
    private val appliedAlpha = WeakHashMap<View, Float>()

    /** 透明度只对这些包生效，桌面和第三方不得受影响 */
    private fun alphaScopeAllowed(): Boolean = when (packageName) {
        "com.android.settings",
        "com.android.contacts",
        "com.android.phone",
        "com.android.mms",
        "com.bbk.updater",
        -> true
        else -> false
    }


    /** 计算某个 View 该用哪个透明度值；null 表示不动 */
    /** 计算某个 View 该用哪个透明度值；null 表示不动 */
    /** 计算某个 View 该用哪个透明度值；null 表示不动 */
    private fun clickAlphaFor(view: View): Float? {
        val levels = clickAlphaLevels() ?: return null

        // 只处理容器类（分组卡片是 ViewGroup），
        // 不对 TextView / ImageView 动手，否则文字和图标会被一起压淡。
        if (view !is ViewGroup) return null

        // 有 background 或 foreground 才算“可点击的卡片”
        if (view.background == null && view.foreground == null) return null

        // 太小的不处理，避免按钮、小图标被误伤
        val dm = view.resources.displayMetrics
        if (view.width < dm.widthPixels * 0.5f) return null
        if (view.height < dm.density * 40) return null

        val cn = ((view.context as? Activity)?.javaClass?.name ?: "").lowercase()
        val isDeep = cn.contains("subsettings") || cn.contains("detail") ||
            cn.contains("conversation") || cn.contains("compose")
        val pct = if (isDeep) levels.second else levels.first
        if (pct >= 100) return null
        return pct.coerceIn(0, 100) / 100f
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
        if (d > 8) return null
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
    /**
     * 锁屏相关界面：一律不碰。
     *
     * 之前把 keyguard 放进了「生物识别」判定里，导致锁屏被当成指纹窗口，
     * 整个锁屏（含面部/指纹区域的底部）都被换成了指纹那一张图。
     */
    private val KEYGUARD_CLASSES = listOf(
        "keyguard", "lockscreen", "bouncer", "notificationpanelfragment",
    )

    /** 真正的生物识别窗口才换指纹背景 */
    private val BIOMETRIC_CLASSES = listOf(
        "finger", "biometric", "confirmdevice", "verify", "udfps",
    )

    private fun isKeyguard(cn: String): Boolean = KEYGUARD_CLASSES.any { cn.contains(it) }

    private fun isBiometricWindow(cn: String): Boolean =
        BIOMETRIC_CLASSES.any { cn.contains(it) }

    /** background/allow.txt 白名单；文件不存在则全部允许 */
    private fun allowPackage(pkg: String): Boolean {
        val list = ModFiles.readList("background", "allow.txt")
        if (list.isEmpty()) return true
        return list.any { pkg == it || pkg.startsWith("$it:") }
    }

    /** 包名 → 模块目录（供 ExtraHooks 的 PhoneWindow 拦截共用） */
    fun moduleFor(pkg: String, isBiometric: Boolean = false): String = when {
        // 拨号、短信、联系人、设置统一走 background 的窗口背景
        // dialpad 模块只负责键区与底部那块图
        isBiometric -> "fingerprint"
        pkg.contains("fingerprint") -> "fingerprint"
        pkg == "com.vivo.upslide" || pkg == "com.vivo.card" ||
            pkg == "com.vivo.cardstore" -> "super_card"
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
        // 优先 window_alpha.txt(0-255)，其次 UI 写的 alpha.txt(0-100)
        val winAlpha = ModFiles.readInt(module, "window_alpha.txt")
            ?: ModFiles.readInt(module, "alpha.txt")?.let { it.coerceIn(0, 100) * 255 / 100 }
            ?: 255
        drawable.alpha = winAlpha.coerceIn(0, 255)
        return drawable
    }

    /**
     * 界面归类：决定 background/ranges.txt 里哪一个开关管这块界面。
     *
     * settings_home  设置首页
     * settings_sub   设置二级 / 三级（SubSettings、带 $ 的内部 Activity）
     * updater        系统升级页
     * dialer         拨号（含底部拨号栏）
     * contacts       联系人全部界面
     * sms_list       短信列表
     * sms_chat       短信会话（含底部输入栏）
     * more_apps      其他
     */
    private fun rangeKeyOf(activity: Activity): String {
        val pkg = activity.packageName
        val cn = activity.javaClass.name
        val lc = cn.lowercase()
        return when {
            pkg == "com.android.settings" -> {
                val isSub = cn.contains("SubSettings") || cn.contains("$") ||
                    lc.contains("subsettings")
                if (isSub) "settings_sub" else "settings_home"
            }
            pkg == "com.bbk.updater" -> "updater"
            pkg == "com.android.contacts" -> {
                val isDialer = lc.contains("dialer") || lc.contains("dialtacts") ||
                    lc.contains("twelvekey") || lc.contains("dialpad")
                if (isDialer) "dialer" else "contacts"
            }
            // phone 包里既有拨号，也有「双卡与移动网络」这类设置页
            pkg == "com.android.phone" -> {
                val isDialer = lc.contains("dialer") || lc.contains("incall") ||
                    lc.contains("twelvekey")
                if (isDialer) "dialer" else "more_apps"
            }
            pkg == "com.android.mms" -> {
                val isChat = lc.contains("conversation") || lc.contains("compose") ||
                    lc.contains("chat") || lc.contains("messagelist")
                if (isChat) "sms_chat" else "sms_list"
            }
            else -> "more_apps"
        }
    }

    /** background/ranges.txt：按界面类型过滤；文件不存在则全部允许 */
    private fun rangeAllowed(activity: Activity): Boolean {
        val list = ModFiles.readList("background", "ranges.txt")
        if (list.isEmpty()) return true
        return list.contains(rangeKeyOf(activity))
    }

    /**
     * 把内容层背景清空，让窗口背景透出来。
     *
     * 短信、拨号的 RecyclerView 自己带不透明底色，只改窗口背景会被它盖住。
     * 这里只处理 android.R.id.content 的直接子层，避免影响列表项本身。
     */
    /**
     * 清内容层背景，让窗口背景透出来。
     *
     * 只对短信 / 拨号 / 联系人做（设置和升级页清了会把卡片一起弄没）。
     * 递归两层：容器层 + 列表/输入栏层都清掉，
     * 但跳过列表 item（id 含 item 且不含 list 的），避免把每一行也弄透明。
     */
    /**
     * 清内容层背景，让窗口背景透出来。
     *
     * 只对短信 / 拨号 / 联系人做，而且只清两层：
     *   第一层：页面根容器
     *   第二层：RecyclerView / ListView / 输入栏这类大块容器
     * 列表项（id 含 item）一律跳过，避免把每一行也弄透明。
     */
    /**
     * 短信会话页：只让底部输入栏透明，聊天区保持原样。
     *
     * 实测 id（Mms.apk）：
     *   composeMessageLinearLayout  会话页根布局（不能动，否则聊天区一起透明）
     *   composeBottomFragment       底部输入区
     *   bottom_menu_toolbar         左下角那排按钮（附件/表情/语音/切换键盘）
     *   edit_text_input             输入框容器
     *   embedded_text_editor        输入框本体
     *   bottom_panel / bottom_sheet_function  展开的底部功能面板
     */
    private val SMS_INPUT_BAR_IDS = listOf(
        "composeBottomFragment",
        "bottom_menu_toolbar",
        "edit_text_input",
        "edit_text",
        "embedded_text_editor",
        "bottom_panel",
        "bottom_sheet_function",
        "blank_bottom_operate",
        "bottom_container",
    )

    private fun makeSmsInputBarTransparent(activity: Activity) {
        if (activity.packageName != "com.android.mms") return
        for (name in SMS_INPUT_BAR_IDS) {
            val id = runCatching {
                activity.resources.getIdentifier(name, "id", activity.packageName)
            }.getOrDefault(0)
            if (id == 0) continue
            val v = runCatching { activity.findViewById<View>(id) }.getOrNull() ?: continue
            Guard.protect {
                Originals.save(v, "sms_bar_bg", v.background)
                ExtraHooks.withoutHook { v.background = null }
            }
        }
    }

    private fun clearContentBackground(activity: Activity) {
        val pkg = activity.packageName
        // 短信不走这里：它只需要底部输入栏透明，聊天区要保留，
        // 由 makeSmsInputBarTransparent 精确处理。
        if (pkg != "com.android.contacts" && pkg != "com.android.phone") return

        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return

        fun clearOne(v: View) {
            val id = ViewKit.idName(v)?.lowercase().orEmpty()
            if (id.contains("item")) return
            if (v.background == null) return
            Guard.protect {
                Originals.save(v, "content_bg", v.background)
                ExtraHooks.withoutHook { v.background = null }
            }
        }

        Guard.protect {
            for (i in 0 until content.childCount) {
                val root = content.getChildAt(i) ?: continue
                clearOne(root)
                if (root is ViewGroup) {
                    for (j in 0 until root.childCount) {
                        val child = root.getChildAt(j) ?: continue
                        clearOne(child)
                    }
                }
            }
        }
    }



    /** 供 ExtraHooks 的 PhoneWindow 拦截复用：白名单 + 覆盖范围都要过 */
    /** 供 ExtraHooks 的 PhoneWindow 拦截复用：锁屏 / 白名单 / 覆盖范围都要过 */
    fun allowFor(activity: Activity): Boolean {
        val pkg = activity.packageName
        if (pkg == "android" || pkg == "com.modify.vivo") return false
        if (pkg.contains("pay")) return false

        // 锁屏一律不碰，否则面部/指纹那一块也会被换掉
        if (isKeyguard(activity.javaClass.name.lowercase())) return false

        if (!allowPackage(pkg)) return false
        if (!rangeAllowed(activity)) return false
        return true
    }

    fun apply(activity: Activity) {
        val pkg = activity.packageName
        if (pkg == "android" || pkg == "com.modify.vivo") return
        if (pkg.contains("pay")) return

        val cn = activity.javaClass.name.lowercase()

        // 锁屏、钥匙保护、通知面板一律不碰
        if (isKeyguard(cn)) return

        val isBiometric = isBiometricWindow(cn)
        val module = moduleFor(pkg, isBiometric)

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
        if (!rangeAllowed(activity)) return

        val file = ModFiles.find(module, "bg.png")
            ?: ModFiles.find(module, "light.png")
            ?: ModFiles.find(module, "dark.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        val drawable = BitmapDrawable(activity.resources, bitmap)
        drawable.setGravity(android.view.Gravity.FILL)
        // 不要用 alpha.txt（那是图片效果的 0-100），否则 0 会让窗口全透明、露出桌面
        // 优先 window_alpha.txt(0-255)，其次 UI 写的 alpha.txt(0-100)
        val winAlpha = ModFiles.readInt(module, "window_alpha.txt")
            ?: ModFiles.readInt(module, "alpha.txt")?.let { it.coerceIn(0, 100) * 255 / 100 }
            ?: 255
        Guard.protect {
            Originals.save(activity.window.decorView, "background", activity.window.decorView.background)
            // 只设窗口这一层背景。
            // 之前还在 decorView 上又设了一次，两层同图叠加，
            // 滚动时两层重绘不同步，就会出现文字叠影。
            // 关掉 PhoneWindow 拦截，避免同一张图被解码两次、又被替换一次
            ExtraHooks.withoutHook {
                activity.window.setBackgroundDrawable(drawable)
            }
            clearContentBackground(activity)
            makeSmsInputBarTransparent(activity)
        }
    }
}

/** 资源名采集：probe.on 存在时把命中的控件写进 _probe.log */
object Probe {
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private var probeCache: Pair<Long, Boolean>? = null
    private val enabled: Boolean
        get() {
            val mtime = ModFiles.mtime("_probe", "on")
            probeCache?.let { if (it.first == mtime) return it.second }
            val on = ModFiles.find("_probe", "on") != null
            probeCache = mtime to on
            return on
        }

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
