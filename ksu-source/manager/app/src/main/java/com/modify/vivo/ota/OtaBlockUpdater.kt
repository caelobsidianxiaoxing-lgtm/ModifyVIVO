package com.modify.vivo.ota

import android.content.Context
import android.util.Log
import com.modify.vivo.util.RootShell
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 功能：「禁止升级」（设置页的那个开关）。
 *
 * 执行顺序（每一步都**验证**，不是发完命令就当成功）：
 *   1. 跑用户给的 `clear-all.sh`（清更新提醒 + 清红点 + 重启桌面）
 *   2. `settings put system bbk_update_notice -1` 并回读
 *   3. **直接改两个角标数据库**并回读（不再只依赖脚本内部的前置检查）
 *   4. 多策略让更新器闭嘴：`pm disable-user` → 校验 → 不行再 `pm suspend` → 校验
 *   5. 给「更新器 / 设置」的 uid 插 iptables DROP 规则（uid 1000 跳过）
 *   6. 最后才重启桌面（保证它读到的是已经清干净的数据库）
 *
 * 判定：**核心是"更新器真被停掉"**（禁用/暂停/断网任一生效），
 * 清提醒、清红点、桌面重启只算"附赠项"，失败了会在 Toast 里如实说明。
 *
 * 全程日志：`logcat -s MVIVO-OTA` + `<外部私有目录>/ota/ota.log`
 * ★ 日志策略：每次开关开始前**清空重写**（文件里只有最近一次），
 *   成功也**保留** —— 上一轮就是因为"成功就删日志"，出问题时查不到任何原因。
 */
internal object OtaBlockUpdater {

    data class Result(val ok: Boolean, val message: String)

    private const val TAG = "MVIVO-OTA"

    /** 系统级 uid：绝不能按 uid 断它的网（会牵连 system_server） */
    private const val SYSTEM_UID = 1000

    /** iptables 规则标记：删除时靠它精确匹配 */
    private const val COMMENT = "mvivo_ota"

    /** root shell 的 PATH 不可信，一律用绝对路径 */
    private const val BIN = "/system/bin/"

    /**
     * 切到 init 的挂载命名空间再用。
     *
     * ★ 踩坑：App 的 root shell 在**应用私有 mount namespace** 里，`/data/user_de/...` 看不见
     *   （`[ -f AppBadge.db ]` 恒为假），所以 `clear-badge.sh` 一进去就 `exit 1`。
     *   `nsenter -t 1 -m` 进 init 的 ns 后，DB 正常可见可写。
     */
    private const val NS = "/system/bin/nsenter -t 1 -m -- "

    private const val UPDATER = "com.bbk.updater"
    private const val SETTINGS = "com.android.settings"
    private const val NOTICE_KEY = "bbk_update_notice"


    // ---------------------------------------------------------------- 开 / 关

    fun enable(context: Context): Result {
        resetLog(context)
        log(context, "======== 开启「禁止升级」 ========")
        if (!RootShell.isRooted) {
            log(context, "没有 root，直接返回")
            return Result(false, "需要 root：请在 KernelSU / Magisk 里给本应用授权")
        }

        val dir = OtaScripts.installScripts(context)
        if (dir == null) {
            log(context, "释放脚本失败")
            return Result(false, "释放脚本失败（应用私有目录不可写）")
        }

        // 先把"我们到底是谁"记下来：这一步能区分"真的以 root 在跑"还是"退化成普通 shell 了"
        log(context, "id -u = " + RootShell.exec(BIN + "id -u").trim() +
            " ；shell.isRoot = " + RootShell.isRooted)

        // ---- 1) 用户给的那份 clear-all.sh：**进 init 的挂载命名空间**再跑 ----
        // ★ 踩坑记录：App 的 root shell 在应用私有 mount namespace 里，
        //   看不到 /data/user_de/...（`[ -f AppBadge.db ]` 必然为假 → 脚本直接 exit 1）。
        //   `nsenter -t 1 -m` 切到 init 的 namespace 后一切正常。
        val (scriptOk, scriptLines) = RootShell.execAll(NS + "sh '" + dir.absolutePath + "/clear-all.sh'")
        scriptLines.forEach { line -> if (line.isNotBlank()) log(context, "脚本| " + line) }
        log(context, "clear-all.sh exitOk=" + scriptOk)

        // ---- 2) 更新提醒：自己再写一次并回读（绝对路径） ----
        var notice = readNotice()
        log(context, "回读 bbk_update_notice=" + notice)
        if (notice != "-1") {
            RootShell.exec(BIN + "settings put system " + NOTICE_KEY + " -1")
            sleep(500)
            notice = readNotice()
            log(context, "兜底写入后回读=" + notice)
        }

        // ---- 3) 红点：直接改数据库并回读（不依赖脚本内部检查） ----
        val badgeOk = clearBadgeDirect(context)

        // ---- 4) 让更新器闭嘴：禁用/暂停，且校验真的生效 ----
        val updaterMode = muteUpdater(context)
        log(context, "更新器最终状态=" + updaterMode.ifBlank { "仍是启用" })

        // ---- 5) 断网 ----
        val blockedUids = ArrayList<Int>()
        val blockedLabels = ArrayList<String>()
        val notes = ArrayList<String>()
        if (updaterMode.isBlank()) {
            val uid = uidOf(context, UPDATER)
            if (uid == null) {
                notes.add("更新器未安装")
            } else if (applyRules(context, uid)) {
                blockedUids.add(uid)
                blockedLabels.add("更新器")
            } else {
                notes.add("更新器断网失败")
            }
        }
        val settingsUid = uidOf(context, SETTINGS)
        when {
            settingsUid == null -> notes.add("设置未安装")
            settingsUid == SYSTEM_UID -> notes.add("设置与系统共用 uid 1000，未断网")
            applyRules(context, settingsUid) -> {
                blockedUids.add(settingsUid)
                blockedLabels.add("设置")
            }

            else -> notes.add("设置断网失败")
        }
        log(context, "断网结果 uids=" + blockedUids + " 备注=" + notes)

        // ---- 6) 最后重启桌面，让它读已清干净的数据库 ----
        val launcher = restartLauncher(context)
        log(context, "launcherRestarted=" + launcher)

        OtaStore.saveBlocked(context, blockedUids, updaterMode)

        val cleared = notice == "-1"
        val muted = updaterMode.isNotBlank()
        val netOk = blockedUids.isNotEmpty()
        // 核心判定：更新器要么被禁用/暂停，要么被断网；否则就是没成功
        val ok = muted || netOk

        val head = buildString {
            append(if (muted) "更新器已" + (if (updaterMode == "disabled") "禁用" else "暂停") else "更新器没停掉")
            if (netOk) append("；已断网：").append(blockedLabels.joinToString("、"))
            append("；")
            append(if (cleared) "更新提醒已清" else "更新提醒没清掉")
            append(if (badgeOk) "、红点已清" else "、红点没清掉")
            append(if (launcher) "、桌面已重启" else "、桌面没重启")
        }
        val message = if (notes.isEmpty()) head else head + "（" + notes.joinToString("；") + "）"
        log(context, "结果 ok=" + ok + " -> " + message)
        log(context, "日志保留在 " + logPath(context))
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
            // 先 default-state 回到"系统默认"，不留下"被显式启用"的痕迹；不行再 enable
            "disabled" -> RootShell.execOk(BIN + "pm default-state --user 0 " + UPDATER) ||
                RootShell.execOk(BIN + "pm enable --user 0 " + UPDATER)
            "suspended" -> RootShell.execOk(BIN + "pm unsuspend --user 0 " + UPDATER)
            else -> true
        }
        log(context, "恢复更新器（" + mode.ifBlank { "无" } + "）=" + restored + " 现状=" + updaterState())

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
            if (applyRules(context, uid)) okCount++
        }
        log(context, "reassert 成功 " + okCount + "/" + uids.size)
        return if (okCount > 0) {
            Result(true, "重启后规则已失效，已自动重新断网")
        } else {
            Result(false, "断网规则没能重新插上")
        }
    }

    // ---------------------------------------------------------------- 更新器

    /** 更新器当前状态：是否被禁用 / 是否被暂停 */
    private fun updaterState(): String {
        val script = "" +
            "echo DISABLED=\$(/system/bin/pm list packages -d 2>/dev/null " +
            "| /system/bin/grep -c 'com.bbk.updater')\n" +
            "echo SUSPENDED=\$(/system/bin/dumpsys package " + UPDATER + " 2>/dev/null " +
            "| /system/bin/grep -m1 -o 'suspended=true')\n"
        val (_, lines) = RootShell.execAll(script)
        val disabled = lines.any { it.trim() == "DISABLED=1" }
        val suspended = lines.any { it.trim() == "SUSPENDED=suspended=true" }
        return when {
            disabled -> "disabled"
            suspended -> "suspended"
            else -> ""
        }
    }

    /**
     * 让更新器停掉：先 `pm disable-user`，校验；不行再 `pm suspend`，校验。
     *
     * vivo 对系统应用有保护，`pm disable-user` 有时会"返回 0 但马上被还原"，
     * 所以这里必须**回读真实状态**再算数。
     */
    private fun muteUpdater(context: Context): String {
        val before = updaterState()
        if (before.isNotBlank()) return before

        val (ok1, out1) = RootShell.execAll(BIN + "pm disable-user --user 0 " + UPDATER)
        out1.forEach { if (it.isNotBlank()) log(context, "disable-user| " + it) }
        val after1 = updaterState()
        log(context, "disable-user ok=" + ok1 + " 结果=" + after1.ifBlank { "仍未禁用" })
        if (after1.isNotBlank()) return after1

        val (ok2, out2) = RootShell.execAll(BIN + "pm suspend --user 0 " + UPDATER)
        out2.forEach { if (it.isNotBlank()) log(context, "suspend| " + it) }
        val after2 = updaterState()
        log(context, "suspend ok=" + ok2 + " 结果=" + after2.ifBlank { "仍未暂停" })
        return after2
    }

    // ---------------------------------------------------------------- 更新提醒 / 红点

    private fun readNotice(): String =
        RootShell.exec(BIN + "settings get system " + NOTICE_KEY).trim()

    /**
     * 直接改两个角标数据库，并回读校验。
     *
     * 为什么不再全靠 `clear-badge.sh`：它开头有三道前置检查（sqlite3 / 两个库路径），
     * 只要 ROM 路径不同就直接 `exit 1`，连改都不改 —— 这是上一轮"红点还在"的原因。
     */
    private fun clearBadgeDirect(context: Context): Boolean {
        // 所有涉及 /data/user_de 的命令都要走 nsenter（App 的 mount namespace 里看不到它）。
        // 先探测库的真实路径，再 update + 回读。
        val script = "" +
            "echo 探查\n" +
            "abe=\$(" + NS + BIN + "find /data/user_de/0/com.vivo.abe -name '*Badge*.db' " +
            "2>/dev/null | " + BIN + "head -1)\n" +
            "ldb=\$(" + NS + BIN + "find /data/user_de/0/com.bbk.launcher2 -name 'launcher.db' " +
            "2>/dev/null | " + BIN + "head -1)\n" +
            "echo ABE_PATH=\$abe\n" +
            "echo LDB_PATH=\$ldb\n" +
            "if [ -n \"\$abe\" ] && " + NS + BIN + "test -f \"\$abe\"; then\n" +
            "  " + NS + BIN + "sqlite3 \"\$abe\" \"update AppBadge set num=0, realNum=0, pushNum=0 " +
            "where pkg='" + SETTINGS + "';\" 2>&1\n" +
            "  echo ABE_NOW=\$(" + NS + BIN + "sqlite3 \"\$abe\" \"select num||'/'||realNum from AppBadge " +
            "where pkg='" + SETTINGS + "';\" 2>&1)\n" +
            "  " + NS + BIN + "am force-stop com.vivo.abe >/dev/null 2>&1\n" +
            "fi\n" +
            "if [ -n \"\$ldb\" ] && " + NS + BIN + "test -f \"\$ldb\"; then\n" +
            "  " + NS + BIN + "sqlite3 \"\$ldb\" \"update attribute set notificationNum=0 " +
            "where intent like '" + SETTINGS + "/%';\" 2>&1\n" +
            "  echo LDR_NOW=\$(" + NS + BIN + "sqlite3 \"\$ldb\" \"select notificationNum from attribute " +
            "where intent like '" + SETTINGS + "/%';\" 2>&1)\n" +
            "fi\n" +
            "echo DONE\n"
        val (_, lines) = RootShell.execAll(script)
        lines.forEach { line -> if (line.isNotBlank()) log(context, "红点| " + line) }

        fun value(prefix: String): String = lines
            .firstOrNull { it.startsWith(prefix) }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()

        val abePath = value("ABE_PATH=")
        val ldbPath = value("LDB_PATH=")
        val abeNow = value("ABE_NOW=")
        val ldbNow = value("LDR_NOW=")
        log(context, "红点回读 abe=" + abeNow + " launcher=" + ldbNow +
            " 路径=" + abePath + " / " + ldbPath)

        if (abePath.isEmpty() && ldbPath.isEmpty()) return false
        val abeOk = abePath.isEmpty() || abeNow == "0/0" || abeNow.isEmpty()
        val ldbOk = ldbPath.isEmpty() || ldbNow == "0" || ldbNow.isEmpty()
        return abeOk && ldbOk
    }

    // ---------------------------------------------------------------- 桌面重启

    /**
     * 重启桌面让图标角标从数据库重新读一遍（红标才会真的消失）。
     *
     * 用绝对路径，并且**等进程真的回来**再算成功。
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
    private fun applyRules(context: Context?, uid: Int): Boolean {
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
        lines.forEach { line -> if (line.isNotBlank()) log(context, "iptables(" + uid + ")| " + line) }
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
        val dir = context.getExternalFilesDir("ota") ?: File(context.filesDir, "ota")
        if (!dir.exists()) dir.mkdirs()
        File(dir, "ota.log")
    }.getOrNull()

    private fun logPath(context: Context): String = logFile(context)?.absolutePath.orEmpty()

    /** 每次开关操作开始前清空：文件里只有最近一次的记录（不会再涨） */
    private fun resetLog(context: Context) {
        runCatching { logFile(context)?.delete() }
    }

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