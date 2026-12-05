package com.modify.vivo.mod.engine

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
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
                // 页面自己重设背景之后，重新包一层透明度
                // （不重新包的话，滚一下列表透明度就「自己恢复」了）
                Guard.protect { AlphaKit.apply(view) }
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
                Guard.protect { AlphaKit.apply(view) }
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
        val id = cardAlias(rawId) ?: rawId
        val module = matchedModule(rawId) ?: return
        // 卡片专用素材不要回退到 bg.png，否则卡片会被整窗背景覆盖
        val file = if (module == "system_card") {
            AssetLocator.find(module, id)
        } else {
            findBgAsset(module, id)
        } ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        BUSY.set(true)
        try {
            val d = BitmapDrawable(view.resources, bitmap)
            d.setGravity(android.view.Gravity.FILL)
            view.background = d
        } finally {
            BUSY.set(false)
        }
        // 这是我们自己贴的素材：登记下来，不要再被点击框透明度压成半透明
        AlphaKit.markOurs(view)
    }

    private fun replaceByResourceName(view: View, resId: Int) {
        val fullName = ViewKit.resName(view, resId) ?: return
        val key = fullName.substringAfterLast('/')
        val module = matchedModule(key) ?: return
        val file = findBgAsset(module, key) ?: return
        val bitmap = ModImages.load(file) ?: return
        if (bitmap.width <= 1 || bitmap.height <= 1) return
        BUSY.set(true)
        try {
            val d = BitmapDrawable(view.resources, bitmap)
            d.setGravity(android.view.Gravity.FILL)
            view.background = d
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

    /** 头像：只换账号区，避免联系人/其他头像被乱换 */
    private fun replaceAvatar(iv: ImageView) {
        if (Engine.packageName != "com.android.settings") return
        if (!inAccountArea(iv)) return
        val id = ViewKit.idName(iv)?.lowercase() ?: return
        if (AVATAR_KEYS.none { id.contains(it) }) return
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
            iv.setImageDrawable(BitmapDrawable(iv.resources, bitmap))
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
