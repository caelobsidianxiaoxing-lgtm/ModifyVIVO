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
 * Active   两个都在（root + LSP 框架都在）
 * Limited  只有一个
 * Inactive 都没有
 */
enum class SystemStatusLevel { Active, Limited, Inactive }

/**
 * 纯 UI 版本：这里只做「检测」，不做任何注入。
 */
@Immutable
data class HomeUiState(
    val systemInfo: SystemInfo = SystemInfo(),
    /** libsu 能不能拿到 root */
    val rootAvailable: Boolean = false,
    /** LSPosed 管理器是否装了 */
    val lspFrameworkInstalled: Boolean = false,
    /** LSPosed 守护进程是否在跑（需要 root 才能看） */
    val lspDaemonRunning: Boolean = false,
) {
    val hasLsp: Boolean get() = lspFrameworkInstalled || lspDaemonRunning

    val level: SystemStatusLevel
        get() = when {
            rootAvailable && hasLsp -> SystemStatusLevel.Active
            rootAvailable || hasLsp -> SystemStatusLevel.Limited
            else -> SystemStatusLevel.Inactive
        }

    val isSELinuxPermissive: Boolean
        get() = systemInfo.selinuxStatus == "Permissive"

    val lspSummary: String
        get() = when {
            lspFrameworkInstalled && lspDaemonRunning -> "LSPosed 已安装，守护进程运行中"
            lspFrameworkInstalled -> "LSPosed 已安装，守护进程未运行"
            lspDaemonRunning -> "检测到 LSP 守护进程，但没找到管理器"
            else -> "未检测到 LSP 框架"
        }
}

@Immutable
data class HomeActions(
    val onOpenUrl: (String) -> Unit,
)
