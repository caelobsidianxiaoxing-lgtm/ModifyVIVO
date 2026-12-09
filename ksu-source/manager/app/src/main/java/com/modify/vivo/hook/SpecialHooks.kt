package com.modify.vivo.hook

import android.app.Activity
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.util.Collections
import java.util.WeakHashMap

/**
 * 各个系统应用的特殊处理。
 * 全部是「有配置就干，没配置不动」，任何异常只 log。
 */
object SpecialHooks {

    private val DIALER_PKGS = setOf("com.android.phone", "com.vivo.dialer", "com.android.dialer")
    private val FINGERPRINT_PKGS = setOf("com.vivo.fingerprintui", "com.vivo.fingerprintservice")

    fun install(pkg: String, cl: ClassLoader) {
        runCatching {
            when {
                pkg == "com.vivo.card" -> installCard(pkg)
                pkg == "com.vivo.recents" -> installRecents(cl)
                pkg in DIALER_PKGS -> installDialpad(pkg)
                pkg in FINGERPRINT_PKGS -> installFingerprint(pkg)
                pkg == "com.bbk.updater" -> installUpdater(pkg)
                pkg == "com.bbk.launcher2" -> XposedBridge.log("${Engine.TAG} launcher 注入，搜索坞待实现")
            }
        }.onFailure { XposedBridge.log("${Engine.TAG} $pkg 特殊 hook 失败：$it") }
    }

    fun onActivityReady(act: Activity, decor: View) {
        runCatching {
            val pkg = act.packageName
            when {
                pkg == "com.vivo.card" -> applyCardPanel(decor)
                pkg in DIALER_PKGS -> applyDialpad(decor)
                pkg in FINGERPRINT_PKGS -> applyFingerprint(decor)
                pkg == "com.vivo.recents" -> applyRecents(decor)
                pkg == "com.bbk.updater" -> applyUpdater(decor)
                pkg == "com.android.settings" -> applySystemCard(decor)
            }
        }.onFailure { XposedBridge.log("${Engine.TAG} onActivityReady 失败：$it") }
    }

    // ------------------------------------------------------------ 超级卡包（com.vivo.card）

    /**
     * 卡包面板有时候是 WindowManager 悬浮窗而不是 Activity，
     * 所以除了 Activity，还拦 WindowManagerGlobal.addView。
     */
    private fun installCard(pkg: String) {
        runCatching {
            val wmg = XposedHelpers.findClass("android.view.WindowManagerGlobal", null)
            XposedBridge.hookAllMethods(wmg, "addView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (Cfg.paused) return
                    val view = param.args.getOrNull(0) as? View ?: return
                    view.postDelayed({
                        runCatching { applyCardPanel(view) }
                        runCatching { applyCardRootFallback(view) }
                    }, 300)
                }
            })
        }
    }

    /** 面板背景：按 id 命中（rel_bg / card_container / frm_card …） */
    private fun applyCardPanel(root: View) {
        val bmp = Cfg.background("super_card", Engine.darkModeOf(root)) ?: return
        val targets = findAllByIds(root, Ids.CARD_PANEL)
        targets.forEach { v ->
            val name = Engine.idName(v)
            if (name != null && name in Ids.CARD_EXCLUDE) return@forEach
            runCatching {
                v.background = RoundCardDrawable(bmp)
            }
        }
        // 支付卡 / 相机卡 / 记忆卡的卡面
        Cfg.bitmap("super_card", "bg_paycard.png")?.let { pay ->
            findAllByIds(root, Ids.CARD_IMAGES).forEach { v ->
                if (v is ImageView) runCatching { v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, pay)) }
            }
        }
        Cfg.bitmap("super_card", "bg_camera_card.png")?.let { cam ->
            findAllByIds(root, Ids.CAMERA_CARD).forEach { v ->
                if (v is ImageView) runCatching { v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, cam)) }
                else runCatching { v.background = RoundCardDrawable(cam) }
            }
        }
        Cfg.bitmap("super_card", "bg_memory_card.png")?.let { mem ->
            findAllByIds(root, Ids.CAMERA_CARD + Ids.CARD_ROUND_CONTAINERS).forEach { v ->
                if (v is ImageView) runCatching { v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, mem)) }
            }
        }
    }

    /** 结构兜底：悬浮窗根节点（parent == null）够大就直接当面板 */
    private fun applyCardRootFallback(view: View) {
        if (view.parent != null) return
        val bmp = Cfg.background("super_card", Engine.darkModeOf(view)) ?: return
        val dm = view.resources.displayMetrics
        if (view.width >= dm.widthPixels * 0.55f && view.height >= dm.heightPixels * 0.45f) {
            runCatching { view.background = RoundCardDrawable(bmp) }
        }
    }

    // ------------------------------------------------------------ 关于手机顶部卡片 A

    private fun applySystemCard(root: View) {
        val bmpA = Cfg.bitmap("system_card", "card_a.png")
        val spread = Cfg.int("system_card", "spread.txt", 0).coerceIn(0, 100)

        // origin_logo_image = 被替换的那张图；vv_origin_ocean_card_view = 卡片本体（蔓延基准）
        val imageView = findByIds(root, Ids.CARD_IMAGE)
        val anchorView = findByIds(root, Ids.CARD_SPREAD_ANCHOR)

        val imageTarget = imageView ?: anchorView
        if (imageTarget != null) {
            if (bmpA != null) {
                applyCardImage(imageTarget, bmpA)
            } else {
                cardImageApplied.remove(imageTarget)
            }
        }

        val spreadAnchor = anchorView ?: imageView
        if (spreadAnchor != null) {
            if (bmpA != null) {
                applyCardSpread(spreadAnchor, bmpA, spread)
            } else {
                clearCardSpread(spreadAnchor)
            }
        }

        Cfg.bitmap("system_card", "card_b.png")?.let { bmpB ->
            findAllByIds(root, Ids.SYSTEM_CARD_B).forEach { v ->
                runCatching {
                    if (v is ImageView) {
                        v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, bmpB))
                    } else {
                        v.background = RoundCardDrawable(bmpB)
                    }
                }
            }
        }
        // 隐藏品牌标识：开关在管理器的「关于本机信息」页（device_info 模块）
        if (Cfg.exists("device_info", "hide_logo.on")) {
            findAllByIds(root, Ids.DEVICE_BRAND_LOGO).forEach { it.visibility = View.GONE }
        }
    }

    // ------------------------------------------------------------ 卡片 A：替换 + 蔓延

    private data class CardImageState(val bitmap: Bitmap, val drawable: RoundCardDrawable)

    private val cardImageApplied = Collections.synchronizedMap(WeakHashMap<View, CardImageState>())

    /** 第一步：卡片本体换图（圆角由 Drawable 自己画，缩放交给 FIT_XY + Drawable 内部 CENTER_CROP） */
    private fun applyCardImage(card: View, bmp: Bitmap) {
        val density = card.resources.displayMetrics.density
        val radiusPx = CARD_CORNER_DP * density
        val cached = cardImageApplied[card]
        val current = if (card is ImageView) card.drawable else card.background
        // 图没换、而且宿主没把我们设的 drawable 顶掉 → 什么都不用做
        if (cached != null && cached.bitmap === bmp && current === cached.drawable) return
        runCatching {
            val drawable = RoundCardDrawable(bmp, radiusPx)
            if (card is ImageView) {
                card.setImageDrawable(drawable)
                card.scaleType = ImageView.ScaleType.FIT_XY
            } else {
                card.background = drawable
            }
            cardImageApplied[card] = CardImageState(bmp, drawable)
        }.onFailure { XposedBridge.log("${Engine.TAG} 卡片 A 换图失败：$it") }
    }

    private data class SpreadState(val host: View, val key: String, val drawable: EdgeSpreadDrawable)

    private val spreadByCard = Collections.synchronizedMap(WeakHashMap<View, SpreadState>())

    /**
     * 第二步：向外蔓延。
     *
     * Drawable 画不出自己的 bounds 之外，所以往外找一层「够大的祖先容器」，
     * 把它的背景设成 [EdgeSpreadDrawable]，只在卡片圆角以外画模糊后的边缘色。
     * spread.txt 0-100 映射到向外 0-44dp。
     */
    private fun applyCardSpread(card: View, bmp: Bitmap, pct: Int) {
        if (pct <= 0) {
            clearCardSpread(card)
            return
        }
        val density = card.resources.displayMetrics.density
        val spreadPx = MAX_SPREAD_DP * density * (pct / 100f)
        val radiusPx = CARD_CORNER_DP * density
        if (card.width <= 0 || card.height <= 0) return

        var fallback: View? = null
        val root = card.rootView
        var cur: View? = card.parent as? View
        while (cur != null) {
            val h: View = cur
            val bigEnough = h.width >= card.width + spreadPx * 2 &&
                h.height >= card.height + spreadPx * 2
            // 绝不占用根 View（decor）的背景：那是窗口壁纸，占掉整页就黑了
            val usable = bigEnough && h !== root && h.background !is WindowBgDrawable
            if (usable) {
                if (!AlphaKit.shouldSkipContainer(h) && h.javaClass.simpleName != "FrameLayout") {
                    fallback = h
                    break
                }
                if (fallback == null) fallback = h
            }
            cur = h.parent as? View
        }
        val chosen: View = fallback ?: run {
            XposedBridge.log("${Engine.TAG} 卡片 A 蔓延：外面没有足够大的容器，这次跳过")
            return
        }

        val key = "${System.identityHashCode(bmp)}|${spreadPx.toInt()}|$pct"
        val old = spreadByCard[card]
        if (old != null && old.host === chosen && old.key == key && chosen.background === old.drawable) {
            chosen.invalidate()
            return
        }
        clearCardSpread(card)
        runCatching {
            val drawable = EdgeSpreadDrawable(chosen, card, bmp, spreadPx, radiusPx, pct)
            chosen.background = drawable
            chosen.invalidate()
            spreadByCard[card] = SpreadState(chosen, key, drawable)
        }.onFailure { XposedBridge.log("${Engine.TAG} 卡片 A 蔓延失败：$it") }
    }

    private fun clearCardSpread(card: View) {
        val state = spreadByCard.remove(card) ?: return
        runCatching {
            if (state.host.background === state.drawable) {
                state.host.background = null
            }
            state.host.invalidate()
        }
    }

    private const val CARD_CORNER_DP = 28f
    private const val MAX_SPREAD_DP = 44f

    // ------------------------------------------------------------ 拨号

    private fun installDialpad(pkg: String) = Unit

    private fun applyDialpad(root: View) {
        val keypad = Cfg.bitmap("dialpad", "keypad.png")
        val bottom = Cfg.bitmap("dialpad", "bottom.png")
        if (keypad != null) {
            findAllByIds(root, Ids.DIALPAD_KEYPAD).forEach { v ->
                runCatching {
                    if (v is ImageView) {
                        v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, keypad))
                    } else {
                        v.background = android.graphics.drawable.BitmapDrawable(v.resources, keypad)
                    }
                }
            }
        }
        if (bottom != null) {
            findAllByIds(root, Ids.DIALPAD_BOTTOM).forEach { v ->
                runCatching {
                    if (v is ImageView) {
                        v.setImageDrawable(android.graphics.drawable.BitmapDrawable(v.resources, bottom))
                    } else {
                        v.background = android.graphics.drawable.BitmapDrawable(v.resources, bottom)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ 指纹 / 支付弹窗

    private fun installFingerprint(pkg: String) = Unit

    private fun applyFingerprint(root: View) {
        val bmp = Cfg.background("fingerprint", Engine.darkModeOf(root)) ?: return
        val radiusDp = Cfg.int("fingerprint", "radius.txt", 0)
        val targets = findAllByIds(root, Ids.FINGERPRINT_ROOT).ifEmpty {
            listOfNotNull((root as? ViewGroup)?.getChildAt(0))
        }
        val radiusPx = radiusDp * root.resources.displayMetrics.density
        targets.forEach { v ->
            runCatching {
                v.background = RoundCardDrawable(bmp, radiusPx)
                if (radiusPx > 0f) {
                    v.outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                        }
                    }
                    v.clipToOutline = true
                }
            }
        }
    }

    // ------------------------------------------------------------ 后台任务卡片（多任务）

    private fun installRecents(cl: ClassLoader) {
        val cornerDp = Cfg.int("recents", "corner_dp.txt", 0)
        if (cornerDp <= 0) return
        runCatching {
            val clazz = XposedHelpers.findClass(Ids.RECENTS_CORNER_CLASS, cl)
            XposedHelpers.findAndHookMethod(clazz, Ids.RECENTS_CORNER_METHOD, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    param.result = cornerDp * Resources.getSystem().displayMetrics.density
                }
            })
        }
    }

    private fun applyRecents(root: View) {
        val hideName = Cfg.exists("recents", "hide_app_name.on")
        val hideLock = Cfg.exists("recents", "hide_lock.on")
        val hideClear = Cfg.exists("recents", "hide_clear.on")
        val headerClick = Cfg.exists("recents", "header_click.on")

        walkClasses(root, 0) { v, cls ->
            if (hideName && cls in Ids.RECENTS_APP_NAME_CLASSES) v.visibility = View.INVISIBLE
            if (hideLock && cls in Ids.RECENTS_LOCK_CLASSES) v.visibility = View.GONE
            if (headerClick && cls.endsWith("TaskHeaderView")) {
                runCatching { v.isClickable = false }
            }
        }

        if (hideClear) {
            Ids.RECENTS_CLEAR_FIELDS.forEach { field ->
                runCatching {
                    // com.vivo.recents.RecentsActivity 里挂着「清除全部」的容器
                    val clazz = XposedHelpers.findClass("com.vivo.recents.RecentsActivity", null)
                    val target = XposedHelpers.getObjectField(root.context, field) as? View
                        ?: XposedHelpers.getObjectField(clazz, field) as? View
                    target?.visibility = View.GONE
                }
            }
        }
    }

    private fun walkClasses(v: View, depth: Int, block: (View, String) -> Unit) {
        if (depth > 24) return
        block(v, v.javaClass.name)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walkClasses(v.getChildAt(i), depth + 1, block)
        }
    }

    // ------------------------------------------------------------ 系统升级器

    private fun installUpdater(pkg: String) = Unit

    /** 没有新版本可用：把「发现新版本 / 检测到新版本」这类文案换成「已是最新版本」 */
    private fun applyUpdater(root: View) {
        if (!Cfg.exists("update_fake", "on")) return
        val fake = "已是最新版本"
        walkTextView(root, 0) { tv ->
            val text = tv.text?.toString().orEmpty()
            if (text.contains("发现新版本") || text.contains("检测到新版本") ||
                text.contains("有新版本") || text.contains("新版本可用")
            ) {
                runCatching { tv.text = fake }
            }
        }
    }

    private fun walkTextView(v: View, depth: Int, block: (TextView) -> Unit) {
        if (depth > 24) return
        if (v is TextView) block(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walkTextView(v.getChildAt(i), depth + 1, block)
        }
    }
}
