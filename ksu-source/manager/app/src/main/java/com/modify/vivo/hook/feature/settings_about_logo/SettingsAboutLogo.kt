package com.modify.vivo.hook.feature.settings_about_logo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
 * 功能：设置 → 关于手机 → 顶部「系统版本」图片替换（带圆角裁切）。
 *
 * 现场结构（真机 dumpsys 抓的）：
 *   FrameLayout #vv_origin_ocean_card_view            0,0-1440,1004
 *     VideoView   #origin_logo_video                  GONE
 *     ImageView   #origin_logo_image_bg               -6,0-1447,1004   卡片背景（本功能不碰）
 *     VGridFrameLayout #origin_logo_image_grid_layout 0,0-1440,831
 *       ImageView #origin_logo_image                  90,0-1350,831    ← 只换这个
 *
 * 只改内存里的 View，不写任何文件、不碰系统分区。
 * 图来自管理器 App 的 ContentProvider，读不到就什么都不做。
 */
class SettingsAboutLogo : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null

    private val originals = WeakHashMap<View, Drawable?>()
    private val appliedDrawable = WeakHashMap<View, Drawable>()
    private val appliedStamp = WeakHashMap<View, Long>()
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

        val logoId = Views.idOf(activity, TARGET, ID_LOGO)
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
            if (attempt < MAX_ATTEMPT) {
                decor.postDelayed({
                    runCatching { applyTo(activity, decor, attempt + 1) }
                        .onFailure { log("重试失败：" + it) }
                }, RETRY_DELAY_MS)
            }
            return
        }

        val stamp = config.stamp
        val current = appliedDrawable[logo]
        if (appliedStamp[logo] == stamp && current != null && logo.drawable === current) return

        val lpparam = params ?: return
        val bitmap = LogoSource.image(activity, lpparam, config.stamp)
        if (bitmap == null) {
            log("拿到配置但没有图片（还没选图？）")
            return
        }

        remember(logo)
        val res = activity.resources
        val rounded = roundedBitmap(bitmap, CORNER_RADIUS_RATIO)
        val drawable = BitmapDrawable(res, rounded).apply { gravity = Gravity.FILL }
        logo.setImageDrawable(drawable)
        appliedDrawable[logo] = drawable
        appliedStamp[logo] = stamp

        // 有些 ROM 会在 onResume 之后用自己的 Runnable 把图设回去，兜一次
        decor.postDelayed({
            runCatching {
                val keep = appliedDrawable[logo] ?: return@runCatching
                if (logo.drawable !== keep) logo.setImageDrawable(keep)
            }
        }, REASSERT_DELAY_MS)

        log("已替换：" + logo.width + "x" + logo.height + "，图 " + bitmap.width + "x" + bitmap.height +
            "，圆角 " + (rounded.width * CORNER_RADIUS_RATIO).toInt() + "px，stamp=" + config.stamp)
    }

    /** 圆角裁切：把图先画进一张圆角矩形裁切过的位图，再交给 ImageView 铺满。 */
    private fun roundedBitmap(src: Bitmap, radiusRatio: Float): Bitmap {
        val width = src.width
        val height = src.height
        if (width <= 0 || height <= 0) return src
        val radius = minOf(width, height) * radiusRatio
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val path = Path()
        path.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW)
        canvas.clipPath(path)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return output
    }

    private fun restore(decor: View, activity: Activity) {
        val logoId = Views.idOf(activity, TARGET, ID_LOGO)
        val logo = Views.findById(decor, logoId)
        val hadApplied = logo != null && appliedStamp.remove(logo) != null
        if (logo != null) {
            restoreDrawable(logo)
            appliedDrawable.remove(logo)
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
        const val PING_AUTHORITY = "com.modify.vivo.lsp_ping"
        const val TAG = "[ModifyVIVO/logo] "

        /** 圆角半径 = 图片短边 × 这个比例（App 预览用的是同一个数） */
        const val CORNER_RADIUS_RATIO = 0.08f

        const val MAX_ATTEMPT = 4
        const val RETRY_DELAY_MS = 250L
        const val REASSERT_DELAY_MS = 500L
        const val PING_INTERVAL_MS = 10L * 60L * 1000L
    }
}
