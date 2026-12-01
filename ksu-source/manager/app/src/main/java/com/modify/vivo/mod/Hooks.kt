package com.modify.vivo.mod

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 窗口背景：只改目标进程里 Activity 的 DecorView 背景 */
object WindowBgHook {
    fun install(module: String) {
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                runCatching { apply(activity, module) }
                    .onFailure { ModLog.e("$module window bg failed", it) }
            }
        }
        runCatching {
            XposedHelpers.findAndHookMethod(Activity::class.java, "onResume", callback)
        }
        runCatching {
            XposedHelpers.findAndHookMethod(Activity::class.java, "onCreate", Bundle::class.java, callback)
        }
    }

    fun apply(activity: Activity, module: String) {
        val file = ModFiles.find(module, "bg.png")
            ?: ModFiles.find(module, "light.png")
            ?: ModFiles.find(module, "dark.png")
            ?: return
        val bitmap = ModImages.load(file) ?: return
        val drawable = BitmapDrawable(activity.resources, bitmap)
        ModFiles.readInt(module, "alpha.txt")?.let { drawable.alpha = it.coerceIn(0, 255) }
        activity.window?.decorView?.background = drawable
    }
}

/** 文本替换：原文 ==> 新文，按模块各自的 texts.txt */
object TextMapHook {
    private val cache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    fun install(module: String) {
        val callback = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val text = param.args?.getOrNull(0)?.toString() ?: return
                val mapped = mapFor(module)[text] ?: return
                param.args[0] = mapped as Any
            }
        }
        runCatching {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setText",
                CharSequence::class.java,
                callback,
            )
        }

        // 文字透明度：text_alpha.txt（0-100）
        val alphaCallback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val tv = param.thisObject as? TextView ?: return
                val percent = ModFiles.readInt(module, "text_alpha.txt") ?: return
                if (percent >= 100) return
                runCatching {
                    val color = tv.currentTextColor
                    tv.setTextColor(
                        android.graphics.Color.argb(
                            (percent.coerceIn(0, 100) * 255 / 100),
                            android.graphics.Color.red(color),
                            android.graphics.Color.green(color),
                            android.graphics.Color.blue(color),
                        )
                    )
                }
            }
        }
        runCatching {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setText",
                CharSequence::class.java,
                alphaCallback,
            )
        }
    }

    private fun mapFor(module: String): Map<String, String> {
        val mtime = ModFiles.mtime(module, "texts.txt")
        cache[module]?.let { if (it.first == mtime) return it.second }
        val map = ModFiles.readMap(module, "texts.txt")
        cache[module] = mtime to map
        return map
    }
}

/** 图片替换：资源名 ==> 图片文件，按模块各自的 icons.txt */
object ImageMapHook {
    private val cache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    fun install(module: String) {
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val imageView = param.thisObject as? ImageView ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                runCatching { replace(imageView, resId, module) }
            }
        }
        runCatching {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java,
                "setImageResource",
                Int::class.javaPrimitiveType,
                callback,
            )
        }
    }

    private fun replace(imageView: ImageView, resId: Int, module: String) {
        val name = runCatching { imageView.resources.getResourceName(resId) }.getOrNull() ?: return
        val map = mapFor(module)
        val target = map[name]
            ?: map[name.substringAfterLast('/')]
            ?: map[name.substringAfterLast('/', missingDelimiterValue = name)]
            ?: return
        val file = ModFiles.find(module, target) ?: File(target).takeIf { it.isFile } ?: return
        val bitmap = ModImages.load(file) ?: return
        imageView.setImageDrawable(BitmapDrawable(imageView.resources, bitmap))
    }

    private fun mapFor(module: String): Map<String, String> {
        val mtime = ModFiles.mtime(module, "icons.txt")
        cache[module]?.let { if (it.first == mtime) return it.second }
        val map = ModFiles.readMap(module, "icons.txt")
        cache[module] = mtime to map
        return map
    }
}

/** 透明度：资源名 ==> 0-255，按模块各自的 alpha_map.txt */
object AlphaMapHook {
    private val cache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()

    fun install(module: String) {
        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: XC_MethodHook.MethodHookParam) {
                val imageView = param.thisObject as? ImageView ?: return
                val resId = param.args?.getOrNull(0) as? Int ?: return
                runCatching {
                    val name = imageView.resources.getResourceName(resId) ?: return@runCatching
                    val alpha = mapFor(module)[name]?.toIntOrNull() ?: return@runCatching
                    imageView.alpha = alpha.coerceIn(0, 255) / 255f
                }
            }
        }
        runCatching {
            XposedHelpers.findAndHookMethod(
                ImageView::class.java,
                "setImageResource",
                Int::class.javaPrimitiveType,
                callback,
            )
        }
    }

    private fun mapFor(module: String): Map<String, String> {
        val mtime = ModFiles.mtime(module, "alpha_map.txt")
        cache[module]?.let { if (it.first == mtime) return it.second }
        val map = ModFiles.readMap(module, "alpha_map.txt")
        cache[module] = mtime to map
        return map
    }
}
