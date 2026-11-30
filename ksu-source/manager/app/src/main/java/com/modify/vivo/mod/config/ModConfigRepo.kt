package com.modify.vivo.mod.config

import android.net.Uri
import com.modify.vivo.ksuApp
import com.modify.vivo.ui.util.getRootShell
import com.topjohnwu.superuser.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 读写各功能模块的配置文件（/data/bbkcore/modifyvivo/<module>/）。
 * 目标进程没有 root，所以文件必须放在 777 的 /data/bbkcore 下；
 * 本应用通过 root shell 写文件并统一 chmod 644。
 */
object ModConfigRepo {
    private const val ROOT = "/data/bbkcore/modifyvivo"

    private fun dirOf(module: String) = "$ROOT/$module"

    suspend fun read(module: String, name: String): String = withContext(Dispatchers.IO) {
        runCatching {
            ShellUtils.fastCmd(getRootShell(), "cat '${dirOf(module)}/$name' 2>/dev/null")
        }.getOrDefault("")
    }

    suspend fun write(module: String, name: String, content: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(ksuApp.cacheDir, "modifyvivo_cfg_${module}_$name")
                tmp.writeText(content)
                ShellUtils.fastCmd(
                    getRootShell(),
                    "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/$name' && " +
                        "chmod 644 '${dirOf(module)}/$name' && rm -f '${tmp.absolutePath}'"
                )
                tmp.delete()
                true
            }.getOrDefault(false)
        }

    suspend fun saveImage(module: String, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(ksuApp.cacheDir, "modifyvivo_bg_${module}.img")
            ksuApp.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            ShellUtils.fastCmd(
                getRootShell(),
                "mkdir -p '${dirOf(module)}' && cp '${tmp.absolutePath}' '${dirOf(module)}/bg.png' && " +
                    "chmod 644 '${dirOf(module)}/bg.png'"
            )
            tmp.delete()
            true
        }.getOrDefault(false)
    }

    suspend fun delete(module: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ShellUtils.fastCmd(getRootShell(), "rm -f '${dirOf(module)}/$name'")
            true
        }.getOrDefault(false)
    }

    suspend fun exists(module: String, name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            ShellUtils.fastCmd(getRootShell(), "[ -f '${dirOf(module)}/$name' ] && echo yes || echo no")
                .contains("yes")
        }.getOrDefault(false)
    }
}
