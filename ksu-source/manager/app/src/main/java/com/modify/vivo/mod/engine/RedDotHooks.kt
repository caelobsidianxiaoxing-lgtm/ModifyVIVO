package com.modify.vivo.mod.engine

import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.TextView

/**
 * 系统升级：关掉升级入口 + 伪装成「已是最新版本」 + 隐藏红点。
 *
 * 真机实测（三级页 com.bbk.updater）：
 *   #version_info_layout / #card_up_title / #card_subtitle / #card_version
 *   #download_controller_view / #progress_button / #vbutton_title
 *   #already_newest   —— “当前系统已是最新版本”
 *
 * 首页/二级的红点不是独立控件，而是父容器 contentDescription 末尾的 “,N”。
 */
object RedDotHooks {

    private val ROW_TITLES = listOf("系统升级", "系统管理与升级", "软件更新", "系统更新")

    private val TEXT_LATEST = "当前系统已是最新版本"
    private val TEXT_VERSION = "99999"

    fun onView(view: View) {
        val pkg = Engine.packageName
        if (pkg == "com.bbk.updater") {
            onUpdaterView(view)
            return
        }
        if (pkg != "com.android.settings") return
        onSettingsView(view)
    }

    // ---------------------------------------------------------------- 设置页

    private fun onSettingsView(view: View) {
        if (!UpdateFakeState.enabled()) {
            UpdateFakeState.restoreDesc(view)
            return
        }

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

    /** 从标题向上找行容器，清 desc 计数并隐藏圆点 */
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
        UpdateFakeState.rememberDesc(view)
        Guard.protect { view.contentDescription = cleaned }
    }

    /** 递归隐藏行内尺寸很小的圆点 */
    private fun hideSmallDots(group: ViewGroup, depth: Int = 0) {
        if (depth > 3) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (isSmallDot(child)) UpdateFakeState.hide(child)
            if (child is ViewGroup) hideSmallDots(child, depth + 1)
        }
    }

    private fun isSmallDot(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view.width <= 0 || view.height <= 0) return false
        val hasPaint = view.background != null ||
            (view is android.widget.ImageView && view.drawable != null)
        if (!hasPaint) return false

        val max = (20 * view.resources.displayMetrics.density).toInt()
        if (view.width > max || view.height > max) return false
        return kotlin.math.abs(view.width - view.height) <= view.width / 2
    }

    // ---------------------------------------------------------------- 升级页

    /**
     * 三级升级页：伪装成「已是最新版本」。
     *  1. already_newest 显示出来，文案“当前系统已是最新版本”；
     *  2. card_up_title 改成同一句，card_version 写成 99999，card_subtitle 清空；
     *  3. 下载按钮 / 检查中 / 更新日志 / 带“更新版本”描述的卡片隐藏；
     *  4. 红点隐藏。
     */
    private fun onUpdaterView(view: View) {
        if (!UpdateFakeState.enabled()) {
            UpdateFakeState.restore(view)
            (view as? android.widget.TextView)?.let { UpdateFakeState.restoreText(it) }
            UpdateFakeState.restoreDesc(view)
            return
        }

        val id = ViewKit.idName(view)?.lowercase().orEmpty()

        if (id == "already_newest") {
            UpdateFakeState.show(view)
            setText(view, TEXT_LATEST)
            return
        }

        if (id == "card_version") {
            setText(view, TEXT_VERSION)
            return
        }

        if (id == "card_up_title") {
            setText(view, TEXT_LATEST)
            return
        }

        if (id == "card_subtitle") {
            val tv = view as? TextView ?: return
            if (!tv.text.isNullOrEmpty()) {
                UpdateFakeState.rememberText(tv, tv.text)
                Guard.protect { tv.text = "" }
            }
            return
        }

        val hideIds = setOf(
            "download_controller_view", "download_controller_layout",
            "progress_button", "vbutton_title", "checking_layout",
            "checking_progressbar", "checking_hint", "check_new_update",
            "content_progress_info_layout", "download_indicator_layout", "download_ball",
        )
        if (id in hideIds) {
            UpdateFakeState.hide(view)
            return
        }

        if (view is android.webkit.WebView) {
            UpdateFakeState.hide(view)
            return
        }

        val desc = view.contentDescription?.toString()
        if (desc != null && (desc.contains("更新版本") ||
                desc.contains("升级包大小") || desc.contains("检测到"))
        ) {
            UpdateFakeState.hide(view)
            return
        }

        if (id.contains("red") || id.contains("dot") ||
            id.contains("badge") || id.contains("new_tip")
        ) {
            UpdateFakeState.hide(view)
        }
    }

    private fun setText(view: View, value: String) {
        val tv = view as? TextView ?: return
        if (tv.text?.toString() == value) return
        UpdateFakeState.rememberText(tv, tv.text ?: "")
        Guard.protect { tv.text = value }
    }
}
