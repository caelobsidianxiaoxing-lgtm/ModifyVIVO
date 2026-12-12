package com.modify.vivo.ota

import android.content.Context
import android.util.Log
import com.modify.vivo.util.RootShell
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 功能：「禁止升级」（设置页的那个开关，现在真的会干活）。
 *
 * 打开时按顺序做四件事，**每一步各自判定**，不再"一步失败整次报错"：
 *
 *   1. 跑 `clear-all.sh`：把 `bbk_update_notice` 写成 -1、清「设置」图标的升级红点
 *   2. 兜底回读：还是 -1 不了就直接 `/system/bin/settings put … -1` 再读一次
 *   3. 桌面重启：`/system/bin/am force-stop com.bbk.launcher2`，等进程被拉起
 *   4. 断网：**先禁用更新器**（安静，不会再弹"网络错误"），再插 iptables（双保险）
 *
 * 关闭开关时：恢复更新器（pm enable / unsuspend）→ 删掉我们自己插的规则 → 恢复联网。
 *
 * ★ 为什么要禁用更新器：
 *   只断它网络的话，它每次检查都会失败，然后自己弹"系统升级网络错误"——
 *   用户看到的就是"点了禁止升级反而报错"。禁用它才是真正安静地"不再检查更新"。
 *
 * ★ 安全闸：`com.android.settings` 在部分 ROM 上和系统共用 `uid 1000`，
 *   按 uid 断网会牵连 system_server，所以遇到 1000 只跳过、不硬上。
 *
 * ★ 全程写日志：`<外部私有目录>/ota/ota.log`（也打 logcat，tag=MVIVO-OTA），
 *   出问题时把文件发出来即可定位，不用再靠猜。
 */
internal object OtaBlockUpdater {

    data class Result(val ok: Boolean, val message: String)

    private const val TAG = "MVIVO-OTA"

    /** 系统级 uid：绝不能按 uid 断它的网 */
    private const val SYSTEM_UID = 1000

    /** iptables 规则标记：删除时靠它精确匹配 */
    private const val COMMENT = "mvivo_ota"

    /** root shell 的 PATH 不可信，一律用绝对路径 */
    private const val BIN = "/system/bin/"

    private const val UPDATER = "com.bbk.updater"
    private const val NOTICE_KEY = "bbk_update_notice"

    /** 需要尽量断网的两个包（显示名用于文案） */
    private val PACKAGES = listOf(
        UPDATER to "更新器",
        "com.android.settings" to "设置",
    )

    // ---------------------------------------------------------------- 开 / 关

    /** 打开「禁止升级」 */
    fun enable(context: Context): Result {
        resetLog(context)   // 每次开关操作都从空日志开始，文件里只有这一次
        log(context, "======== 开启「禁止升级」 ========")
        if (!RootShell.isRooted) {
            log(context, "没有 root 权限，直接返回")
            return Result(false, "需要 root：请在 KernelSU / Magisk 里给本应用授权")
        }

        val dir = OtaScripts.installScripts(context)
        if (dir == null) {
            log(context, "释放脚本失败（私有目录不可写）")
            return Result(false, "释放脚本失败（应用私有目录不可写）")
        }

        // ---- 1) 先让更新器闭嘴（禁用它），免得它在我们清理的过程中又把值写回 1 ----
        val updaterMode = muteUpdater(context)
        log(context, "更新器处理方式=" + updaterMode.ifBlank { "无（失败）" })

        // ---- 2) 清更新提醒 + 桌面红点 ----
        val (scriptOk, scriptLines) = RootShell.execAll("sh '" + dir.absolutePath + "/clear-all.sh'")
        scriptLines.forEach { line -> if (line.isNotBlank()) log(context, "脚本| " + line) }
        val badgeCleared = scriptLines.any { it.contains("角标已清除") }
        log(context, "脚本 exitOk=" + scriptOk + " badgeCleared=" + badgeCleared)

        // ---- 3) 兜底：自己写一次 -1 并回读（绝对路径） ----
        var notice = RootShell.exec(BIN + "settings get system " + NOTICE_KEY).trim()
        log(context, "回读 bbk_update_notice=" + notice)
        if (notice != "-1") {
            RootShell.exec(BIN + "settings put system " + NOTICE_KEY + " -1")
            sleep(500)
            notice = RootShell.exec(BIN + "settings get system " + NOTICE_KEY).trim()
            log(context, "兜底写入后再回读=" + notice)
        }

        // ---- 4) 桌面重启（脚本里也有，这里保证一次） ----
        val launcher = restartLauncher(context)
        log(context, "launcherRestarted=" + launcher)

        // ---- 5) 断网（更新器已禁用就跳过它，只处理设置） ----

        val blockedLabels = ArrayList<String>()
        val blockedUids = ArrayList<Int>()
        val notes = ArrayList<String>()
        for ((pkg, label) in PACKAGES) {
            if (pkg == UPDATER && updaterMode.isNotBlank()) {
                // 已经禁用了，再插规则意义不大，省一次 iptables 操作
                continue
            }
            val uid = uidOf(context, pkg)
            if (uid == null) {
                notes.add(label + " 未安装")
                continue
            }
            if (uid == SYSTEM_UID) {
                notes.add(label + " 与系统共用 uid 1000，未断网")
                continue
            }
            if (applyRules(uid)) {
                blockedUids.add(uid)
                blockedLabels.add(label)
            } else {
                notes.add(label + " 断网失败")
            }
        }
        log(context, "iptables 成功 uids=" + blockedUids + " 备注=" + notes)

        OtaStore.saveBlocked(context, blockedUids, updaterMode)

        val cleared = notice == "-1"
        val muted = updaterMode.isNotBlank()
        // 只要「清提醒」或「断网/禁用」有一件成立，就算这次成功（开关保持开启）
        val ok = cleared || badgeCleared || muted || blockedUids.isNotEmpty()

        val head = buildString {
            append(if (cleared) "已清更新提醒" else "更新提醒没写进去")
            if (badgeCleared) append("、桌面红点已清")
            append(if (launcher) "，桌面已重启" else "，桌面没能重启")
            if (muted) append("；更新器已").append(if (updaterMode == "disabled") "禁用" else "暂停")
            if (blockedLabels.isNotEmpty()) append("；已断网：").append(blockedLabels.joinToString("、"))
        }
        val message = if (notes.isEmpty()) head else head + "（" + notes.joinToString("；") + "）"
        log(context, "结果 ok=" + ok + " -> " + message)
        // 成功就清掉日志文件；失败才留档
        if (ok) {
            dropLog(context)
        } else {
            log(context, "（失败：日志保留，方便查原因）")
        }
        return Result(ok, message)
    }

    /** 关闭「禁止升级」：恢复更新器 → 删规则 → 恢复联网 */
    fun disable(context: Context): Result {
        resetLog(context)
        log(context, "======== 关闭「禁止升级」 ========")
        if (!RootShell.isRooted) {
            log(context, "没有 root，无法恢复")
            return Result(false, "需要 root 才能恢复到联网状态")
        }

        val mode = OtaStore.updaterMode(context)
        val restored = when (mode) {
            "disabled" -> RootShell.execOk(BIN + "pm enable --user 0 " + UPDATER)
            "suspended" -> RootShell.execOk(BIN + "pm unsuspend --user 0 " + UPDATER)
            else -> true
        }
        log(context, "恢复更新器（" + mode.ifBlank { "无" } + "）=" + restored)

        val uids = OtaStore.blockedUids(context)
        var removed = 0
        for (uid in uids) {
            if (deleteRules(uid)) removed++
        }
        log(context, "删除规则=" + removed + "（记录 " + uids.size + " 个 uid）")

        OtaStore.clearBlocked(context)

        val message = when {
            !restored -> "规则已删，但更新器没能重新启用，请到系统设置里手动启用"
            uids.isEmpty() && mode.isBlank() -> "已恢复（本来就没有后台改动）"
            else -> buildString {
                append("已恢复联网")
                if (removed > 0) append("（删掉 ").append(removed).append(" 条断网规则）")
                if (mode.isNotBlank()) append("；更新器已恢复")
            }
        }
        log(context, "结果 -> " + message)
        if (restored) dropLog(context) else log(context, "（失败：日志保留，方便查原因）")
        return Result(true, message)
    }

    /**
     * 自检：开关是开的，改动还在吗？
     *
     * 重启会清掉 iptables（pm 状态是持久的），这时界面不能还显示"生效中"。
     */
    fun isEffective(context: Context): Boolean {
        if (!OtaStore.isBlocked(context)) return false
        if (OtaStore.updaterMode(context).isNotBlank()) return true
        val uids = OtaStore.blockedUids(context)
        if (uids.isEmpty()) return false
        return uids.all { hasRule(it) }
    }

    /** 自检失败时**只补规则**（不重跑脚本、不重启桌面） */
    fun reassert(context: Context): Result {
        if (!OtaStore.isBlocked(context)) return Result(true, "")
        if (!RootShell.isRooted) return Result(false, "需要 root 才能重新断网")
        val uids = OtaStore.blockedUids(context)
        if (uids.isEmpty()) return Result(true, "")
        var okCount = 0
        for (uid in uids) {
            if (applyRules(uid)) okCount++
        }
        log(context, "reassert 成功 " + okCount + "/" + uids.size)
        return if (okCount > 0) {
            Result(true, "重启后规则已失效，已自动重新断网")
        } else {
            Result(false, "断网规则没能重新插上")
        }
    }

    // ---------------------------------------------------------------- 更新器静音

    /**
     * 让更新器彻底安静：优先 `pm disable-user`，不行再试 `pm suspend`。
     *
     * 只断网的话，它每次检查失败都会弹"系统升级网络错误"，这才是用户看到的那个"错误"。
     *
     * @return "disabled" / "suspended" / ""（失败）
     */
    private fun muteUpdater(context: Context): String {
        if (RootShell.execOk(BIN + "pm disable-user --user 0 " + UPDATER)) {
            log(context, "pm disable-user 成功")
            return "disabled"
        }
        if (RootShell.execOk(BIN + "pm suspend --user 0 " + UPDATER)) {
            log(context, "pm suspend 成功")
            return "suspended"
        }
        log(context, "禁用 / 暂停更新器都失败，只能靠断网")
        return ""
    }

    // ---------------------------------------------------------------- 桌面重启

    /**
     * 重启桌面让图标角标从数据库重新读一遍（红标才会真的消失）。
     *
     * 脚本里也有这一步，但它用的是裸 `am`；root 环境的 PATH 可能被裁过，
     * `am: not found` 又被 `>/dev/null 2>&1` 吞掉 → 表现就是「点了没重启桌面」。
     * 这里用绝对路径，并且**等进程真的回来**再算成功。
     */
    private fun restartLauncher(context: Context): Boolean {
        val script = "" +
            "restart_one() {\n" +
            "  pkg=\"\$1\"\n" +
            "  [ -n \"\$pkg\" ] || return 1\n" +
            BIN + "am force-stop \"\$pkg\" >/dev/null 2>&1\n" +
            "  i=0\n" +
            "  while [ \$i -lt 12 ]; do\n" +
            "    " + BIN + "pidof \"\$pkg\" >/dev/null 2>&1 && return 0\n" +
            "    " + BIN + "sleep 0.2\n" +
            "    i=\$((i + 1))\n" +
            "  done\n" +
            "  return 1\n" +
            "}\n" +
            "restart_one com.bbk.launcher2 && { echo LAUNCHER_OK; exit 0; }\n" +
            "home=\$(" + BIN + "cmd package resolve-activity --brief -a android.intent.action.MAIN " +
            "-c android.intent.category.HOME 2>/dev/null | " + BIN + "tail -1 | " + BIN + "cut -d/ -f1)\n" +
            "if [ -n \"\$home\" ] && [ \"\$home\" != com.bbk.launcher2 ] && restart_one \"\$home\"; then\n" +
            "  echo LAUNCHER_OK\n" +
            "  exit 0\n" +
            "fi\n" +
            "echo LAUNCHER_FAIL\n"
        val (_, lines) = RootShell.execAll(script)
        lines.forEach { line -> if (line.isNotBlank()) log(context, "桌面| " + line) }
        return lines.any { it.trim() == "LAUNCHER_OK" }
    }

    // ---------------------------------------------------------------- 断网规则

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
            " -j DROP >/dev/null 2>&1 && { hit=1; continue; }\n" +
            "  \"\$c\" -w -I OUTPUT 1 -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j DROP >/dev/null 2>&1 && { hit=1; continue; }\n" +
            "  \"\$c\" -w -I OUTPUT 1 -m owner --uid-owner \$uid -j DROP >/dev/null 2>&1 && { hit=1; }\n" +
            "done\n" +
            "echo RULES=\$hit\n"
        val (_, lines) = RootShell.execAll(script)
        lines.forEach { line -> if (line.isNotBlank()) log(null, "iptables(" + uid + ")| " + line) }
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
            " -j DROP >/dev/null 2>&1; then\n" +
            "      \"\$c\" -w -D OUTPUT -m owner --uid-owner \$uid -m comment --comment " + COMMENT +
            " -j DROP >/dev/null 2>&1 || break\n" +
            "    elif \"\$c\" -w -C OUTPUT -m owner --uid-owner \$uid -j DROP >/dev/null 2>&1; then\n" +
            "      \"\$c\" -w -D OUTPUT -m owner --uid-owner \$uid -j DROP >/dev/null 2>&1 || break\n" +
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
            "hit=0\n" +
            "for c in iptables ip6tables; do\n" +
            "  command -v \"\$c\" >/dev/null 2>&1 || continue\n" +
            "  \"\$c\" -w -S OUTPUT 2>/dev/null | grep -q \"uid-owner " + uid + "\" && hit=1\n" +
            "done\n" +
            "echo HIT=\$hit\n"
        val (_, lines) = RootShell.execAll(script)
        return lines.any { it.trim() == "HIT=1" }
    }

    // ---------------------------------------------------------------- 杂项

    private fun sleep(ms: Long) {
        runCatching { Thread.sleep(ms) }
    }

    private fun logFile(context: Context): File? = runCatching {
        val dir = context.getExternalFilesDir("ota")
            ?: File(context.filesDir, "ota")
        if (!dir.exists()) dir.mkdirs()
        File(dir, "ota.log")
    }.getOrNull()

    /** 每次开关操作开始前清空日志：文件里只会有「这一次」的记录 */
    private fun resetLog(context: Context) {
        runCatching { logFile(context)?.delete() }
    }

    /** 操作成功就删掉日志（用户要求：开关跑完就清理）；失败才留档给人看 */
    private fun dropLog(context: Context) {
        runCatching { logFile(context)?.delete() }
    }

    /**
     * 统一日志：logcat（tag=MVIVO-OTA）+ 文件 `<外部私有目录>/ota/ota.log`。
     * 文件那条只在**失败**时保留（见 [dropLog]），方便把原因发出来。
     */
    private fun log(context: Context?, message: String) {
        Log.i(TAG, message)
        if (context == null) return
        runCatching {
            val file = logFile(context) ?: return@runCatching
            if (file.exists() && file.length() > 512 * 1024) file.delete()
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            file.appendText(stamp + "  " + message + "\n")
        }
    }
}