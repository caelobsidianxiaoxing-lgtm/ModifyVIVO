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
            lspInjected = LspDetector.isLspAvailable(),
            lspFrameworkInstalled = LspDetector.isLspFrameworkInstalled(),
            configDirReady = dirReady,
        )
    }

    private fun appCtxOrThrow() = com.modify.vivo.appCtx
}
