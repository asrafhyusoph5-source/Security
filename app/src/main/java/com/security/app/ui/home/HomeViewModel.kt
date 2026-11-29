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
import com.security.app.domain.CommandDispatcher
import com.security.app.hardware.ConnectivityHelper
import com.security.app.ui.emergency.EmergencyLockActivity
import com.security.app.ui.permissions.PermissionChecklist
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    val batteryPercent: Int = 100,
    val networkType: String = "WIFI",
    val testAlertFeedback: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val commandDispatcher: CommandDispatcher
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(PermissionHelper.checkAll(context))
    private val feedbackFlow = MutableStateFlow<String?>(null)

    private val deviceDocFlow = preferencesManager.settingsFlow
        .flatMapLatest { settings ->
            if (settings.deviceRegistered && settings.deviceId.isNotBlank()) {
                securityRepository.observeDevice(settings.deviceId).catch { emit(null) }
            } else {
                flowOf(null)
            }
        }

    val uiState: StateFlow<HomeUiState> = combine(
        preferencesManager.settingsFlow,
        deviceDocFlow,
        permissionsFlow,
        feedbackFlow
    ) { settings, doc, perms, feedback ->
        HomeUiState(
            settings = settings,
            deviceDoc = doc,
            permissions = perms,
            batteryPercent = connectivityHelper.getBatteryPercentage(),
            networkType = connectivityHelper.getNetworkType(),
            testAlertFeedback = feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState()
    )

    fun refreshStatus() {
        permissionsFlow.value = PermissionHelper.checkAll(context)
        commandDispatcher.ensureProtectionServiceRunning()
    }

    fun sendTestAlert() {
        viewModelScope.launch {
            val settings = preferencesManager.getSettings()
            if (settings.deviceId.isNotBlank()) {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.TEST_ALERT,
                    details = "Owner sent manual test alert from device dashboard",
                    success = true
                )
                preferencesManager.recordLastSync()
                feedbackFlow.value = "Test alert logged to Firestore & synced."
            }
        }
    }

    fun triggerEmergencyTest() {
        viewModelScope.launch {
            commandDispatcher.activateEmergency(
                triggerSource = "MANUAL_TEST",
                replyTarget = null,
                isTestAlert = true
            )
            openEmergencyScreen()
        }
    }

    fun openEmergencyScreen() {
        val intent = Intent(context, EmergencyLockActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        context.startActivity(intent)
    }

    fun clearFeedback() {
        feedbackFlow.value = null
    }
}
