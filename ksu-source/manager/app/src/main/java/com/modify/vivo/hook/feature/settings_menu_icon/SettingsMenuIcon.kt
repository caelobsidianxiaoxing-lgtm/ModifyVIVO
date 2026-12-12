package com.modify.vivo.hook.feature.settings_menu_icon

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.modify.vivo.hook.core.HookFeature
import com.modify.vivo.hook.core.Views
import com.modify.vivo.menuicon.MenuIconStore
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.json.JSONObject
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * 功能：设置一级菜单「左侧图标」+「右侧小箭头」自定义。
 *
 * 真机结构（实抓，每行都一样）：
 * ```
 * FrameLayout                         ← 一行
 * └ #vlist_content
 *   ├ ClickableSpanTextView android:id/title    188,56-…
 *   ├ ImageView app:id/arrow                    1199,53-1236,142   (37×89) ← 右箭头
 *   ├ ImageView #dropDownMenu (GONE)
 *   └ ImageView android:id/icon                 53,49-143,139      (90×90) ← 左图标
 * ```
 *
 * 按行定位：反射挂 `RecyclerView$Adapter.onBindViewHolder`，每绑一行拿到整块 View，
 * 在行内按 id 找左图标 / 右箭头替换；认是哪一行看行内标题文字（原文）。
 *
 * 箭头三态：无（还原系统）/ 文字（画成图贴上去，并把控件宽度撑开）/ 图标（自定义图）。
 */
class SettingsMenuIcon : HookFeature {

    private var config: MenuIconSource.Config? = null

    private var idsReady = false
    private var arrowId = 0
    private var dashboardId = 0

    private val originalDrawable = WeakHashMap<ImageView, Drawable?>()
    private val originalWidth = WeakHashMap<ImageView, Int>()
    private val appliedKey = WeakHashMap<ImageView, String>()
    private val appliedDrawable = WeakHashMap<ImageView, Drawable>()

    /** 改名后的新文字 → 原文（来自「基础一级菜单文字」的只读配置，用于反查行身份） */
    private var aliasToOriginal: Map<String, String> = emptyMap()

    /** 已经挂过的 adapter 实现类（避免重复 hook） */
    private val hookedAdapterClasses = HashSet<String>()

    /** adapter 位置 → 原文（兜底：极端情况下按位置认行） */
    private val positionToOriginal = HashMap<Int, String>()

    /** 箭头改字后该控件的目标宽度 */
    private val arrowTextWidth = WeakHashMap<ImageView, Int>()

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
                            val cfg = loadConfig(activity) ?: return@runCatching
                            if (!cfg.enabled) return@runCatching
                            decor.post { runCatching { applyVisibleRows(cfg, decor) } }
                            decor.postDelayed({ runCatching { applyVisibleRows(cfg, decor) } }, RETRY_DELAY_MS)
                        }
                    }
                },
            )
        }.onFailure { log("onResume 装载失败：$it") }

        installRowBindHooks(loader)

        // 守住式：列表/图标加载器之后如果再改这个控件的图，直接把参数换成我们的图
        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.ImageView",
                loader,
                "setImageDrawable",
                Drawable::class.java,
                imageHook,
            )
            // 系统内部还有两条不经过 setImageDrawable 的路径：
            //   setImageResource(int) → updateDrawable(...)
            // 只挂 setImageDrawable 会漏掉它们，表现就是"有时候图标被换回去了"
            XposedHelpers.findAndHookMethod(
                "android.widget.ImageView",
                loader,
                "updateDrawable",
                Drawable::class.java,
                imageHook,
            )
            XposedHelpers.findAndHookMethod(
                "android.widget.ImageView",
                loader,
                "setImageResource",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        runCatching {
                            val view = param.thisObject as? ImageView ?: return@runCatching
                            val drawable = wantedDrawable(view) ?: return@runCatching
                            if (view.drawable === drawable) return@runCatching
                            remember(view)
                            view.setImageDrawable(drawable)
                            arrowTextWidth[view]?.let { setWidth(view, it) }
                        }
                    }
                },
            )
        }.onFailure { log("图标守住 hook 装载失败：$it") }
    }

    /** 这个控件（已配置的行）应该显示成什么；不认识就返回 null */
    private fun wantedDrawable(view: ImageView): Drawable? {
        if (!idsReady) return null
        val cfg = config ?: return null
        if (!cfg.enabled) return null
        val isIcon = view.id == ICON_ID
        val isArrow = arrowId != 0 && view.id == arrowId
        if (!isIcon && !isArrow) return null
        val row = rowOf(view) ?: return null
        val title = (Views.findById(row, FRAMEWORK_TITLE_ID) as? TextView)?.text?.toString() ?: return null
        val original = resolveOriginal(title) ?: return null
        val item = cfg.items[original] ?: return null
        val index = MenuIconStore.HOME_ITEMS.indexOf(original)
        if (index < 0) return null
        if (isIcon) return leftDrawable(view, index, item)
        if (!MenuIconStore.hasArrow(original)) return null
        return when (item.arrowMode) {
            MenuIconSource.MODE_TEXT ->
                if (item.arrowText.isBlank()) null else arrowTextDrawable(view, index, item.arrowText)

            MenuIconSource.MODE_ICON -> arrowIconDrawable(view, index, item)
            else -> null
        }
    }

    /**
     * 守住图标：只要这个控件属于「已配置的那一行」，写进来的 drawable 一律换成我们的。
     *
     * 没有它的话，列表回收/图标异步加载会把我们贴的图盖掉 ——
     * 用户看到的就是"刷一下就没了，再刷又回来"。
     */
    private val imageHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                val view = param.thisObject as? ImageView ?: return@runCatching
                val drawable = wantedDrawable(view) ?: return@runCatching
                if (param.args.getOrNull(0) === drawable) return@runCatching
                remember(view)
                param.args[0] = drawable
                // 箭头改字/改大图标时，控件宽度要跟着目标宽度走
                arrowTextWidth[view]?.let { setWidth(view, it) }
            }
        }
    }

    /** 从这个控件往上找"行"：第一个包含行标题的祖先 */
    private fun rowOf(target: View): View? {
        var node: View? = target
        var depth = 0
        while (node != null && depth < MAX_ANCESTOR) {
            if (Views.findById(node, FRAMEWORK_TITLE_ID) != null) return node
            node = node.parent as? View
            depth++
        }
        return null
    }

    /**
     * 按行定位：hook `RecyclerView.setAdapter` → 等真实 adapter 出现 → 沿继承链挂**非抽象**的
     * `onBindViewHolder`。
     *
     * ⚠️ 直接挂 `RecyclerView$Adapter.onBindViewHolder` 会抛
     * `Cannot hook abstract methods`（基类是抽象方法），钩子压根装不上 ——
     * 表现就是"一切刷新就回原样"（真机踩过）。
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
                val cfg = config ?: return@runCatching
                if (!cfg.enabled || !idsReady) return@runCatching
                val holder = param.args.getOrNull(0) ?: return@runCatching
                val row = XposedHelpers.getObjectField(holder, "itemView") as? View
                    ?: return@runCatching
                val position = param.args.getOrNull(1) as? Int ?: -1
                applyRow(cfg, row, position)
            }
        }
    }

    // ---------------------------------------------------------------- 配置

    private fun loadConfig(context: Context): MenuIconSource.Config? {
        val cfg = MenuIconSource.config(context)
        if (cfg == null) {
            if (!missLogged) {
                missLogged = true
                log("读不到管理器配置（provider 没起或没装），先不处理")
            }
            return null
        }
        missLogged = false
        config = cfg
        // 每次都刷新「改名反查表」，这样先改名还是先改图标都不影响
        aliasToOriginal = loadAliases(context)
        if (!cfg.enabled) {
            if (!disabledLogged) {
                disabledLogged = true
                log("配置未启用（enabled=false）：先去「模块 → 一级菜单图标与箭头」点应用")
            }
            restoreAll()
            return cfg
        }
        disabledLogged = false
        appliedLogged = false
        log("配置就绪：" + cfg.items.size + " 个条目，改名反查 " + aliasToOriginal.size + " 条")
        return cfg
    }

    /**
     * 读「基础一级菜单文字」的改名表，做成 **新文字 → 原文** 的反查表。
     *
     * 这样两个功能没有先后顺序：即使行标题已经被改成新文字，
     * 也能反查出它是哪一行。对方 provider 不存在时（删掉那个功能）自动降级为空表。
     */
    private fun loadAliases(context: Context): Map<String, String> = runCatching {
        val uri = Uri.parse("content://com.modify.vivo.menutext/config")
        context.contentResolver.query(uri, arrayOf("enabled", "stamp", "json"), null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getInt(0) != 1) return@use emptyMap()
            val json = c.getString(2).orEmpty()
            if (json.isBlank()) return@use emptyMap()
            val home = runCatching { JSONObject(json).optJSONObject("home") }.getOrNull()
                ?: return@use emptyMap()
            val map = HashMap<String, String>()
            val keys = home.keys()
            while (keys.hasNext()) {
                val from = keys.next()
                val to = home.optString(from)
                if (from.isNotBlank() && to.isNotBlank() && to != from) map[to] = from
            }
            map
        }
    }.getOrNull() ?: emptyMap()

    /** 行标题 → 一级菜单原文（改名了也能认出来） */
    private fun resolveOriginal(title: String): String? {
        if (title.isBlank()) return null
        if (MenuIconStore.HOME_ITEMS.contains(title)) return title
        return aliasToOriginal[title]
    }

    // ---------------------------------------------------------------- 应用

    private fun applyVisibleRows(cfg: MenuIconSource.Config, decor: View) {
        if (dashboardId == 0) return
        val container = Views.findById(decor, dashboardId) as? ViewGroup ?: return
        for (i in 0 until container.childCount) {
            runCatching { applyRow(cfg, container.getChildAt(i), -1) }
        }
    }

    /**
     * 处理一行：[position] 是 adapter 位置（拿不到时传 -1）。
     *
     * 认行顺序：① 标题就是原文 → ② 标题是改名后的新文字（反查） → ③ 这个位置之前认过的行。
     * 没有配置的行也要走一遍，把（可能被列表复用的）旧图**还原**掉 —— 不然会把上一行的图标/箭头带过来。
     */
    private fun applyRow(cfg: MenuIconSource.Config, row: View, position: Int) {
        val titleView = Views.findById(row, FRAMEWORK_TITLE_ID) as? TextView ?: return
        val title = titleView.text?.toString().orEmpty()
        if (title.isBlank()) return
        val original = resolveOriginal(title)
            ?: (if (position >= 0) positionToOriginal[position] else null)
            ?: return
        val index = MenuIconStore.HOME_ITEMS.indexOf(original)
        if (index < 0) return
        if (position >= 0) positionToOriginal[position] = original
        val item = cfg.items[original] ?: EMPTY_ITEM
        applyLeftIcon(row, index, original, item)
        applyArrow(row, index, original, item)
    }

    /** 左侧图标：铺满裁剪 + 形状（方形 / 圆角 / 圆形） */
    private fun applyLeftIcon(row: View, index: Int, original: String, item: MenuIconSource.Item) {
        val icon = Views.findById(row, ICON_ID) as? ImageView ?: return
        if (item.leftStamp <= 0L) {
            restore(icon)
            return
        }
        if (icon.width <= 0 || icon.height <= 0) return
        val drawable = leftDrawable(icon, index, item)
        if (drawable == null) return
        if (icon.drawable === drawable) return
        remember(icon)
        icon.setImageDrawable(drawable)
        logOnce(
            "已替换左侧图标：" + original + " → " + icon.width + "x" + icon.height +
                "，形状=" + item.leftShape,
        )
    }

    /** 左图标 drawable（带缓存；同一把钥匙直接复用，避免反复生成位图） */
    private fun leftDrawable(view: ImageView, index: Int, item: MenuIconSource.Item): Drawable? {
        if (item.leftStamp <= 0L) return null
        if (view.width <= 0 || view.height <= 0) return null
        val key = "L|" + index + "|" + item.leftStamp + "|" + item.leftShape +
            "|" + view.width + "x" + view.height
        if (appliedKey[view] == key) {
            appliedDrawable[view]?.let { return it }
        }
        val source = MenuIconSource.image(view.context, "left", index, item.leftStamp) ?: return null
        val bitmap = shapedIcon(view.width, view.height, source, item.leftShape) ?: return null
        val drawable = BitmapDrawable(view.resources, bitmap).apply { gravity = Gravity.CENTER }
        appliedKey[view] = key
        appliedDrawable[view] = drawable
        return drawable
    }

    /**
     * 按控件真实像素生成：居中裁剪铺满 + 形状蒙版。
     *
     * 用 BitmapShader 直接「拿图填形状」，圆角/圆外天然透明，不依赖 PorterDuff 蒙版。
     */
    private fun shapedIcon(width: Int, height: Int, source: Bitmap, shape: String): Bitmap? {
        if (width <= 0 || height <= 0 || source.isRecycled) return null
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
            when (shape) {
                MenuIconSource.SHAPE_CIRCLE -> {
                    canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, paint)
                }

                MenuIconSource.SHAPE_ROUND -> {
                    val radius = minOf(width, height) * ROUND_RATIO
                    canvas.drawRoundRect(
                        RectF(0f, 0f, width.toFloat(), height.toFloat()),
                        radius,
                        radius,
                        paint,
                    )
                }

                else -> canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            output
        }.getOrNull()
    }

    /** 右侧箭头：无 / 文字 / 图标（飞行模式那行右侧是开关，直接跳过并还原） */
    private fun applyArrow(row: View, index: Int, original: String, item: MenuIconSource.Item) {
        if (arrowId == 0) return
        val arrow = Views.findById(row, arrowId) as? ImageView ?: return
        if (!MenuIconStore.hasArrow(original)) {
            restore(arrow)
            return
        }
        when (item.arrowMode) {
            MenuIconSource.MODE_TEXT -> {
                val text = item.arrowText
                if (text.isBlank()) {
                    restore(arrow)
                    return
                }
                if (arrow.height <= 0) return
                val drawable = arrowTextDrawable(arrow, index, text) ?: return
                if (arrow.drawable === drawable) return
                remember(arrow)
                arrow.setImageDrawable(drawable)
                arrowTextWidth[arrow]?.let { setWidth(arrow, it) }
                logOnce("已替换右侧箭头（文字）：" + original + " → " + text)
            }

            MenuIconSource.MODE_ICON -> {
                if (item.arrowStamp <= 0L) {
                    restore(arrow)
                    return
                }
                if (arrow.width <= 0 || arrow.height <= 0) return
                val drawable = arrowIconDrawable(arrow, index, item) ?: return
                if (arrow.drawable === drawable) {
                    arrowTextWidth[arrow]?.let { if (arrow.width != it) setWidth(arrow, it) }
                    return
                }
                remember(arrow)
                arrow.setImageDrawable(drawable)
                arrowTextWidth[arrow]?.let { setWidth(arrow, it) }
                logOnce(
                    "已替换右侧箭头（图标）：" + original + "，形状=" + item.arrowShape +
                        "，大小=" + item.arrowScale + "%",
                )
            }

            else -> restore(arrow)
        }
    }

    /** 箭头文字位图（缓存，避免每次绑定都重画） */
    private fun arrowTextDrawable(view: ImageView, index: Int, text: String): Drawable? {
        if (view.height <= 0) return null
        val key = "T|" + index + "|" + text + "|" + view.height
        if (appliedKey[view] == key) {
            appliedDrawable[view]?.let { return it }
        }
        val rendered = renderText(view, text) ?: return null
        val drawable = BitmapDrawable(view.resources, rendered.first).apply { gravity = Gravity.CENTER }
        appliedKey[view] = key
        appliedDrawable[view] = drawable
        arrowTextWidth[view] = rendered.second
        return drawable
    }

    /** 箭头图标 drawable（居中裁剪铺满 + 形状） */
    private fun arrowIconDrawable(
        view: ImageView,
        index: Int,
        item: MenuIconSource.Item,
    ): Drawable? {
        if (item.arrowStamp <= 0L) return null
        if (view.width <= 0 || view.height <= 0) return null
        // 大小按「行高 × 百分比」算出一个正方形，控件宽度跟着变（否则圆形会被 37px 的窄槽卡住）
        val side = (view.height * item.arrowScale / 100).coerceAtLeast(8)
        val key = "I|" + index + "|" + item.arrowStamp + "|" + item.arrowShape +
            "|" + item.arrowScale + "|" + side
        if (appliedKey[view] == key) {
            appliedDrawable[view]?.let { return it }
        }
        val source = MenuIconSource.image(view.context, "arrow", index, item.arrowStamp) ?: return null
        val bitmap = shapedIcon(side, side, source, item.arrowShape) ?: return null
        val drawable = BitmapDrawable(view.resources, bitmap).apply { gravity = Gravity.CENTER }
        appliedKey[view] = key
        appliedDrawable[view] = drawable
        arrowTextWidth[view] = side
        return drawable
    }

    // ---------------------------------------------------------------- 还原 / 记录

    private fun remember(view: ImageView) {
        if (!originalDrawable.containsKey(view)) originalDrawable[view] = view.drawable
        if (!originalWidth.containsKey(view)) originalWidth[view] = view.layoutParams?.width ?: 0
    }

    private fun restore(view: ImageView) {
        val key = appliedKey.remove(view)
        val drawable = appliedDrawable.remove(view)
        if (key == null && drawable == null) return
        runCatching {
            if (originalDrawable.containsKey(view)) view.setImageDrawable(originalDrawable[view])
            val width = originalWidth[view]
            if (width != null && width != 0) setWidth(view, width)
        }
    }

    private fun restoreAll() {
        if (appliedKey.isEmpty() && appliedDrawable.isEmpty()) return
        appliedKey.keys.toList().forEach { view -> runCatching { restore(view) } }
        appliedDrawable.keys.toList().forEach { view -> runCatching { restore(view) } }
        appliedKey.clear()
        appliedDrawable.clear()
        originalDrawable.clear()
        originalWidth.clear()
        MenuIconSource.invalidate()
        log("已恢复默认")
    }

    // ---------------------------------------------------------------- 位图

    private fun setWidth(view: View, width: Int) {
        val lp = view.layoutParams ?: return
        if (lp.width == width) return
        lp.width = width
        view.layoutParams = lp
    }

    /** 把文字画成位图：高度＝箭头控件高度，宽度按文字宽度算，返回（位图, 建议宽度） */
    private fun renderText(view: ImageView, text: String): Pair<Bitmap, Int>? {
        val height = view.height
        if (height <= 0) return null
        return runCatching {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = height * TEXT_SIZE_RATIO
                color = TEXT_COLOR
                textAlign = Paint.Align.CENTER
            }
            val textWidth = paint.measureText(text)
            val width = (textWidth + TEXT_PADDING * 2).toInt().coerceAtLeast(height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val fm = paint.fontMetrics
            val baseline = height / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(text, width / 2f, baseline, paint)
            bitmap to width
        }.getOrNull()
    }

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

    // ---------------------------------------------------------------- 杂项

    private fun ensureIds(context: Context) {
        if (idsReady) return
        runCatching {
            arrowId = Views.idOf(context, TARGET, ID_ARROW)
            dashboardId = Views.idOf(context, TARGET, ID_DASHBOARD)
            idsReady = arrowId != 0
            log("id 解析：arrow=" + arrowId + " dashboard=" + dashboardId)
        }.onFailure { log("解析 id 失败：$it") }
    }

    private fun logOnce(message: String) {
        if (appliedLogged) return
        appliedLogged = true
        log(message)
    }

    private fun log(message: String) {
        XposedBridge.log(TAG + message)
    }

    private companion object {
        const val TARGET = "com.android.settings"
        const val TAG = "[ModifyVIVO/menuicon] "

        const val ID_ARROW = "arrow"
        const val ID_DASHBOARD = "dashboard_container"

        /** 行标题、行左侧图标都用框架自带 id，不受混淆影响 */
        val FRAMEWORK_TITLE_ID = android.R.id.title
        val ICON_ID = android.R.id.icon

        const val TEXT_SIZE_RATIO = 0.5f
        const val TEXT_PADDING = 6f
        const val TEXT_COLOR = 0xFF8C8C8C.toInt()
        const val RETRY_DELAY_MS = 500L

        /** 沿继承链找 adapter 实现时最多往上找几层 */
        const val MAX_CLASS_DEPTH = 10

        /** 从图标/箭头往上找"行"时最多上几层 */
        const val MAX_ANCESTOR = 8

        /** 「这一行什么都没配」用的空配置：用来把被复用的旧图还原掉 */
        val EMPTY_ITEM = MenuIconSource.Item(
            arrowMode = MenuIconSource.MODE_NONE,
            arrowText = "",
            leftStamp = 0L,
            arrowStamp = 0L,
            leftShape = MenuIconSource.SHAPE_SQUARE,
            arrowShape = MenuIconSource.SHAPE_SQUARE,
            arrowScale = 100,
        )

        /** 圆角半径 = 短边 × 这个比例 */
        const val ROUND_RATIO = 0.26f
    }
}