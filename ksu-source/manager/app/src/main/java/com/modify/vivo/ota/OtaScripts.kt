package com.modify.vivo.ota

import android.content.Context
import java.io.File

/**
 * 内置资源（`assets/ota/`）的释放工具。
 *
 * 为什么要释放：`assets` 里的东西不能直接执行，`/sdcard` 又没有可执行位，
 * 所以每次用之前把脚本丢到 App 私有目录（`cacheDir/ota/`）并 chmod 700。
 */
internal object OtaScripts {

    private const val ASSET_DIR = "ota"
    private const val CACHE_DIR = "ota"

    /** 需要释放的 shell 脚本 */
    private val SCRIPTS = listOf(
        "clear-all.sh",
        "clear-badge.sh",
        "clear-update-notice.sh",
        "install-module.sh",
    )

    /** 私有目录（不存在就建） */
    fun dir(context: Context): File =
        File(context.applicationContext.cacheDir, CACHE_DIR).apply { mkdirs() }

    /**
     * 把脚本释放到私有目录。
     *
     * @return 脚本所在目录；失败返回 null（磁盘不可写之类）
     */
    fun installScripts(context: Context): File? = runCatching {
        val dir = dir(context)
        for (name in SCRIPTS) {
            val target = File(dir, name)
            context.assets.open("$ASSET_DIR/$name").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.setReadable(true, true)
            target.setExecutable(true, true)
        }
        dir
    }.getOrNull()

    /** 把模块包释放到私有目录（已经存在且非空就复用）。 */
    fun installZip(context: Context, assetName: String): File? = runCatching {
        val target = File(dir(context), assetName)
        if (!target.isFile || target.length() <= 0L) {
            context.assets.open("$ASSET_DIR/$assetName").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.setReadable(true, true)
        }
        target.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()
}