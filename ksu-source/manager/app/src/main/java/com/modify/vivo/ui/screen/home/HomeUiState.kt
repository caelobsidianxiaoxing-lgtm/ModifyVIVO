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
 *   已登记（LSPosed 里有本模块）→ 已授权（勾了作用域）→ 已注入（进程真的加载了入口，有回执）
 */
@Immutable
data class HomeUiState(
    val systemInfo: SystemInfo = SystemInfo(),
    val rootAvailable: Boolean = false,
    val lspFrameworkInstalled: Boolean = false,
    val lspModuleRegistered: Boolean = false,
    val lspScopeCount: Int = 0,
    val lspSettingsScoped: Boolean = false,
    val lspInjected: Boolean = false,
    val injectedProcessCount: Int = 0,
    val lastInjectedPackage: String = "",
    val lspDaemonRunning: Boolean = false,
) {
    // 只有真的收到注入回执才算 LSP 就绪；光"登记+勾作用域"不算（否则只给 root 也会显示双绿）
    val hasLsp: Boolean get() = lspInjected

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
            SystemStatusLevel.Active -> "静默注入 掌控全域"
            SystemStatusLevel.Limited -> "给权限你给我给好了呀！"
            SystemStatusLevel.Inactive -> "NO NO NO 你这个老牧师的东西"
        }

    val statusSummary: String
        get() = when (level) {
            SystemStatusLevel.Active -> "Hook 已激活 · 自由即刻生效"
            SystemStatusLevel.Limited ->
                if (rootAvailable) "我记得我还有个老色批 ^LSP^ 兄弟" else "不给超级用户是怕我格你机吗？"
            SystemStatusLevel.Inactive -> "恭喜你 你成功被我开除了！"
        }
}

@Immutable
data class HomeActions(
    val onOpenUrl: (String) -> Unit,
)
