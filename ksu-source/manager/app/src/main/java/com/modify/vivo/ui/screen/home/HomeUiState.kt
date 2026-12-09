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
 * 纯 UI + 检测。判定链条：
 *   已登记（LSPosed 里有本模块）→ 已授权（勾了作用域）→ 已注入（进程真的加载了我们的入口，有回执）
 */
@Immutable
data class HomeUiState(
    val systemInfo: SystemInfo = SystemInfo(),
    val rootAvailable: Boolean = false,
    val lspFrameworkInstalled: Boolean = false,
    val lspModuleRegistered: Boolean = false,
    val lspScopeCount: Int = 0,
    /** 推荐作用域（设置）有没有被勾上 */
    val lspSettingsScoped: Boolean = false,
    /** 收到过注入回执（真的注入了） */
    val lspInjected: Boolean = false,
    val injectedProcessCount: Int = 0,
    val lastInjectedPackage: String = "",
    val lspDaemonRunning: Boolean = false,
) {
    /** LSP 一侧算不算就绪：有回执最硬，否则退而看授权 */
    val hasLsp: Boolean get() = lspInjected || (lspModuleRegistered && lspScopeCount > 0)

    val level: SystemStatusLevel
        get() = when {
            rootAvailable && hasLsp -> SystemStatusLevel.Active
            rootAvailable || hasLsp -> SystemStatusLevel.Limited
            else -> SystemStatusLevel.Inactive
        }

    val isSELinuxPermissive: Boolean get() = systemInfo.selinuxStatus == "Permissive"

    val lspSummary: String
        get() = when {
            lspInjected -> "已注入 · $injectedProcessCount 个进程（最近 $lastInjectedPackage）"
            lspSettingsScoped -> "已授权，还没收到注入回执（打开一次设置试试）"
            lspModuleRegistered -> "已在 LSPosed 启用，但没勾作用域"
            lspFrameworkInstalled -> "已装 LSPosed，本模块未启用"
            lspDaemonRunning -> "检测到 LSP 守护进程"
            else -> "未检测到 LSPosed"
        }

    val statusTitle: String
        get() = when (level) {
            SystemStatusLevel.Active -> "正常工作"
            SystemStatusLevel.Limited -> if (rootAvailable) "仅 Root" else "仅 LSP"
            SystemStatusLevel.Inactive -> "未生效"
        }

    val statusSummary: String
        get() = when (level) {
            SystemStatusLevel.Active -> "Root 与 LSP 注入都已就绪"
            SystemStatusLevel.Limited -> if (rootAvailable) {
                "Root 已就绪，LSP 权限未生效"
            } else {
                "LSP 已就绪，Root 未就绪"
            }
            SystemStatusLevel.Inactive -> "既没有 Root，也没有 LSP"
        }
}

@Immutable
data class HomeActions(
    val onOpenUrl: (String) -> Unit,
)
