package com.modify.vivo.ui.screen.home

import androidx.compose.runtime.Immutable

@Immutable
data class SystemInfo(
    val kernelVersion: String = "",
    val managerVersion: String = "",
    val deviceModel: String = "",
    val fingerprint: String = "",
    val selinuxStatus: String = "Unknown",
    val seccompStatus: Int = -1,
)

/**
 * Active   两个都工作（root + LSP 注入都在）
 * Limited  只有一个
 * Inactive 都没有
 */
enum class SystemStatusLevel { Active, Limited, Inactive }

@Immutable
data class HomeUiState(
    val systemInfo: SystemInfo = SystemInfo(),
    /** libsu 能不能拿到 root（写 /data/bbkcore 必需） */
    val rootAvailable: Boolean = false,
    /** 本进程是否真的被 LSPosed 注入（读注入层写的标记文件） */
    val lspInjected: Boolean = false,
    /** 只是装了 LSP 管理器，不代表注入了 */
    val lspFrameworkInstalled: Boolean = false,
    /** /data/bbkcore/modifyvivo 是否存在且 0755 */
    val configDirReady: Boolean = false,
) {
    val level: SystemStatusLevel
        get() = when {
            rootAvailable && lspInjected -> SystemStatusLevel.Active
            rootAvailable || lspInjected -> SystemStatusLevel.Limited
            else -> SystemStatusLevel.Inactive
        }

    val isSELinuxPermissive: Boolean
        get() = systemInfo.selinuxStatus == "Permissive"
}

@Immutable
data class HomeActions(
    val onOpenUrl: (String) -> Unit,
)
