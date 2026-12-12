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
}