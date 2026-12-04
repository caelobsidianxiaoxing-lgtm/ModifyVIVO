package com.modify.vivo.mod.engine

import com.modify.vivo.mod.ModLog
import java.io.File

/**
 * 目标进程侧的目录初始化。
 *
 * /data/bbkcore 是 777，SystemUI/设置这些进程也能写，
 * 所以首次注入时顺手把模块目录建好，用户直接丢图片进去即可，
 * 不用再手动 mkdir / chmod。
 *
 * 只在目录不存在时创建，绝不覆盖已有素材。
 */
object RuntimeBootstrap {

    private const val ROOT = "/data/bbkcore/modifyvivo"

    private val DIRS = listOf(
        "background", "bg_effect", "account", "menu_text", "status_text",
        "device_info", "system_card", "click_alpha", "super_card",
        "fingerprint", "dialpad", "game_sidebar", "update_fake",
        "_probe",
    )

    @Volatile
    private var done = false

    fun ensure() {
        if (done) return
        done = true
        runCatching {
            val root = File(ROOT)
            if (!root.exists()) root.mkdirs()
            root.setReadable(true, false)
            root.setExecutable(true, false)
            DIRS.forEach { name ->
                val dir = File(root, name)
                if (!dir.exists()) {
                    dir.mkdirs()
                    dir.setReadable(true, false)
                    dir.setExecutable(true, false)
                }
            }
            ModLog.i("目录已就绪: $ROOT")
        }.onFailure { ModLog.e("目录初始化失败: $ROOT", it) }
    }
}
