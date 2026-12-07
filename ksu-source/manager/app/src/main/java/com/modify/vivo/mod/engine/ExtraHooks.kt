package com.modify.vivo.mod.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import com.modify.vivo.mod.ModFiles
import com.modify.vivo.mod.ModImages
import com.modify.vivo.mod.ModuleRegistry
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers

/**
 * Engine 之外的补充 Hook，避免 Engine 继续膨胀。
 *
 * 覆盖 Engine 漏掉的路径：
 * 1. View.setBackground / setBackgroundDrawable
 *    指纹卡片、卡包面板、拨号数字键。
 * 2. View.setBackgroundResource
 *    卡包底图 bg_paycard* 走这里。
 * 3. ImageView.setImageResource
 *    头像、系统卡片走这里，按控件 id/资源名补一次。
 * 4. PhoneWindow.setBackgroundDrawable
 *    页面自己重设窗口背景时拦一层。
 *
 * 防重入：BUSY ThreadLocal，自己设背景不会再次触发替换。
 */
object ExtraHooks {

    private val BUSY = ThreadLocal.withInitial { false }

    private val AVATAR_KEYS = listOf("account_avatar", "account_icon", "avatar")
    private val CARD_KEYS = listOf(
        "vv_origin_ocean_card_view", "wallpaper_layout_parent",
        "banner", "img_card", "upd_card", "origin_logo", "product_model",
    )

    /** 背景素材回退顺序 */

    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        hookBackground("setBackground")
        hookBackground("setBackgroundDrawable")
        hookBackgroundResource()
        hookPhoneWindow()
        hookWindowBackgroundResource()
        hookImageSetter()
    }

    /** 让 Engine 设背景时跳过本文件的 Hook，避免二次替换 */
    fun <T> withoutHook(block: () -> T): T {
        val prev = BUSY.get()
        BUSY.set(true)
        try {
            return block()
        } finally {
            BUSY.set(prev)
        }
    }

    // ------------------------------------------------------------ 背景层

    private fun hookBackground(method: String) {
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (BUSY.get()) return
                val view = param.thisObject as? View ?: return
                Guard.protect { replaceBackgroundByViewId(view) }
                // 页面自己重设背景之后，必须「先忘掉再重包」：
                // 只调 apply 会被 wrapped 标记拦住 → 卡片在滑动时反复丢掉透明度，
                // 看上去就是忽明忽暗的闪烁。
                Guard.protect { AlphaKit.forget(view); AlphaKit.apply(view) }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(View::class.java, method, Drawable::class.java, callback)
        }
    }

    private fun hookBackgroundResource() {
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (BUSY.get()) return
                val view = param.thisObject as? View ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                Guard.protect { replaceByResourceName(view, resId) }
                Guard.protect { AlphaKit.forget(view); AlphaKit.apply(view) }
            }
        }
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                View::class.java, "setBackgroundResource",
                Int::class.javaPrimitiveType, callback,
            )
        }
    }

    /** 卡片控件 id → 素材名：卡片 A / 卡片 B */
    /** 控件 id → 素材名 */
    private fun cardAlias(id: String): String? {
        val l = id.lowercase()
        return when {
            // 卡片 A / B
            l.contains("vv_origin_ocean_card_view") -> "card_a"
            l.contains("wallpaper_layout_parent") -> "card_b"
            l.contains("origin_ocean") || l.contains("origin_card") -> "card_a"
            l.contains("wallpaper_layout") -> "card_b"
            // 卡包面板 → bg.png
            l.contains("cardbgview") || l.contains("cardpanel") ||
                l.contains("cardpagecontainer") || l.contains("backgroundview") ||
                l.contains("img_bg") || l.contains("backimage") -> "bg"
            // 支付卡 / 相机卡
            l.contains("pay_card") || l.contains("pay_container") -> "bg_paycard"
            l.contains("camera_card") -> "bg_camera_card"
            else -> null
        }
    }

    private fun replaceBackgroundByViewId(view: View) {
        val rawId = ViewKit.idName(view) ?: return
        // 模糊层 / 截图底（fake_blur_container / fake_blur_base_image / blur_alpha_view /
        // screenShotBgView）不是卡片本体，贴上去只会把「模糊背景」换掉 —— 必须跳过。
        val lowerRaw = rawId.lowercase()
        if (lowerRaw.contains("blur") || lowerRaw.contains("screenshot")) return
        val id = cardAlias(rawId) ?: rawId
        val module = matchedModule(rawId) ?: return
        // 卡片专用素材不要回退到 bg.png，否则卡片会被整窗背景覆盖
        // 指纹容器例外：它就一张 bg.png，没得选
        val file = when {
            module == "system_card" -> AssetLocator.find(module, id)
            module == "fingerprint" -> findBgAsset(module, id)
                ?: AssetLocator.find(module, "bg.png")
            else -> findBgAsset(module, id)
        } ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        BUSY.set(true)
        try {
            view.background = buildCardDrawable(view, module, id, bitmap)
        } finally {
            BUSY.set(false)
        }
        // 这是我们自己贴的素材：登记下来，不要再被点击框透明度压成半透明
        AlphaKit.markOurs(view)
    }

    /**
     * 卡片素材 Drawable。
     *
     * 系统卡片 A 支持运行期「蔓延」：读 system_card/spread.txt（0-100），
     * 在 draw 时用径向 DST_OUT 把卡片外圈擦成透明，让页面背景自然透上来。
     * 以前蔓延只在「选图那一刻」烘焙进 png，事后拖滑块完全不生效 —— 现在不用重选图。
     */
    private fun buildCardDrawable(
        view: View,
        module: String,
        key: String,
        bitmap: android.graphics.Bitmap,
    ): Drawable {
        val density = view.resources.displayMetrics.density
        val spread = if (module == "system_card" && isCardA(key)) {
            ModFiles.readInt("system_card", "spread.txt") ?: 0
        } else {
            0
        }
        // 卡片统一走 RoundCardDrawable：运行期中心裁切（不变形）+ 圆角 + 可选蔓延。
        // 卡包三张卡（支付卡 / 相机卡 / 记忆卡）都要圆角，系统卡片 A/B 也一样。
        val radius = when (module) {
            "super_card" -> 26f * density
            "system_card" -> 24f * density
            else -> 0f
        }
        if (radius > 0f || spread > 0) return RoundCardDrawable(bitmap, radius, spread)
        val d = BitmapDrawable(view.resources, bitmap)
        d.setGravity(android.view.Gravity.FILL)
        return d
    }

    private fun isCardA(key: String): Boolean {
        val k = key.lowercase()
        return k == "card_a" || k.contains("vv_origin_ocean_card_view") ||
            k.contains("origin_ocean") || k == "banner" || k == "img_card"
    }

    private fun replaceByResourceName(view: View, resId: Int) {
        val fullName = ViewKit.resName(view, resId) ?: return
        val key = fullName.substringAfterLast('/')
        // 模糊底图 / 截图底不碰（同一套规则：模糊 ≠ 卡片本体）
        val lowerKey = key.lowercase()
        if (lowerKey.contains("blur") || lowerKey.contains("screenshot")) return

        // 小V记忆卡：vivo 用 drawable bg_memory_card* 画卡面（真机日志里只有这个资源名，
        // 没有对应 View id），只能从资源名这条路上命中。
        if (lowerKey.contains("memory_card")) {
            AssetLocator.find("super_card", "bg_memory_card")?.let { applyFile(view, it) }
            return
        }

        val module = matchedModule(key) ?: return
        val file = findBgAsset(module, key) ?: return
        applyFile(view, file)
    }

    /** 图片贴到控件上：ImageView 换图，其余当背景（都带圆角） */
    private fun applyFile(view: View, file: java.io.File) {
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        val radius = 22f * view.resources.displayMetrics.density
        BUSY.set(true)
        try {
            if (view is ImageView) {
                view.setImageDrawable(RoundCardDrawable(bitmap, radius))
                view.scaleType = ImageView.ScaleType.CENTER_CROP
                view.imageTintList = null
            } else {
                view.background = RoundCardDrawable(bitmap, radius)
            }
        } finally {
            BUSY.set(false)
        }
        AlphaKit.markOurs(view)
    }

    /** PhoneWindow.setBackgroundDrawable：页面自己在 onCreate/onResume 重设背景时拦一层 */
    private fun hookPhoneWindow() {
        val cl = Engine.classLoader ?: return
        val pw = runCatching { cl.loadClass("com.android.internal.policy.PhoneWindow") }.getOrNull() ?: return
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                pw, "setBackgroundDrawable", Drawable::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BUSY.get()) return
                        val win = param.thisObject ?: return
                        // 页面传 null 表示清除背景，不强塞图片
                        param.args?.getOrNull(0) ?: return
                        // 我们已经在窗口上贴好了 → 别再拦。
                        // 否则滑动时页面每帧重设窗口底色，我们每帧把它换成壁纸，
                        // 两个状态来回切，就是「疯狂闪烁」。
                        (win as? android.view.Window)?.let { if (WindowBg.windowApplied(it)) return }
                        // PhoneWindow 没有 getContext()，读内部 mContext 字段
                        val ctx = runCatching {
                            val f = win.javaClass.getDeclaredField("mContext")
                            f.isAccessible = true
                            f.get(win) as? android.content.Context
                        }.getOrNull() ?: return
                        val activity = ctx as? android.app.Activity ?: return
                        if (!WindowBg.allowFor(activity)) return
                        val pkg = activity.packageName
                        if (pkg == "android" || pkg == "com.modify.vivo") return
                        if (pkg.contains("pay")) return
                        if (pkg.contains("launcher") && pkg != "com.vivo.upslide") return

                        // 生物识别窗口要走 fingerprint 模块，不能一律 background
                        val cn = activity.javaClass.name.lowercase()
                        val module = WindowBg.moduleFor(pkg, WindowBg.isBiometricWindow(cn))
                        val drawable = WindowBg.buildDrawable(activity, module) ?: return
                        BUSY.set(true)
                        try {
                            param.args[0] = drawable
                        } finally {
                            BUSY.set(false)
                        }
                    }
                },
            )
        }
    }

    // ------------------------------------------------------------ 图片层

    /**
     * Window.setBackgroundDrawableResource(int)
     *
     * 拨号页 / 部分 vivo 页面用这个方法重设窗口底色，不走 setBackgroundDrawable，
     * 我们原来的拦截漏掉 → 整页纯黑、壁纸整个不见。
     * 这里在页面设完之后补一次 WindowBg.apply（内部会校验是不是被顶掉了）。
     */
    private fun hookWindowBackgroundResource() {
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                android.view.Window::class.java,
                "setBackgroundDrawableResource",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (BUSY.get()) return
                        val win = param.thisObject as? android.view.Window ?: return
                        val activity = AlphaKit.activityOf(win.context) ?: return
                        Guard.protect { WindowBg.apply(activity) }
                    }
                },
            )
        }
    }

    private fun hookImageSetter() {
        Guard.protect {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java,
                "setImageResource",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (BUSY.get()) return
                        val iv = param.thisObject as? ImageView ?: return
                        val resId = param.args?.getOrNull(0) as? Int
                        Guard.protect {
                            replaceAvatar(iv)
                            replaceCardImage(iv, resId)
                            polishCard(iv)
                        }
                    }
                },
            )
        }
    }

    /** 头像：只换账号区**左侧**那一颗 */
    private fun replaceAvatar(iv: ImageView) {
        if (Engine.packageName != "com.android.settings") return
        if (!inAccountArea(iv)) return
        val id = ViewKit.idName(iv)?.lowercase() ?: return
        if (AVATAR_KEYS.none { id.contains(it) }) return
        // 账号卡里可能有两个圆形头像（左=用户，右=vivo 账号/家庭组图标），
        // 只认屏幕左半边那个，否则会换错（之前就是换到右边去了）。
        val dm = iv.resources.displayMetrics
        val loc = IntArray(2)
        runCatching { iv.getLocationOnScreen(loc) }
        if (loc[0] > dm.widthPixels * 0.42f) return
        val file = AssetLocator.find("account", "avatar") ?: return
        val bitmap = ModImages.load(file) ?: return
        BUSY.set(true)
        try {
            iv.setImageDrawable(BitmapDrawable(iv.resources, bitmap))
            iv.imageTintList = null
        } finally {
            BUSY.set(false)
        }
    }

    /**
     * 系统卡片：按资源名找 system_card/<key>.png。
     *
     * 别名：banner/img_card → card_a，upd_card → card_b，
     * 这样管理器里上传的 card_a.png / card_b.png 才能真正被用到。
     * 不回退到 bg.png，避免卡片被背景图覆盖。
     */
    private fun replaceCardImage(iv: ImageView, resId: Int?) {
        val key = when {
            resId != null -> ViewKit.resName(iv, resId)?.substringAfterLast('/')
            else -> ViewKit.idName(iv)
        } ?: return
        if (CARD_KEYS.none { key.contains(it, ignoreCase = true) }) return

        val alias = when {
            key.contains("upd_card", true) -> "card_b"
            key.contains("banner", true) || key.contains("img_card", true) -> "card_a"
            else -> null
        }

        val file = findFirst("system_card", listOfNotNull(alias, key)) ?: return
        val bitmap = ModImages.load(file) ?: return
        BUSY.set(true)
        try {
            // 卡片 A 走蔓延 Drawable：spread.txt > 0 时外圈擦成透明
            iv.setImageDrawable(buildCardDrawable(iv, "system_card", alias ?: key, bitmap))
            iv.imageTintList = null
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.imageAlpha = 255
        } finally {
            BUSY.set(false)
        }
    }

    /** 卡片图片铺满、恢复不透明，减少泛白 */
    private fun polishCard(iv: ImageView) {
        val id = ViewKit.idName(iv)?.lowercase() ?: return
        if (CARD_KEYS.none { id.contains(it) }) return
        Guard.protect {
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.imageAlpha = 255
            iv.imageTintList = null
        }
    }

    // ------------------------------------------------------------ 工具

    /** 父链里出现 account/user 才认为是账号区 */
    fun inAccountArea(view: View): Boolean {
        var cur: View? = view
        repeat(6) {
            val v = cur ?: return false
            val id = ViewKit.idName(v)?.lowercase().orEmpty()
            if (id.contains("account") || id.contains("user")) return true
            cur = v.parent as? View
        }
        return false
    }

    /** 背景素材：<key>.png → bg.png → light.png → dark.png */
    /**
     * 背景素材查找顺序：
     * 1. <key>.png（精确）
     * 2. 去掉末尾编号的通用名（bg_paycard00 → bg_paycard）
     * 3. bg.png / light.png / dark.png
     */
    /** 背景素材：精确名 → 去掉末尾编号的通用名（bg_paycard00 → bg_paycard） */
    private fun findBgAsset(module: String, key: String): java.io.File? {
        AssetLocator.find(module, key)?.let { return it }

        val base = key.replace(Regex("[0-9]+$"), "")
        if (base.isNotEmpty() && base != key) {
            AssetLocator.find(module, base)?.let { return it }
        }
        // 不再回退到 bg.png：那会把按钮/小图标也换成整窗背景
        return null
    }

    /** 按候选名依次找，不回退到 bg.png */
    private fun findFirst(module: String, names: List<String>): java.io.File? {
        for (n in names) {
            AssetLocator.find(module, n)?.let { return it }
        }
        return null
    }

    /**
     * 作用域判断同时看 packageName 和 processName。
     * SystemUI 与 plugin 共用进程，LSPosed 会回调两次，
     * 只看 packageName 会漏匹配。
     */
    /**
     * 找出某个控件 id 属于哪个模块。
     *
     * 必须用**精确匹配**：之前用 key.contains(it)，只要 id 里带 "card"
     * 就命中 SuperCardModule，于是按钮、分割线、图标全被换成了卡包底图。
     * 现在只允许两种命中：id 完全相同，或者去掉末尾编号后相同
     * （bg_paycard00 → bg_paycard）。
     */
    private fun matchedModule(key: String): String? {
        val pkg = Engine.packageName
        val proc = Engine.processName
        val lower = key.lowercase()
        val base = lower.replace(Regex("[-_]?[0-9]+$"), "")

        return ModuleRegistry.modules.firstOrNull { module ->
            val scopes = module.scopes
            val inScope = "*" in scopes ||
                pkg in scopes ||
                proc in scopes ||
                scopes.any { pkg.startsWith("$it:") }
            if (!inScope) return@firstOrNull false

            module.iconIds.any { declared ->
                val lid = declared.lowercase()
                lower == lid || base == lid
            }
        }?.id
    }
}

/**
 * 卡片「蔓延」Drawable。
 *
 * 把 bitmap 画进一个图层，再用径向 DST_OUT 渐变把外圈擦成半透明/透明，
 * 卡片边缘就和背后的页面背景连成一片（= 设置页「蔓延浓度」想要的效果）。
 *
 * 以前蔓延只在选图那一刻烘焙进 card_a.png，事后拖滑块不生效、重选图才看得到；
 * 现在改为运行期绘制，改 system_card/spread.txt（0-100）即可立刻生效。
 */
class SpreadDrawable(
    res: android.content.res.Resources,
    bitmap: android.graphics.Bitmap,
    private val strength: Int,
) : BitmapDrawable(res, bitmap) {

    private val eraser = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        val pct = strength.coerceIn(0, 100)
        if (pct <= 0) {
            super.draw(canvas)
            return
        }
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 1f || h <= 1f) {
            super.draw(canvas)
            return
        }
        val save = canvas.saveLayerAlpha(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), 255,
        )
        try {
            super.draw(canvas)
            eraser.reset()
            eraser.isAntiAlias = true
            eraser.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            eraser.shader = RadialGradient(
                b.left + w / 2f,
                b.top + h / 2f,
                maxOf(w, h) * 0.62f,
                intArrayOf(Color.TRANSPARENT, Color.BLACK),
                floatArrayOf((0.96f - pct / 100f * 0.58f).coerceIn(0.30f, 0.96f), 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(
                b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), eraser,
            )
        } finally {
            eraser.shader = null
            canvas.restoreToCount(save)
        }
    }
}

/**
 * 卡片背景 Drawable：**按目标控件尺寸中心裁切 + 圆角 + 可选蔓延**。
 *
 * 以前是把裁好比例的 png 直接 FILL 铺上去：卡片真实比例一变就拉伸/切歪。
 * 这里改成 BitmapShader + Matrix，运行时按控件宽高做 CENTER_CROP，
 * 所以管理器里那张图无论裁成什么比例都不会变形，卡片 A 的「裁剪比例」问题也就没了。
 *
 * @param radius 圆角半径（px），0 = 直角
 * @param spread 蔓延浓度 0-100（0 = 不蔓延）
 */
class RoundCardDrawable(
    private val bitmap: android.graphics.Bitmap,
    private val radius: Float,
    private val spread: Int = 0,
) : Drawable() {

    private val shader = android.graphics.BitmapShader(
        bitmap,
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP,
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val eraser = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()
    private val path = android.graphics.Path()
    private val matrix = android.graphics.Matrix()

    init {
        paint.shader = shader
    }

    /** 每次尺寸变化重算 CENTER_CROP 矩阵：短边填满、长边居中裁掉 */
    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        val vw = bounds.width().toFloat()
        val vh = bounds.height().toFloat()
        if (vw <= 0f || vh <= 0f || bitmap.width <= 0 || bitmap.height <= 0) return
        val scale = maxOf(vw / bitmap.width, vh / bitmap.height)
        val dx = (vw - bitmap.width * scale) / 2f
        val dy = (vh - bitmap.height * scale) / 2f
        matrix.reset()
        matrix.setScale(scale, scale)
        matrix.postTranslate(dx, dy)
        shader.setLocalMatrix(matrix)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
        val pct = spread.coerceIn(0, 100)

        if (pct <= 0) {
            drawCard(canvas)
            return
        }

        // 蔓延：先完整画进图层，再用径向 DST_OUT 把外圈擦透明
        val save = canvas.saveLayerAlpha(rect, 255)
        try {
            drawCard(canvas)
            eraser.reset()
            eraser.isAntiAlias = true
            eraser.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            eraser.shader = RadialGradient(
                rect.centerX(),
                rect.centerY(),
                maxOf(rect.width(), rect.height()) * 0.62f,
                intArrayOf(Color.TRANSPARENT, Color.BLACK),
                floatArrayOf((0.96f - pct / 100f * 0.58f).coerceIn(0.30f, 0.96f), 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(rect, eraser)
        } finally {
            eraser.shader = null
            canvas.restoreToCount(save)
        }
    }

    private fun drawCard(canvas: Canvas) {
        path.reset()
        if (radius > 0f) {
            path.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        } else {
            path.addRect(rect, android.graphics.Path.Direction.CW)
        }
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT

    override fun getOutline(outline: android.graphics.Outline) {
        val b = bounds
        if (b.isEmpty) return
        outline.setRoundRect(b, radius)
    }
}
