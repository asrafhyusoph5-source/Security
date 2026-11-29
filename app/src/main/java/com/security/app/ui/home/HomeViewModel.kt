package com.security.app.ui.home

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceDocument
import com.security.app.data.model.EventType
import com.security.app.data.model.ProtectionSettings
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
import com.security.app.domain.CommandDispatcher
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.SirenController
import com.security.app.service.RemoteControlStatus
import com.security.app.service.RemoteControlStatusTracker
import com.security.app.ui.emergency.EmergencyLockActivity
import com.security.app.ui.permissions.PermissionChecklist
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val settings: ProtectionSettings = ProtectionSettings(),
    val deviceDoc: DeviceDocument? = null,
    val permissions: PermissionChecklist = PermissionChecklist(),
    val remoteControlStatus: RemoteControlStatus = RemoteControlStatus(),
    val batteryPercent: Int = 100,
    val networkType: String = "WIFI",
    val isSirenPlaying: Boolean = false,
    val testAlertFeedback: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val commandDispatcher: CommandDispatcher,
    private val sirenController: SirenController,
    private val commandConfigStore: CommandConfigStore,
    private val remoteControlStatusTracker: RemoteControlStatusTracker
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(
        runCatching { PermissionHelper.checkAll(context) }.getOrDefault(PermissionChecklist())
    )
    private val feedbackFlow = MutableStateFlow<String?>(null)
    private var sirenTestJob: Job? = null

    private val deviceDocFlow = preferencesManager.settingsFlow
        .catch { emit(ProtectionSettings()) }
        .flatMapLatest { settings ->
            if (settings.deviceRegistered && settings.deviceId.isNotBlank()) {
                securityRepository.observeDevice(settings.deviceId).catch { emit(null) }
            } else {
                flowOf(null)
            }
        }

    val uiState: StateFlow<HomeUiState> = combine(
        preferencesManager.settingsFlow.catch { emit(ProtectionSettings()) },
        deviceDocFlow,
        permissionsFlow,
        remoteControlStatusTracker.status,
        combine(sirenController.isPlaying, feedbackFlow) { sirenPlaying, feedback ->
            sirenPlaying to feedback
        }
    ) { settings, doc, perms, remoteStatus, (sirenPlaying, feedback) ->
        HomeUiState(
            settings = settings,
            deviceDoc = doc,
            permissions = perms,
            remoteControlStatus = remoteStatus,
            batteryPercent = runCatching { connectivityHelper.getBatteryPercentage() }.getOrDefault(100),
            networkType = runCatching { connectivityHelper.getNetworkType() }.getOrDefault("NONE"),
            isSirenPlaying = sirenPlaying,
            testAlertFeedback = feedback
        )
    }.catch {
        emit(HomeUiState())
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    fun refreshStatus() {
        runCatching { permissionsFlow.value = PermissionHelper.checkAll(context) }
        runCatching { commandDispatcher.ensureProtectionServiceRunning() }
    }

    fun toggleQuickSirenTest() {
        sirenTestJob?.cancel()
        if (sirenController.isPlaying.value) {
            sirenController.stopSiren()
            feedbackFlow.value = "Test siren stopped."
            return
        }
        val volume = commandConfigStore.getConfig().sirenVolumePercent
        sirenController.startSiren(volume)
        feedbackFlow.value = "Testing siren at $volume% for 3 seconds..."
        sirenTestJob = viewModelScope.launch {
            delay(3_000L)
            if (!preferencesManager.isEmergencyActiveSync()) {
                sirenController.stopSiren()
            }
        }
    }

    fun triggerLocateMe() {
        viewModelScope.launch {
            if (!PermissionHelper.hasLocationForegroundPermission(context)) {
                feedbackFlow.value = "Grant Precise GPS permission below to run Locate."
                return@launch
            }
            commandDispatcher.dispatchLocateReply(
                replyTarget = null,
                source = "HOME_LOCATE_ME",
                sendSms = false,
                useDataIfAvailable = true,
                notifyDashboard = true
            )
            feedbackFlow.value = "Fetching GPS fix and updating dashboard..."
        }
    }

    fun sendTestAlert() {
        viewModelScope.launch {
            runCatching {
                val settings = preferencesManager.getSettings()
                if (settings.deviceId.isNotBlank()) {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.TEST_ALERT,
                        details = "Owner sent manual test alert from device dashboard",
                        success = true
                    )
                    preferencesManager.recordLastSync()
                    feedbackFlow.value = "Test alert synced to dashboard & activity log."
                }
            }.onFailure {
                feedbackFlow.value = "Queued offline: ${it.localizedMessage ?: "error"}"
            }
        }
    }

    fun triggerEmergencyTest() {
        viewModelScope.launch {
            runCatching {
                commandDispatcher.activateEmergency(
                    triggerSource = "MANUAL_TEST",
                    replyTarget = null,
                    isTestAlert = true
                )
            }
            openEmergencyScreen()
        }
    }

    fun openEmergencyScreen() {
        runCatching {
            val intent = Intent(context, EmergencyLockActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.startActivity(intent)
        }
    }

    fun clearFeedback() {
        feedbackFlow.value = null
    }
}
