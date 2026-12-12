package com.modify.vivo.ota

import android.content.Context
import com.modify.vivo.util.RootShell
import java.io.File
import java.util.zip.ZipFile

/**
 * 功能：「伪系统最高版本」—— 把内置的 KernelSU 模块刷进 `/data/adb/modules/block_vivo_ota`。
 *
 * 刷入不是「解压就完事」：
 *   这个模块的 `system.prop` 在包里只有一句注释，真正的伪装版本号由
 *   `customize.sh` → `lib/vivo_state.sh` 的 `render_system_prop` 在安装时生成。
 *   直接拷目录会得到一个空 system.prop（模块等于没装），
 *   所以真正的活在 `assets/ota/install-module.sh` 里，这里只负责：
 *     校验 → 释放资源 → 调脚本 → 解析结果 → 记状态。
 */
internal object OtaModuleInstaller {

    data class Result(val ok: Boolean, val message: String)

    /** 内置模块包（assets/ota/ 下） */
    private const val ASSET_ZIP = "block_vivo_ota_v1.2.zip"

    /** 模块 id（与 module.prop 里必须一致） */
    private const val MODULE_ID = "block_vivo_ota"

    /** 安装目标：KSU / Magisk 的模块目录 */
    private const val MODULE_DIR = "/data/adb/modules/" + MODULE_ID

    private data class ModuleInfo(val id: String, val name: String, val version: String)

    /** 刷入模块；成功后 UI 提示「请进行软重启」 */
    fun install(context: Context): Result {
        if (!RootShell.isRooted) return Result(false, "需要 root：请在 Magisk / KernelSU 里给本应用授权")

        val dir = OtaScripts.installScripts(context)
            ?: return Result(false, "释放脚本失败（应用私有目录不可写）")
        val zip = OtaScripts.installZip(context, ASSET_ZIP)
            ?: return Result(false, "内置模块包释放失败")
        val info = readModuleProp(zip)
            ?: return Result(false, "内置模块包损坏（读不到 module.prop）")
        if (info.id != MODULE_ID) {
            return Result(false, "内置模块包 id 不符（" + info.id + "）")
        }

        val (execOk, lines) = RootShell.execAll(
            "sh '" + dir.absolutePath + "/install-module.sh' '" + zip.absolutePath + "' '" + MODULE_DIR + "'",
        )
        val okLine = lines.any { it.trim() == "MVIVO_OK" }

        if (!execOk || !okLine) {
            val fail = lines.firstOrNull { it.contains("MVIVO_FAIL") }
            val reason = if (fail != null) {
                fail.substringAfter("MVIVO_FAIL:").trim()
            } else {
                "刷入失败（脚本返回非 0）"
            }
            return Result(false, reason)
        }

        OtaStore.saveModule(context, info.id, info.version)
        return Result(true, "已刷入「" + info.name + "」" + info.version + "，请进行软重启")
    }

    /**
     * 卸载模块：把 `/data/adb/modules/block_vivo_ota` 整个挪到 `/data/local/tmp`。
     *
     * 为什么不删掉：留一份备份，出问题能拿回来；挪走以后 KSU 就不再加载它（等于卸载），
     * 想彻底删除可以在重启后自行清理 `/data/local/tmp/mvivo_ota_uninstalled_*`。
     *
     * 也可以只在目录里放一个 `remove` 标记（KSU 下次开机删），但用户要"现在就没有"，
     * 所以这里直接挪走。
     */
    fun uninstall(context: Context): Result {
        if (!RootShell.isRooted) return Result(false, "需要 root：请在 KernelSU / Magisk 里给本应用授权")

        val script = "" +
            "d=" + MODULE_DIR + "\n" +
            "if [ ! -d \"\$d\" ]; then echo NOT_INSTALLED; exit 0; fi\n" +
            "bak=/data/local/tmp/mvivo_ota_uninstalled_\$(/system/bin/date +%s)\n" +
            "/system/bin/mv \"\$d\" \"\$bak\" 2>/dev/null || { echo MVIVO_FAIL: 模块目录被占用，挪不动; exit 1; }\n" +
            "echo BACKUP=\$bak\n" +
            "echo MVIVO_OK\n"
        val (_, lines) = RootShell.execAll(script)

        if (lines.any { it.trim() == "NOT_INSTALLED" }) {
            OtaStore.clearModule(context)
            return Result(true, "模块本来就没装，已清理状态")
        }
        if (!lines.any { it.trim() == "MVIVO_OK" }) {
            val fail = lines.firstOrNull { it.contains("MVIVO_FAIL") }
            return Result(false, fail?.substringAfter("MVIVO_FAIL:")?.trim() ?: "卸载失败（脚本返回非 0）")
        }

        OtaStore.clearModule(context)
        val backup = lines.firstOrNull { it.startsWith("BACKUP=") }
            ?.substringAfter("BACKUP=")?.trim().orEmpty()
        return Result(
            true,
            if (backup.isEmpty()) "已卸载模块，重启后版本号恢复原样" else "已卸载模块（备份在 $backup），重启后版本号恢复原样",
        )
    }

    /** 从 zip 里读 module.prop（只要 id / name / version） */
    private fun readModuleProp(zip: File): ModuleInfo? = runCatching {
        ZipFile(zip).use { zf ->
            val entry = zf.getEntry("module.prop") ?: return@runCatching null
            val text = zf.getInputStream(entry).bufferedReader().use { it.readText() }
            var id = ""
            var name = ""
            var version = ""
            text.lineSequence().forEach { line ->
                val clean = line.trim()
                when {
                    clean.startsWith("id=") -> id = clean.removePrefix("id=").trim()
                    clean.startsWith("name=") -> name = clean.removePrefix("name=").trim()
                    clean.startsWith("version=") -> version = clean.removePrefix("version=").trim()
                }
            }
            if (id.isBlank()) null else ModuleInfo(id, name, version)
        }
    }.getOrNull()

    // ---------------------------------------------------------------- 真实状态检测

    /** 磁盘上的真实状态 */
    data class InstallState(
        val installed: Boolean = false,
        val version: String = "",
        /** KSU 里被停用（有 disable 标记） */
        val disabled: Boolean = false,
        /** 被标记为「重启后删除」（有 remove 标记） */
        val removePending: Boolean = false,
    )

    /**
     * 去 `/data/adb/modules/block_vivo_ota` 看一眼到底装没装。
     *
     * ★ 不能用「上次点过按钮」来推断：用户可能已经在 KSU 管理器里删掉/停用了，
     *   那界面就不能再显示"已刷入"。所有路径都用绝对路径（root shell 的 PATH 不可信）。
     */
    fun detect(context: Context): InstallState {
        if (!RootShell.isRooted) return InstallState()
        val dir = "/data/adb/modules/" + MODULE_ID
        val script = "" +
            "d=" + dir + "\n" +
            "if [ -d \"\$d\" ]; then\n" +
            "  echo INSTALLED=1\n" +
            "  echo VERSION=\$(/system/bin/sed -n 's/^version=//p' \"\$d/module.prop\" 2>/dev/null " +
            "| /system/bin/head -1)\n" +
            "  [ -f \"\$d/disable\" ] && echo DISABLED=1 || echo DISABLED=0\n" +
            "  [ -f \"\$d/remove\" ] && echo REMOVE=1 || echo REMOVE=0\n" +
            "else\n" +
            "  echo INSTALLED=0\n" +
            "fi\n"
        val (_, lines) = RootShell.execAll(script)

        fun value(key: String): String = lines
            .firstOrNull { it.startsWith(key + "=") }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()

        return InstallState(
            installed = value("INSTALLED") == "1",
            version = value("VERSION"),
            disabled = value("DISABLED") == "1",
            removePending = value("REMOVE") == "1",
        )
    }
}