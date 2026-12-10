package com.modify.vivo.hook.core

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** 按「资源名」找 View：不依赖任何混淆后的类名，只依赖 id 名。 */
object Views {

    /** 把 id 名解析成目标包里的 int id；找不到返回 0。 */
    fun idOf(context: Context, pkg: String, name: String): Int = runCatching {
        context.resources.getIdentifier(name, "id", pkg)
    }.getOrDefault(0)

    /** 递归查找（id 为 0 时直接返回 null，避免误命中）。 */
    fun findById(root: View?, id: Int): View? {
        if (root == null || id == 0) return null
        if (root.id == id) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findById(root.getChildAt(i), id)?.let { return it }
            }
        }
        return null
    }

    /** 按 id 名在 root 里找 View。 */
    fun find(context: Context, root: View?, pkg: String, name: String): View? =
        findById(root, idOf(context, pkg, name))
}
