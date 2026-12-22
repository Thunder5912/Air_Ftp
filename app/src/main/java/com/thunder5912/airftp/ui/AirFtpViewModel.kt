package com.thunder5912.airftp.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.thunder5912.airftp.service.FtpNsdService
import com.thunder5912.airftp.service.FtpServerConfig
import com.thunder5912.airftp.service.FtpServerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AppTab {
    BROADCAST,
    SETTINGS,
    ACTIVITY
}

enum class LogFilter(val label: String) {
    ALL("All"),
    FTP("FTP"),
    NSD("mDNS"),
    ERROR("Errors")
}

data class PermissionStatus(
    val hasStorageAccess: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val requiresAllFilesAccess: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
)

data class AirFtpUiState(
    val selectedTab: AppTab = AppTab.BROADCAST,
    val serverState: FtpServerState,
    val serverNameDraft: String,
    val portDraft: String,
    val anonymousAllowed: Boolean,
    val usernameDraft: String,
    val passwordDraft: String,
    val readOnly: Boolean,
    val rootScope: FtpServerConfig.RootScope,
    val keepWakeLock: Boolean,
    val multicastLockEnabled: Boolean,
    val logFilter: LogFilter = LogFilter.ALL,
    val permissions: PermissionStatus = PermissionStatus(),
    val darkTheme: Boolean = true,
    val restartRequiredBanner: Boolean = false,
    val portError: String? = null
)

class AirFtpViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext

    private val stateListener = FtpNsdService.StateListener { newState ->
        _uiState.update { current ->
            current.copy(serverState = newState)
        }
    }

    private val _uiState: MutableStateFlow<AirFtpUiState>

    init {
        val cfg = FtpServerConfig.load(appContext)
        val initialServer = FtpNsdService.getCurrentState(appContext)
        val defaultDark = FtpServerConfig.loadDarkThemeOverride(appContext, true)
        _uiState = MutableStateFlow(
            AirFtpUiState(
                serverState = initialServer,
                serverNameDraft = cfg.serverName,
                portDraft = cfg.port.toString(),
                anonymousAllowed = cfg.anonymousAllowed,
                usernameDraft = cfg.username,
                passwordDraft = cfg.password,
                readOnly = cfg.readOnly,
                rootScope = cfg.rootScope,
                keepWakeLock = cfg.keepWakeLock,
                multicastLockEnabled = cfg.multicastLockEnabled,
                permissions = readPermissionStatus(),
                darkTheme = defaultDark
            )
        )
        FtpNsdService.addListener(stateListener)
    }

    val uiState: StateFlow<AirFtpUiState> = _uiState.asStateFlow()

    override fun onCleared() {
        FtpNsdService.removeListener(stateListener)
        super.onCleared()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun setLogFilter(filter: LogFilter) {
        _uiState.update { it.copy(logFilter = filter) }
    }

    fun toggleDarkTheme() {
        val next = !_uiState.value.darkTheme
        FtpServerConfig.saveDarkTheme(appContext, next)
        _uiState.update { it.copy(darkTheme = next) }
    }

    fun refreshPermissions() {
        _uiState.update { current ->
            val updatedServer = if (current.serverState.serverStatus == FtpServerState.ServerStatus.STOPPED) {
                FtpNsdService.getCurrentState(appContext)
            } else {
                current.serverState
            }
            current.copy(
                permissions = readPermissionStatus(),
                serverState = updatedServer
            )
        }
    }

    private fun readPermissionStatus(): PermissionStatus {
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return PermissionStatus(
            hasStorageAccess = storageGranted,
            hasNotificationPermission = notifGranted,
            requiresAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        )
    }

    fun updateServerName(raw: String) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(
                serverNameDraft = raw.take(48),
                restartRequiredBanner = running
            )
        }
        persistCurrentConfig()
    }

    fun updatePort(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(5)
        val parsed = digitsOnly.toIntOrNull()
        val error = when {
            digitsOnly.isEmpty() -> "Enter a port (1024–65535)"
            parsed == null || parsed < 1024 || parsed > 65535 -> "Use port 1024–65535"
            else -> null
        }
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(
                portDraft = digitsOnly,
                portError = error,
                restartRequiredBanner = running && error == null
            )
        }
        if (error == null) {
            persistCurrentConfig()
        }
    }

    fun toggleAnonymous(enabled: Boolean) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(anonymousAllowed = enabled, restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun updateUsername(value: String) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(usernameDraft = value.take(32), restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun updatePassword(value: String) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(passwordDraft = value.take(64), restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun toggleReadOnly(enabled: Boolean) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(readOnly = enabled, restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun selectRootScope(scope: FtpServerConfig.RootScope) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(rootScope = scope, restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun toggleWakeLock(enabled: Boolean) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(keepWakeLock = enabled, restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    fun toggleMulticastLock(enabled: Boolean) {
        _uiState.update { current ->
            val running = current.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
            current.copy(multicastLockEnabled = enabled, restartRequiredBanner = running)
        }
        persistCurrentConfig()
    }

    private fun buildValidConfig(state: AirFtpUiState): FtpServerConfig {
        val port = state.portDraft.toIntOrNull()
            ?.takeIf { it in 1024..65535 }
            ?: FtpServerConfig.DEFAULT_PORT
        return FtpServerConfig(
            state.serverNameDraft,
            port,
            state.anonymousAllowed,
            state.usernameDraft,
            state.passwordDraft,
            state.readOnly,
            state.rootScope,
            state.keepWakeLock,
            state.multicastLockEnabled
        )
    }

    private fun persistCurrentConfig() {
        buildValidConfig(_uiState.value).save(appContext)
    }

    fun startOrRestartServer() {
        val state = _uiState.value
        val sanitized = buildValidConfig(state)
        sanitized.save(appContext)
        _uiState.update {
            it.copy(
                serverNameDraft = sanitized.serverName,
                portDraft = sanitized.port.toString(),
                portError = null,
                restartRequiredBanner = false
            )
        }
        FtpNsdService.startService(appContext)
    }

    fun stopServer() {
        _uiState.update { it.copy(restartRequiredBanner = false) }
        FtpNsdService.stopService(appContext)
    }

    fun toggleServer() {
        val status = _uiState.value.serverState.serverStatus
        if (status == FtpServerState.ServerStatus.RUNNING || status == FtpServerState.ServerStatus.STARTING) {
            stopServer()
        } else {
            startOrRestartServer()
        }
    }

    fun clearLogs() {
        FtpNsdService.clearLogs(appContext)
    }
}
