package com.modify.vivo.ui.viewmodel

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
import com.modify.vivo.mod.config.isConfigDirReady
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

    private suspend fun buildState(): HomeUiState {
        val managerVersion = runCatching { getManagerVersion(appCtxOrThrow()) }.getOrNull()
        val root = RootShell.isRooted
        val dirReady = if (root) runCatching { isConfigDirReady() }.getOrDefault(false) else false
        val pings = readPings()
        return HomeUiState(
            systemInfo = SystemInfo(
                kernelVersion = Os.uname().release,
                managerVersion = managerVersion?.let { "${it.versionName} (${it.versionCode})" } ?: "",
                deviceModel = resolveDeviceName(),
                fingerprint = Build.FINGERPRINT,
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = runCatching {
                    Os.prctl(21, 0, 0, 0, 0)
                }.getOrDefault(-1),
            ),
            rootAvailable = root,
            // 自己进程被注入 或者 别的进程回过执，都算注入在工作
            lspInjected = LspDetector.isLspAvailable() || pings.first > 0,
            lspFrameworkInstalled = LspDetector.isLspFrameworkInstalled(),
            injectedProcessCount = pings.first,
            lastInjectedPackage = pings.second,
            configDirReady = dirReady,
        )
    }

    /** 读注入回执：返回 (最近 7 天回过执的进程数, 最后一个回执的包名) */
    private fun readPings(): Pair<Int, String> {
        val prefs = appCtxOrThrow().getSharedPreferences(
            com.modify.vivo.hook.PingProvider.PREFS,
            android.content.Context.MODE_PRIVATE,
        )
        val now = System.currentTimeMillis()
        val alive = prefs.all
            .filterKeys { !it.startsWith("__") }
            .filterValues { (it as? Long ?: 0L) > now - 7L * 24 * 60 * 60 * 1000 }
        val lastPkg = prefs.getString(com.modify.vivo.hook.PingProvider.LAST_PKG_KEY, "").orEmpty()
        return alive.size to lastPkg
    }

    private fun appCtxOrThrow() = com.modify.vivo.appCtx
}
