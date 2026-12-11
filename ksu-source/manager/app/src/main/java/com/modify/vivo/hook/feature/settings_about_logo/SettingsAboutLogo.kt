package com.modify.vivo.hook.feature.settings_about_logo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.modify.vivo.hook.core.HookFeature
import com.modify.vivo.hook.core.Views
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.WeakHashMap

/**
 * 功能：设置 → 关于手机 → 顶部「系统版本」图片替换 + 卡片颜色蔓延（取自替换后的那张图）。
 *
 * 真机结构：
 *   FrameLayout #vv_origin_ocean_card_view            0,0-1440,1004   卡片
 *     VideoView   #origin_logo_video                  GONE
 *     ImageView   #origin_logo_image_bg               -6,0-1447,1004   卡片背景 ← 蔓延图放这里
 *     VGridFrameLayout #origin_logo_image_grid_layout 0,0-1440,831
 *       ImageView #origin_logo_image                  90,0-1350,831    真正的图片 ← 换这张
 *
 * 两个 ImageView 的 scaleType 都是 CENTER_INSIDE（只缩不放），
 * 所以位图必须**按控件真实像素尺寸**生成，否则会显示成一小块。
 */
class SettingsAboutLogo : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null

    private val originals = WeakHashMap<View, Drawable?>()
    private val appliedDrawable = WeakHashMap<View, Drawable>()
    private val imageStamp = WeakHashMap<View, Long>()
    private val glowStamp = WeakHashMap<View, Long>()
    private var missLogged = false
    private var disabledLogged = false
    private var lastPingAt = 0L

    override fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET) return
        val process = lpparam.processName
        val mainOrChild = process == null || process == TARGET || process.startsWith(TARGET + ":")
        if (!mainOrChild) return
        params = lpparam

        XposedHelpers.findAndHookMethod(
            "android.app.Activity",
            lpparam.classLoader,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    runCatching {
                        if (activity.packageName != TARGET) return@runCatching
                        reportAlive(activity)
                        val decor = activity.window?.decorView ?: return@runCatching
                        decor.post {
                            runCatching { applyTo(activity, decor, 0) }
                                .onFailure { log("执行失败：" + it) }
                        }
                    }
                }
            },
        )
        log("已装载，进程=" + lpparam.processName)
    }

    /** 主动回执：设置进程一有 Activity 出现就告诉管理器「注入确实生效了」。 */
    private fun reportAlive(activity: Activity) {
        val now = System.currentTimeMillis()
        if (now - lastPingAt < PING_INTERVAL_MS) return
        lastPingAt = now
        runCatching {
            activity.contentResolver.insert(
                Uri.parse("content://" + PING_AUTHORITY + "/" + activity.packageName),
                null,
            )
        }.onFailure { log("回执失败：" + it) }
    }

    private fun applyTo(activity: Activity, decor: View, attempt: Int) {
        val config = LogoSource.config(activity)
        if (config == null) {
            if (!missLogged) {
                missLogged = true
                log("读不到管理器配置（provider 没起或没装），先不处理")
            }
            return
        }
        if (!config.enabled) {
            if (!disabledLogged) {
                disabledLogged = true
                log("配置未启用（enabled=false / 没图）：先去管理器里选图并点「应用」")
            }
            restore(decor, activity)
            return
        }
        disabledLogged = false

        val lpparam = params ?: return
        val logoId = Views.idOf(activity, TARGET, ID_LOGO)
        val backgroundId = Views.idOf(activity, TARGET, ID_LOGO_BG)
        if (logoId == 0) {
            log("解析不到 id/$ID_LOGO")
            return
        }

        val logo = Views.findById(decor, logoId) as? ImageView
        if (logo == null) {
            if (!missLogged) {
                missLogged = true
                log("当前页面没有 id/$ID_LOGO（不是「关于手机」页，正常）")
            }
            return
        }
        missLogged = false

        if (logo.width <= 0 || logo.height <= 0) {
            retry(activity, decor, attempt)
            return
        }

        val bitmap = LogoSource.image(activity, lpparam, config.stamp)
        if (bitmap == null) {
            log("拿到配置但没有图片（还没选图？）")
            return
        }

        // ---- 1) 图片：按控件尺寸裁好 + 圆角 ----
        if (imageStamp[logo] != config.stamp || appliedDrawable[logo] == null) {
            remember(logo)
            val target = if (config.noCrop) {
                placeOriginalRounded(bitmap, logo.width, logo.height, CORNER_RADIUS_RATIO)
            } else {
                fitAndRound(bitmap, logo.width, logo.height, CORNER_RADIUS_RATIO)
            }
            val drawable = BitmapDrawable(activity.resources, target).apply { gravity = Gravity.FILL }
            logo.setImageDrawable(drawable)
            appliedDrawable[logo] = drawable
            imageStamp[logo] = config.stamp
            log("已替换图片：" + logo.width + "x" + logo.height + "，源图 " + bitmap.width + "x" + bitmap.height +
                "，圆角 " + (minOf(logo.width, logo.height) * CORNER_RADIUS_RATIO).toInt() + "px")
            decor.postDelayed({
                runCatching {
                    val keep = appliedDrawable[logo] ?: return@runCatching
                    if (logo.drawable !== keep) logo.setImageDrawable(keep)
                }
            }, REASSERT_DELAY_MS)
        }

        // ---- 2) 蔓延：画到卡片背景上 ----
        // 禁止蔓延 / 不裁切：都不画蔓延，并把原生背景还原
        if (!config.spreadEnabled) {
            val previous = Views.findById(decor, backgroundId) as? ImageView
            if (previous != null && glowStamp.remove(previous) != null) {
                restoreDrawable(previous)
                appliedDrawable.remove(previous)
                log("蔓延已关闭（禁止蔓延 / 不裁切），原生背景已还原")
            }
            return
        }
        val background = Views.findById(decor, backgroundId) as? ImageView
        if (background == null) {
            log("没找到 id/$ID_LOGO_BG，只换图不蔓延")
            return
        }
        if (background.width <= 0 || background.height <= 0) {
            // 背景控件刚起来还没测量出来（真机日志里见过 0x0），等下一轮
            log("背景控件还没测量(" + background.width + "x" + background.height + ")，稍后重试蔓延")
            retry(activity, decor, attempt)
            return
        }
        if (glowStamp[background] != config.stamp || appliedDrawable[background] == null) {
            val glow = GlowFactory.make(bitmap, logo, background, config.blurPercent)
            if (glow == null) {
                log("蔓延图生成失败（背景 " + background.width + "x" + background.height + "）")
            } else {
                remember(background)
                val drawable = BitmapDrawable(activity.resources, glow).apply { gravity = Gravity.FILL }
                background.setImageDrawable(drawable)
                appliedDrawable[background] = drawable
                glowStamp[background] = config.stamp
                log("已生成蔓延：" + background.width + "x" + background.height + "，强度 " + config.blurPercent + "%")
            }
        }
    }

    private fun retry(activity: Activity, decor: View, attempt: Int) {
        if (attempt >= MAX_ATTEMPT) return
        decor.postDelayed({
            runCatching { applyTo(activity, decor, attempt + 1) }
                .onFailure { log("重试失败：" + it) }
        }, RETRY_DELAY_MS)
    }

    /** 居中裁剪铺满目标尺寸 + 圆角。位图尺寸 == 控件尺寸，CENTER_INSIDE 也不会缩小。 */
    private fun fitAndRound(src: Bitmap, targetW: Int, targetH: Int, radiusRatio: Float): Bitmap {
        val width = targetW.coerceAtMost(MAX_SIDE)
        val height = targetH.coerceAtMost(MAX_SIDE)
        if (width <= 0 || height <= 0) return src
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val radius = minOf(width, height) * radiusRatio
        val path = Path()
        path.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW)
        canvas.clipPath(path)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, centerCropRect(src, width, height), RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
        return output
    }

    /**
     * 真的不裁切：**不裁剪、不缩放**，原图按 1:1 像素居中放进目标框，只裁圆角。
     * 图比框小 → 四周透明留白；图比框大 → 超出部分被框自然裁掉（不变形）。
     */
    private fun placeOriginalRounded(src: Bitmap, targetW: Int, targetH: Int, radiusRatio: Float): Bitmap {
        val width = targetW.coerceAtMost(MAX_SIDE)
        val height = targetH.coerceAtMost(MAX_SIDE)
        if (width <= 0 || height <= 0) return src
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val left = (width - src.width) / 2f
        val top = (height - src.height) / 2f
        // 圆角只作用在**可见区域**上：图比框大时也保证看得见的四角是圆的
        val visibleLeft = left.coerceAtLeast(0f)
        val visibleTop = top.coerceAtLeast(0f)
        val visibleRight = (left + src.width).coerceAtMost(width.toFloat())
        val visibleBottom = (top + src.height).coerceAtMost(height.toFloat())
        val visibleW = visibleRight - visibleLeft
        val visibleH = visibleBottom - visibleTop
        if (visibleW > 0f && visibleH > 0f) {
            val radius = minOf(visibleW, visibleH) * radiusRatio
            val path = Path()
            path.addRoundRect(
                RectF(visibleLeft, visibleTop, visibleRight, visibleBottom),
                radius,
                radius,
                Path.Direction.CW,
            )
            canvas.clipPath(path)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, left, top, paint)
        return output
    }

    private fun centerCropRect(src: Bitmap, targetW: Int, targetH: Int): Rect {
        val sw = src.width
        val sh = src.height
        if (sw <= 0 || sh <= 0) return Rect(0, 0, sw, sh)
        val scale = maxOf(targetW.toFloat() / sw, targetH.toFloat() / sh)
        val w = (targetW / scale).toInt().coerceIn(1, sw)
        val h = (targetH / scale).toInt().coerceIn(1, sh)
        val left = (sw - w) / 2
        val top = (sh - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    private fun restore(decor: View, activity: Activity) {
        val logoId = Views.idOf(activity, TARGET, ID_LOGO)
        val backgroundId = Views.idOf(activity, TARGET, ID_LOGO_BG)
        val logo = Views.findById(decor, logoId)
        val background = Views.findById(decor, backgroundId)
        var hadApplied = false
        if (logo != null) {
            if (imageStamp.remove(logo) != null) hadApplied = true
            restoreDrawable(logo)
            appliedDrawable.remove(logo)
        }
        if (background != null) {
            if (glowStamp.remove(background) != null) hadApplied = true
            restoreDrawable(background)
            appliedDrawable.remove(background)
        }
        if (hadApplied) {
            originals.clear()
            LogoSource.invalidate()
            log("已恢复默认")
        }
    }

    private fun restoreDrawable(view: View) {
        if (!originals.containsKey(view)) return
        val original = originals[view]
        val imageView = view as? ImageView ?: return
        if (imageView.drawable !== original) imageView.setImageDrawable(original)
    }

    private fun remember(view: View) {
        if (!originals.containsKey(view)) {
            originals[view] = (view as? ImageView)?.drawable
        }
    }

    private fun log(message: String) {
        XposedBridge.log(TAG + message)
    }

    private companion object {
        const val TARGET = "com.android.settings"
        const val ID_LOGO = "origin_logo_image"
        const val ID_LOGO_BG = "origin_logo_image_bg"
        const val PING_AUTHORITY = "com.modify.vivo.lsp_ping"
        const val TAG = "[ModifyVIVO/logo] "

        /** 圆角半径 = 图片短边 × 这个比例（App 预览同一个数） */
        const val CORNER_RADIUS_RATIO = 0.08f

        /** 生成位图的最大边长，防 OOM */
        const val MAX_SIDE = 2400

        const val MAX_ATTEMPT = 6
        const val RETRY_DELAY_MS = 250L
        const val REASSERT_DELAY_MS = 500L
        const val PING_INTERVAL_MS = 10L * 60L * 1000L
    }
}
