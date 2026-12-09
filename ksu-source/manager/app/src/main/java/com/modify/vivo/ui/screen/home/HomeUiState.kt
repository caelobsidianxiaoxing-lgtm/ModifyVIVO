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

enum class SystemStatusLevel { Active, Limited, Inactive }

/**
 * 纯 UI 版本：只做检测，不注入。
 * 「LSP 是否可用」以 **LSPosed 配置库里有没有本模块 + 有没有勾作用域** 为准。
 */
@Immutable
data class HomeUiState(
    val systemInfo: SystemInfo = SystemInfo(),
    val rootAvailable: Boolean = false,
    val lspFrameworkInstalled: Boolean = false,
    val lspModuleRegistered: Boolean = false,
    val lspScopeCount: Int = 0,
    val lspDaemonRunning: Boolean = false,
) {
    /** 真正拿到 LSP 权限：LSPosed 里已启用 + 至少一个作用域 */
    val hasLsp: Boolean get() = lspModuleRegistered && lspScopeCount > 0

    val level: SystemStatusLevel
        get() = when {
            rootAvailable && hasLsp -> SystemStatusLevel.Active
            rootAvailable || hasLsp -> SystemStatusLevel.Limited
            else -> SystemStatusLevel.Inactive
        }

    val isSELinuxPermissive: Boolean get() = systemInfo.selinuxStatus == "Permissive"

    val lspSummary: String
        get() = when {
            hasLsp -> "已授权 · 作用域 $lspScopeCount 个"
            lspModuleRegistered -> "已在 LSPosed 启用，但没有勾作用域"
            lspFrameworkInstalled -> "已装 LSPosed，本模块未启用"
            lspDaemonRunning -> "检测到 LSP 守护进程"
            else -> "未检测到 LSPosed"
        }

    /** 状态卡标题 */
    val statusTitle: String
        get() = when (level) {
            SystemStatusLevel.Active -> "正常工作"
            SystemStatusLevel.Limited -> if (rootAvailable) "仅 Root" else "仅 LSP"
            SystemStatusLevel.Inactive -> "未生效"
        }

    /** 状态卡副标题 */
    val statusSummary: String
        get() = when (level) {
            SystemStatusLevel.Active -> "Root 与 LSP 权限都已就绪"
            SystemStatusLevel.Limited -> if (rootAvailable) {
                "Root 已就绪，LSP 权限未授予"
            } else {
                "LSP 已授权，Root 未就绪"
            }
            SystemStatusLevel.Inactive -> "既没有 Root，也没有 LSP 权限"
        }
}

@Immutable
data class HomeActions(
    val onOpenUrl: (String) -> Unit,
)
