package com.modify.vivo.mod.engine

import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.TextView

/**
 * 系统升级：关闭升级入口 + 隐藏红点。
 *
 * 真实控件（本机实测）：
 *  设置首页   #vlist_content  desc="系统管理与升级,1"   #title="系统管理与升级"
 *  二级设置页 LinearLayout    desc="系统升级,1"          #title="系统升级"
 *  三级升级页 #version_info_layout desc="检测到OriginOS 7的新版本"
 *              #card_up_title / #card_subtitle / #card_version
 *              #download_controller_view / #progress_button / #vbutton_title
 *
 * 红点不是独立 id，而是父容器 contentDescription 末尾的 ",N"。
 * 所以要同时做两件事：清掉 desc 里的计数 + 隐藏尺寸很小的圆点 View。
 */
object RedDotHooks {

    /** 首页/二级页的升级行标题 */
    private val ROW_TITLES = listOf("系统升级", "系统管理与升级", "软件更新", "系统更新")

    fun onView(view: View) {
        val pkg = Engine.packageName

        // 三级升级页（com.bbk.updater）
        if (pkg == "com.bbk.updater") {
            onUpdaterView(view)
            return
        }

        // 首页 + 二级设置页
        if (pkg != "com.android.settings") return
        onSettingsView(view)
    }

    // ---------------------------------------------------------------- 设置页

    private fun onSettingsView(view: View) {
        if (!UpdateFakeState.enabled()) { UpdateFakeState.restoreDesc(view); return }

        val text = (view as? TextView)?.text?.toString()?.trim()
        if (text != null && ROW_TITLES.any { text.contains(it) }) {
            hideRowDot(view)
        }

        // 红点也可能先创建、后填文本，这里对整行容器兜底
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

    /** 清掉 contentDescription 末尾的 ",1" / ",2" */
    private fun stripDescCounter(view: View) {
        val desc = view.contentDescription?.toString() ?: return
        val cleaned = desc.replace(Regex(",[0-9]+$"), "")
        if (cleaned != desc) {
            UpdateFakeState.rememberDesc(view)
            Guard.protect { view.contentDescription = cleaned }
        }
    }

    /** 隐藏行内尺寸很小的圆点（无 id 也能命中） */
    private fun hideSmallDots(group: ViewGroup) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (isSmallDot(child)) UpdateFakeState.hide(child)
            if (child is ViewGroup) {
                for (j in 0 until child.childCount) {
                    val inner = child.getChildAt(j)
                    if (isSmallDot(inner)) UpdateFakeState.hide(inner)
                }
            }
        }
    }

    private fun isSmallDot(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view.width <= 0 || view.height <= 0) return false
        if (view.background == null) return false
        val max = (16 * view.resources.displayMetrics.density).toInt()
        return view.width <= max && view.height <= max
    }

    // ---------------------------------------------------------------- 升级页

    /** 三级升级页：隐藏版本卡片与下载按钮，避免误触升级 */
    private fun onUpdaterView(view: View) {
        if (!UpdateFakeState.enabled()) { UpdateFakeState.restore(view); return }

        val id = ViewKit.idName(view)?.lowercase().orEmpty()

        val isUpgradeEntry = id == "version_info_layout" ||
            id == "card_up_title" ||
            id == "card_subtitle" ||
            id == "card_version" ||
            id == "download_controller_view" ||
            id == "progress_button" ||
            id == "vbutton_title"

        if (isUpgradeEntry) {
            UpdateFakeState.hide(view)
            return
        }

        // 无 id 的兜底：desc 里带“新版本/检测到”也算升级提示
        val desc = view.contentDescription?.toString().orEmpty()
        if (desc.contains("新版本") || desc.contains("检测到")) {
            UpdateFakeState.hide(view)
        }
    }
}
