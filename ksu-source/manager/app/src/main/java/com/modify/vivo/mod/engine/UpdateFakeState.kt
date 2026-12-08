package com.modify.vivo.mod.engine

import android.view.View
import android.widget.TextView
import com.modify.vivo.mod.ModCache
import java.util.WeakHashMap

/**
 * 系统升级伪装的状态记录，负责“红点 + 版本号 + desc 计数”的可还原。
 *
 * 开关规则：
 *   /data/bbkcore/modifyvivo/update_fake/off 不存在 → 开启（默认）
 *   存在 → 关闭，并把已改过的值写回
 */
object UpdateFakeState {

    private val hiddenVisibility = WeakHashMap<View, Int>()
    private val originalText = WeakHashMap<TextView, CharSequence>()
    private val originalDesc = WeakHashMap<View, CharSequence>()

    /** 带缓存：这个函数在 onView 里对每个 TextView 都会被调用，不能每次都 stat 文件 */
    fun enabled(): Boolean = !ModCache.exists("update_fake", "off")

    // ---------------------------------------------------------------- 可见性

    fun hide(view: View) {
        if (!enabled()) {
            restore(view)
            return
        }
        if (!hiddenVisibility.containsKey(view)) hiddenVisibility[view] = view.visibility
        view.visibility = View.GONE
    }

    /** 反向：把原本隐藏的“已是最新”控件显示出来 */
    fun show(view: View) {
        if (!enabled()) return
        if (!hiddenVisibility.containsKey(view)) hiddenVisibility[view] = view.visibility
        view.visibility = View.VISIBLE
    }

    fun restore(view: View) {
        val original = hiddenVisibility.remove(view) ?: return
        view.visibility = original
    }

    // ---------------------------------------------------------------- 文本

    fun rememberText(tv: TextView, text: CharSequence) {
        if (!originalText.containsKey(tv) && text.isNotEmpty()) originalText[tv] = text
    }

    fun restoreText(tv: TextView) {
        if (enabled()) return
        val original = originalText.remove(tv) ?: return
        tv.text = original
    }

    // ---------------------------------------------------------------- 无障碍描述

    /** 记录原始 desc，方便关闭后写回红点计数 */
    fun rememberDesc(view: View) {
        if (!originalDesc.containsKey(view)) {
            originalDesc[view] = view.contentDescription ?: ""
        }
    }

    fun restoreDesc(view: View) {
        if (enabled()) return
        val original = originalDesc.remove(view) ?: return
        view.contentDescription = original
    }
}
