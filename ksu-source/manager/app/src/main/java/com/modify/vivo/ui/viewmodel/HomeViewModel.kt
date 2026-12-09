package com.modify.vivo.ui.viewmodel

import android.content.Context
import android.os.Build
import android.system.Os
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.modify.vivo.detection.LspDetector
import com.modify.vivo.hook.PingProvider
import com.modify.vivo.ui.screen.home.HomeUiState
import com.modify.vivo.ui.screen.home.SystemInfo
import com.modify.vivo.ui.screen.home.getManagerVersion
import com.modify.vivo.ui.util.getSELinuxStatusRaw
import com.modify.vivo.ui.util.resolveDeviceName
import com.modify.vivo.util.RootShell

class HomeViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.value = withContext(Dispatchers.IO) { buildState() }
        }
    }

    private fun buildState(): HomeUiState {
        val managerVersion = runCatching { getManagerVersion(com.modify.vivo.appCtx) }.getOrNull()
        val root = RootShell.isRooted
        val pings = readPings()
        return HomeUiState(
            systemInfo = SystemInfo(
                kernelVersion = Os.uname().release,
                managerVersion = managerVersion?.let { "${it.versionName} (${it.versionCode})" } ?: "",
                deviceModel = resolveDeviceName(),
                fingerprint = Build.FINGERPRINT,
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching { Os.prctl(21, 0, 0, 0, 0) }.getOrDefault(-1),
            ),
            rootAvailable = root,
            lspFrameworkInstalled = LspDetector.isLspFrameworkInstalled(),
            lspModuleRegistered = if (root) LspDetector.isModuleRegistered() else false,
            lspScopeCount = if (root) LspDetector.scopeCount() else 0,
            lspSettingsScoped = if (root) LspDetector.hasScope(LspDetector.RECOMMENDED_SCOPE) else false,
            lspInjected = LspDetector.isInjected() || pings.first > 0,
            injectedProcessCount = pings.first,
            lastInjectedPackage = pings.second,
            lspDaemonRunning = LspDetector.isDaemonRunning(),
        )
    }

    /** 注入回执概况：(最近 7 天回过执的进程数, 最近的包名) */
    private fun readPings(): Pair<Int, String> {
        val prefs = com.modify.vivo.appCtx.getSharedPreferences(PingProvider.PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val alive = prefs.all
            .filterKeys { !it.startsWith("__") }
            .filterValues { (it as? Long ?: 0L) > now - 7L * 24 * 60 * 60 * 1000 }
        return alive.size to prefs.getString(PingProvider.LAST_PKG_KEY, "").orEmpty()
    }
}
