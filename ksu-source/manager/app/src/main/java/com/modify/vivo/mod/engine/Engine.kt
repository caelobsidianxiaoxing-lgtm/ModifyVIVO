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
import com.modify.vivo.mod.ModCache
import com.modify.vivo.mod.ModFiles
import com.modify.vivo.mod.ModImages
import com.modify.vivo.mod.ModLog
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/** 当前加载的包名/进程名 */
object Engine {
    @Volatile var packageName: String = ""
    @Volatile var processName: String = ""

    /**
     * 同一进程里被注入过的所有包名。
     *
     * SystemUI 与 systemuiplugin、桌面与卡片插件共用进程，LSPosed 会按不同包名回调多次；
     * 以前 `packageName` 只取第一次，另一次的作用域判断（透明度白名单、卡包、指纹）就全错。
     */
    private val packagesInProcess = ConcurrentHashMap.newKeySet<String>()

    fun registerPackage(name: String) {
        if (name.isBlank()) return
        packagesInProcess.add(name)
        if (packageName.isEmpty()) packageName = name
    }

    /** 当前进程是否属于其中任意一个包名 */
    fun isPkg(vararg names: String): Boolean =
        names.any { it == packageName || packagesInProcess.contains(it) }

    /** 当前进程里是否有任意包名满足条件 */
    private fun anyPkg(predicate: (String) -> Boolean): Boolean =
        predicate(packageName) || packagesInProcess.any(predicate)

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
    private val deviceLabelCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val deviceRowCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    /** 每个进程只打一次「监视器活着」的日志，方便真机排查 */
    private var aliveLogged = false

    /**
     * 按方法名把同名重载全部挂上。
     *
     * **不要用 XposedBridge.hookAllMethods**：
     * 本项目编译期用的 Xposed API 桩（libs/xposed-api.jar）里没有这个方法，
     * 真机调用会抛
     *   NoSuchMethodError: No static method hookAllMethods(...)LXC_MethodHook$Unhook;
     * v108 实测：5 条 Activity 生命周期 Hook 全部因此挂空，
     * 导致页面级替换/窗口背景整条链路失效（看到的现象就是「全都用不了」）。
     *
     * 这里改成自己遍历 declaredMethods，再用工程里一直在用的
     * XposedHelpers.findAndHookMethod 逐个挂，签名不存在就跳过，不影响其他 Hook。
     */
    private fun hookAllOverloads(cls: Class<*>, name: String, callback: XC_MethodHook): Int {
        var hooked = 0
        val methods = runCatching { cls.declaredMethods }.getOrNull() ?: return 0
        for (m in methods) {
            if (m.name != name) continue
            val mod = m.modifiers
            if (java.lang.reflect.Modifier.isAbstract(mod)) continue
            if (java.lang.reflect.Modifier.isStatic(mod)) continue
            val args = ArrayList<Any?>(m.parameterTypes.size + 1)
            for (t in m.parameterTypes) args.add(t)
            args.add(callback)
            val ok = runCatching {
                XposedHelpers.findAndHookMethod(cls, name, *args.toTypedArray())
                true
            }.getOrDefault(false)
            if (ok) hooked++
        }
        return hooked
    }

    fun installMonitors(classLoader: ClassLoader?) {
        if (monitorsInstalled) return
        // 成功后再置位，中途失败可重试

        // 1) Activity 生命周期：窗口背景 + 全量扫描
        //
        // 两个真机坑：
        //  a) vivo 的 Settings$XxxActivity 重写了 onResume 且不调 super，
        //     只挂 onResume 的话二级界面完全收不到回调；
        //  b) Android 16/17 上 performResume 的签名变了，写死签名会挂空。
        //
        // 所以按方法名把所有重载都挂（见 hookAllOverloads），
        // 找不到就跳过，绝不因为一条挂不上把整批 Hook 拖死。
        val activityCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                Guard.protect { onActivityReady(activity) }
            }
        }
        var lifecycleHooks = 0

        // 直接挂已知可用的签名（v83 验证过），不再用反射批量挂：
        // performCreate/performResume 在部分 ROM 上是 final/隐藏，findAndHookMethod 挂空后
        // 会让整批 Hook 看起来“装了但不触发”。
        fun hookMethod(cls: Class<*>, name: String, vararg params: Class<*>) {
            val ok = Guard.protect {
                runCatching {
                    if (params.isEmpty()) {
                        XposedHelpers.findAndHookMethod(cls, name, activityCallback)
                    } else {
                        XposedHelpers.findAndHookMethod(cls, name, *params, activityCallback)
                    }
                }.isSuccess
            } ?: false
            if (ok) lifecycleHooks++
        }
        hookMethod(Activity::class.java, "onCreate", android.os.Bundle::class.java)
        hookMethod(Activity::class.java, "onResume")
        hookMethod(Activity::class.java, "onStart")

        // 兜底：Instrumentation 统一入口（vivo 的 Settings 子类不调 super 也能收到）
        val insCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val activity = param.args?.getOrNull(0) as? Activity ?: return
                Guard.protect { onActivityReady(activity) }
            }
        }
        Guard.protect {
            val ok = runCatching {
                XposedHelpers.findAndHookMethod(
                    android.app.Instrumentation::class.java,
                    "callActivityOnCreate",
                    Activity::class.java,
                    android.os.Bundle::class.java,
                    insCallback,
                )
            }.isSuccess
            if (ok) lifecycleHooks++
        }
        Guard.protect {
            val ok = runCatching {
                XposedHelpers.findAndHookMethod(
                    android.app.Instrumentation::class.java,
                    "callActivityOnResume",
                    Activity::class.java,
                    insCallback,
                )
            }.isSuccess
            if (ok) lifecycleHooks++
        }
        ModLog.i("monitors: 生命周期 Hook = $lifecycleHooks 条（$packageName）")

        // 2) View attach：新出现的控件
        val attachCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val view = param.thisObject as? View ?: return
                Guard.protect {
                    // 窗口根节点（decorView）挂载：立刻套窗口背景。
                    // 不依赖 Activity 生命周期，任何 ROM、任何窗口都走这条路。
                    if (view.parent == null && view is ViewGroup && windowBgEnabled) {
                        AlphaKit.activityOf(view.context)?.let { act -> WindowBg.apply(act) }
                    }
                    onView(view)
                }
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

        // View.setBackgroundResource **不在这里挂**：
        // ExtraHooks.hookBackgroundResource() 已经挂了同一条，两边都挂会对同一资源
        // 做两遍「查表 + 解码位图」。卡包/卡片的精确匹配统一交给 ExtraHooks。

        // 后台任务卡片：卡片圆角（com.vivo.recents.util.TaskCornerRadius#getRadius）
        if (packageName == "com.vivo.recents") {
            Guard.protect { hookRecentsCorner(classLoader) }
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

    private var rowSummaryCache: Pair<Long, Map<String, String>>? = null

    /** menu_text/row_summary.txt：一级菜单「行右侧小字」替换，每行 标题原文==>小字 */
    private fun rowSummaryMap(): Map<String, String> {
        val mtime = ModCache.mtime("menu_text", "row_summary.txt")
        rowSummaryCache?.let { if (it.first == mtime) return it.second }
        val map = ModFiles.readMap("menu_text", "row_summary.txt")
        rowSummaryCache = mtime to map
        return map
    }

    /**
     * 一级菜单行右侧小字：按「标题原文」找同一行里的 summary 改掉。
     *
     * 必须在替换标题文字之前调用 —— 否则原始标题已经被改掉，查表会查不到。
     */
    private fun applyRowSummary(tv: TextView, original: CharSequence) {
        if (packageName != "com.android.settings") return
        if (ViewKit.idName(tv) != "title") return
        val map = rowSummaryMap()
        if (map.isEmpty()) return
        val target = map[original.toString().trim()] ?: return
        val summary = findSummaryView(tv) ?: return
        if (summary.text?.toString() != target) setTvText(summary, target)
    }

    private fun applyDeviceName(tv: TextView) {
        if (ViewKit.idName(tv) != "title") return
        if (tv.text?.toString()?.trim() != "设备名称") return

        val name = ModCache.text("device_info", "device_name.txt")?.trim()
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
        // Window.isSecure 在 Android 16/17 上签名变了，写死签名会抛 NoSuchMethodError
        // （真机日志可见）。这里按名字把所有重载都挂，挂不上就跳过。
        Guard.protect { hookAllOverloads(android.view.Window::class.java, "isSecure", isSecureCallback) }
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
    private fun isDialpadPkg(): Boolean = anyPkg {
        it == "com.android.phone" || it == "com.android.contacts" || it.contains("dialer")
    }

    /** 卡包相关进程（面板在 upslide，卡片在 cardstore） */
    private fun isCardPkg(): Boolean = anyPkg {
        it == "com.vivo.upslide" || it == "com.vivo.card" || it == "com.vivo.cardstore"
    }

    /** 游戏侧边栏 */
    private fun isGamePkg(): Boolean = anyPkg { it.contains("game") }

    /**
     * 后台任务卡片（多任务 / Recents）。
     *
     * 真机后台可能跑在 com.vivo.recents（QuickstepPlugin），也可能跑在桌面进程
     * com.bbk.launcher2 —— 两个进程都要认，具体处理靠「类名含 Task」过滤，
     * 桌面本身没有 TaskView，不会误伤。
     */
    private fun isRecentsPkg(): Boolean = anyPkg {
        it == "com.vivo.recents" || it == "com.bbk.launcher2"
    }

    // ------------------------------------------------------------ 后台卡片

    /**
     * 后台卡片开关的读取。
     *
     * **不能每个控件都 stat 文件**：`ModFiles.find` 会遍历 4 个根目录做 isFile 判断，
     * 每个控件 5 个开关 = 几十次 stat；桌面/后台进程一次布局上千个控件，
     * 直接就把「返回桌面」卡住了（真机实测：每次回桌面都掉帧）。
     * 现在统一走 ModCache（500ms 内只读一次文件，其余全走内存）。
     */
    private fun recentsOn(name: String): Boolean = ModCache.exists("recents", name)

    /** 卡片上的文字（真机 QuickstepPlugin：item_label / item_title / label / task_description） */
    private val RECENTS_TEXT_IDS = setOf(
        "item_label", "item_title", "label", "task_description",
        "description_title", "descriptivetitle", "card_title",
    )

    /** 卡片上的应用图标 */
    private val RECENTS_ICON_IDS = setOf(
        "icon", "icon_img", "icon_frame", "icon_layout", "icon_group",
    )

    /** 卡片上的锁图标 */
    private val RECENTS_LOCK_IDS = setOf("lock", "lock_icon", "locked_icon", "lock_icon_view")

    /**
     * 后台卡片处理。
     *
     * 「清除全部」在真机上没有固定 id（各版本 id 不一样），所以按**文本**命中；
     * 其余按 id 精确命中。所有开关都走 mtime 缓存，不会每个控件都读一次文件。
     */
    /**
     * 极便宜的预判：只处理「任务卡片 / 清除按钮」这类控件。
     * 桌面进程里每个桌面图标也会走 onView，这里必须最先挡掉，否则回桌面会明显掉帧。
     */
    private fun isRecentsView(view: View): Boolean {
        val cn = view.javaClass.name
        if (cn.contains("Task") || cn.contains("Snapshot")) return true
        if (view !is TextView) return false
        val t = view.text?.toString()?.trim() ?: return false
        if (t.isEmpty() || t.length > 8) return false
        // 文本命中只在真正的后台进程里做：
        // 桌面进程（com.bbk.launcher2）也有「全部应用」这类字，以前会被一起隐藏。
        if (!isPkg("com.vivo.recents")) return false
        return t.contains("清除") || t.contains("清理") || t.contains("全部关闭")
    }

    private fun applyRecents(view: View) {
        val id = ViewKit.idName(view)?.lowercase().orEmpty()
        val cn = view.javaClass.name
        val text = (view as? TextView)?.text?.toString()?.trim().orEmpty()
        // 1) 隐藏底部「清除全部 / ×」
        if (recentsOn("hide_clear.on")) {
            // 文本命中收紧：以前 "全部" 两个字就能命中，桌面/文件夹名也会被隐藏
            val byText = text.isNotEmpty() && text.length <= 8 && (
                text.contains("清除全部") || text.contains("全部关闭") ||
                    text.contains("清理全部") || text == "清除" || text == "清理"
                )
            val byId = id.contains("clean") && (id.contains("task") || id.contains("btn"))
            val byClass = cn.contains("ClearAll", ignoreCase = true)
            if (byText || byId || byClass) {
                hideRecents(view)
                (view.parent as? View)?.let { hideRecents(it) }
                return
            }
        }

        // 2) 卡片应用名（TaskLabelView / item_label / label …）以及名字旁的 ▽
        if (recentsOn("hide_app_name.on")) {
            if (view is TextView &&
                (cn.contains("TaskLabelView") || id in RECENTS_TEXT_IDS)
            ) {
                hideRecents(view)
                return
            }
        }

        // 3) 锁图标
        if (recentsOn("hide_lock.on")) {
            if (id in RECENTS_LOCK_IDS || cn.contains("LockView")) {
                hideRecents(view)
                return
            }
        }

        // 4) 扁平层叠：任务卡片去掉阴影高度、恢复不透明
        if (recentsOn("flat.on") && cn.contains("TaskView")) {
            Guard.protect {
                if (view.elevation != 0f) view.elevation = 0f
                if (view.alpha < 1f) view.alpha = 1f
            }
        }

        // 5) 卡片头点击：直接进应用，不再弹锁定/分屏/小窗菜单
        if (recentsOn("header_click.on")) {
            Guard.protect { hookRecentsHeader(view) }
        }
    }

    /** 已经换过点击监听的卡片头（Weak 表，卡片回收不会泄漏） */
    private val recentsHeaderHooked = java.util.WeakHashMap<View, Boolean>()

    private fun hookRecentsHeader(view: View) {
        if (!view.javaClass.name.contains("TaskHeaderView", ignoreCase = true)) return
        if (recentsHeaderHooked.containsKey(view)) return
        recentsHeaderHooked[view] = true
        view.isLongClickable = false
        view.isClickable = true
        view.setOnClickListener { launchTaskOf(view) }
    }

    /** 往上找 TaskView，再调它的 launchTask（兼容多种签名，找不到就退回 performClick） */
    private fun launchTaskOf(header: View) {
        val taskView = findTaskViewAncestor(header) ?: return
        Guard.protect {
            var launched = false
            for (m in taskView.javaClass.methods) {
                if (m.name != "launchTask") continue
                val args = arrayOfNulls<Any?>(m.parameterTypes.size)
                for ((i, t) in m.parameterTypes.withIndex()) {
                    args[i] = when {
                        t == java.lang.Boolean.TYPE -> java.lang.Boolean.TRUE
                        t == Int::class.javaPrimitiveType -> 0
                        else -> null
                    }
                }
                val ok = runCatching { m.invoke(taskView, *args) }.isSuccess
                if (ok) {
                    launched = true
                    break
                }
            }
            if (!launched) taskView.performClick()
        }
    }

    private fun findTaskViewAncestor(v: View): View? {
        var cur: android.view.ViewParent? = v.parent
        repeat(8) {
            val p = cur as? View ?: return null
            if (p.javaClass.name.contains("TaskView")) return p
            cur = p.parent
        }
        return null
    }

    private fun hideRecents(view: View) {
        if (view.visibility == View.INVISIBLE) return
        Guard.protect { view.visibility = View.INVISIBLE }
    }

    /**
     * 卡片圆角：hook com.vivo.recents.util.TaskCornerRadius#getRadius。
     * 真机（QuickstepPlugin）就是靠这个类算卡片圆角，改返回值最干净。
     */
    private fun hookRecentsCorner(cl: ClassLoader?) {
        if (cl == null) return
        val dp = ModCache.int("recents", "corner_dp.txt") ?: 0
        if (dp <= 0) return
        val density = android.content.res.Resources.getSystem().displayMetrics.density
        val px = (dp * density).toInt().coerceAtLeast(1)
        val cls = runCatching { XposedHelpers.findClass("com.vivo.recents.util.TaskCornerRadius", cl) }
            .getOrNull() ?: return
        val n = Guard.protect {
            hookAllOverloads(cls, "getRadius", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    when (param.result) {
                        is Int -> param.result = px
                        is Float -> param.result = px.toFloat()
                    }
                }
            })
        } ?: 0
        ModLog.i("recents: corner hook = $n (${dp}dp/$px px)")
    }

    /** 同一个 Activity 的重复回调节流（performCreate/performResume/onResume 会连来好几条） */
    private val lastActivityPass = java.util.WeakHashMap<Activity, Long>()

    /**
     * 一个 Activity 就绪：套窗口背景 + 全量扫一遍控件。
     *
     * 扫描只在页面生命周期触发，不放在绘制/滚动回调里，
     * 否则主线程会被文件 IO 拖住，看着就是掉帧和残影。
     */
    private fun onActivityReady(activity: Activity) {
        val now = android.os.SystemClock.elapsedRealtime()
        val last = lastActivityPass[activity] ?: 0L
        if (now - last < 150L) return
        lastActivityPass[activity] = now

        if (windowBgEnabled) WindowBg.apply(activity)

        val root = activity.window?.decorView ?: return
        ViewKit.walk(root).forEach { onView(it) }
        Probe.logActivity(activity)

        // 短信会话页：输入栏 / 加号 / 功能面板都是后 inflate 的，
        // onResume 扫一次必然漏，这里在页面就绪后再补两次。
        if (activity.packageName == "com.android.mms") {
            listOf(400L, 1200L).forEach { delay ->
                runCatching {
                    root.postDelayed({
                        // 这两个都住在 object WindowBg 里，必须限定调用（v112 云端编译就报在这）
                        Guard.protect { WindowBg.refreshSmsBottom(activity) }
                    }, delay)
                }
            }
        }
    }

    private fun onView(view: View) {
        // 每个进程只打一次，用来确认「监视器到底有没有活着」
        if (!aliveLogged) {
            aliveLogged = true
            ModLog.i("onView alive: $packageName / ${view.javaClass.name}")
        }
        Guard.protect { RedDotHooks.onView(view) }

        // 短信：底部输入栏、加号、功能面板——一挂上来就清背景（晚 inflate 的也能接住）
        if (isPkg("com.android.mms")) Guard.protect { WindowBg.clearSmsBottomFor(view) }

        // 联系人 / 拨号：A-Z(#) 索引条自带深色底，attach 时就清（快速滑动重建也接得住）
        if (isPkg("com.android.contacts", "com.android.phone")) {
            Guard.protect { WindowBg.clearIndexBarFor(view) }
        }

        // 后台任务卡片（多任务）：文字 / 图标 / 锁 / 清除全部 / 卡片底图
        // **先做一次极便宜的类名判断**再进：
        // launcher 进程里桌面上的每个图标都会走 onView，如果无条件进 applyRecents，
        // 光是字符串/文件判断就够把「返回桌面」拖卡（真机实测掉帧）。
        if (isRecentsPkg() && isRecentsView(view)) Guard.protect { applyRecents(view) }

        if (isDialpadPkg()) Guard.protect { applyDialpadKey(view) }
        // 卡包：upslide / card / cardstore 里跑，个别机型面板挂在 systemui 进程
        if (isCardPkg() || isPkg("com.android.systemui")) {
            Guard.protect { applyCardPanel(view) }
        }
        // 游戏侧边栏：悬浮面板不是 Activity，必须靠 attach 后按尺寸套图
        if (isGamePkg()) Guard.protect { scheduleGameSidebar(view) }

        // 指纹卡片圆角
        if (anyPkg { it.contains("fingerprint") } || isPkg("com.android.systemui")) {
            Guard.protect { applyFingerprintRadius(view) }
        }

        when (view) {
            is TextView -> {
                Guard.protect {
                    UpdateFakeState.restoreText(view)
                    val text = view.text
                    if (text != null) {
                        // 右侧小字（行 summary）替换：必须用「改标题之前的原文」查表
                        Guard.protect { applyRowSummary(view, text) }
                        // 文本替换单独包一层：它挂了也不能影响透明度等其他处理
                        Guard.protect { replaceText(view, text)?.let { setTvText(view, it) } }
                        Guard.protect { applyDeviceName(view) }
                        Guard.protect { applyTextAlpha(view) }
                    }
                }
                applyAlpha(view)
            }
            is ImageView -> {
                Guard.protect {
                    if (isPkg("com.android.settings") && hideLogoEnabled()) {
                        val lid = ViewKit.idName(view)?.lowercase().orEmpty()
                        // 只隐藏品牌 logo，不要碰顶部图片（iv_origin / banner / product_model）
                        if (lid in BRAND_LOGO_IDS) {
                            view.visibility = View.GONE
                        }
                    }
                    if (view.id != View.NO_ID) replaceIcon(view, view.id)
                    applyAvatar(view)
                }
                applyAlpha(view)
            }
            else -> {
                // 容器：点击框透明度（只调背景 Drawable，不动 view.alpha）
                applyAlpha(view)
            }
        }
        Guard.protect { Probe.logView(view) }
    }

    /**
     * 游戏侧边栏是 WindowManager 悬浮窗，attach 那一刻宽高还是 0，
     * 直接套图必然判成「太小」而跳过 —— 延迟一拍等 layout 完成再套。
     */
    private fun scheduleGameSidebar(view: View) {
        if (view.parent != null) return
        if (view !is ViewGroup) return
        runCatching {
            view.postDelayed({ Guard.protect { applyGameSidebar(view) } }, 300L)
        }
    }

    /** 游戏侧边栏：左侧 left.png，右侧 right.png，兜底 bg.png */
    private fun applyGameSidebar(view: View) {
        if (view.width <= 0 || view.height <= 0) return
        if (AlphaKit.isOurs(view)) return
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

    /** device_info/hide_logo.on 存在则隐藏关于本机 logo（走 ModCache，每控件不再 stat 文件） */
    /** 真正的品牌 logo，不含顶部图片 */
    private val BRAND_LOGO_IDS = setOf(
        "origin_logo", "vivo_logo", "iqoo_logo",
        "brand_logo", "logo_view", "logo_iv",
    )

    private fun hideLogoEnabled(): Boolean = ModCache.exists("device_info", "hide_logo.on")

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
        if (isPkg("com.bbk.updater") &&
            (resName == "card_up_title" || resName == "already_newest")
        ) return null
        // 关于本机：只在该页生效，避免污染设置首页的 title/summary
        val aboutPage = isAboutPhone(tv)



        if (aboutPage && resName == "title") {
            val labels = deviceLabels()
            val rows = deviceRows()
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
            val rows = deviceRows()
            if (rows.isNotEmpty()) {
                val title = findTitleView(tv)?.text?.toString()?.trim()
                if (title != null) {
                    rows[title]?.takeIf { it.isNotEmpty() }?.let { return it }
                    // 标题可能已被 labels.txt 改名，反查原始字段名
                    val labels = deviceLabels()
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
        //    **必须走 ModCache**：这个函数在每次 setText 时都会跑，
        //    以前这里是裸 readText → 每改一个字就是一次（最多 8 次 stat + 整文件读），
        //    列表滚动时全落在宿主主线程上。
        modules.forEach { module ->
            val direct = ModCache.text(module, "$resName.txt")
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
    /** 卡包面板背景（精确 id，不用 contains，避免误伤按钮）
     *  id 全部来自真机 /system/app/SuperCard/SuperCard.apk 的资源表（aapt2 dump resources）：
     *  cardBgView / cardPanel / cardPageContainer / backgroundView / img_bg
     *  追加：rel_bg / rel_card / card_container / frm_card / keep_background /
     *        shadow_bg_view / sidedock_allbox_bg / screenShotBgView
     */
    private val CARD_PANEL_IDS = setOf(
        "cardbgview", "cardpanel", "cardpagecontainer", "backgroundview", "img_bg", "backimage",
        "rel_bg", "card_container", "frm_card", "keep_background",
        "shadow_bg_view", "sidedock_allbox_bg",
        // 注意：screenShotBgView 是「模糊/截图底」，**不能**算面板背景，
        // 贴上 bg.png 就是「模糊背景被替换」——已从名单里去掉。
    )

    /** 支付卡 / 相机卡（精确 id） */
    private val CARD_PAY_IDS = setOf("pay_card", "pay_container")
    private val CARD_CAMERA_IDS = setOf("camera_card", "camera_card_container")

    /** 卡包里「承载卡面图」的 ImageView（真机 com.vivo.card 实测出现过） */
    private val CARD_IMAGE_IDS = setOf("img_card", "img_bg", "bill_card_view")

    private fun applyCardPanel(view: View) {
        val id = ViewKit.idName(view)?.lowercase()

        // 模糊层 / 截图底不是卡片本体，跳过
        // （fake_blur_container / blur_alpha_view / screenShotBgView …）
        if (id != null && (id.contains("blur") || id.contains("screenshot"))) return

        // 1) 先按 id 精确命中
        if (id != null) {
            if (id in CARD_PANEL_IDS) {
                AssetLocator.find("super_card", "bg.png")?.let { setBackground(view, it) }
                return
            }
            if (id in CARD_PAY_IDS) {
                AssetLocator.find("super_card", "bg_paycard")?.let { setBackground(view, it) }
                return
            }
            // 相机卡：CameraCardViewForEdit 是**自绘 View**，贴 background 会被它自己的
            // onDraw 盖住（实测无效）。所以改成「换它内部的 ImageView」（B 方案：图标/文字保留）。
            if (id in CARD_CAMERA_IDS) {
                fillCardImage(view, "bg_camera_card")
                return
            }
            // 卡面图 ImageView（img_card / img_bg / bill_card_view）
            if (id in CARD_IMAGE_IDS && view is ImageView) {
                val file = AssetLocator.find("super_card", "bg_paycard")
                    ?: AssetLocator.find("super_card", "bg.png")
                file?.let { setImageView(view, it) }
                return
            }
        }

        // 2) 结构兜底：卡包是 WindowManager 悬浮窗，根节点**没有 id** 才处理，
        //    以前对任何根节点都贴，把底部按钮区也换了。
        if (id == null && view.parent == null && view is ViewGroup) {
            runCatching {
                view.postDelayed({ Guard.protect { applyCardRoot(view) } }, 260L)
            }
        }
    }

    /**
     * 把卡片内部承载卡面的 ImageView 换成指定素材（保留卡片自己的图标/文字）。
     * 找不到 ImageView 时退回「贴 background」（自绘 View 这种情况无效，但聊胜于无）。
     */
    private fun fillCardImage(root: View, assetName: String) {
        val file = AssetLocator.find("super_card", assetName) ?: return
        val target = findInnerImageView(root) ?: run {
            setBackground(root, file)
            return
        }
        setImageView(target, file)
    }

    /** 在卡片内部找第一个「有面积」的 ImageView（深度 ≤ 4） */
    /**
     * 在卡片内部找「卡面图」ImageView。
     *
     * 真机结构（com.vivo.card 实测）：
     *   card_container > frm_card > { img_card(卡面图), img_logo, img_set, bill_card_view,
     *                                 rel_card(RoundCornerRelativeLayoutWithSvgPath) > img_bg }
     * 所以优先按 id 挑 img_card / img_bg / bill_card_view，实在没有才用第一个 ImageView，
     * 避免把 logo/设置小图标当成卡面换掉。
     */
    private fun findInnerImageView(root: View): ImageView? {
        if (root !is ViewGroup) return null
        val prefer = listOf("img_card", "img_bg", "bill_card_view")
        // 先按 id 精确找（卡面图优先）
        for (name in prefer) {
            val hit = findById(root, name)
            if (hit is ImageView) return hit
        }
        // 兜底：第一个「有面积」的 ImageView
        var fallback: ImageView? = null
        fun walk(v: ViewGroup, depth: Int) {
            if (depth > 5 || fallback != null) return
            for (i in 0 until v.childCount) {
                val c = v.getChildAt(i) ?: continue
                if (c is ImageView && c.width > 0 && c.height > 0) {
                    fallback = c
                    return
                }
                if (c is ViewGroup) walk(c, depth + 1)
            }
        }
        walk(root, 0)
        return fallback
    }

    /** 按资源 id 名在子树里找控件（深度 ≤ 6） */
    private fun findById(root: View, idName: String): View? {
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val c = root.getChildAt(i) ?: continue
                if (ViewKit.idName(c)?.lowercase() == idName) return c
                if (c is ViewGroup) findById(c, idName)?.let { return it }
            }
        }
        return null
    }

    private fun setImageView(iv: ImageView, file: java.io.File) {
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        Guard.protect {
            ExtraHooks.withoutHook {
                iv.setImageDrawable(RoundCardDrawable(bitmap, 22f * iv.resources.displayMetrics.density))
                iv.scaleType = ImageView.ScaleType.CENTER_CROP
                iv.imageTintList = null
            }
        }
        AlphaKit.markOurs(iv)
    }

    /** 悬浮窗根节点：占到 55% 屏幕就当卡包面板，套 super_card/bg.png */
    private fun applyCardRoot(view: View) {
        if (AlphaKit.isOurs(view)) return
        val dm = view.resources.displayMetrics
        if (view.width < dm.widthPixels * 0.55f) return
        if (view.height < dm.heightPixels * 0.45f) return
        val file = AssetLocator.find("super_card", "bg.png") ?: return
        setBackground(view, file)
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
        val level = ModCache.int("fingerprint", "radius.txt") ?: return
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

        // 键区整块底图：真机 id 是 dialpad_view；
        // 个别 ROM 只有内层 GridView（dialpad_list），所以两者都认，但只铺一层。
        if (id == "dialpad_view" || (id == "dialpad_list" && !hasAncestorId(view, "dialpad_view"))) {
            AssetLocator.find("dialpad", "keypad.png")?.let { setBackground(view, it) }
            return
        }

        // 底部条：dialpad_bottom_layout / BottomRl / dialpad_bottom_space 三个平级节点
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

        val level = ModCache.int("dialpad", "radius.txt") ?: 0
        val radPx = level.coerceIn(0, 3) * 8 * group.resources.displayMetrics.density

        Guard.protect {
            Originals.save(group, "background", group.background)
            if (radPx > 0f) {
                val rd = androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                    .create(group.resources, bitmap)
                rd.cornerRadius = radPx
                ExtraHooks.withoutHook { group.background = rd }
            } else {
                ExtraHooks.withoutHook {
                    group.background = BitmapDrawable(group.resources, bitmap)
                }
            }
            // 手贴的位图不能再被点击框透明度压一次
            AlphaKit.markOurs(group)
        }
    }

    /** 往上找有没有指定的祖先 id（拨号盘父子两层只铺一层图） */
    private fun hasAncestorId(view: View, target: String): Boolean {
        var cur: View? = view.parent as? View
        var depth = 0
        while (cur != null && depth < 6) {
            if (ViewKit.idName(cur)?.lowercase() == target) return true
            cur = cur.parent as? View
            depth++
        }
        return false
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
    /**
     * 统一的「我们自己的素材」设背景入口。
     *
     * 一定要 AlphaKit.markOurs(view)：
     * 这些是我们贴上去的 BitmapDrawable，如果被点击框透明度再压一次，
     * 就会变成半透明发虚——拨号键区、底部条、卡包面板被「洗白」就是这么来的。
     */
    private fun setBackground(view: View, file: File) {
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        ExtraHooks.withoutHook {
            Guard.protect {
                Originals.save(view, "background", view.background)
                val d = BitmapDrawable(view.resources, bitmap)
                d.setGravity(android.view.Gravity.FILL)
                view.background = d
                AlphaKit.markOurs(view)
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
    /** 头像定位的延迟重试上限（layout 未完成时最多再等 3×300ms） */
    private const val MAX_AVATAR_RETRY = 3

    private fun applyAvatar(iv: ImageView, attempt: Int = 0) {
        if (!isPkg("com.android.settings")) return
        val file = AssetLocator.find("account", "avatar") ?: return

        // 账号区头像**没有 id**（probe 实测），只能按结构 + 位置定位：
        //   1) 祖先必须是 account_category（账号卡容器）
        //   2) 方形（宽高差 ≤ 25%）
        //   3) 尺寸 ≥ 48dp（排除小图标/箭头）
        //   4) 屏幕中心 x < 40% 屏宽（**只换左边那颗**，右边是 vivo 账号建议位的小图标）
        if (!insideAccountCategory(iv)) return
        val dm = iv.resources.displayMetrics
        if (iv.width <= 0 || iv.height <= 0) {
            // 还没 layout 完 → 下一帧再试。**必须有次数上限**：
            // 以前是无限 300ms 重投，一旦这个 ImageView 一直 0 尺寸（GONE / 占位），
            // 设置页开着就一直空转，白耗电。
            if (attempt >= MAX_AVATAR_RETRY) return
            val v = iv
            runCatching { v.postDelayed({ Guard.protect { applyAvatar(v, attempt + 1) } }, 300L) }
            return
        }
        val minPx = (48 * dm.density).toInt()
        if (iv.width < minPx || kotlin.math.abs(iv.width - iv.height) > iv.width * 0.25f) return
        val loc = IntArray(2)
        runCatching { iv.getLocationOnScreen(loc) }
        val centerX = loc[0] + iv.width / 2f
        if (centerX > dm.widthPixels * 0.40f) return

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

    /** 祖先里是否有 id 为 account_category 的容器 */
    private fun insideAccountCategory(v: View): Boolean {
        var cur: android.view.ViewParent? = v.parent
        repeat(8) {
            val p = cur as? View ?: return false
            val id = ViewKit.idName(p)?.lowercase()
            if (id == "account_category") return true
            cur = p.parent
        }
        return false
    }
    private fun applyTextAlpha(tv: TextView) {
        val resName = ViewKit.idName(tv) ?: return
        val module = candidates(textHandlers, resName).firstOrNull() ?: return
        val alpha = ModCache.int(module, "text_alpha.txt") ?: return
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

    /**
     * 透明度：统一交给 AlphaKit。
     *
     * 这里只做两件事：
     *  1. 刷新分级配置（带节流，不每帧读文件）；
     *  2. 让 AlphaKit 给背景 Drawable 包一层 saveLayer。
     *
     * 不再用 view.alpha（父子层层相乘 → 整页发白、文字被压淡），
     * 也不再直接改 drawable.alpha（vivo 自家 Drawable 不认）。
     */
    private fun applyAlpha(view: View) {
        if (!alphaScopeAllowed()) return
        AlphaKit.refresh()

        // alpha_map.txt：给指定资源名固定透明度（0-255），优先于分级
        val resName = ViewKit.idName(view)
        if (resName != null) {
            val module = candidates(alphaHandlers, resName).firstOrNull()
            if (module != null) {
                val v = alphaMap(module)[resName]?.toFloatOrNull()?.toInt()
                if (v != null) {
                    AlphaKit.apply(view, fixedPct = v.coerceIn(0, 255) * 100 / 255)
                    return
                }
            }
        }

        AlphaKit.apply(view)
    }

    /** 透明度只对这些包生效，桌面和第三方不得受影响 */
    /** 透明度只对这些包生效（判断逻辑统一放在 AlphaKit 里） */
    private fun alphaScopeAllowed(): Boolean = AlphaKit.scopeAllowed()

    // ------------------------------------------------------------ 配置

    private fun textMap(module: String): Map<String, String> = cached(module, "texts.txt", textCache)
    private fun iconMap(module: String): Map<String, String> = cached(module, "icons.txt", iconCache)
    private fun alphaMap(module: String): Map<String, String> =
        cached(module, "alpha_map.txt", alphaCache)

    /** 关于本机页的改名表：以前每次 setText 都读文件，现在按 mtime 缓存 */
    private fun deviceLabels(): Map<String, String> =
        cached("device_info", "labels.txt", deviceLabelCache)

    private fun deviceRows(): Map<String, String> =
        cached("device_info", "rows.txt", deviceRowCache)

    private fun cached(
        module: String,
        name: String,
        cache: ConcurrentHashMap<String, Pair<Long, Map<String, String>>>,
    ): Map<String, String> {
        val mtime = ModCache.mtime(module, name)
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
        if (d > 12) {
            ModLog.e("Guard 深度超限，已跳过本次替换")
            return null
        }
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
/**
 * 原值记录：控件 / 窗口都能当 key。
 * 进程内有效（WeakHashMap），进程重启即丢——还原主要靠删配置 + 属性写回。
 */
object Originals {
    private val store = WeakHashMap<Any, MutableMap<String, Any?>>()

    fun save(host: Any, key: String, value: Any?) {
        val map = store.getOrPut(host) { mutableMapOf() }
        if (!map.containsKey(key)) map[key] = value
    }

    fun get(host: Any, key: String): Any? = store[host]?.get(key)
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
    /**
     * 按名找素材，带 500ms 缓存。
     *
     * 这个函数在「每个控件」的路径上被调用（拨号每个数字键、卡包每个卡面…），
     * 每次 `ModFiles.find` 都是最多 8 次 stat，必须走 ModCache。
     */
    fun find(module: String, name: String): File? {
        ModCache.filePath(module, name)?.let { return File(it) }
        // 支持带扩展名的资源名：icon -> icon.png
        for (ext in listOf("png", "webp", "jpg")) {
            ModCache.filePath(module, "$name.$ext")?.let { return File(it) }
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

    /**
     * 真正的生物识别窗口才换指纹背景。
     *
     * 真机（OriginOS / Android 17）上的窗口类名五花八门，光靠 "finger"/"biometric" 会漏，
     * 这里把常见的都列上；锁屏另有 KEYGUARD_CLASSES 先排除，所以加上 keyguard 也无妨。
     */
    private val BIOMETRIC_CLASSES = listOf(
        "finger", "biometric", "confirmdevice", "verify", "udfps",
        "sidefps", "faceauth", "facedetect", "faceunlock", "authcontainer",
        "global_auth", "globalauth", "credential", "biometricprompt",
        "biometricfragment", "sensor_auth", "sensor_authui", "voiceprint",
    )

    private fun isKeyguard(cn: String): Boolean = KEYGUARD_CLASSES.any { cn.contains(it) }

    fun isBiometricWindow(cn: String): Boolean {
        // 锁屏本身永远不算生物识别窗口
        if (isKeyguard(cn)) return false
        return BIOMETRIC_CLASSES.any { cn.contains(it) }
    }

    /** background/allow.txt 白名单；文件不存在/为空 = 全部允许，`-` = 全部不换 */
    private fun allowPackage(pkg: String): Boolean {
        val list = readCachedList("allow.txt")
        // 管理端在「一个都没勾」时会写一行 "-"：这表示明确要求不换任何应用。
        // 以前空文件等于「全部允许」，用户把勾全取消反而变成全放行。
        if (list.any { it == "-" }) return false
        if (list.isEmpty()) return true
        return list.any { pkg == it || pkg.startsWith("$it:") }
    }

    /** ranges.txt / allow.txt 这类小文件统一走 ModCache，避免每次页面就绪都读盘 */
    private fun readCachedList(name: String): List<String> =
        (ModCache.text("background", name) ?: "")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()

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
        val winAlpha = ModCache.int(module, "window_alpha.txt")
            ?: ModCache.int(module, "alpha.txt")?.let { it.coerceIn(0, 100) * 255 / 100 }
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

    /** background/ranges.txt：按界面类型过滤；文件不存在/为空则全部允许 */
    private fun rangeAllowed(activity: Activity): Boolean {
        val list = readCachedList("ranges.txt")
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
     * 短信会话页底部：输入栏、左下角加号、展开的功能面板、导航键留白，全部清成透明。
     *
     * id 全部来自真机 Mms.apk 的资源表（aapt2 dump resources），不是猜的：
     *   add_attachment_button   左下角那个加号
     *   bottom_menu_toolbar     加号那一排
     *   embedded_text_editor    输入框本体
     *   bottom_space_navigationbar  最底下导航键那片留白
     *
     * 明确排除 composeMessageLinearLayout（会话页根布局）：
     * 动了它聊天区会一起透明，之前踩过这个坑。
     */
    private val SMS_BOTTOM_IDS = listOf(
        // 输入区整块
        "composeBottomFragment",
        "composeMessageTitleBar",
        // 输入行
        "edit_text_input", "edit_text", "edit_content_layout", "content_input",
        "embedded_text_editor", "send_button", "btnSendAudio", "im_change_send_mode",
        // 左下角加号那一排
        "bottom_menu_toolbar", "bottom_menu1", "bottom_menu2", "bottom_menu3",
        "add_attachment_button", "attachment_layout", "attachment_editor",
        "bottom_menu_switch_sms", "bottom_smscard_menu",
        // 展开的功能面板
        "bottom_panel", "bottom_sheet_function", "block_bottom_panel",
        "blank_bottom_operate", "bottom_container",
        "compose_bottom_smscard_menu_stub", "bottomSheetFrakeView",
        "child_footer_custom_panel",
        // 底部留白 / 导航键区域
        "bottom_space", "bottom_space_navigationbar",
        "bottom_view", "bottom_view_layout", "bottom_wrap",
        "bottom_view_under_list", "bottom_view_under_list_container",
    )

    /** 会话页根布局：绝对不能清 */
    private val SMS_ROOT_ID = "composemessagelinearlayout"

    /**
     * 底部条关键字：vivo 每代 Mms 的 id 都在变，
     * 光靠上面那张精确 id 表一定漏，这里再兜一层关键字。
     */
    private val SMS_BOTTOM_KEYWORDS = listOf(
        "bottom", "menu", "panel", "input", "edit", "send", "blank", "space",
        "footer", "_bar",
    )

    private fun isSmsBottomId(id: String?): Boolean {
        val l = id?.lowercase() ?: return false
        if (l == SMS_ROOT_ID) return false
        if (SMS_BOTTOM_IDS.any { it.lowercase() == l }) return true
        // 顶部区域不吃关键字，避免把标题栏也清了
        if (l.contains("title") || l.contains("header") || l.startsWith("top")) return false
        return SMS_BOTTOM_KEYWORDS.any { l.contains(it) }
    }

    /**
     * 会话页底部兜底清理。
     *
     * 输入栏/功能面板是后来 inflate 的，onResume 扫一次经常扫不到，
     * 这里在页面就绪后延迟再扫一遍：屏幕下方 32% 内、宽条状、不是我们贴的素材的容器，
     * 背景一律清掉，让窗口背景（也就是自定义壁纸）透上来。
     */
    private fun clearSmsBottomArea(activity: Activity) {
        if (activity.packageName != "com.android.mms") return
        val root = activity.window?.decorView ?: return
        val dm = activity.resources.displayMetrics
        val limit = dm.heightPixels * 0.68f
        val loc = IntArray(2)
        ViewKit.walk(root).forEach { v ->
            if (v === root) return@forEach
            if (v is android.widget.TextView || v is android.widget.ImageView) return@forEach
            val id = ViewKit.idName(v)?.lowercase() ?: return@forEach
            if (id == SMS_ROOT_ID) return@forEach
            if (AlphaKit.isOurs(v)) return@forEach
            if (v.background == null) return@forEach
            if (v.height <= 0 || v.width < dm.widthPixels * 0.4f) return@forEach
            if (v.height > dm.heightPixels * 0.6f) return@forEach
            v.getLocationOnScreen(loc)
            if (loc[1] + v.height < limit) return@forEach
            Guard.protect { clearBg(v, "sms_bottom_bg") }
        }
    }

    /** 清一个控件的背景（记原值 + 防重入 + 标记成「我们处理过的」，别再加透明度） */
    private fun clearBg(view: View, key: String) {
        if (view.background == null) return
        Guard.protect {
            Originals.save(view, key, view.background)
            ExtraHooks.withoutHook { view.background = null }
        }
        AlphaKit.markOurs(view)
    }

    /**
     * 联系人 / 拨号页的 A-Z（#）快速索引条。
     *
     * 它自带一层深色底，压在壁纸上就是一条黑边；而且快速上下滑时会被回收重建，
     * 所以只在「attach 时按 id 清一次」不够 —— 这里每次都整条清（含子层），
     * 重建出来的新控件也会各自再清一遍。
     */
    private val INDEX_BAR_KEYS = listOf(
        "index_bar", "indexbar", "index_letter", "letter_bar", "letterbar",
        "fastscroll", "fast_scroll", "scrollbar", "side_bar", "sidebar", "alphabet",
    )

    fun clearIndexBarFor(view: View) {
        val id = ViewKit.idName(view)?.lowercase() ?: return
        if (INDEX_BAR_KEYS.none { id.contains(it) }) return
        clearBgDeep(view, 3)
    }

    /** 清自己 + 往下两层（输入框、加号、发送键各自都有底色） */
    private fun clearBgDeep(view: View, depth: Int) {
        if (ViewKit.idName(view)?.lowercase() == SMS_ROOT_ID) return
        clearBg(view, "sms_bottom_bg")
        if (depth <= 0 || view !is ViewGroup) return
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i) ?: continue
            clearBgDeep(child, depth - 1)
        }
    }

    /**
     * attach 时按 id 直接清：底部输入栏是晚 inflate 的，
     * 只在 onResume 扫一次会漏掉。
     */
    fun clearSmsBottomFor(view: View) {
        val id = ViewKit.idName(view) ?: return
        if (!isSmsBottomId(id)) return
        clearBgDeep(view, 2)
    }

    /** 短信会话页底部一次补齐：输入栏 + 晚 inflate 的功能面板（供 Engine 延迟调用） */
    fun refreshSmsBottom(activity: Activity) {
        makeSmsInputBarTransparent(activity)
        clearSmsBottomArea(activity)
    }

    fun makeSmsInputBarTransparent(activity: Activity) {
        if (activity.packageName != "com.android.mms") return

        // 1) 按 id 精确清
        for (name in SMS_BOTTOM_IDS) {
            val id = runCatching {
                activity.resources.getIdentifier(name, "id", activity.packageName)
            }.getOrDefault(0)
            if (id == 0) continue
            val v = runCatching { activity.findViewById<View>(id) }.getOrNull() ?: continue
            clearBgDeep(v, 2)
        }

        // 2) 结构化兜底：从输入框往上三层（换 ROM 改了 id 也还能命中）
        val editorId = runCatching {
            activity.resources.getIdentifier("embedded_text_editor", "id", activity.packageName)
        }.getOrDefault(0)
        if (editorId != 0) {
            var cur: View? = runCatching { activity.findViewById<View>(editorId) }.getOrNull()
            var depth = 0
            while (cur != null && depth < 4) {
                if (ViewKit.idName(cur)?.lowercase() == SMS_ROOT_ID) break
                clearBg(cur, "sms_bottom_bg")
                cur = cur.parent as? View
                depth++
            }
        }
    }

    /**
     * 清内容层背景，让窗口背景透出来。
     *
     * 联系人 / 拨号：清 content 下两层（列表、容器），跳过列表 item。
     * 短信：只清列表页（会话页的聊天区要保留，走 makeSmsInputBarTransparent）。
     */
    private fun clearContentBackground(activity: Activity) {
        val pkg = activity.packageName
        val isMms = pkg == "com.android.mms"
        // 拨号 / 联系人：连列表项背景也要清（实测通话记录那块是整块黑，只清容器没用）
        val isContactsLike = pkg == "com.android.contacts" || pkg == "com.android.phone"
        // 设置各二级页的宿主包并不统一（实测「通知与状态栏」是
        // com.vivo.systemuiplugin.StatusbarSettingActivity，「系统升级」是 com.bbk.updater，
        // 游戏魔盒/钱包/蓝心智能又各是别的包），所以这里不能只认 com.android.settings：
        // 凡是能套窗口背景的包，都清「整页级」容器（下面有阈值兜着，分组卡片不会被误清）。
        //
        // **但 contacts/phone 必须排除**：以前 isSettingsLike 把它们也算成「设置类」，
        // 于是 pageLevelOnly 恒真，深清整段失效 —— 拨号壁纸被黑底盖住就是这么来的。
        val isSettingsLike = !isMms && !isContactsLike &&
            pkg != "com.android.systemui" &&
            !pkg.contains("launcher") &&
            !pkg.contains("recents")
        // 只有这四类才需要清内容层；其余（systemui / 桌面 / 后台）直接退出
        if (!isMms && !isSettingsLike && !isContactsLike) return

        // 短信只在「列表页」清；会话页（compose/conversation）不动，否则聊天区一起透明
        if (isMms) {
            val cn = activity.javaClass.name.lowercase()
            val isChat = cn.contains("conversation") || cn.contains("compose") ||
                cn.contains("chat") || cn.contains("messagelist")
            if (isChat) return
        }

        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val dm = activity.resources.displayMetrics

        fun clearOne(v: View) {
            val id = ViewKit.idName(v)?.lowercase().orEmpty()
            if (id.contains("item") && !isContactsLike) return
            if (id == SMS_ROOT_ID) return
            // 我们自己贴上去的素材（拨号键区图、卡片图）不能清
            if (AlphaKit.isOurs(v)) return
            if (v.background == null) return
            // 设置类页面 / 短信列表：只清「整页级」容器（≥90% 宽、≥80% 高）。
            // 实测：
            //  - 设置二级页的根是 full-screen 的 NestedScrollLayout/RecyclerView（无 id），
            //    它自带不透明底，不清就是整页黑；
            //  - 短信列表如果把「每个会话项」的底也清了，白字直接压在壁纸上完全没法看
            //    （真机截图确认过），所以短信也按整页级处理。
            // 拨号/联系人则相反：那一片黑必须连 item 一起清。
            val pageLevelOnly = isSettingsLike || isMms
            if (pageLevelOnly) {
                // 放宽到 90% 宽 / 55% 高：二级页往往有标题栏 + 底部按钮，
                // 真正的不透明根通常只有 60~80% 屏高，卡到 80% 会漏清 → 整页黑。
                if (v.width < dm.widthPixels * 0.90f) return
                if (v.height < dm.heightPixels * 0.55f) return
            }
            Guard.protect {
                Originals.save(v, "content_bg", v.background)
                ExtraHooks.withoutHook { v.background = null }
            }
            AlphaKit.markOurs(v)
        }

        Guard.protect {
            for (i in 0 until content.childCount) {
                val root = content.getChildAt(i) ?: continue
                clearOne(root)
                // 往下继续找「整页级」容器（设置类靠 90%宽/80%高 的阈值把关，
                // 分组卡片不会被清；短信/拨号/联系人则深清到列表容器）
                if (root is ViewGroup) {
                    for (j in 0 until root.childCount) {
                        val child = root.getChildAt(j) ?: continue
                        clearOne(child)
                        // 短信列表 / 拨号通话记录：外面还套了一层不透明底，多清两层
                        if (child is ViewGroup) {
                            for (k in 0 until child.childCount) {
                                val inner = child.getChildAt(k) ?: continue
                                clearOne(inner)
                                if (inner is ViewGroup) {
                                    for (m in 0 until inner.childCount) {
                                        clearOne(inner.getChildAt(m) ?: continue)
                                    }
                                }
                            }
                        }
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
        // 多任务页不套背景：它按深色底画白字（卡片文字 / 清除全部），
        // 换成亮色壁纸就直接「看不见」了 —— 实测丢字就这原因
        if (pkg.contains("recents")) return false

        // 锁屏一律不碰，否则面部/指纹那一块也会被换掉
        if (isKeyguard(activity.javaClass.name.lowercase())) return false

        if (!allowPackage(pkg)) return false
        if (!rangeAllowed(activity)) return false
        return true
    }

    /** 已经设过窗口背景的窗口 + 当时的签名，避免重复设置（重复设会闪、也会叠影） */
    private val appliedWindowBg = java.util.WeakHashMap<android.view.Window, String>()

    /** 我们真正设进窗口的那张 Drawable：用来判断应用有没有把它顶掉 */
    private val appliedWindowDrawable = java.util.WeakHashMap<android.view.Window, android.graphics.drawable.Drawable>()

    /** 这个窗口现在挂的是不是我们设的背景（应用自己重设过就不算了） */
    private fun stillApplied(window: android.view.Window): Boolean {
        val ours = appliedWindowDrawable[window] ?: return false
        val current = runCatching { window.peekDecorView()?.background }.getOrNull()
        return current != null && current === ours
    }

    /** 供 ExtraHooks 用：已经由我们设过且没被顶掉的窗口，不要重复拦 */
    fun windowApplied(window: android.view.Window): Boolean = stillApplied(window)

    /** 读主题里原本的窗口背景，作为透明度渐变时的底色 */
    private fun themeWindowBackground(activity: Activity): android.graphics.drawable.Drawable? =
        runCatching {
            val a = activity.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
            val d = a.getDrawable(0)
            a.recycle()
            d
        }.getOrNull()

    fun apply(activity: Activity) {
        val pkg = activity.packageName
        if (pkg == "android" || pkg == "com.modify.vivo") return
        if (pkg.contains("pay")) return
        // 多任务页（com.vivo.recents）不套窗口背景：
        // 它的卡片文字、清除全部按钮是按深色底画的白字，套上亮色壁纸就直接看不见了。
        if (pkg.contains("recents")) return

        val cn = activity.javaClass.name.lowercase()

        // 锁屏、钥匙保护、通知面板一律不碰
        if (isKeyguard(cn)) return

        val isBiometric = isBiometricWindow(cn)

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

        val module = moduleFor(pkg, isBiometric)
        val file = ModFiles.find(module, "bg.png")
            ?: ModFiles.find(module, "light.png")
            ?: ModFiles.find(module, "dark.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return

        // 背景不透明度：window_alpha.txt(0-255) 优先，其次旧的 alpha.txt(0-100)
        val winAlpha = ModCache.int(module, "window_alpha.txt")
            ?: ModCache.int(module, "alpha.txt")?.let { it.coerceIn(0, 100) * 255 / 100 }
            ?: 255

        val window = activity.window ?: return
        val signature = file.absolutePath + ":" + file.lastModified() + ":" + winAlpha
        // 同一张图 + 我们设的 drawable 还在 → 跳过；
        // 如果应用自己把窗口背景顶掉了（拨号页、部分 vivo 页面会这么干），
        // 这里必须重新贴一次，否则那一页就是纯黑，滑动时还会一会儿有一会儿没。
        if (appliedWindowBg[window] == signature && stillApplied(window)) return

        val photo = BitmapDrawable(activity.resources, bitmap)
        photo.setGravity(android.view.Gravity.FILL)
        photo.alpha = winAlpha.coerceIn(0, 255)

        // 底层保留主题自带的窗口背景：
        // 「背景不透明度」调低时是渐隐到系统底色，而不是露出黑屏或上一帧，
        // 后者在滚动时看起来就是拖影/残影。
        val base = Originals.get(window, "window_base") as? android.graphics.drawable.Drawable
            ?: themeWindowBackground(activity)?.also { Originals.save(window, "window_base", it) }

        val drawable: android.graphics.drawable.Drawable =
            if (base != null) {
                android.graphics.drawable.LayerDrawable(arrayOf(base, photo))
            } else {
                photo
            }

        Guard.protect {
            // 只设窗口这一层。decorView 上再设一次会两层同图叠加，
            // 滚动时两层重绘不同步就会出现文字叠影。
            ExtraHooks.withoutHook { window.setBackgroundDrawable(drawable) }
            appliedWindowBg[window] = signature
            appliedWindowDrawable[window] = drawable
            clearContentBackground(activity)
            makeSmsInputBarTransparent(activity)
        }
    }
}

/** 资源名采集：probe.on 存在时把命中的控件写进 _probe.log */
object Probe {
    private val seen = ConcurrentHashMap.newKeySet<String>()
    private var probeCache: Pair<Long, Boolean>? = null

    /**
     * 原来每次取都 stat 一次文件；桌面/后台进程一次布局上千个控件 →
     * 上千次 stat，直接拖慢「返回桌面」。改成 1 秒最多读一次。
     */
    @Volatile private var probeCheckedAt = 0L
    @Volatile private var probeOn = false
    private val enabled: Boolean
        get() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - probeCheckedAt > 1000L) {
                probeCheckedAt = now
                probeOn = ModCache.exists("_probe", "on")
            }
            return probeOn
        }

    private fun write(line: String) {
        if (!enabled) return
        // 去重集合以前无上限：probe 开久了会越攒越多（每个控件一行）
        if (seen.size > 20_000) seen.clear()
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
