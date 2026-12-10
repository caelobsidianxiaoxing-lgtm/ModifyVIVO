package com.modify.vivo.hook.feature.settings_about_logo

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
 * 功能：设置 → 关于手机 → 顶部「系统版本」图片替换 + 卡片内颜色蔓延。
 *
 * 现场结构（真机 dumpsys 抓的，不是猜的）：
 *   FrameLayout #vv_origin_ocean_card_view            0,0-1440,1004   卡片
 *     VideoView   #origin_logo_video                  GONE
 *     ImageView   #origin_logo_image_bg               -6,0-1447,1004   卡片背景（蔓延图放这里）
 *     VGridFrameLayout #origin_logo_image_grid_layout 0,0-1440,831
 *       ImageView #origin_logo_image                  90,0-1350,831    真正的图片
 *
 * 只改内存里的 View，不写任何文件、不碰系统分区。
 * 图片与参数全部来自管理器 App 的 ContentProvider；读不到就什么都不做。
 */
class SettingsAboutLogo : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null

    private val originals = WeakHashMap<View, Drawable?>()
    private val appliedDrawable = WeakHashMap<View, Drawable>()
    private val appliedStamp = WeakHashMap<View, Long>()

    override fun hook(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET) return
        val process = lpparam.processName
        if (process != null && process != TARGET) return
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
                        val decor = activity.window?.decorView ?: return@runCatching
                        decor.post {
                            runCatching { applyTo(activity, decor, 0) }
                                .onFailure { log("执行失败：$it") }
                        }
                    }
                }
            },
        )
        log("已装载，进程=" + lpparam.processName)
    }

    private fun applyTo(activity: Activity, decor: View, attempt: Int) {
        val logo = Views.find(activity, decor, TARGET, ID_LOGO) as? ImageView ?: return
        val config = LogoSource.config(activity)

        if (config == null || !config.enabled) {
            restore(activity, decor, logo)
            return
        }

        // 页面刚起来时还没量出尺寸，等两帧再来（最多 4 次）
        if (logo.width <= 0 || logo.height <= 0) {
            if (attempt < MAX_ATTEMPT) {
                decor.postDelayed({
                    runCatching { applyTo(activity, decor, attempt + 1) }.onFailure { log("重试失败：$it") }
                }, RETRY_DELAY_MS)
            }
            return
        }

        val stamp = config.stamp * 1000L + config.blurPercent.toLong()
        val current = appliedDrawable[logo]
        if (appliedStamp[logo] == stamp && current != null && logo.drawable === current) return

        val lpparam = params ?: return
        val bitmap = LogoSource.image(activity, lpparam, config.stamp) ?: return

        remember(logo)
        val res = activity.resources
        val fg = BitmapDrawable(res, bitmap)
        logo.setImageDrawable(fg)
        appliedDrawable[logo] = fg
        appliedStamp[logo] = stamp

        val background = Views.find(activity, decor, TARGET, ID_LOGO_BG) as? ImageView
        if (background != null) {
            val glow = GlowFactory.make(bitmap, logo, background, config.blurPercent)
            if (glow != null) {
                remember(background)
                val bg = BitmapDrawable(res, glow)
                background.setImageDrawable(bg)
                appliedDrawable[background] = bg
            }
        }

        // 有些 ROM 会在 onResume 之后用自己的 Runnable 把图设回去，兜一次
        decor.postDelayed({
            runCatching {
                val keep = appliedDrawable[logo] ?: return@runCatching
                if (logo.drawable !== keep) logo.setImageDrawable(keep)
            }
        }, REASSERT_DELAY_MS)

        log("已替换：${logo.width}x${logo.height}，模糊 ${config.blurPercent}%")
    }

    private fun restore(activity: Activity, decor: View, logo: ImageView) {
        val hadApplied = appliedStamp.remove(logo) != null
        restoreDrawable(logo)
        appliedDrawable.remove(logo)
        val background = Views.find(activity, decor, TARGET, ID_LOGO_BG) as? ImageView
        if (background != null) {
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
        const val TAG = "[ModifyVIVO/logo] "
        const val MAX_ATTEMPT = 4
        const val RETRY_DELAY_MS = 250L
        const val REASSERT_DELAY_MS = 500L
    }
}
