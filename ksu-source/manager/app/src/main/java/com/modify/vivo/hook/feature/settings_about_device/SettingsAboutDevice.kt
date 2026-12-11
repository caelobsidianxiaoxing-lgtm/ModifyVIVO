package com.modify.vivo.hook.feature.settings_about_device

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewParent
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import com.modify.vivo.device.DeviceStore
import com.modify.vivo.hook.core.HookFeature
import com.modify.vivo.hook.core.Views
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap

/**
 * 功能：设置 → 关于手机（`OriginDeviceSettingsActivity`）排版自定义。
 *
 * 真机结构（dumpsys 实抓，iQOO 15 / OriginOS 7）：
 * ```
 * about_phone_device_info
 * ├ product_model                 iQOO 大标 + 型号
 * │ ├ product_model_img           ← 品牌大标（ImageView，可隐藏）
 * │ └ summary                     ← 型号文字（如 15）
 * ├ about_phone_device_info_layout
 * │ ├ ll_device_name / device_info_cpu / device_info_storage / device_info_ram
 * │ │   … 行内：#title 在右（小字名称）、#summary 在左（大字的值）
 * │ ├ device_info_storage_compress ← 带 #pop_window_view（问号）
 * │ └ device_info_chip / device_info_battery
 * └ about_phone_preferences
 *   └ version_info / status_info / legal_info / user_advisor_plan（标题 + 下方小字）
 * android_info_layout
 * └ ll_origin_system_info        ← 底部 Android 行
 *   ├ iv_origin_version           ← 左小图标
 *   ├ iv_origin_android_version   ← Android 字标
 *   └ summary                     ← 文字（如 17）
 * ```
 *
 * 只改内存里的 View：
 *  1. 文字：hook `TextView.setText` 的 before 阶段**替换参数**，系统之后自己回填也照样被替换；
 *  2. 图标：按控件真实像素生成位图（等比缩放 + 裁剪 / 留边）；
 *  3. 问号气泡：hook `PopupWindow` 的显示方法，取气泡内容里的 `#tips_text` 只改正文；
 *  4. 关闭功能时把记下来的原文/原图还回去。
 */
class SettingsAboutDevice : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null
    private var config: DeviceSource.Config? = null

    private var idsReady = false
    private var titleId = 0
    private var summaryId = 0
    private var ids: Map<String, Int> = emptyMap()
    private var idNames: Map<Int, String> = emptyMap()

    private val originalText = WeakHashMap<TextView, CharSequence?>()
    private val originalDrawable = WeakHashMap<ImageView, Drawable?>()
    private val originalBackground = WeakHashMap<ImageView, Drawable?>()
    private val originalForeground = WeakHashMap<ImageView, Drawable?>()
    private val appliedIconKey = WeakHashMap<ImageView, String>()
    private val appliedIconDrawable = WeakHashMap<ImageView, Drawable>()
    private val originalWordmarkVisibility = WeakHashMap<ImageView, Int>()

    private var brandHidden = false
    private var lastTipRow = ""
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
                            decor.postDelayed({
                                runCatching { applyAll(activity, decor) }
                                    .onFailure { log("补一次失败：" + it) }
                            }, REASSERT_DELAY_MS)
                        }
                    }
                },
            )
        }.onFailure { log("onResume 装载失败：$it") }

        // 文字：替换参数（不重设、不递归）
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

        // 记录点的是哪一行的问号（气泡显示时据此决定改哪段正文）
        runCatching {
            XposedHelpers.findAndHookMethod(
                "android.view.View",
                loader,
                "performClick",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        runCatching {
                            if (!idsReady) return@runCatching
                            val view = param.thisObject as? View ?: return@runCatching
                            if (idNames[view.id] != ID_POP_WINDOW) return@runCatching
                            val row = ancestorRowKey(view) ?: return@runCatching
                            lastTipRow = row
                        }
                    }
                },
            )
        }.onFailure { log("performClick 装载失败：$it") }

        // 问号气泡：PopupWindow 的几种显示方式
        val intType: Class<*> = Int::class.javaPrimitiveType ?: Int::class.java
        hookPopup(loader, "showAtLocation", View::class.java, intType, intType, intType)
        hookPopup(loader, "showAsDropDown", View::class.java)
        hookPopup(loader, "showAsDropDown", View::class.java, intType, intType)
        hookPopup(loader, "showAsDropDown", View::class.java, intType, intType, intType)
    }

    /** 统一注册 PopupWindow 的显示 hook（参数类型按方法重载给） */
    private fun hookPopup(loader: ClassLoader, name: String, vararg types: Class<*>) {
        runCatching {
            val args = ArrayList<Any>(types.size + 1)
            types.forEach { args.add(it) }
            args.add(popupHook)
            XposedHelpers.findAndHookMethod("android.widget.PopupWindow", loader, name, *args.toTypedArray())
        }.onFailure { log("气泡 hook 失败(" + name + "/" + types.size + ")：$it") }
    }

    private val textHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            runCatching {
                if (!idsReady) return@runCatching
                val cfg = config ?: return@runCatching
                if (!cfg.enabled) return@runCatching
                val textView = param.thisObject as? TextView ?: return@runCatching
                val target = targetOf(textView) ?: return@runCatching
                val desired = desiredText(cfg, target.key, target.isTitle) ?: return@runCatching
                val current = param.args.getOrNull(0) as? CharSequence
                if (current?.toString() == desired) return@runCatching
                if (!originalText.containsKey(textView)) originalText[textView] = current
                param.args[0] = desired
            }
        }
    }

    private val popupHook = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            runCatching {
                val popup = param.thisObject as? PopupWindow ?: return@runCatching
                applyTip(popup)
            }.onFailure { log("气泡处理失败：$it") }
        }
    }

    // ---------------------------------------------------------------- 应用

    private fun applyAll(activity: Activity, decor: View) {
        ensureIds(activity)
        val cfg = DeviceSource.config(activity)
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
                log("配置未启用（enabled=false）：先去「模块 → 关于本机信息」点应用")
            }
            restoreAll(decor)
            return
        }
        disabledLogged = false

        applyBrand(cfg, decor)
        applyTexts(cfg, decor)
        applyWordmark(cfg, decor)
        applyIcon(cfg, activity, decor)
    }

    /** 型号大标：隐藏 / 还原 */
    private fun applyBrand(cfg: DeviceSource.Config, decor: View) {
        val image = Views.findById(decor, idOf(ID_MODEL_IMG)) as? ImageView ?: return
        if (cfg.hideBrand) {
            if (image.visibility != View.GONE) {
                image.visibility = View.GONE
                brandHidden = true
                log("已隐藏型号前的品牌大标")
            }
        } else if (brandHidden && image.visibility != View.VISIBLE) {
            image.visibility = View.VISIBLE
            brandHidden = false
        }
    }

    /**
     * 底部 Android 行里的「Android 字标」：
     * 开＝把字标图隐藏（整行只留你填的文字），关＝还原本来的显示状态。
     * 文字没填就不隐藏，免得整行变成只剩一个图标。
     */
    private fun applyWordmark(cfg: DeviceSource.Config, decor: View) {
        val view = Views.findById(decor, idOf(ID_IV_ANDROID)) as? ImageView ?: return
        val original = originalWordmarkVisibility[view]
            ?: view.visibility.also { originalWordmarkVisibility[view] = it }
        val hide = cfg.replaceWordmark && cfg.androidText.isNotBlank()
        if (hide) {
            if (view.visibility != View.GONE) {
                view.visibility = View.GONE
                log("已隐藏 Android 字标图（改用自填文字）")
            }
        } else if (view.visibility != original) {
            view.visibility = original
        }
    }

    /** 文字：把能定位到的行都写一遍（之后由 setText hook 兜住系统的回填） */
    private fun applyTexts(cfg: DeviceSource.Config, decor: View) {
        setInContainer(decor, KEY_MODEL, false, cfg.modelText)
        setInContainer(decor, KEY_ANDROID, false, cfg.androidText)
        for (key in DeviceStore.ALL_ROW_KEYS) {
            val row = cfg.rows[key] ?: continue
            setInContainer(decor, key, false, row.summary)
            setInContainer(decor, key, true, row.title)
        }
    }

    /** 在某个容器里按 id 找 `#summary` / `#title` 并改字 */
    private fun setInContainer(decor: View, key: String, isTitle: Boolean, value: String) {
        if (value.isBlank()) return
        val containerId = idOf(key)
        if (containerId == 0) return
        val container = Views.findById(decor, containerId) ?: return
        val textView = Views.findById(container, if (isTitle) titleId else summaryId) as? TextView ?: return
        if (textView.text?.toString() == value) return
        if (!originalText.containsKey(textView)) originalText[textView] = textView.text
        textView.text = value
    }

    /** 底部 Android 行图标 */
    private fun applyIcon(cfg: DeviceSource.Config, activity: Activity, decor: View) {
        val lpparam = params ?: return
        val rowId = idOf(ID_ANDROID_ROW)
        if (rowId == 0) return
        val row = Views.findById(decor, rowId) ?: return

        if (!cfg.hasIcon) {
            restoreIcons()
            return
        }
        val source = DeviceSource.image(activity, lpparam, cfg.iconStamp) ?: return
        val view = Views.findById(row, idOf(ID_IV_VERSION)) as? ImageView ?: return
        if (view.width <= 0 || view.height <= 0) return
        // 钥匙里带上 stamp，换了「铺满/完整」或重新点应用都会重画
        val key = cfg.iconStamp.toString() + "|" + cfg.iconCrop + "|" + cfg.stamp
        if (appliedIconKey[view] == key && view.drawable === appliedIconDrawable[view]) return
        if (!originalDrawable.containsKey(view)) originalDrawable[view] = view.drawable
        coverUnderlay(view)
        val target = scaleTo(view.width, view.height, source, cfg.iconCrop) ?: return
        val drawable = BitmapDrawable(activity.resources, target).apply { gravity = Gravity.FILL }
        view.setImageDrawable(drawable)
        appliedIconKey[view] = key
        appliedIconDrawable[view] = drawable
        log(
            "已替换底部图标：" + view.width + "x" + view.height +
                "，模式=" + (if (cfg.iconCrop) "铺满裁剪" else "完整留边"),
        )
    }

    /**
     * 把图标控件自己带的底层图（background / foreground）收起来。
     *
     * 「完整留边」模式下我们的位图四周是透明的，如果这个控件底下还贴着一张
     * 系统自带的图标（比如那个安卓小人），就会从透明缝里露出来 —— 真机上踩过。
     */
    private fun coverUnderlay(view: ImageView) {
        runCatching {
            if (!originalBackground.containsKey(view)) {
                val background = view.background
                originalBackground[view] = background
                if (background != null) {
                    log("已收起图标底下的背景层：" + background.javaClass.simpleName)
                    view.background = null
                }
            }
            if (!originalForeground.containsKey(view)) {
                val foreground = view.foreground
                originalForeground[view] = foreground
                if (foreground != null) {
                    log("已收起图标底下的前景层：" + foreground.javaClass.simpleName)
                    view.foreground = null
                }
            }
        }.onFailure { log("收起底层图失败：$it") }
    }

    private fun restoreIcons() {
        if (appliedIconKey.isEmpty() && originalBackground.isEmpty() && originalForeground.isEmpty()) return
        val views = appliedIconKey.keys.toList()
        views.forEach { view ->
            runCatching {
                if (!originalDrawable.containsKey(view)) return@runCatching
                view.setImageDrawable(originalDrawable[view])
            }
        }
        originalBackground.forEach { (view, drawable) ->
            runCatching { view.background = drawable }
        }
        originalForeground.forEach { (view, drawable) ->
            runCatching { view.foreground = drawable }
        }
        originalBackground.clear()
        originalForeground.clear()
        appliedIconKey.clear()
        appliedIconDrawable.clear()
    }

    // ---------------------------------------------------------------- 问号气泡

    private fun applyTip(popup: PopupWindow) {
        val cfg = config ?: return
        if (!cfg.enabled) return
        val key = lastTipRow
        if (key.isEmpty()) return
        val text = when (key) {
            KEY_STORAGE_COMPRESS -> cfg.tipStorage
            KEY_RAM -> cfg.tipRam
            else -> ""
        }
        if (text.isBlank()) return
        val content = popup.contentView ?: return
        val textView = Views.findById(content, idOf(ID_TIPS_TEXT)) as? TextView ?: return
        if (textView.text?.toString() == text) return
        if (!originalText.containsKey(textView)) originalText[textView] = textView.text
        textView.text = text
        content.postDelayed({
            runCatching {
                if (textView.text?.toString() != text) textView.text = text
            }
        }, TIP_REASSERT_MS)
        log("已替换问号气泡正文（" + key + "）")
    }

    // ---------------------------------------------------------------- 定位工具

    private fun idOf(name: String): Int = ids[name] ?: 0

    private fun ensureIds(context: Context) {
        if (idsReady) return
        runCatching {
            val map = HashMap<String, Int>()
            val names = ArrayList<String>()
            names.add(ID_TITLE)
            names.add(ID_SUMMARY)
            names.add(ID_MODEL)
            names.add(ID_MODEL_IMG)
            names.add(ID_ANDROID_ROW)
            names.add(ID_IV_VERSION)
            names.add(ID_IV_ANDROID)
            names.add(ID_TIPS_TEXT)
            names.add(ID_POP_WINDOW)
            names.addAll(DeviceStore.ALL_ROW_KEYS)
            for (name in names) {
                val id = Views.idOf(context, TARGET, name)
                if (id != 0) map[name] = id
            }
            ids = map
            val nameById = HashMap<Int, String>()
            map.forEach { (name, id) -> nameById[id] = name }
            idNames = nameById
            titleId = map[ID_TITLE] ?: 0
            summaryId = map[ID_SUMMARY] ?: 0
            idsReady = map.isNotEmpty()
        }.onFailure { log("解析 id 失败：$it") }
    }

    private data class Target(val key: String, val isTitle: Boolean)

    /** 某个 TextView 属于哪个可改行（不在清单里就当没看见） */
    private fun targetOf(view: View): Target? {
        val viewId = view.id
        if (viewId == 0) return null
        val isTitle = when (viewId) {
            titleId -> true
            summaryId -> false
            else -> return null
        }
        val key = ancestorRowKey(view) ?: return null
        return Target(key, isTitle)
    }

    /** 向上找最近的「可改行」容器 id 名 */
    private fun ancestorRowKey(view: View): String? {
        var parent: ViewParent? = view.parent
        var depth = 0
        while (parent is View && depth < MAX_ANCESTOR) {
            val name = idNames[parent.id]
            if (name != null && isEditableKey(name)) return name
            parent = parent.parent
            depth++
        }
        return null
    }

    private fun isEditableKey(name: String): Boolean =
        name == KEY_MODEL || name == KEY_ANDROID || name in DeviceStore.ALL_ROW_KEYS

    private fun desiredText(cfg: DeviceSource.Config, key: String, isTitle: Boolean): String? {
        if (key == KEY_MODEL) {
            return if (isTitle) null else cfg.modelText.takeIf { it.isNotBlank() }
        }
        if (key == KEY_ANDROID) {
            return if (isTitle) null else cfg.androidText.takeIf { it.isNotBlank() }
        }
        val row = cfg.rows[key] ?: return null
        val text = if (isTitle) row.title else row.summary
        return text.takeIf { it.isNotBlank() }
    }

    // ---------------------------------------------------------------- 还原

    private fun restoreAll(decor: View) {
        if (originalText.isEmpty() && originalDrawable.isEmpty() &&
            originalWordmarkVisibility.isEmpty() && originalBackground.isEmpty() &&
            originalForeground.isEmpty() && !brandHidden
        ) {
            return
        }
        val previous = config
        config = null // 先关掉替换，免得还原时又被自己的 hook 改写
        originalText.forEach { (view, text) ->
            runCatching { view.text = text ?: "" }
        }
        originalDrawable.forEach { (view, drawable) ->
            runCatching { view.setImageDrawable(drawable) }
        }
        originalWordmarkVisibility.forEach { (view, visibility) ->
            runCatching { view.visibility = visibility }
        }
        originalBackground.forEach { (view, drawable) ->
            runCatching { view.background = drawable }
        }
        originalForeground.forEach { (view, drawable) ->
            runCatching { view.foreground = drawable }
        }
        runCatching {
            if (!brandHidden) return@runCatching
            val image = Views.findById(decor, idOf(ID_MODEL_IMG))
            if (image != null) image.visibility = View.VISIBLE
        }
        originalText.clear()
        originalDrawable.clear()
        originalBackground.clear()
        originalForeground.clear()
        originalWordmarkVisibility.clear()
        appliedIconKey.clear()
        appliedIconDrawable.clear()
        brandHidden = false
        if (previous != null) DeviceSource.invalidate()
        log("已恢复默认")
    }

    // ---------------------------------------------------------------- 位图

    /** 把原图按控件真实像素生成：铺满（居中裁剪）/ 完整（留透明边） */
    private fun scaleTo(width: Int, height: Int, source: Bitmap, crop: Boolean): Bitmap? {
        if (width <= 0 || height <= 0) return null
        if (source.isRecycled) return null
        val outW = width.coerceAtMost(DeviceStore.MAX_SIDE)
        val outH = height.coerceAtMost(DeviceStore.MAX_SIDE)
        return runCatching {
            val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val srcRect = if (crop) cropRect(source, outW, outH) else Rect(0, 0, source.width, source.height)
            val dstRect = if (crop) {
                RectF(0f, 0f, outW.toFloat(), outH.toFloat())
            } else {
                fitRect(source.width, source.height, outW, outH)
            }
            canvas.drawBitmap(source, srcRect, dstRect, paint)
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

    /** 完整显示：等比缩到框内居中，四周留透明 */
    private fun fitRect(sourceW: Int, sourceH: Int, targetW: Int, targetH: Int): RectF {
        if (sourceW <= 0 || sourceH <= 0) return RectF(0f, 0f, targetW.toFloat(), targetH.toFloat())
        val scale = minOf(targetW.toFloat() / sourceW, targetH.toFloat() / sourceH)
        val w = sourceW * scale
        val h = sourceH * scale
        val left = (targetW - w) / 2f
        val top = (targetH - h) / 2f
        return RectF(left, top, left + w, top + h)
    }

    private fun log(message: String) {
        XposedBridge.log(TAG + message)
    }

    private companion object {
        const val TARGET = "com.android.settings"
        const val TAG = "[ModifyVIVO/device] "

        const val ID_TITLE = "title"
        const val ID_SUMMARY = "summary"
        const val ID_MODEL = "product_model"
        const val ID_MODEL_IMG = "product_model_img"
        const val ID_ANDROID_ROW = "ll_origin_system_info"
        const val ID_IV_VERSION = "iv_origin_version"
        const val ID_IV_ANDROID = "iv_origin_android_version"
        const val ID_TIPS_TEXT = "tips_text"
        const val ID_POP_WINDOW = "pop_window_view"

        const val KEY_MODEL = "product_model"
        const val KEY_ANDROID = "ll_origin_system_info"
        const val KEY_STORAGE_COMPRESS = "device_info_storage_compress"
        const val KEY_RAM = "device_info_ram"

        const val MAX_ANCESTOR = 10
        const val REASSERT_DELAY_MS = 600L
        const val TIP_REASSERT_MS = 150L
    }
}