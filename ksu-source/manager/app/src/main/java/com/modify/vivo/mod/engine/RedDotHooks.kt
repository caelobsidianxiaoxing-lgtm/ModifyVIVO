package com.modify.vivo.mod.engine

import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.TextView

/**
 * 系统升级：只负责删红点，不改版本号、不改文案。
 *
 * 思路：红点之所以出现，是因为升级器联网查到了新版本。
 * 真正的解法是禁用 com.bbk.updater 的联网（设置页有开关），
 * 系统自己就会显示「已是最新」，页面内容和以前一模一样。
 *
 * 这里保留的只是兜底：万一还有残留红点，直接抹掉。
 *
 * 真机实测：
 *   首页  #vlist_content desc="系统管理与升级"（有红点时是 "...,1"）
 *   二级  LinearLayout desc="系统升级"
 *   三级  #download_controller_view / #progress_button
 */
object RedDotHooks {

    private val ROW_TITLES = listOf("系统升级", "系统管理与升级", "软件更新", "系统更新")

    fun onView(view: View) {
        val pkg = Engine.packageName
        if (pkg == "com.bbk.updater") {
            hideUpdaterDot(view)
            return
        }
        if (pkg != "com.android.settings") return
        onSettingsView(view)
    }

    // ---------------------------------------------------------------- 设置页

    private fun onSettingsView(view: View) {
        val text = (view as? TextView)?.text?.toString()?.trim()
        if (text != null && ROW_TITLES.any { text.contains(it) }) {
            hideRowDot(view)
        }

        val desc = view.contentDescription?.toString()
        if (desc != null && ROW_TITLES.any { desc.contains(it) }) {
            stripDescCounter(view)
            (view as? ViewGroup)?.let { hideSmallDots(it) }
        }
    }

    private fun hideRowDot(anchor: View) {
        var parent: ViewParent? = anchor.parent
        repeat(5) {
            val group = parent as? ViewGroup ?: return
            stripDescCounter(group)
            hideSmallDots(group)
            parent = group.parent
        }
    }

    /** 清掉 contentDescription 末尾的 “,1” / “,2” */
    private fun stripDescCounter(view: View) {
        val desc = view.contentDescription?.toString() ?: return
        val cleaned = desc.replace(Regex(",[0-9]+$"), "")
        if (cleaned == desc) return
        Guard.protect { view.contentDescription = cleaned }
    }

    private fun hideSmallDots(group: ViewGroup, depth: Int = 0) {
        if (depth > 3) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (isSmallDot(child)) Guard.protect { child.visibility = View.INVISIBLE }
            if (child is ViewGroup) hideSmallDots(child, depth + 1)
        }
    }

    private fun isSmallDot(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view.width <= 0 || view.height <= 0) return false
        val hasPaint = view.background != null ||
            (view is android.widget.ImageView && view.drawable != null)
        if (!hasPaint) return false
        // 红点一般 6~10dp。以前放到 20dp，会把箭头/开关这类小图标一起隐藏，
        // 收紧到 12dp 并限定「接近方形」才认。
        val max = (12 * view.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        if (view.width > max || view.height > max) return false
        return kotlin.math.abs(view.width - view.height) <= view.width / 3
    }

    // ---------------------------------------------------------------- 升级页

    /** 升级页里的红点（不动版本号、不动文案） */
    private fun hideUpdaterDot(view: View) {
        val id = ViewKit.idName(view)?.lowercase().orEmpty()
        if (id.contains("red") || id.contains("dot") ||
            id.contains("badge") || id.contains("new_tip")
        ) {
            Guard.protect { view.visibility = View.INVISIBLE }
            return
        }
        if (isSmallDot(view) && view.parent is ViewGroup) {
            Guard.protect { view.visibility = View.INVISIBLE }
        }
    }
}
