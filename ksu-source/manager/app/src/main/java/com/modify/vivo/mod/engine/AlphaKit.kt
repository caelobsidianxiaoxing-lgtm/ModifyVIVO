package com.modify.vivo.mod.engine

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.modify.vivo.mod.ModFiles
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 点击框透明度（真正生效的实现）。
 *
 * 前两版都失败过，是两个不同的坑：
 *  1. 用 view.alpha 做透明度：父容器和子控件层层相乘（0.6^3≈0.22），
 *     整页发白、文字被压淡，滑动时重绘不同步就成了「拖影」。
 *  2. 用 drawable.mutate().alpha：vivo 的分组卡片是自家 Drawable
 *     （VClickDrawable / VRoundedCornerDrawable 一类），根本不理会 setAlpha，
 *     所以滑条拖到底也「没变化」。
 *
 * 现在的做法：把原来的 background 包一层 [AlphaWrapDrawable]，
 * draw 时用 canvas.saveLayerAlpha 做画布级合成。
 * saveLayerAlpha 对任何 Drawable 都生效，也不碰 view.alpha，不会和文字叠乘。
 *
 * 三条硬约束（都是真机上炸出来的）：
 *  - 只在 draw 里做一次画布合成，绝不在 draw 里 invalidate / 改属性（否则残影）。
 *  - 悬浮在列表之上的容器（搜索框、悬浮按钮、标题栏、底部导航、输入栏）不参与，
 *    否则下层内容透上来会被看成拖影/叠字。
 *  - 我们自己贴上去的素材（数字键、拨号底图、卡包面板…）必须排除，
 *    否则 BitmapDrawable 会被压成半透明，看着像「发虚、掉色」。
 */
object AlphaKit {

    private const val MODULE = "background"
    private const val FILE = "click_alpha.txt"

    /** 0 = 完全透明，100 = 完全不透明 */
    private const val OPAQUE = 100

    /** 读文件的最小间隔（毫秒）：避免每帧都 stat */
    private const val REFRESH_GAP = 400L

    @Volatile
    private var levels: Pair<Int, Int>? = null

    @Volatile
    private var lastRead = 0L

    /** 配置变化代数：包装 Drawable 发现代数变了才重新取档位 */
    @Volatile
    var generation: Int = 0
        private set

    /** 我们自己设进去的素材控件 */
    private val ours = WeakHashMap<View, Boolean>()

    /** 已经包过一层的控件 */
    private val wrapped = WeakHashMap<View, Boolean>()

    /**
     * 这些 id 属于「悬浮在列表之上」的容器：
     * 调透明会把下面的行透上来，视觉上就是拖影/叠字，一律放过。
     */
    private val FLOATING_IDS = listOf(
        "search", "searchbar", "fab", "float", "toolbar", "tool_bar",
        "title_bar", "titlebar", "header", "statusbar", "status_bar",
        "navigation", "nav_bar", "bottom_navigation", "tab", "tabbar",
        "snackbar", "toast", "popup", "popupwindow", "bubble", "dialog",
        "composebottom", "bottom_menu", "send_button", "dialpad", "keypad",
        "bottom_space", "blank_bottom",
    )

    // ---------------------------------------------------------------- 取值

    /** 读一次 click_alpha.txt（两行：一级 / 二三级），带节流 */
    @Synchronized
    fun refresh() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastRead < REFRESH_GAP) return
        lastRead = now

        val lines = ModFiles.readText(MODULE, FILE)
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toList()

        // UI 早期写的是浮点串（"61.951836"），必须 toFloatOrNull，toIntOrNull 会全空
        val parsed = if (lines != null && lines.size >= 2) {
            val a = lines[0].toFloatOrNull()?.toInt()
            val b = lines[1].toFloatOrNull()?.toInt()
            if (a != null && b != null) a.coerceIn(0, OPAQUE) to b.coerceIn(0, OPAQUE) else null
        } else {
            null
        }

        if (parsed != levels) {
            levels = parsed
            generation++
        }
    }

    /** 当前界面该用哪一档；null = 没有配置，不动 */
    fun levelFor(isDeep: Boolean): Int? {
        val l = levels ?: return null
        return if (isDeep) l.second else l.first
    }

    fun hasConfig(): Boolean = levels != null

    /** 透明度只对这些包生效，桌面和第三方不得受影响 */
    fun scopeAllowed(): Boolean = Engine.isPkg(
        "com.android.settings",
        "com.android.contacts",
        "com.android.phone",
        "com.bbk.updater",
    )
    // com.android.mms **故意排除**：
    // 它会把列表项/卡片背景强转成自家 Drawable 类型，我们包成 AlphaWrapDrawable
    // 之后就是 ClassCastException —— 点会话直接崩（真机复现过）。

    // ---------------------------------------------------------------- 判定

    /** 二三级界面（明细页、短信会话页）用第二档 */
    fun isDeepPage(context: Context?): Boolean {
        val cn = activityOf(context)?.javaClass?.name?.lowercase()
            ?: context?.javaClass?.name?.lowercase()
            ?: return false
        return cn.contains("subsettings") || cn.contains("detail") ||
            cn.contains("conversation") || cn.contains("compose") ||
            cn.contains("chatactivity") || cn.contains("editor")
    }

    /** 登记「我们自己设了素材」的控件，之后不再调透明 */
    @Synchronized
    fun markOurs(view: View?) {
        view ?: return
        ours[view] = true
        wrapped.remove(view)
    }

    @Synchronized
    fun isOurs(view: View): Boolean = ours[view] == true

    // ---------------------------------------------------------------- 应用

    /**
     * 给控件包一层透明度。**只处理背景 Drawable，绝不动 view.alpha。**
     *
     * @param isDeep 界面档位；null = 自己判断
     * @param fixedPct >= 0 时使用固定值（来自 alpha_map.txt）
     */
    @Synchronized
    fun apply(view: View, isDeep: Boolean? = null, fixedPct: Int = -1) {
        if (!scopeAllowed()) return
        refresh()
        if (view !is ViewGroup) return
        if (view is TextView || view is ImageView) return
        if (isOurs(view)) return
        // 根容器（DecorView / android.R.id.content）一律不包：
        // 它的背景就是窗口背景，包一层会把整页壁纸按比例压暗甚至压没，
        // 滑动时页面重建这一层，看起来就是「疯狂闪烁」。
        if (view.parent == null) return
        if (isRootContent(view)) return
        // 滚动容器本身不包：saveLayer 里装 RecyclerView/ListView，
        // 滑动时子项复用、旧图层没清干净，会出现整行重影（拖影）。
        if (isScrollContainer(view)) return
        if (wrapped[view] == true) {
            // 应用自己重设过背景 → 我们的包装被顶掉了，重新包一层，
            // 否则滑动时卡片会在「半透明 / 不透明白底」之间来回跳。
            if (view.background is AlphaWrapDrawable) return
            wrapped.remove(view)
        }
        if (shouldSkipId(idNameOf(view))) return

        val background = view.background ?: return
        if (background is AlphaWrapDrawable) return

        val deep = isDeep ?: isDeepPage(view.context)

        val pct: Int = if (fixedPct < 0) {
            val lv = levelFor(deep) ?: return
            if (lv >= OPAQUE) return
            lv
        } else {
            if (fixedPct >= OPAQUE) return
            fixedPct
        }

        // **vivo 的 Preference 会直接 (GradientDrawable) getBackground() 强转**，
        // 我们换成自己的 Drawable 就是 ClassCastException ——
        // 「声音与振动」页点进去必崩就是这个（VivoRingerModePreference）。
        // 这类背景不改类型，直接改它自己的 alpha。
        if (background is android.graphics.drawable.GradientDrawable) {
            // 必须 mutate 后再改：Theme 里的 GradientDrawable 实例可能被多个 View 共享，
            // 直接改会把同屏其它控件一起压暗。
            Guard.protect {
                val d = runCatching { background.mutate() }.getOrDefault(background)
                d.alpha = (pct * 255 / 100).coerceIn(0, 255)
            }
            wrapped[view] = true
            return
        }

        // 尺寸判定放在 draw 里做（见 AlphaWrapDrawable）：
        // attach / setBackground 时控件通常还没 layout，宽高是 0，这里判会全漏。
        val wrapper = AlphaWrapDrawable(background, view, deep, fixedPct)
        ExtraHooks.withoutHook { view.background = wrapper }
        // 换了 background 必须让 View 重算 outline，
        // 否则圆角会「时有时无」——滑一下就变直角，重新进页面又好（真机就是这个规律）。
        runCatching { view.invalidateOutline() }
        wrapped[view] = true
    }

    /** 恢复原背景（还原用） */
    @Synchronized
    fun unwrap(view: View) {
        val bg = view.background
        if (bg is AlphaWrapDrawable) {
            ExtraHooks.withoutHook { view.background = bg.innerDrawable() }
        }
        wrapped.remove(view)
    }

    /** 外部重设了背景之后，清掉「已包装」标记，让下一轮重新包 */
    @Synchronized
    fun forget(view: View) {
        wrapped.remove(view)
    }

    private fun shouldSkipId(id: String?): Boolean {
        val l = id?.lowercase() ?: return false
        return FLOATING_IDS.any { l.contains(it) }
    }

    /** 页面根容器：窗口背景就挂在它身上，绝不能套透明度 */
    private fun isRootContent(view: View): Boolean {
        if (view.id == android.R.id.content) return true
        val p = view.parent as? View ?: return false
        return p.id == android.R.id.content
    }

    /** 滚动容器（按类名判断，避免引入 androidx 依赖） */
    private fun isScrollContainer(view: View): Boolean {
        val cn = view.javaClass.name.lowercase()
        return cn.contains("recyclerview") || cn.contains("scrollview") ||
            cn.contains("listview") || cn.contains("gridview") ||
            cn.contains("viewpager") || cn.contains("abslistview")
    }

    private fun idNameOf(view: View): String? = ViewKit.idName(view)

    /** 从 Context 里挖出 Activity（ContextWrapper 链） */
    fun activityOf(context: Context?): Activity? {
        var c: Context? = context
        var guard = 0
        while (c != null && guard < 8) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
            guard++
        }
        return null
    }
}

/**
 * 包一层，draw 时用 saveLayerAlpha 整体调透明。
 *
 *  - 不改 inner 的任何属性，inner 想怎么画都行；
 *  - 与 view.alpha / 父容器 alpha 无关，所以不会层层相乘；
 *  - 尺寸与档位在 draw 时读缓存，正常绘制没有文件 IO。
 */
class AlphaWrapDrawable internal constructor(
    private val inner: Drawable,
    view: View,
    private val isDeep: Boolean,
    private val fixedPct: Int,
) : Drawable() {

    private val host: WeakReference<View> = WeakReference(view)
    private val minWidth: Float = view.resources.displayMetrics.widthPixels * 0.45f
    private val minHeight: Float = 36f * view.resources.displayMetrics.density
    /** 超过半屏高的容器不套透明度：那是整页容器，套了就是整页压暗/滑动重影 */
    private val maxHeight: Float = view.resources.displayMetrics.heightPixels * 0.55f

    /** 上次使用的配置代数；变了才重新取档位 */
    private var usedGeneration = Int.MIN_VALUE
    private var pct = 0

    private fun currentPct(): Int {
        if (fixedPct >= 0) return fixedPct
        if (usedGeneration != AlphaKit.generation) {
            usedGeneration = AlphaKit.generation
            pct = AlphaKit.levelFor(isDeep) ?: 100
        }
        return pct
    }

    override fun draw(canvas: Canvas) {
        val p = currentPct()
        val v = host.get()
        if (p >= 100 || v == null || v.width <= 0 || v.height <= 0) {
            inner.draw(canvas)
            return
        }
        if (v.width < minWidth || v.height < minHeight) {
            inner.draw(canvas)
            return
        }
        // 整页容器不套：它一缩水就是整页变暗，滑动时还会拖影
        if (v.height > maxHeight) {
            inner.draw(canvas)
            return
        }
        val alpha = p * 255 / 100
        if (alpha <= 0) return
        val save = canvas.saveLayerAlpha(0f, 0f, v.width.toFloat(), v.height.toFloat(), alpha)
        try {
            inner.draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    override fun onBoundsChange(bounds: Rect) {
        inner.bounds = bounds
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = inner.opacity

    override fun isStateful(): Boolean = inner.isStateful

    override fun setState(state: IntArray): Boolean = inner.setState(state)

    override fun jumpToCurrentState() {
        inner.jumpToCurrentState()
    }

    /**
     * **必须把 outline 透传下去**。
     *
     * vivo 的分组卡片是圆角 Drawable，View 的圆角/阴影是靠 background.getOutline() 得到的。
     * 我们包一层之后如果不透传，View 就拿到空 outline → 圆角变直角，
     * 而且「包没包上」取决于 attach 时机，所以每次进页面圆角还可能不一样。
     */
    override fun getOutline(outline: android.graphics.Outline) {
        inner.getOutline(outline)
    }

    override fun getPadding(padding: Rect): Boolean = inner.getPadding(padding)

    override fun getIntrinsicWidth(): Int = inner.intrinsicWidth

    override fun getIntrinsicHeight(): Int = inner.intrinsicHeight

    override fun mutate(): Drawable = this

    fun innerDrawable(): Drawable = inner
}
