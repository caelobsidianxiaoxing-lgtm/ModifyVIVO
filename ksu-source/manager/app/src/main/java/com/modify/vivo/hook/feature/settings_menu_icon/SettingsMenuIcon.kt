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
import java.util.concurrent.ConcurrentHashMap

/**
 * 功能：设置一级菜单「左侧图标」+「右侧小箭头」自定义。
 *
 * 真机结构（实抓，每行都一样）：
 * ```
 * FrameLayout                          ← 一行
 * └ #vlist_content
 *   ├ ClickableSpanTextView android:id/title     ← 标题
 *   ├ ImageView app:id/arrow                     ← 右箭头（37×89）
 *   ├ ImageView #dropDownMenu (GONE)
 *   └ ImageView android:id/icon                  ← 左图标（90×90）
 * ```
 *
 * ==================== 三条硬规矩（来自 vPlus/HeaderIcon 的实战结论）====================
 * 1. **幂等**：每张图算一个「参数指纹」，指纹没变就**绝不**再碰 View。
 *    反复 apply 也不会 invalidate，所以上下滑、点进点出都不闪。
 * 2. **基准尺寸**：控件第一次量到的尺寸记进 `baseSizes`，目标尺寸 = 基准 × 百分比。
 *    ★ 绝不能拿"当前宽度"乘 —— 否则每帧再乘一遍，图标会越缩越小。
 * 3. **不动 layout**：不写 layoutParams / margin。图标要显示得比槽位大，就用
 *    `scaleType = CENTER`（超大图居中、不缩放）+ 把祖先链的 clipChildren/clipToPadding 关掉，
 *    这样既不会被裁、也不会把旁边的标题挤歪（用户反馈的"错位"就是这么来的）。
 *
 * 定位：hook `RecyclerView.setAdapter` → 沿 adapter 继承链挂**非抽象**的 `onBindViewHolder`；
 * 认行看行内标题文字（原文 → 改名反查表 → 位置记忆三级）。
 */
class SettingsMenuIcon : HookFeature {

    private var config: MenuIconSource.Config? = null

    private var idsReady = false
    private var arrowId = 0
    private var dashboardId = 0

    /**
     * 每个控件当前"被我们接管"的记录。
     *
     * ★ [rowKey] 是**行的原文**：列表会复用同一个 ImageView 去显示别的行，
     * 所以"原图"必须跟着行走 —— 行变了就重新抓这一行自己的原图。
     * 之前只按 View 记原图，结果底部行被还原成最上面那行的系统图标（真机踩过）。
     */
    private data class Applied(
        val rowKey: String,
        val originalDrawable: Drawable?,
        val originalScaleType: ImageView.ScaleType,
        val fingerprint: String,
        val ourDrawable: Drawable,
    )

    /** 控件 → 接管记录（含这一行的原图 / 原 scaleType / 指纹） */
    private val applied = WeakHashMap<ImageView, Applied>()

    /** 基准尺寸：只记第一次量到的值，后续都按它算百分比 */
    private val baseSizes = ConcurrentHashMap<String, Int>()

    /** 画好的图缓存：key 里带全部参数，参数一变 key 就变 */
    private val drawableCache = ConcurrentHashMap<String, Wanted>()

    /** 关裁剪的原值（恢复默认时还原） */
    private val originalClipChildren = WeakHashMap<View, Boolean>()
    private val originalClipToPadding = WeakHashMap<View, Boolean>()

    /** 改名后的新文字 → 原文（读功能四的只读配置，用于反查行身份） */
    private var aliasToOriginal: Map<String, String> = emptyMap()

    /** 已经挂过的 adapter 实现类 */
    private val hookedAdapterClasses = HashSet<String>()

    /** 绑定期标记：这期间不按标题认行（标题还是上一行的） */
    private var inBind = false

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

        // 守候：系统之后又改这个控件的图，就把参数换成我们的（三条路径都要挂）
        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.widget.ImageView",
                loader,
                "setImageDrawable",
                Drawable::class.java,
                imageHook,
            )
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
                            if (inBind) return@runCatching
                            val view = param.thisObject as? ImageView ?: return@runCatching
                            val wanted = wantedFor(view) ?: return@runCatching
                            if (view.drawable === wanted.drawable) return@runCatching
                            ensureRecord(view, wanted.rowKey)
                            prepare(view, wanted)
                            view.setImageDrawable(wanted.drawable)
                            markApplied(view, wanted, wanted.rowKey)
                        }
                    }
                },
            )
        }.onFailure { log("图标守候 hook 装载失败：$it") }
    }

    private val imageHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (inBind) {
                    // 绑定期间标题还不可信，交给 bindCallback 的 after 统一处理
                    return@runCatching
                }
                val view = param.thisObject as? ImageView ?: return@runCatching
                // 系统刚写进来的这张就是系统箭头 —— 还没记过就记下来（最可靠的时机）
                if (!systemArrowCaptured && arrowId != 0 && view.id == arrowId) {
                    (param.args.getOrNull(0) as? Drawable)?.let { incoming ->
                        systemArrowDrawable = incoming
                        systemArrowScaleType = view.scaleType
                        systemArrowCaptured = true
                        log("已记下系统箭头：" + incoming.javaClass.simpleName)
                    }
                }
                val wanted = wantedFor(view) ?: return@runCatching
                if (param.args.getOrNull(0) === wanted.drawable) return@runCatching
                ensureRecord(view, wanted.rowKey)
                prepare(view, wanted)
                param.args[0] = wanted.drawable
                markApplied(view, wanted, wanted.rowKey)
            }
        }
    }

    /**
     * 按行定位：hook `RecyclerView.setAdapter`，等真实 adapter 出现，再沿继承链挂
     * **非抽象**的 `onBindViewHolder`。
     *
     * ⚠️ 直接挂 `RecyclerView$Adapter.onBindViewHolder` 会抛
     * `Cannot hook abstract methods`（基类是抽象的），钩子装不上 → "一刷新就回原样"。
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
                            param.args.forEach { arg -> if (arg != null) hookAdapter(arg) }
                        }
                    }
                },
            )
            log("已挂上 setAdapter（按行定位入口）")
        }.onFailure { log("setAdapter hook 失败：$it") }
    }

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
                methods.forEach { method -> runCatching { XposedBridge.hookMethod(method, bindCallback) } }
                hookedAdapterClasses.add(clazz.name)
                log("已挂上列表行绑定：" + clazz.name + "（" + methods.size + " 个重载）")
                return
            }
            clazz = clazz.superclass
            depth++
        }
    }

    private val bindCallback = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            // 绑定期间这行的标题还是「上一行留下的旧标题」，
            // 这时候按标题判断会认错行（底部行套上顶部的图标）—— 所以绑定期一律不插手。
            inBind = true
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            runCatching {
                val cfg = config ?: return@runCatching
                if (!cfg.enabled || !idsReady) return@runCatching
                val holder = param.args.getOrNull(0) ?: return@runCatching
                val row = XposedHelpers.getObjectField(holder, "itemView") as? View ?: return@runCatching
                applyRow(cfg, row)
            }.also {
                inBind = false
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
        aliasToOriginal = loadAliases(context)
        if (!cfg.enabled) {
            if (!disabledLogged) {
                disabledLogged = true
                log("配置未启用（enabled=false）：先去「模块 → 一级菜单图标与箭头」点应用")
            }
            restoreAll()
            return cfg
        }
        if (disabledLogged) {
            // 刚被重新打开：缓存的图可能对不上，清掉重来
            drawableCache.clear()
            applied.clear()
        }
        disabledLogged = false
        appliedLogged = false
        log("配置就绪：" + cfg.items.size + " 个条目，改名反查 " + aliasToOriginal.size + " 条")
        return cfg
    }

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
            runCatching { applyRow(cfg, container.getChildAt(i)) }
        }
    }

    /**
     * 处理一行：只按**行内实际标题**认行（认不出就不动）。
     *
     * 不做「位置记忆」兜底 —— 一旦某次读到的标题是上一行残留的，
     * 记下来的位置映射就是错的，会把图标套到别的行上（真机踩过：最下面套了最上面的图标）。
     */
    private fun applyRow(cfg: MenuIconSource.Config, row: View) {
        val titleView = Views.findById(row, FRAMEWORK_TITLE_ID) as? TextView ?: return
        val title = titleView.text?.toString().orEmpty()
        if (title.isBlank()) return
        val original = resolveOriginal(title) ?: return
        val index = MenuIconStore.HOME_ITEMS.indexOf(original)
        if (index < 0) return
        // 第一次处理箭头之前，先把「系统箭头」记下来（只记一次，之后还原都用它）
        captureSystemArrow(row)
        val item = cfg.items[original] ?: EMPTY_ITEM

        (Views.findById(row, ICON_ID) as? ImageView)?.let { icon ->
            if (item.leftStamp <= 0L) {
                // 左图标每行都不一样：行对不上就不能还原（否则会把上一行的图写过来）
                restore(icon, original)
            } else {
                applyWanted(icon, buildLeft(icon, index, item, original), original)
            }
        }

        if (arrowId != 0) {
            (Views.findById(row, arrowId) as? ImageView)?.let { arrow ->
                if (!MenuIconStore.hasArrow(original)) {
                    // 箭头：各行的系统箭头是同一张图 → 统一还原成"抓到的系统箭头"，
                    // 不要用每一行各自记的原图（那会把被改过的图越传越广 = 乱飞）
                    resetArrow(arrow)
                    return@let
                }
                val wanted = when (item.arrowMode) {
                    MenuIconSource.MODE_TEXT -> buildArrowText(arrow, index, item, original)
                    MenuIconSource.MODE_ICON -> buildArrowIcon(arrow, index, item, original)
                    else -> null
                }
                applyWanted(arrow, wanted, original)
            }
        }
    }

    /**
     * 幂等套用：指纹一样、图也是同一张，就什么都不做（不 invalidate → 不闪）。
     */
    private fun applyWanted(view: ImageView, wanted: Wanted?, rowKey: String) {
        if (wanted == null) {
            if (arrowId != 0 && view.id == arrowId) resetArrow(view) else restore(view, rowKey)
            return
        }
        ensureRecord(view, rowKey)
        val record = applied[view]
        val same = record != null && record.rowKey == rowKey &&
            record.fingerprint == wanted.fingerprint && view.drawable === wanted.drawable
        if (!same) {
            prepare(view, wanted)
            if (view.drawable !== wanted.drawable) view.setImageDrawable(wanted.drawable)
            markApplied(view, wanted, rowKey)
            logOnce("已替换 " + wanted.role + "（" + rowKey + "）：" + wanted.fingerprint)
        } else if (wanted.centerScale) {
            // 系统可能把 scaleType 改回去，这里只补 scale，不碰 drawable
            centerScale(view)
        }
    }

    /**
     * 确保控件有一条「属于当前这一行」的记录。
     *
     * 行变了（列表复用）→ 把控件**现在的**图记成这一行的原图；
     * 这一步是"底部行被还原成最上面那行图标"那个 bug 的根治点。
     */
    private fun ensureRecord(view: ImageView, rowKey: String) {
        val old = applied[view]
        if (old != null && old.rowKey == rowKey) return
        applied[view] = Applied(
            rowKey = rowKey,
            originalDrawable = view.drawable,
            originalScaleType = view.scaleType,
            fingerprint = "",
            ourDrawable = view.drawable ?: return,
        )
    }

    private fun markApplied(view: ImageView, wanted: Wanted, rowKey: String) {
        val old = applied[view]
        applied[view] = Applied(
            rowKey = rowKey,
            originalDrawable = if (old != null && old.rowKey == rowKey) old.originalDrawable else null,
            originalScaleType = if (old != null && old.rowKey == rowKey) {
                old.originalScaleType
            } else {
                view.scaleType
            },
            fingerprint = wanted.fingerprint,
            ourDrawable = wanted.drawable,
        )
    }

    /** 大的图需要 CENTER（不缩放、可溢出）+ 关掉祖先裁剪，否则会被裁掉 */
    private fun prepare(view: ImageView, wanted: Wanted) {
        if (!wanted.centerScale) return
        centerScale(view)
        unclip(view)
    }

    // ---------------------------------------------------------------- 生成 drawable

    private data class Wanted(
        val drawable: Drawable,
        val centerScale: Boolean,
        val fingerprint: String,
        val role: String,
        val rowKey: String,
    )

    private fun buildLeft(view: ImageView, index: Int, item: MenuIconSource.Item, rowKey: String): Wanted? {
        if (item.leftStamp <= 0L) return null
        val w = baseSize(view, true)
        val h = baseSize(view, false)
        if (w <= 0 || h <= 0) return null
        val fingerprint = "L|" + index + "|" + item.leftStamp + "|" + item.leftShape + "|" + w + "x" + h
        drawableCache[fingerprint]?.let { return it }
        val source = MenuIconSource.image(view.context, "left", index, item.leftStamp) ?: return null
        val bitmap = shapedIcon(w, h, source, item.leftShape) ?: return null
        val drawn = BitmapDrawable(view.resources, bitmap).apply { gravity = Gravity.CENTER }
        val wanted = Wanted(drawn, centerScale = false, fingerprint = fingerprint, role = "左侧图标", rowKey = rowKey)
        drawableCache[fingerprint] = wanted
        return wanted
    }

    private fun buildArrowText(
        view: ImageView,
        index: Int,
        item: MenuIconSource.Item,
        rowKey: String,
    ): Wanted? {
        val text = item.arrowText
        if (text.isBlank()) return null
        val h = baseSize(view, false)
        if (h <= 0) return null
        val fingerprint = "T|" + index + "|" + text + "|" + h
        drawableCache[fingerprint]?.let { return it }
        val rendered = renderText(view, text, h) ?: return null
        val drawn = BitmapDrawable(view.resources, rendered).apply { gravity = Gravity.CENTER }
        val wanted = Wanted(
            drawn,
            centerScale = true,
            fingerprint = fingerprint,
            role = "右侧箭头（文字）",
            rowKey = rowKey,
        )
        drawableCache[fingerprint] = wanted
        return wanted
    }

    private fun buildArrowIcon(
        view: ImageView,
        index: Int,
        item: MenuIconSource.Item,
        rowKey: String,
    ): Wanted? {
        if (item.arrowStamp <= 0L) return null
        val baseH = baseSize(view, false)
        if (baseH <= 0) return null
        // 目标边长 = 基准高 × 百分比（基准只记一次，绝不拿当前值反复乘）
        val side = (baseH * item.arrowScale / 100).coerceAtLeast(8)
        val fingerprint = "I|" + index + "|" + item.arrowStamp + "|" + item.arrowShape +
            "|" + item.arrowScale + "|" + side
        drawableCache[fingerprint]?.let { return it }
        val source = MenuIconSource.image(view.context, "arrow", index, item.arrowStamp) ?: return null
        val bitmap = shapedIcon(side, side, source, item.arrowShape) ?: return null
        val drawn = BitmapDrawable(view.resources, bitmap).apply { gravity = Gravity.CENTER }
        val wanted = Wanted(
            drawn,
            centerScale = true,
            fingerprint = fingerprint,
            role = "右侧箭头（图标）",
            rowKey = rowKey,
        )
        drawableCache[fingerprint] = wanted
        return wanted
    }

    /** 这个控件（已配置的行）该显示什么；不认识就返回 null */
    private fun wantedFor(view: ImageView): Wanted? {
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
        if (isIcon) return buildLeft(view, index, item, original)
        if (!MenuIconStore.hasArrow(original)) return null
        return when (item.arrowMode) {
            MenuIconSource.MODE_TEXT -> buildArrowText(view, index, item, original)
            MenuIconSource.MODE_ICON -> buildArrowIcon(view, index, item, original)
            else -> null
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

    // ---------------------------------------------------------------- 位图

    /** 基准尺寸：第一次量到就记住，之后永远用它 */
    private fun baseSize(view: ImageView, width: Boolean): Int {
        val key = (if (width) "w#" else "h#") + System.identityHashCode(view)
        baseSizes[key]?.let { if (it > 0) return it }
        val measured = if (width) view.width else view.height
        val fromLp = view.layoutParams?.let { if (width) it.width else it.height } ?: 0
        val value = if (measured > 0) measured else fromLp
        if (value > 0) baseSizes[key] = value
        return value
    }

    /** 用 CENTER：大图原样居中、不被缩小；配合关裁剪就不会被切掉（原 scaleType 记在 Applied 里） */
    private fun centerScale(view: ImageView) {
        if (view.scaleType != ImageView.ScaleType.CENTER) view.scaleType = ImageView.ScaleType.CENTER
    }

    /** 一路向上关掉裁剪（裁剪可能发生在任意一层祖先） */
    private fun unclip(view: View) {
        var up: View? = view
        var level = 0
        while (up != null && level < MAX_UNCLIP) {
            val group = up as? ViewGroup
            if (group != null) {
                if (group.clipChildren) {
                    if (!originalClipChildren.containsKey(group)) {
                        originalClipChildren[group] = group.clipChildren
                        originalClipToPadding[group] = group.clipToPadding
                    }
                    group.clipChildren = false
                    group.clipToPadding = false
                }
            }
            up = up.parent as? View
            level++
        }
    }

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
                MenuIconSource.SHAPE_CIRCLE ->
                    canvas.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, paint)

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

    private fun renderText(view: ImageView, text: String, height: Int): Bitmap? {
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
            bitmap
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

    // ---------------------------------------------------------------- 还原 / 记录

    /**
     * 只还原「这一行自己的」原图。
     *
     * ★ 行不对（控件被列表复用去显示别的行）就**什么都不做**、只丢掉记录 ——
     * 否则会把上一行的原图写到别的行上（真机踩过：底部行冒出最上面那行的系统图标）。
     */
    private fun restore(view: ImageView, rowKey: String) {
        val record = applied[view] ?: return
        applied.remove(view)
        if (record.rowKey != rowKey) return
        runCatching {
            if (view.drawable !== record.originalDrawable) view.setImageDrawable(record.originalDrawable)
            view.scaleType = record.originalScaleType
        }
    }

    // ---------------------------------------------------------------- 系统箭头（只记一次）

    private var systemArrowDrawable: Drawable? = null
    private var systemArrowScaleType: ImageView.ScaleType? = null
    private var systemArrowCaptured = false

    /**
     * 记下「系统箭头」长什么样。
     *
     * ★ 只记一次：各行的右侧箭头本来就是同一张系统图。
     * 如果按每一行分别记原图，列表复用时很容易把"已经被我们改过的那张"当成原图，
     * 于是越还原越乱（真机现象：右侧图标乱飞）。
     */
    private fun captureSystemArrow(row: View) {
        if (systemArrowCaptured || arrowId == 0) return
        val arrow = Views.findById(row, arrowId) as? ImageView ?: return
        if (applied.containsKey(arrow)) return
        val drawable = arrow.drawable ?: return
        systemArrowDrawable = drawable
        systemArrowScaleType = arrow.scaleType
        systemArrowCaptured = true
        log("已记下系统箭头：" + drawable.javaClass.simpleName)
    }

    /** 把箭头还原成系统箭头（不依赖某一行记下的原图） */
    private fun resetArrow(view: ImageView) {
        applied.remove(view)
        val system = systemArrowDrawable ?: return
        runCatching {
            if (view.drawable !== system) view.setImageDrawable(system)
            systemArrowScaleType?.let { if (view.scaleType != it) view.scaleType = it }
        }
    }

    private fun restoreAll() {
        if (applied.isEmpty()) return
        applied.keys.toList().forEach { view ->
            if (arrowId != 0 && view.id == arrowId) {
                runCatching { resetArrow(view) }
                return@forEach
            }
            val record = applied[view] ?: return@forEach
            runCatching {
                if (view.drawable !== record.originalDrawable) view.setImageDrawable(record.originalDrawable)
                view.scaleType = record.originalScaleType
            }
        }
        applied.clear()
        systemArrowCaptured = false
        originalClipChildren.forEach { (group, value) ->
            runCatching { if (group is ViewGroup) group.clipChildren = value }
        }
        originalClipToPadding.forEach { (group, value) ->
            runCatching { if (group is ViewGroup) group.clipToPadding = value }
        }
        originalClipChildren.clear()
        originalClipToPadding.clear()
        baseSizes.clear()
        drawableCache.clear()
        MenuIconSource.invalidate()
        log("已恢复默认")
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
        const val MAX_ANCESTOR = 8
        const val MAX_CLASS_DEPTH = 10

        /** 关裁剪最多向上几层 */
        const val MAX_UNCLIP = 12

        /** 圆角半径 = 短边 × 这个比例 */
        const val ROUND_RATIO = 0.26f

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
    }
}