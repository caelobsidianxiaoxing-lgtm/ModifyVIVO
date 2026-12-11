package com.modify.vivo.hook.feature.settings_home_account

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewParent
import android.widget.ImageView
import android.widget.TextView
import com.modify.vivo.hook.core.HookFeature
import com.modify.vivo.hook.core.Views
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap

/**
 * 功能：设置首页（`com.android.settings` 的账号区）文字与头像自定义。
 *
 * 真机结构（dumpsys 实抓）：
 * ```
 * RecyclerView #dashboard_container
 * └ LinearLayout #account_category        75,285-1364,559   整个账号卡（可点）
 *   └ LinearLayout #bbk_account_tile      0,0-1289,274
 *     ├ ImageView  android:id/icon        53,58-211,216      ← 头像，158×158
 *     ├ RelativeLayout
 *     │ ├ LinearLayout #title_widget
 *     │ │ └ TextView #account_title                           ← 主名字
 *     │ └ TextView #summary_ex                                ← 小标题
 *     └ ImageView #arrow                                      ← 右箭头（不动）
 * ```
 *
 * 只改内存里的 View：
 *  1. 文字：hook `TextView.setText` 的 before 阶段替换 `args[0]`（列表复用、系统回填都兜得住）；
 *  2. 头像：hook `ImageView.setImageDrawable` 的 before 阶段换成圆形位图；
 *  3. 位图按控件真实像素生成（居中裁剪 + 圆形蒙版，边缘抗锯齿）；
 *  4. 关闭功能时把记下来的原文 / 原图 / 原背景还回去。
 */
class SettingsHomeAccount : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null
    private var config: AccountSource.Config? = null

    private var idsReady = false
    private var nameId = 0
    private var subtitleId = 0
    private var ids: Map<String, Int> = emptyMap()
    private var idNames: Map<Int, String> = emptyMap()

    private val originalText = WeakHashMap<TextView, CharSequence?>()
    private val originalDrawable = WeakHashMap<ImageView, Drawable?>()
    private val originalBackground = WeakHashMap<ImageView, Drawable?>()
    private val originalForeground = WeakHashMap<ImageView, Drawable?>()
    private val originalClip = WeakHashMap<ImageView, Boolean>()
    private val originalOutline = WeakHashMap<ImageView, ViewOutlineProvider?>()
    private val avatarCache = WeakHashMap<ImageView, Pair<String, Drawable>>()

    /** 椭圆 outline：给头像控件用，硬裁成正圆 */
    private val ovalOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setOval(0, 0, view.width, view.height)
        }
    }

    private var avatarLogged = false
    private var avatarMissLogged = false
    private var sizePendingLogged = false
    private var imageNullLogged = false
    private var areaIdMissLogged = false
    private var missLogged = false
    private var disabledLogged = false

    override fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET) return
        val process = lpparam.processName
        if (process != null && process != TARGET && !process.startsWith(TARGET + ":")) return
        params = lpparam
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
                            decor.post {
                                runCatching { applyAll(activity, decor) }
                                    .onFailure { log("执行失败：" + it) }
                            }
                            // 首页的账号卡在 RecyclerView 里，onResume 时往往还没创建/没测量，
                            // 所以要在一段时间内多补几次，直到拿到真实尺寸
                            for (delay in RETRY_DELAYS) {
                                decor.postDelayed({
                                    runCatching { applyAll(activity, decor) }
                                        .onFailure { log("补一次失败：" + it) }
                                }, delay)
                            }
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
        }.onFailure { log("setText 装载失败：$it") }

        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.ImageView",
                loader,
                "setImageDrawable",
                Drawable::class.java,
                imageHook,
            )
        }.onFailure { log("setImageDrawable 装载失败：$it") }
    }

    private val textHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled) return@runCatching
                val textView = param.thisObject as? TextView ?: return@runCatching
                val wanted = wantedText(cfg, textView.id) ?: return@runCatching
                if (!inAccountArea(textView)) return@runCatching
                val current = param.args.getOrNull(0) as? CharSequence
                if (current?.toString() == wanted) return@runCatching
                if (!originalText.containsKey(textView)) originalText[textView] = current
                param.args[0] = wanted
            }
        }
    }

    private val imageHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled || !cfg.hasAvatar) return@runCatching
                val view = param.thisObject as? ImageView ?: return@runCatching
                if (!isAvatarView(view)) return@runCatching
                // 列表刚绑定时控件还没测量（0×0），等它 post 出来再套我们的图
                if (view.width <= 0 || view.height <= 0) {
                    view.post {
                        runCatching {
                            val latest = config ?: return@runCatching
                            if (latest.enabled && latest.hasAvatar) applyAvatarToView(view, latest)
                        }
                    }
                    return@runCatching
                }
                val drawable = avatarDrawable(view, cfg) ?: return@runCatching
                if (param.args.getOrNull(0) === drawable) return@runCatching
                prepareAvatarView(view)
                param.args[0] = drawable
                logAvatarOnce(view)
            }
        }
    }

    // ---------------------------------------------------------------- 应用

    private fun applyAll(activity: Activity, decor: View) {
        ensureIds(activity)
        val cfg = AccountSource.config(activity)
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
                log("配置未启用（enabled=false）：先去「模块 → 账号区文字与头像」点应用")
            }
            restoreAll(decor)
            return
        }
        disabledLogged = false

        applyTexts(cfg, decor)
        applyAvatar(cfg, decor)
    }

    private fun applyTexts(cfg: AccountSource.Config, decor: View) {
        setText(decor, nameId, cfg.name)
        setText(decor, subtitleId, cfg.subtitle)
    }

    private fun setText(decor: View, id: Int, value: String) {
        if (id == 0 || value.isBlank()) return
        val textView = Views.findById(decor, id) as? TextView ?: return
        if (textView.text?.toString() == value) return
        if (!originalText.containsKey(textView)) originalText[textView] = textView.text
        textView.text = value
        log("已替换文字（" + idNames[id] + "）：" + value)
    }

    private fun applyAvatar(cfg: AccountSource.Config, decor: View) {
        if (!cfg.hasAvatar) {
            restoreAvatar()
            return
        }
        val view = avatarView(decor)
        if (view == null) {
            if (!avatarMissLogged) {
                avatarMissLogged = true
                log("没找到头像控件（id=android:id/icon），等列表建好后重试")
            }
            return
        }
        applyAvatarToView(view, cfg)
    }

    /** 对某个头像控件落我们的圆形图（尺寸没测量就先记一笔，等重试） */
    private fun applyAvatarToView(view: ImageView, cfg: AccountSource.Config) {
        if (view.width <= 0 || view.height <= 0) {
            if (!sizePendingLogged) {
                sizePendingLogged = true
                log("头像控件还没测量（" + view.width + "x" + view.height + "），等布局后再补")
            }
            return
        }
        val drawable = avatarDrawable(view, cfg)
        if (drawable == null) {
            if (!imageNullLogged) {
                imageNullLogged = true
                log("拿不到头像图（provider 没起或没图），先不换")
            }
            return
        }
        if (view.drawable === drawable) return
        prepareAvatarView(view)
        view.setImageDrawable(drawable)
        logAvatarOnce(view)
    }

    private fun logAvatarOnce(view: ImageView) {
        if (avatarLogged) return
        avatarLogged = true
        log("已替换头像：" + view.width + "x" + view.height + "（圆形裁剪）")
    }

    // ---------------------------------------------------------------- 定位

    private fun ensureIds(context: Context) {
        if (idsReady) return
        runCatching {
            val map = HashMap<String, Int>()
            for (name in arrayOf(KEY_ACCOUNT, KEY_TILE, ID_NAME, ID_SUBTITLE)) {
                val id = Views.idOf(context, TARGET, name)
                if (id != 0) map[name] = id
            }
            ids = map
            val nameById = HashMap<Int, String>()
            map.forEach { (name, id) -> nameById[id] = name }
            idNames = nameById
            nameId = map[ID_NAME] ?: 0
            subtitleId = map[ID_SUBTITLE] ?: 0
            idsReady = map.isNotEmpty()
            log(
                "id 解析：account=" + (map[KEY_ACCOUNT] ?: 0) +
                    " tile=" + (map[KEY_TILE] ?: 0) +
                    " name=" + nameId +
                    " subtitle=" + subtitleId,
            )
        }.onFailure { log("解析 id 失败：$it") }
    }

    private fun idOf(name: String): Int = ids[name] ?: 0

    /** 这个 TextView 是不是账号区的两段文字之一（是就返回想要的字） */
    private fun wantedText(cfg: AccountSource.Config, viewId: Int): String? = when (viewId) {
        nameId -> cfg.name.takeIf { it.isNotBlank() }
        subtitleId -> cfg.subtitle.takeIf { it.isNotBlank() }
        else -> null
    }

    /** 账号区：祖先里要有 account_category / bbk_account_tile，避免误伤别处的同名 id */
    private fun inAccountArea(view: View): Boolean {
        // 两个容器 id 都解析不到时（部分布局里会这样），就只认 TextView 自己的 id
        if (idOf(KEY_ACCOUNT) == 0 && idOf(KEY_TILE) == 0) {
            if (!areaIdMissLogged) {
                areaIdMissLogged = true
                log("账号卡容器 id 未解析到，改为只认 account_title / summary_ex")
            }
            return true
        }
        var parent: ViewParent? = view.parent
        var depth = 0
        while (parent is View && depth < MAX_ANCESTOR) {
            val name = idNames[parent.id]
            if (name == KEY_ACCOUNT || name == KEY_TILE) return true
            parent = parent.parent
            depth++
        }
        return false
    }

    private fun isAvatarView(view: ImageView): Boolean {
        if (view.id != AVATAR_ID) return false
        val root = rootOf(view) ?: return false
        return avatarView(root) === view
    }

    /** 一路往上找到最顶层（DecorView） */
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

    /**
     * 找头头像控件。
     *
     * 1. 先走 `#bbk_account_tile`（最稳，但这个 id 在部分布局里解析不出来）；
     * 2. 兜底：以「主名字 / 小标题」为锚点往上几层，在祖先子树里找 `android:id/icon`
     *    —— 账号卡里就这一个框架 id 的图标，不依赖任何 vivo 私有 id。
     */
    private fun avatarView(decor: View): ImageView? {
        val tileId = idOf(KEY_TILE)
        if (tileId != 0) {
            val tile = Views.findById(decor, tileId)
            val found = tile?.let { Views.findById(it, AVATAR_ID) as? ImageView }
            if (found != null) return found
        }
        for (anchorId in intArrayOf(nameId, subtitleId)) {
            if (anchorId == 0) continue
            var node: View? = Views.findById(decor, anchorId)
            var depth = 0
            while (node != null && depth <= MAX_ANCHOR_UP) {
                val found = Views.findById(node, AVATAR_ID) as? ImageView
                if (found != null) return found
                node = node.parent as? View
                depth++
            }
        }
        return null
    }

    // ---------------------------------------------------------------- 头像位图

    private fun avatarDrawable(view: ImageView, cfg: AccountSource.Config): Drawable? {
        val lpparam = params ?: return null
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return null
        val key = cfg.avatarStamp.toString() + "|" + width + "x" + height
        avatarCache[view]?.let { cached -> if (cached.first == key) return cached.second }
        val source = AccountSource.avatar(view.context, lpparam, cfg.avatarStamp) ?: return null
        val bitmap = circleAvatar(width, height, source) ?: return null
        val drawable = BitmapDrawable(view.resources, bitmap).apply { gravity = Gravity.FILL }
        avatarCache[view] = key to drawable
        return drawable
    }

    /**
     * 居中裁剪 + 圆形（抗锯齿）。
     *
     * 用 BitmapShader 直接「拿图填圆」，不依赖 PorterDuff 的 DST_IN 蒙版：
     * 圆外天然是透明的，任何 ROM/渲染路径都不会把它画成方块。
     */
    private fun circleAvatar(width: Int, height: Int, source: Bitmap): Bitmap? {
        if (width <= 0 || height <= 0) return null
        if (source.isRecycled) return null
        return runCatching {
            val crop = cropRect(source, width, height)
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = maxOf(width.toFloat() / crop.width(), height.toFloat() / crop.height())
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(-crop.left * scale, -crop.top * scale)
                postTranslate(
                    (width - crop.width() * scale) / 2f,
                    (height - crop.height() * scale) / 2f,
                )
            }
            shader.setLocalMatrix(matrix)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
            canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, paint)
            output
        }.getOrNull()
    }

    /** 居中裁剪：等比放大到刚好铺满目标框，再取中间那块 */
    private fun cropRect(source: Bitmap, targetW: Int, targetH: Int): Rect {
        val sw = source.width
        val sh = source.height
        if (sw <= 0 || sh <= 0) return Rect(0, 0, sw, sh)
        val scale = maxOf(targetW.toFloat() / sw, targetH.toFloat() / sh)
        val w = (targetW / scale).toInt().coerceIn(1, sw)
        val h = (targetH / scale).toInt().coerceIn(1, sh)
        val left = (sw - w) / 2
        val top = (sh - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    /**
     * 设头像前：记下原图，并把控件自带的 background / foreground 收起来。
     *
     * 圆形位图的四个角是透明的，如果这个头像控件底下还贴着一圈系统背景，
     * 就会从角上露出来（上一个功能踩过同款坑）。
     */
    private fun prepareAvatarView(view: ImageView) {
        runCatching {
            if (!originalDrawable.containsKey(view)) originalDrawable[view] = view.drawable
            if (!originalBackground.containsKey(view)) {
                val background = view.background
                originalBackground[view] = background
                if (background != null) {
                    log("已收起头像底下的背景层：" + background.javaClass.simpleName)
                    view.background = null
                }
            }
            if (!originalForeground.containsKey(view)) {
                val foreground = view.foreground
                originalForeground[view] = foreground
                if (foreground != null) {
                    view.foreground = null
                }
            }
            forceCircleClip(view)
        }.onFailure { log("准备头像控件失败：$it") }
    }

    /**
     * 在**控件层面**硬裁圆：给 ImageView 一个椭圆 outline 并打开 clipToOutline。
     *
     * 这样不管位图本身长什么样（哪怕是方的），画出来一定是正圆。
     */
    private fun forceCircleClip(view: ImageView) {
        if (!originalClip.containsKey(view)) {
            originalClip[view] = view.clipToOutline
            originalOutline[view] = view.outlineProvider
        }
        if (view.outlineProvider !== ovalOutline) view.outlineProvider = ovalOutline
        if (!view.clipToOutline) view.clipToOutline = true
        view.invalidateOutline()
    }

    private fun restoreAvatar() {
        if (originalDrawable.isEmpty() && originalBackground.isEmpty() && originalForeground.isEmpty()) return
        originalDrawable.forEach { (view, drawable) ->
            runCatching { view.setImageDrawable(drawable) }
        }
        originalBackground.forEach { (view, drawable) ->
            runCatching { view.background = drawable }
        }
        originalForeground.forEach { (view, drawable) ->
            runCatching { view.foreground = drawable }
        }
        originalClip.forEach { (view, clip) ->
            runCatching { view.clipToOutline = clip }
        }
        originalOutline.forEach { (view, provider) ->
            runCatching {
                view.outlineProvider = provider
                view.invalidateOutline()
            }
        }
        originalDrawable.clear()
        originalBackground.clear()
        originalForeground.clear()
        originalClip.clear()
        originalOutline.clear()
        avatarCache.clear()
    }

    // ---------------------------------------------------------------- 还原

    private fun restoreAll(decor: View) {
        if (originalText.isEmpty() && originalDrawable.isEmpty() && originalBackground.isEmpty() &&
            originalClip.isEmpty()
        ) {
            return
        }
        val previous = config
        config = null // 先关掉替换，免得还原时又被自己的 hook 改写
        originalText.forEach { (view, text) ->
            runCatching { view.text = text ?: "" }
        }
        restoreAvatar()
        avatarLogged = false
        avatarMissLogged = false
        sizePendingLogged = false
        if (previous != null) AccountSource.invalidate()
        log("已恢复默认")
    }

    private fun log(message: String) {
        XposedBridge.log(TAG + message)
    }

    private companion object {
        const val TARGET = "com.android.settings"
        const val TAG = "[ModifyVIVO/account] "

        const val KEY_ACCOUNT = "account_category"
        const val KEY_TILE = "bbk_account_tile"
        const val ID_NAME = "account_title"
        const val ID_SUBTITLE = "summary_ex"

        /** 头像用的是框架自带的 id，不受混淆影响 */
        val AVATAR_ID = android.R.id.icon

        const val MAX_ANCESTOR = 12

        /** 以「主名字」为锚点往上找头像时最多上几层 */
        const val MAX_ANCHOR_UP = 6

        /** 首页账号卡在 RecyclerView 里，晚于 onResume 建好，这几个时间点各补一次 */
        val RETRY_DELAYS = longArrayOf(150L, 400L, 900L, 1600L, 2600L)
    }
}