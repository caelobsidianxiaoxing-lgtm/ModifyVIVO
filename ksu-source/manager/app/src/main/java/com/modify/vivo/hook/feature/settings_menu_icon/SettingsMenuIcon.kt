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

    /** adapter 位置 → 原文（兜底：极端情况下按位置认行） */
    private val positionToOriginal = HashMap<Int, String>()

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
    }

    /** 按行定位：挂列表 adapter 的绑定回调，拿到每一行的整块 View */
    private fun installRowBindHooks(loader: ClassLoader) {
        runCatching {
            val adapterClass = XposedHelpers.findClass(
                "androidx.recyclerview.widget.RecyclerView\$Adapter",
                loader,
            )
            XposedBridge.hookAllMethods(
                adapterClass,
                "onBindViewHolder",
                object : XC_MethodHook() {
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
                },
            )
            log("已挂上列表行绑定 hook（按行定位）")
        }.onFailure { log("列表行绑定 hook 失败：$it") }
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
     * ③ 是为了极端情况兜底（配置来回改、反查表还没刷新）。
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
        val item = cfg.items[original] ?: return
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
        val key = "L|" + index + "|" + item.leftStamp + "|" + item.leftShape +
            "|" + icon.width + "x" + icon.height
        if (appliedKey[icon] == key && icon.drawable === appliedDrawable[icon]) return
        val source = MenuIconSource.image(icon.context, "left", index, item.leftStamp) ?: return
        val bitmap = shapedIcon(icon.width, icon.height, source, item.leftShape) ?: return
        remember(icon)
        val drawable = BitmapDrawable(icon.resources, bitmap).apply { gravity = Gravity.CENTER }
        icon.setImageDrawable(drawable)
        appliedKey[icon] = key
        appliedDrawable[icon] = drawable
        logOnce(
            "已替换左侧图标：" + original + " → " + icon.width + "x" + icon.height +
                "，形状=" + item.leftShape,
        )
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

    /** 右侧箭头：无 / 文字 / 图标 */
    private fun applyArrow(row: View, index: Int, original: String, item: MenuIconSource.Item) {
        if (arrowId == 0) return
        val arrow = Views.findById(row, arrowId) as? ImageView ?: return
        when (item.arrowMode) {
            MenuIconSource.MODE_TEXT -> {
                val text = item.arrowText
                if (text.isBlank()) {
                    restore(arrow)
                    return
                }
                if (arrow.height <= 0) return
                val key = "T|" + index + "|" + text + "|" + arrow.height
                if (appliedKey[arrow] == key && arrow.drawable === appliedDrawable[arrow]) return
                val rendered = renderText(arrow, text) ?: return
                remember(arrow)
                val drawable = BitmapDrawable(arrow.resources, rendered.first).apply { gravity = Gravity.CENTER }
                arrow.setImageDrawable(drawable)
                setWidth(arrow, rendered.second)
                appliedKey[arrow] = key
                appliedDrawable[arrow] = drawable
                logOnce("已替换右侧箭头（文字）：" + original + " → " + text)
            }

            MenuIconSource.MODE_ICON -> {
                if (item.arrowStamp <= 0L) {
                    restore(arrow)
                    return
                }
                if (arrow.width <= 0 || arrow.height <= 0) return
                val key = "I|" + index + "|" + item.arrowStamp + "|" + arrow.width + "x" + arrow.height
                if (appliedKey[arrow] == key && arrow.drawable === appliedDrawable[arrow]) return
                val source = MenuIconSource.image(arrow.context, "arrow", index, item.arrowStamp) ?: return
                // 箭头图标也自动裁剪（居中裁剪铺满）
                val bitmap = scaleTo(arrow.width, arrow.height, source, crop = true) ?: return
                remember(arrow)
                val drawable = BitmapDrawable(arrow.resources, bitmap).apply { gravity = Gravity.FILL }
                arrow.setImageDrawable(drawable)
                appliedKey[arrow] = key
                appliedDrawable[arrow] = drawable
                logOnce("已替换右侧箭头（图标）：" + original)
            }

            else -> restore(arrow)
        }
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

    /** 铺满裁剪（crop=true）/ 完整留边（crop=false） */
    private fun scaleTo(width: Int, height: Int, source: Bitmap, crop: Boolean): Bitmap? {
        if (width <= 0 || height <= 0 || source.isRecycled) return null
        return runCatching {
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val srcRect = if (crop) cropRect(source, width, height) else Rect(0, 0, source.width, source.height)
            val dstRect = if (crop) {
                RectF(0f, 0f, width.toFloat(), height.toFloat())
            } else {
                fitRect(source.width, source.height, width, height)
            }
            canvas.drawBitmap(source, srcRect, dstRect, paint)
            output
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

    private fun fitRect(sourceW: Int, sourceH: Int, targetW: Int, targetH: Int): RectF {
        if (sourceW <= 0 || sourceH <= 0) return RectF(0f, 0f, targetW.toFloat(), targetH.toFloat())
        val scale = minOf(targetW.toFloat() / sourceW, targetH.toFloat() / sourceH)
        val w = sourceW * scale
        val h = sourceH * scale
        val left = (targetW - w) / 2f
        val top = (targetH - h) / 2f
        return RectF(left, top, left + w, top + h)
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

        /** 圆角半径 = 短边 × 这个比例 */
        const val ROUND_RATIO = 0.26f
    }
}