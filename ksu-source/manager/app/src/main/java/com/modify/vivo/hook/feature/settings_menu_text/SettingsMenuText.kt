package com.modify.vivo.hook.feature.settings_menu_text

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.modify.vivo.hook.core.HookFeature
import com.modify.vivo.hook.core.Views
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * 功能：设置一级菜单文字改名（+ 二级 / 三级页面文字替换）。
 *
 * 真机结构（实抓）：
 * ```
 * RecyclerView #dashboard_container          设置首页列表
 * └ ... #vlist_content                      每行容器（id 都一样，没有行号）
 *   └ TextView #title                       标题（如 飞行模式 / WLAN / 用户与账号）
 *     TextView #summary                     右侧状态（如 已关闭）——不动
 * ```
 * 因为每行 id 相同，**只能按文字本身认行**。
 *
 * 替换策略（守住式）：hook `TextView.setText` 的 before 阶段，
 * 只要即将写入的文字正好等于配置里的「原文」，就换成「新文字」——
 * 列表滚动重建、重新进页面都照样是新的，不用定时重刷。
 *
 *  - 一级菜单：只认「设置首页 + id==title」的 TextView
 *  - 添加条目：按「页面标题 + 原文」匹配，页面标题留空＝任意页面
 */
class SettingsMenuText : HookFeature {

    private var config: MenuTextSource.Config? = null

    private var idsReady = false
    private var titleId = 0
    private var dashboardId = 0
    private var toolbarTitleId = 0
    private var searchHintId = 0

    private val originalText = WeakHashMap<TextView, CharSequence?>()
    private val originalHint = WeakHashMap<TextView, CharSequence?>()
    private val homeDecorCache = WeakHashMap<View, Boolean>()

    /** 已确认为「首页菜单标题」的控件（滚出屏幕/脱离树也认，防止原文闪出来） */
    private val homeTitles = WeakHashMap<TextView, Boolean>()

    /** 已经挂过的 adapter 实现类（避免重复 hook） */
    private val hookedAdapterClasses = HashSet<String>()

    private var appliedLogged = false
    private var missLogged = false
    private var disabledLogged = false

    override fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET) return
        val process = lpparam.processName
        if (process != null && process != TARGET && !process.startsWith(TARGET + ":")) return
        installHooks(lpparam)
        log("已装载，进程=" + lpparam.processName)
    }

    // ---------------------------------------------------------------- 装载

    private fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam) {
        val loader = lpparam.classLoader

        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.app.Activity",
                loader,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching {
                            val activity = param.thisObject as? Activity ?: return@runCatching
                            if (activity.packageName != TARGET) return@runCatching
                            val decor = activity.window?.decorView ?: return@runCatching
                            ensureIds(activity)
                            loadConfig(activity)
                            val cfg = config ?: return@runCatching
                            if (!cfg.enabled) return@runCatching
                            decor.post { runCatching { applyVisibleRows(cfg, decor) } }
                            decor.postDelayed({
                                runCatching { applyVisibleRows(cfg, decor) }
                            }, RETRY_DELAY_MS)
                        }
                    }
                },
            )
        }.onFailure { log("onResume 装载失败：$it") }

        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                CharSequence::class.java,
                textHook,
            )
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                CharSequence::class.java,
                TextView.BufferType::class.java,
                textHook,
            )
            // 还有一条 vivo 常用的重载：setText(text, type, notifyBefore)
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                CharSequence::class.java,
                TextView.BufferType::class.java,
                Boolean::class.javaPrimitiveType,
                textHook,
            )
            // char[] 版本：参数没法直接换，事后按映射补一次
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                CharArray::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching { fixTextAfter(param.thisObject as? TextView) }
                    }
                },
            )
        }.onFailure { log("setText 装载失败：$it") }

        // 搜索框的「搜索设置项」是 hint，不是 text
        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setHint",
                CharSequence::class.java,
                hintHook,
            )
        }.onFailure { log("setHint 装载失败：$it") }

        // 菜单名很可能是字符串资源：系统用 setText(int) 写，CharSequence 那两个钩子抓不到
        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                Int::class.javaPrimitiveType,
                intTextHook,
            )
            XposedHelpers.findAndHookMethod(
                "android.widget.TextView",
                loader,
                "setText",
                Int::class.javaPrimitiveType,
                TextView.BufferType::class.java,
                intTextHook,
            )
        }.onFailure { log("setText(int) 装载失败：$it") }

        // ★ 从资源层就把菜单名换掉：原文根本不会画出来，所以不会"先原文后新文"地闪一下
        runCatching {
            val resourcesClass = XposedHelpers.findClass("android.content.res.Resources", loader)
            XposedBridge.hookAllMethods(resourcesClass, "getText", resourceHook)
            XposedBridge.hookAllMethods(resourcesClass, "getString", resourceHook)
        }.onFailure { log("Resources hook 装载失败：$it") }

        installRowBindHooks(loader)
    }

    /**
     * 菜单名从资源层直接换掉（`Resources.getText/getString`）。
     *
     * 只有配置里那一批原文会被换（`cfg.home` 的 key），别的不受影响；
     * 好处是原文不会先在界面上出现一帧，所以快速滑动也不闪。
     */
    private val resourceHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            runCatching {
                val cfg = config ?: return@runCatching
                if (!cfg.enabled || cfg.home.isEmpty()) return@runCatching
                val result = param.result as? CharSequence ?: return@runCatching
                val original = result.toString()
                val wanted = cfg.home[original] ?: return@runCatching
                if (wanted.isBlank() || wanted == original) return@runCatching
                param.result = wanted
            }
        }
    }

    /** 搜索框提示文字：守住式替换 */
    private val hintHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled || cfg.searchHint.isBlank() || searchHintId == 0) return@runCatching
                val view = param.thisObject as? TextView ?: return@runCatching
                if (view.id != searchHintId) return@runCatching
                val incoming = param.args.getOrNull(0) as? CharSequence
                if (incoming?.toString() == cfg.searchHint) return@runCatching
                if (!originalHint.containsKey(view)) originalHint[view] = incoming
                param.args[0] = cfg.searchHint
            }
        }
    }

    /**
     * 按「行」定位：挂到列表 adapter 的**具体实现类**上，拿到每一行的整块 View。
     *
     * ⚠️ 不能直接挂 `RecyclerView$Adapter.onBindViewHolder` —— 它在基类是 **abstract**，
     * Xposed 会抛 `Cannot hook abstract methods`，钩子根本装不上（真机踩过，表现为"滚动就回原文"）。
     * 正确做法：hook `RecyclerView.setAdapter`，等真实 adapter 出现后，
     * 沿它的类继承链找**非抽象**的 onBindViewHolder 实现再挂。
     */
    private fun installRowBindHooks(loader: ClassLoader) {
        runCatching {
            val recyclerClass = XposedHelpers.findClass(
                "androidx.recyclerview.widget.RecyclerView",
                loader,
            )
            XposedBridge.hookAllMethods(
                recyclerClass,
                "setAdapter",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching {
                            param.args.forEach { arg ->
                                if (arg != null) hookAdapter(arg)
                            }
                        }
                    }
                },
            )
            log("已挂上 setAdapter（按行定位入口）")
        }.onFailure { log("setAdapter hook 失败：$it") }
    }

    /** 沿 adapter 的类继承链，找第一个真有实现的 onBindViewHolder 挂上去 */
    private fun hookAdapter(adapter: Any) {
        var clazz: Class<*>? = adapter.javaClass
        var depth = 0
        while (clazz != null && depth < MAX_CLASS_DEPTH) {
            if (hookedAdapterClasses.contains(clazz.name)) return
            val methods = clazz.declaredMethods.filter { method ->
                method.name == "onBindViewHolder" &&
                    !Modifier.isAbstract(method.modifiers) &&
                    method.parameterCount >= 2
            }
            if (methods.isNotEmpty()) {
                methods.forEach { method ->
                    runCatching { XposedBridge.hookMethod(method, bindCallback) }
                }
                hookedAdapterClasses.add(clazz.name)
                log("已挂上列表行绑定：" + clazz.name + "（" + methods.size + " 个重载）")
                return
            }
            clazz = clazz.superclass
            depth++
        }
    }

    private val bindCallback = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled) return@runCatching
                val holder = param.args.getOrNull(0) ?: return@runCatching
                val row = XposedHelpers.getObjectField(holder, "itemView") as? View
                    ?: return@runCatching
                applyHomeRow(cfg, row)
            }
        }
    }

    /** 拿到一整行之后：按行内标题文字找配置，改标题 */
    private fun applyHomeRow(cfg: MenuTextSource.Config, row: View) {
        if (titleId == 0) return
        val decor = rootOf(row) ?: return
        if (!isHomeDecor(decor)) return
        val title = Views.findById(row, titleId) as? TextView ?: return
        // 记成"首页标题控件"：之后即使它暂时从树上摘掉（滚动中），也照样能替换
        homeTitles[title] = true
        val original = title.text?.toString().orEmpty()
        if (original.isBlank()) return
        val wanted = cfg.home[original]?.takeIf { it.isNotBlank() && it != original } ?: return
        if (!originalText.containsKey(title)) originalText[title] = title.text
        // 换成新文字后，行内标题就不再是「原文」了，重复绑定也不会套娃
        title.text = wanted
        if (!appliedLogged) {
            appliedLogged = true
            log("按行替换文字：" + original + " → " + wanted)
        }
    }

    /**
     * 这个 TextView 是不是首页的菜单标题。
     *
     * ★ 光看 decor 不够：快速滚动时控件可能短暂从树上摘下来（root 不再是首页），
     * 那时 decor 判定会失败 → 原文直接显示出来（用户看到的"文字还是会变"）。
     * 所以先在绑定时把标题控件记进 [homeTitles]，之后即使脱离树也认。
     */
    private fun isHomeTitle(view: TextView): Boolean {
        if (view.id != titleId) return false
        if (homeTitles.containsKey(view)) return true
        val decor = rootOf(view) ?: return false
        if (!isHomeDecor(decor)) return false
        homeTitles[view] = true
        return true
    }

    /** char[] / int 这类没法换参数的路径：事后按映射补一次 */
    private fun fixTextAfter(view: TextView?) {
        if (view == null || !idsReady) return
        val cfg = config ?: return
        if (!cfg.enabled) return
        if (!isHomeTitle(view)) return
        val current = view.text?.toString().orEmpty()
        if (current.isBlank()) return
        val wanted = cfg.home[current]?.takeIf { it.isNotBlank() && it != current } ?: return
        if (!originalText.containsKey(view)) originalText[view] = current
        view.text = wanted
    }

    /** setText(resId) / setText(resId, type)：先按映射改，改不了再事后补 */
    private val intTextHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled) return@runCatching
                val view = param.thisObject as? TextView ?: return@runCatching
                if (!isHomeTitle(view)) return@runCatching
                val resId = param.args.getOrNull(0) as? Int ?: return@runCatching
                val original = runCatching { view.context.getString(resId) }.getOrNull()
                    ?: view.text?.toString() ?: return@runCatching
                val wanted = cfg.home[original] ?: return@runCatching
                if (wanted.isBlank() || view.text?.toString() == wanted) return@runCatching
                if (!originalText.containsKey(view)) originalText[view] = original
                view.text = wanted
            }
        }
    }

    private val textHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled) return@runCatching
                val textView = param.thisObject as? TextView ?: return@runCatching
                val incoming = param.args.getOrNull(0) as? CharSequence ?: return@runCatching
                val original = incoming.toString()
                if (original.isBlank()) return@runCatching
                val wanted = resolve(cfg, textView, original) ?: return@runCatching
                if (wanted == original) return@runCatching
                if (!originalText.containsKey(textView)) originalText[textView] = incoming
                param.args[0] = wanted
                if (!appliedLogged) {
                    appliedLogged = true
                    log("已替换文字：" + original + " → " + wanted)
                }
            }
        }
    }

    // ---------------------------------------------------------------- 配置

    private fun loadConfig(context: Context) {
        val cfg = MenuTextSource.config(context)
        if (cfg == null) {
            if (!missLogged) {
                missLogged = true
                log("读不到管理器配置（provider 没起或没装），先不处理")
            }
            return
        }
        missLogged = false
        config = cfg
        if (!cfg.enabled) {
            if (!disabledLogged) {
                disabledLogged = true
                log("配置未启用（enabled=false）：先去「模块 → 菜单文字修改」点应用")
            }
            restoreAll()
            return
        }
        disabledLogged = false
        appliedLogged = false
        log(
            "配置就绪：一级菜单 " + cfg.home.size + " 项，添加条目 " + cfg.extras.size +
                " 条，顶部标题=" + (cfg.toolbarTitle.isNotBlank()) +
                "，搜索提示=" + (cfg.searchHint.isNotBlank()),
        )
    }

    /** 进页面时把已经画好的行也重设一遍（列表复用/刷新后不会丢） */
    private fun applyVisibleRows(cfg: MenuTextSource.Config, decor: View) {
        if (dashboardId != 0) {
            val container = Views.findById(decor, dashboardId) as? ViewGroup
            if (container != null) {
                for (i in 0 until container.childCount) {
                    runCatching { applyHomeRow(cfg, container.getChildAt(i)) }
                }
            }
        }
        // 左上角大标题
        if (cfg.toolbarTitle.isNotBlank() && toolbarTitleId != 0) {
            val title = Views.findById(decor, toolbarTitleId) as? TextView
            if (title != null && title.text?.toString() != cfg.toolbarTitle) {
                if (!originalText.containsKey(title)) originalText[title] = title.text
                title.text = cfg.toolbarTitle
            }
        }
        // 搜索框提示文字
        if (cfg.searchHint.isNotBlank() && searchHintId != 0) {
            val edit = Views.findById(decor, searchHintId) as? TextView
            if (edit != null) {
                if (!originalHint.containsKey(edit)) originalHint[edit] = edit.hint
                if (edit.hint?.toString() != cfg.searchHint) edit.hint = cfg.searchHint
            }
        }
    }

    // ---------------------------------------------------------------- 匹配

    private fun resolve(cfg: MenuTextSource.Config, view: TextView, original: String): String? {
        val decor = rootOf(view)
        val home = if (decor != null) isHomeDecor(decor) else false
        // 一级菜单：只认首页那个标题 TextView（脱离树的也认，见 isHomeTitle）
        if (isHomeTitle(view)) {
            cfg.home[original]?.let { if (it.isNotBlank() && it != original) return it }
        }
        // 左上角大标题（首页才动）
        if (home && toolbarTitleId != 0 && view.id == toolbarTitleId && cfg.toolbarTitle.isNotBlank()) {
            if (cfg.toolbarTitle != original) return cfg.toolbarTitle
        }
        // 页面标题只在这一页有用；后面 extras 判断要用
        if (decor == null) return null
        // 添加条目：原文匹配 + 页面标题匹配
        for (extra in cfg.extras) {
            if (extra.from != original) continue
            if (extra.page.isBlank()) return extra.to
            val pageTitle = pageTitleOf(decor)
            if (pageTitle.isNotEmpty() && pageTitle.contains(extra.page)) return extra.to
        }
        return null
    }


    /** 当前页面是不是设置首页：首页里有 #dashboard_container */
    private fun isHomeDecor(decor: View): Boolean {
        homeDecorCache[decor]?.let { return it }
        val home = dashboardId != 0 && Views.findById(decor, dashboardId) != null
        homeDecorCache[decor] = home
        return home
    }

    /** 当前页面顶部标题（例如「显示、亮度与护眼」）；读不到就是空串 */
    private fun pageTitleOf(decor: View): String {
        if (toolbarTitleId == 0) return ""
        val title = Views.findById(decor, toolbarTitleId) as? TextView ?: return ""
        return title.text?.toString().orEmpty()
    }

    private fun rootOf(view: View): View? {
        var node: View? = view
        var depth = 0
        while (depth < MAX_ANCESTOR) {
            val parent = node?.parent
            if (parent !is View) return node
            node = parent
            depth++
        }
        return node
    }

    private fun ensureIds(context: Context) {
        if (idsReady) return
        runCatching {
            // 首页每一行的标题用的是**框架自带 id** android:id/title（真机实抓确认），
            // 不是 com.android.settings 里的 title
            titleId = FRAMEWORK_TITLE_ID
            dashboardId = Views.idOf(context, TARGET, ID_DASHBOARD)
            toolbarTitleId = Views.idOf(context, TARGET, ID_TOOLBAR_TITLE)
            searchHintId = Views.idOf(context, TARGET, ID_SEARCH_EDIT)
            idsReady = titleId != 0
            log(
                "id 解析：title=" + titleId +
                    " dashboard=" + dashboardId +
                    " toolbarTitle=" + toolbarTitleId,
            )
        }.onFailure { log("解析 id 失败：$it") }
    }

    // ---------------------------------------------------------------- 还原

    private fun restoreAll() {
        if (originalText.isEmpty() && originalHint.isEmpty()) return
        val previous = config
        config = null // 先关掉替换，免得还原时又被自己的 hook 改写
        originalText.forEach { (view, text) ->
            runCatching { view.text = text ?: "" }
        }
        originalHint.forEach { (view, hint) ->
            runCatching { view.hint = hint ?: "" }
        }
        originalText.clear()
        originalHint.clear()
        if (previous != null) config = previous.copy(enabled = false)
        log("已恢复默认")
    }

    private fun log(message: String) {
        XposedBridge.log(TAG + message)
    }

    private companion object {
        const val TARGET = "com.android.settings"
        const val TAG = "[ModifyVIVO/menutext] "

        const val ID_DASHBOARD = "dashboard_container"
        const val ID_TOOLBAR_TITLE = "originui_vtoolbar_normal_title_rom14_0"
        const val ID_SEARCH_EDIT = "vigour_search_edit"

        /** 行标题用的框架 id（android:id/title），不受混淆影响 */
        val FRAMEWORK_TITLE_ID = android.R.id.title

        const val MAX_ANCESTOR = 16
        const val RETRY_DELAY_MS = 600L

        /** 沿继承链找 adapter 实现时最多往上找几层 */
        const val MAX_CLASS_DEPTH = 10
    }
}