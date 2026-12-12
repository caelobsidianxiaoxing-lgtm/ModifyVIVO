package com.modify.vivo.ota

import android.content.Context
import com.modify.vivo.util.RootShell

/**
 * 功能：「禁止升级」（设置页的那个开关，现在真的会干活）。
 *
 * 打开开关时做两件事：
 *   1. 跑内置的 `clear-all.sh`：把 `bbk_update_notice` 写成 -1、清掉「设置」图标的升级红点
 *      （脚本内部会重启一次桌面 `com.bbk.launcher2` 让红标真正消失 —— 用户已允许）
 *   2. 给「更新器」和「设置」的 uid 插上 iptables 规则，断掉它们的网络
 *
 * 关闭开关时：
 *   - 按记录下来的 uid **逐条删掉我们自己插的规则**（带 `mvivo_ota` 注释，不会误删别人的）
 *   - 如果当初走过「禁用更新器」的兜底路径，就 `pm enable` 回来
 *
 * ★ 安全闸：`com.android.settings` 在某些 ROM 上和系统共用 uid 1000，
 *   按 uid 断网会波及 system_server 等系统进程 —— 遇到就**不动它**，只断更新器。
 */
internal object OtaBlockUpdater {

    data class Result(val ok: Boolean, val message: String)

    /** 系统级 uid：绝不能按 uid 断它的网 */
    private const val SYSTEM_UID = 1000

    /** 断网标记：删除时靠它精确匹配 */
    private const val COMMENT = "mvivo_ota"

    /** 需要断网的两个包（显示名用于状态文案） */
    private val PACKAGES = listOf(
        "com.bbk.updater" to "更新器",
        "com.android.settings" to "设置",
    )

    // ---------------------------------------------------------------- 开 / 关

    /** 打开「禁止升级」：清提醒 + 清红点 + 断网 */
    fun enable(context: Context): Result {
        if (!RootShell.isRooted) return Result(false, "需要 root：请在 Magisk / KernelSU 里给本应用授权")

        val dir = OtaScripts.installScripts(context)
            ?: return Result(false, "释放脚本失败（应用私有目录不可写）")

        // 1) 清更新提醒 + 桌面角标
        val (_, scriptLines) = RootShell.execAll("sh '" + dir.absolutePath + "/clear-all.sh'")
        val scriptText = scriptLines.joinToString("\n")
        val notice = RootShell.exec("/system/bin/settings get system bbk_update_notice").trim()
        // 脚本自己打印「角标已清除」才算清干净（它的退出码不可信，见说明文档）
        val badgeCleared = scriptText.contains("角标已清除")

        // 2) 桌面重启：脚本里那步可能因为 PATH 被裁而静默失败，这里用绝对路径再保证一次
        val launcher = restartLauncher()

        // 3) 断网
        val blockedLabels = ArrayList<String>()
        val blockedUids = ArrayList<Int>()
        val notes = ArrayList<String>()
        for ((pkg, label) in PACKAGES) {
            val uid = uidOf(context, pkg)
            if (uid == null) {
                notes.add("$label 未安装")
                continue
            }
            if (uid == SYSTEM_UID) {
                notes.add("$label 与系统共用 uid 1000，未断网")
                continue
            }
            if (applyRules(uid)) {
                blockedUids.add(uid)
                blockedLabels.add(label)
            } else {
                notes.add("$label 断网失败")
            }
        }

        // 兜底：一条规则都没插上 → 直接禁用更新器（同样达到「不再检查更新」）
        var pmDisabled = false
        if (blockedUids.isEmpty()) {
            pmDisabled = RootShell.execOk("/system/bin/pm disable-user --user 0 com.bbk.updater")
            if (pmDisabled) notes.add("已改为禁用更新器")
        }

        OtaStore.saveBlocked(context, blockedUids, pmDisabled)

        val cleared = notice == "-1"
        val ok = (cleared || badgeCleared) && (blockedUids.isNotEmpty() || pmDisabled || notes.isEmpty())
        val head = buildString {
            append(if (cleared) "已清更新提醒" else "更新提醒没写进去")
            if (badgeCleared) append("、桌面红点已清")
            append(if (launcher) "，桌面已重启" else "，桌面没能重启")
            if (blockedLabels.isNotEmpty()) append("；已断网：").append(blockedLabels.joinToString("、"))
            if (pmDisabled) append("；已禁用更新器")
        }
        return Result(ok, if (notes.isEmpty()) head else head + "（" + notes.joinToString("；") + "）")
    }

    /**
     * 重启桌面让图标角标从数据库重新读一遍（红标才会真的消失）。
     *
     * 脚本里也有这一步，但它用的是裸 `am`；root 环境的 PATH 可能被裁过，
     * `am: not found` 又被 `>/dev/null 2>&1` 吞掉 → 表现就是「点了没重启桌面」。
     * 这里改用绝对路径，并且**等进程真的回来**再算成功。
     *
     * @return 桌面进程是否在 force-stop 之后被系统重新拉起
     */
    private fun restartLauncher(): Boolean {
        val script = "" +
            "restart_one() {\n" +
            "  pkg=\"\$1\"\n" +
            "  [ -n \"\$pkg\" ] || return 1\n" +
            "  /system/bin/am force-stop \"\$pkg\" >/dev/null 2>&1\n" +
            "  i=0\n" +
            "  while [ \$i -lt 12 ]; do\n" +
            "    /system/bin/pidof \"\$pkg\" >/dev/null 2>&1 && return 0\n" +
            "    /system/bin/sleep 0.2\n" +
            "    i=\$((i + 1))\n" +
            "  done\n" +
            "  return 1\n" +
            "}\n" +
            "restart_one com.bbk.launcher2 && { echo LAUNCHER_OK; exit 0; }\n" +
            "home=\$(/system/bin/cmd package resolve-activity --brief -a android.intent.action.MAIN " +
            "-c android.intent.category.HOME 2>/dev/null | /system/bin/tail -1 | /system/bin/cut -d/ -f1)\n" +
            "if [ -n \"\$home\" ] && [ \"\$home\" != com.bbk.launcher2 ] && restart_one \"\$home\"; then\n" +
            "  echo LAUNCHER_OK\n" +
            "  exit 0\n" +
            "fi\n" +
            "echo LAUNCHER_FAIL\n"
        val (_, lines) = RootShell.execAll(script)
        return lines.any { it.trim() == "LAUNCHER_OK" }
    }

    /** 关闭「禁止升级」：删规则、恢复联网 */
    fun disable(context: Context): Result {
        if (!RootShell.isRooted) return Result(false, "需要 root 才能删掉断网规则")

        val uids = OtaStore.blockedUids(context)
        var removed = 0
        for (uid in uids) {
            if (deleteRules(uid)) removed++
        }
        val pmDisabled = OtaStore.isPmDisabled(context)
        val reEnabled = pmDisabled && RootShell.execOk("pm enable --user 0 com.bbk.updater")

        OtaStore.clearBlocked(context)

        val message = when {
            uids.isEmpty() && !pmDisabled -> "已恢复联网（没有残留规则）"
            pmDisabled && !reEnabled -> "规则已删，但更新器没能重新启用，请到系统里手动启用"
            else -> buildString {
                append("已恢复联网")
                if (removed > 0) append("（删除 ").append(removed).append(" 条断网规则）")
                if (reEnabled) append("；更新器已重新启用")
            }
        }
        return Result(true, message)
    }

    /**
     * 自检：开关是开的，规则还在吗？
     *
     * App 被系统杀掉、或系统重置过 netfilter 之后，规则可能已经没了，
     * 这时界面不能还显示"生效中"。
     */
    fun isEffective(context: Context): Boolean {
        if (!OtaStore.isBlocked(context)) return false
        val uids = OtaStore.blockedUids(context)
        if (uids.isEmpty()) return OtaStore.isPmDisabled(context)
        return uids.all { hasRule(it) }
    }

    /**
     * 自检失败时**只补规则**（不重跑脚本、不重启桌面）。
     *
     * 重启 / 系统重置 netfilter 会把 iptables 规则清掉，但开关状态还留着，
     * 进设置页时补一次就够了 —— 不能每次开机都再清一遍红点（那会把桌面重启一次）。
     */
    fun reassert(context: Context): Result {
        if (!OtaStore.isBlocked(context)) return Result(true, "")
        if (!RootShell.isRooted) return Result(false, "需要 root 才能重新断网")
        val uids = OtaStore.blockedUids(context)
        // 当初走的是「禁用更新器」兜底：pm 状态是持久化的，不用管
        if (uids.isEmpty()) return Result(true, "")
        var okCount = 0
        for (uid in uids) {
            if (applyRules(uid)) okCount++
        }
        return if (okCount > 0) {
            Result(true, "重启后规则已失效，已自动重新断网")
        } else {
            Result(false, "断网规则没能重新插上")
        }
    }

    // ---------------------------------------------------------------- 底层

    private fun uidOf(context: Context, pkg: String): Int? = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).uid
    }.getOrNull()

    /** 插规则：先查有没有（幂等），再插到 OUTPUT 链头 */
    private fun applyRules(uid: Int): Boolean {
        val script = "" +
            "uid=" + uid + "\n" +
            "hit=0\n" +
            "for c in iptables ip6tables; do\n" +
            "  command -v \"\$c\" >/dev/null 2>&1 || continue\n" +
            "  \"\$c\" -w -C OUTPUT -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j REJECT >/dev/null 2>&1 && { hit=1; continue; }\n" +
            "  \"\$c\" -w -I OUTPUT 1 -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j REJECT >/dev/null 2>&1 && { hit=1; continue; }\n" +
            "  \"\$c\" -w -I OUTPUT 1 -m owner --uid-owner \$uid -j REJECT >/dev/null 2>&1 && { hit=1; }\n" +
            "done\n" +
            "echo RULES=\$hit\n"
        val (_, lines) = RootShell.execAll(script)
        return lines.any { it.trim() == "RULES=1" }
    }

    /** 删规则：只删「我们这条形状」的，注释版和无注释版各试一次 */
    private fun deleteRules(uid: Int): Boolean {
        val script = "" +
            "uid=" + uid + "\n" +
            "done_n=0\n" +
            "for c in iptables ip6tables; do\n" +
            "  command -v \"\$c\" >/dev/null 2>&1 || continue\n" +
            "  n=0\n" +
            "  while [ \$n -lt 4 ]; do\n" +
            "    if \"\$c\" -w -C OUTPUT -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j REJECT >/dev/null 2>&1; then\n" +
            "      \"\$c\" -w -D OUTPUT -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j REJECT >/dev/null 2>&1 || break\n" +
            "    elif \"\$c\" -w -C OUTPUT -m owner --uid-owner \$uid -j REJECT >/dev/null 2>&1; then\n" +
            "      \"\$c\" -w -D OUTPUT -m owner --uid-owner \$uid -j REJECT >/dev/null 2>&1 || break\n" +
            "    else\n" +
            "      break\n" +
            "    fi\n" +
            "    done_n=\$((done_n + 1))\n" +
            "    n=\$((n + 1))\n" +
            "  done\n" +
            "done\n" +
            "echo REMOVED=\$done_n\n"
        val (_, lines) = RootShell.execAll(script)
        return lines.any { it.trim().startsWith("REMOVED=") && it.trim() != "REMOVED=0" }
    }

    /** 规则还在不在（只查不写） */
    private fun hasRule(uid: Int): Boolean {
        val script = "" +
            "uid=" + uid + "\n" +
            "hit=0\n" +
            "for c in iptables ip6tables; do\n" +
            "  command -v \"\$c\" >/dev/null 2>&1 || continue\n" +
            "  \"\$c\" -w -S OUTPUT 2>/dev/null | grep -q \"uid-owner \$uid\" && hit=1\n" +
            "done\n" +
            "echo HIT=\$hit\n"
        val (_, lines) = RootShell.execAll(script)
        return lines.any { it.trim() == "HIT=1" }
    }
}