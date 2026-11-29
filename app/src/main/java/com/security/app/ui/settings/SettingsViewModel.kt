package com.security.app.ui.settings

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.ProtectionSettings
import com.security.app.data.repository.AuthRepository
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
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
    val currentEmail: String = "",
    val isBusy: Boolean = false,
    val duplicateDevicesCount: Int? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val authRepository: AuthRepository,
    private val pinManager: PinManager,
    private val commandConfigStore: CommandConfigStore
) : ViewModel() {

    private data class TransientState(
        val isBusy: Boolean = false,
        val duplicateCount: Int? = null,
        val status: String? = null,
        val error: String? = null
    )

    private val transientState = MutableStateFlow(TransientState())

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesManager.settingsFlow,
        transientState
    ) { settings, transient ->
        SettingsUiState(
            settings = settings,
            currentEmail = authRepository.currentEmail.orEmpty(),
            isBusy = transient.isBusy,
            duplicateDevicesCount = transient.duplicateCount,
            statusMessage = transient.status,
            errorMessage = transient.error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState()
    )

    fun refreshDuplicateCount() {
        viewModelScope.launch {
            val deviceId = preferencesManager.getSettings().deviceId
            if (deviceId.isBlank()) return@launch
            securityRepository.countDuplicateDevices(deviceId).onSuccess { count ->
                transientState.update { it.copy(duplicateCount = count) }
            }
        }
    }

    fun removeDuplicateDevices() {
        viewModelScope.launch {
            val deviceId = preferencesManager.getSettings().deviceId
            if (deviceId.isBlank()) return@launch
            transientState.update { it.copy(isBusy = true, error = null) }
            securityRepository.removeDuplicateDevices(deviceId).fold(
                onSuccess = { removed ->
                    val msg = if (removed == 0) {
                        "No duplicate device documents found."
                    } else {
                        "Removed $removed duplicate device registration(s)."
                    }
                    transientState.update {
                        it.copy(isBusy = false, duplicateCount = 0, status = msg)
                    }
                },
                onFailure = { e ->
                    transientState.update {
                        it.copy(isBusy = false, error = e.localizedMessage ?: "Failed cleaning duplicates.")
                    }
                }
            )
        }
    }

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
            val clamped = seconds.coerceIn(5, 120)
            preferencesManager.updateFeatureToggles(trackingIntervalSeconds = clamped)
            val updated = commandConfigStore.updateConfig { it.copy(gpsIntervalSeconds = clamped) }
            val deviceId = preferencesManager.getSettings().deviceId
            if (deviceId.isNotBlank()) {
                securityRepository.syncDeviceConfig(deviceId, updated)
            }
            transientState.update {
                it.copy(status = "Tracking interval updated to ${clamped}s.")
            }
        }
    }

    fun updateLockMessage(message: String) {
        viewModelScope.launch {
            preferencesManager.updateLockScreenMessage(message)
            transientState.update { it.copy(status = "Lock-screen contact message updated.") }
        }
    }

    fun saveContacts(ownerPhone: String, trustedNumbers: List<String>) {
        viewModelScope.launch {
            val cleanedOwner = ownerPhone.trim()
            if (cleanedOwner.filter { it.isDigit() }.length < 4) {
                transientState.update { it.copy(error = "Enter a valid owner phone number.") }
                return@launch
            }
            transientState.update { it.copy(isBusy = true, error = null) }
            val allTrusted = (listOf(cleanedOwner) + trustedNumbers).distinct()
            val settings = preferencesManager.getSettings()
            preferencesManager.updateTrustedNumbers(allTrusted, cleanedOwner)
            val result = securityRepository.updateDeviceSettings(settings.deviceId, cleanedOwner, allTrusted)
            result.fold(
                onSuccess = {
                    transientState.update { it.copy(isBusy = false, status = "Trusted contacts saved & synced.") }
                },
                onFailure = { e ->
                    transientState.update {
                        it.copy(isBusy = false, error = e.localizedMessage ?: "Failed to sync contacts.")
                    }
                }
            )
        }
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String) {
        if (newPin.length !in 4..8 || !newPin.all { it.isDigit() }) {
            transientState.update { it.copy(error = "New PIN must be 4 to 8 digits.") }
            return
        }
        if (newPin != confirmNewPin) {
            transientState.update { it.copy(error = "New PINs do not match.") }
            return
        }

        when (val verify = pinManager.verifyPin(currentPin)) {
            PinVerifyResult.Success, PinVerifyResult.NotConfigured -> {
                pinManager.setPin(newPin)
                transientState.update { it.copy(status = "Security PIN updated locally.") }
            }
            is PinVerifyResult.Invalid -> {
                transientState.update {
                    it.copy(error = "Current PIN incorrect (${verify.attemptsRemaining} attempts remaining).")
                }
            }
            is PinVerifyResult.LockedOut -> {
                transientState.update {
                    it.copy(error = "PIN verification locked for ${verify.remainingSeconds}s after repeated failures.")
                }
            }
        }
    }

    fun resetPinWithAccountPassword(
        accountPassword: String,
        newPin: String,
        confirmNewPin: String,
        onSuccessDismiss: () -> Unit
    ) {
        if (accountPassword.isBlank()) {
            transientState.update { it.copy(error = "Enter your signed-in account password.") }
            return
        }
        if (newPin.length !in 4..8 || !newPin.all { it.isDigit() }) {
            transientState.update { it.copy(error = "New PIN must be 4 to 8 digits.") }
            return
        }
        if (newPin != confirmNewPin) {
            transientState.update { it.copy(error = "New PINs do not match.") }
            return
        }

        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, error = null) }
            authRepository.verifyCurrentAccountPassword(accountPassword).fold(
                onSuccess = {
                    // Only replace the salted PIN hash; keep all other settings & device registration intact
                    pinManager.setPin(newPin)
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            status = "PIN reset successfully. All other settings preserved."
                        )
                    }
                    onSuccessDismiss()
                },
                onFailure = { err ->
                    transientState.update {
                        it.copy(
                            isBusy = false,
                            error = err.localizedMessage ?: "Account password verification failed."
                        )
                    }
                }
            )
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
            transientState.update { it.copy(isBusy = true, error = null) }
            val settings = preferencesManager.getSettings()
            runCatching { context.stopService(Intent(context, ProtectionService::class.java)) }
            val result = securityRepository.deleteDevice(settings.deviceId)
            result.fold(
                onSuccess = {
                    pinManager.clearAll()
                    commandConfigStore.clearAll()
                    transientState.update { it.copy(isBusy = false, status = "Device removed from protection.") }
                },
                onFailure = { e ->
                    transientState.update {
                        it.copy(isBusy = false, error = e.localizedMessage ?: "Failed to delete device.")
                    }
                }
            )
        }
    }

    fun deleteAccount() {
        viewModelScope.launch {
            transientState.update { it.copy(isBusy = true, error = null) }
            runCatching { context.stopService(Intent(context, ProtectionService::class.java)) }
            val result = authRepository.deleteAccountAndAllData()
            result.fold(
                onSuccess = {
                    commandConfigStore.clearAll()
                    transientState.update { it.copy(isBusy = false) }
                },
                onFailure = { e ->
                    transientState.update {
                        it.copy(isBusy = false, error = e.localizedMessage ?: "Account deletion failed.")
                    }
                }
            )
        }
    }

    fun clearMessages() {
        transientState.update { it.copy(status = null, error = null) }
    }
}
