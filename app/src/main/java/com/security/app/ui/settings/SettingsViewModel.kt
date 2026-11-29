package com.security.app.ui.settings

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.ProtectionSettings
import com.security.app.data.repository.AuthRepository
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinVerifyResult
import com.security.app.service.ProtectionService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val settings: ProtectionSettings = ProtectionSettings(),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val authRepository: AuthRepository,
    private val pinManager: PinManager
) : ViewModel() {

    private val transientState = MutableStateFlow(Triple(false, null as String?, null as String?))

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesManager.settingsFlow,
        transientState
    ) { settings, (busy, status, err) ->
        SettingsUiState(
            settings = settings,
            isBusy = busy,
            statusMessage = status,
            errorMessage = err
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun toggleFlashlight(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(flashlightEnabled = enabled)
        }
    }

    fun toggleAlarm(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(alarmEnabled = enabled)
        }
    }

    fun toggleSmsFallback(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(smsFallbackEnabled = enabled)
        }
    }

    fun toggleTrustedWithoutPin(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(allowTrustedWithoutPin = enabled)
        }
    }

    fun setTrackingInterval(seconds: Int) {
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(trackingIntervalSeconds = seconds)
            transientState.value = Triple(false, "Tracking interval updated to ${seconds}s.", null)
        }
    }

    fun updateLockMessage(message: String) {
        viewModelScope.launch {
            preferencesManager.updateLockScreenMessage(message)
            transientState.value = Triple(false, "Lock-screen contact message updated.", null)
        }
    }

    fun saveContacts(ownerPhone: String, trustedNumbers: List<String>) {
        viewModelScope.launch {
            val cleanedOwner = ownerPhone.trim()
            if (cleanedOwner.filter { it.isDigit() }.length < 4) {
                transientState.value = Triple(false, null, "Enter a valid owner phone number.")
                return@launch
            }
            transientState.value = Triple(true, null, null)
            val allTrusted = (listOf(cleanedOwner) + trustedNumbers).distinct()
            val settings = preferencesManager.getSettings()
            preferencesManager.updateTrustedNumbers(allTrusted, cleanedOwner)
            val result = securityRepository.updateDeviceSettings(settings.deviceId, cleanedOwner, allTrusted)
            result.fold(
                onSuccess = {
                    transientState.value = Triple(false, "Trusted contacts saved & synced.", null)
                },
                onFailure = { e ->
                    transientState.value = Triple(false, null, e.localizedMessage ?: "Failed to sync contacts.")
                }
            )
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String) {
        if (newPin.length !in 4..8 || !newPin.all { it.isDigit() }) {
            transientState.value = Triple(false, null, "New PIN must be 4 to 8 digits.")
            return
        }
        if (newPin != confirmNewPin) {
            transientState.value = Triple(false, null, "New PINs do not match.")
            return
        }

        when (val verify = pinManager.verifyPin(currentPin)) {
            PinVerifyResult.Success, PinVerifyResult.NotConfigured -> {
                pinManager.setPin(newPin)
                transientState.value = Triple(false, "Security PIN updated locally.", null)
            }
            is PinVerifyResult.Invalid -> {
                transientState.value = Triple(
                    false,
                    null,
                    "Current PIN incorrect (${verify.attemptsRemaining} attempts remaining)."
                )
            }
            is PinVerifyResult.LockedOut -> {
                transientState.value = Triple(
                    false,
                    null,
                    "PIN verification locked for ${verify.remainingSeconds}s after repeated failures."
                )
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            runCatching { context.stopService(Intent(context, ProtectionService::class.java)) }
            authRepository.signOut()
        }
    }

    fun deleteDevice() {
        viewModelScope.launch {
            transientState.value = Triple(true, null, null)
            val settings = preferencesManager.getSettings()
            runCatching { context.stopService(Intent(context, ProtectionService::class.java)) }
            val result = securityRepository.deleteDevice(settings.deviceId)
            result.fold(
                onSuccess = {
                    pinManager.clearAll()
                    transientState.value = Triple(false, "Device removed from protection.", null)
                },
                onFailure = { e ->
                    transientState.value = Triple(false, null, e.localizedMessage ?: "Failed to delete device.")
                }
            )
        }
    }

    fun deleteAccount() {
        viewModelScope.launch {
            transientState.value = Triple(true, null, null)
            runCatching { context.stopService(Intent(context, ProtectionService::class.java)) }
            val result = authRepository.deleteAccountAndAllData()
            result.fold(
                onSuccess = {
                    transientState.value = Triple(false, null, null)
                },
                onFailure = { e ->
                    transientState.value = Triple(
                        false,
                        null,
                        e.localizedMessage ?: "Account deletion failed."
                    )
                }
            )
        }
    }

    fun clearMessages() {
        transientState.update { it.copy(second = null, third = null) }
    }
}
