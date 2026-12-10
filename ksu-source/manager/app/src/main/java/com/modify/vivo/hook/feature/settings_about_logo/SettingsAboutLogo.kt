package com.modify.vivo.hook.feature.settings_about_logo

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
 * 功能：设置 → 关于手机 → 顶部「系统版本」图片替换 + 卡片内颜色蔓延。
 *
 * 现场结构（真机 dumpsys 抓的）：
 *   FrameLayout #vv_origin_ocean_card_view            0,0-1440,1004   卡片
 *     VideoView   #origin_logo_video                  GONE
 *     ImageView   #origin_logo_image_bg               -6,0-1447,1004   卡片背景 ← 蔓延图放这里
 *     VGridFrameLayout #origin_logo_image_grid_layout 0,0-1440,831
 *       ImageView #origin_logo_image                  90,0-1350,831    真正的图片 1260×831
 *
 * 只改内存里的 View，不写任何文件、不碰系统分区。
 */
class SettingsAboutLogo : HookFeature {

    private var params: XC_LoadPackage.LoadPackageParam? = null

    private val originals = WeakHashMap<View, Drawable?>()
    private val appliedDrawable = WeakHashMap<View, Drawable>()
    private val appliedStamp = WeakHashMap<View, Long>()
    private var missLogged = false
    private var disabledLogged = false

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
            restore(activity, decor)
            return
        }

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
            if (attempt < MAX_ATTEMPT) {
                decor.postDelayed({
                    runCatching { applyTo(activity, decor, attempt + 1) }
                        .onFailure { log("重试失败：" + it) }
                }, RETRY_DELAY_MS)
            }
            return
        }

        val stamp = config.stamp * 1000L + config.blurPercent.toLong()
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
        val fg = BitmapDrawable(res, bitmap).apply { gravity = Gravity.FILL }
        logo.setImageDrawable(fg)
        appliedDrawable[logo] = fg
        appliedStamp[logo] = stamp

        val background = Views.findById(decor, backgroundId) as? ImageView
        if (DEBUG_LAYOUT) logLayout(logo, background)
        if (background != null) {
            val glow = GlowFactory.make(bitmap, logo, background, config.blurPercent)
            if (glow != null) {
                remember(background)
                val bg = BitmapDrawable(res, glow).apply { gravity = Gravity.FILL }
                background.setImageDrawable(bg)
                appliedDrawable[background] = bg
            } else {
                log("蔓延图生成失败（背景尺寸 " + background.width + "x" + background.height + "）")
            }
        } else {
            log("没找到 id/$ID_LOGO_BG，只换图不蔓延")
        }

        decor.postDelayed({
            runCatching {
                val keep = appliedDrawable[logo] ?: return@runCatching
                if (logo.drawable !== keep) logo.setImageDrawable(keep)
            }
        }, REASSERT_DELAY_MS)

        log("已替换：" + logo.width + "x" + logo.height + "，图 " + bitmap.width + "x" + bitmap.height +
            "，模糊 " + config.blurPercent + "%，stamp=" + config.stamp)
    }

    /** 打一条布局日志：真机上图片/背景/容器的真实位置，用来核对蔓延几何（对照 App 预览）。 */
    private fun logLayout(logo: View, background: View?) {
        if (background == null) {
            log("布局：logo " + logo.width + "x" + logo.height + "，没找到背景 View")
            return
        }
        val fgPos = IntArray(2)
        val bgPos = IntArray(2)
        logo.getLocationOnScreen(fgPos)
        background.getLocationOnScreen(bgPos)
        val dx = fgPos[0] - bgPos[0]
        val dy = fgPos[1] - bgPos[1]
        log(
            "布局：logo " + logo.width + "x" + logo.height + " scaleType=" + (logo as? ImageView)?.scaleType +
                "；bg " + background.width + "x" + background.height + " scaleType=" + (background as? ImageView)?.scaleType +
                "；偏移(" + dx + "," + dy + ")" +
                "；左右余量 " + dx + "/" + (background.width - dx - logo.width) +
                "，底部余量 " + (background.height - dy - logo.height)
        )
    }

    private fun restore(activity: Activity, decor: View) {
        val logoId = Views.idOf(activity, TARGET, ID_LOGO)
        val backgroundId = Views.idOf(activity, TARGET, ID_LOGO_BG)
        val logo = Views.findById(decor, logoId)
        val background = Views.findById(decor, backgroundId)
        val hadApplied = (logo != null && appliedStamp.remove(logo) != null) ||
            (background != null && appliedDrawable.remove(background) != null)
        logo?.let {
            restoreDrawable(it)
            appliedDrawable.remove(it)
        }
        background?.let {
            restoreDrawable(it)
            appliedDrawable.remove(it)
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
        const val DEBUG_LAYOUT = true
    }
}
