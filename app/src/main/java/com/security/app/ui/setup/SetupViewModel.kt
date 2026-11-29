package com.security.app.ui.setup

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.PinManager
import com.security.app.domain.CommandDispatcher
import com.security.app.hardware.ConnectivityHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupUiState(
    val deviceName: String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
    val ownerPhone: String = "",
    val trustedNumberInput: String = "",
    val trustedNumbers: List<String> = emptyList(),
    val lockScreenMessage: String = "Please contact the owner immediately to return this device.",
    val pin: String = "",
    val confirmPin: String = "",
    val allowTrustedWithoutPin: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val commandDispatcher: CommandDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupUiState())
    val uiState: StateFlow<SetupUiState> = _uiState.asStateFlow()

    fun onDeviceNameChange(v: String) = _uiState.update { it.copy(deviceName = v, errorMessage = null) }
    fun onOwnerPhoneChange(v: String) = _uiState.update { it.copy(ownerPhone = v, errorMessage = null) }
    fun onTrustedInputChange(v: String) = _uiState.update { it.copy(trustedNumberInput = v, errorMessage = null) }
    fun onLockMessageChange(v: String) = _uiState.update { it.copy(lockScreenMessage = v, errorMessage = null) }
    fun onPinChange(v: String) {
        if (v.length <= 8 && v.all { it.isDigit() }) {
            _uiState.update { it.copy(pin = v, errorMessage = null) }
        }
    }
    fun onConfirmPinChange(v: String) {
        if (v.length <= 8 && v.all { it.isDigit() }) {
            _uiState.update { it.copy(confirmPin = v, errorMessage = null) }
        }
    }
    fun onAllowTrustedWithoutPinChange(v: Boolean) = _uiState.update { it.copy(allowTrustedWithoutPin = v) }

    fun addTrustedNumber() {
        val candidate = _uiState.value.trustedNumberInput.trim()
        if (candidate.isEmpty()) return
        if (candidate.filter { it.isDigit() }.length < 4) {
            _uiState.update { it.copy(errorMessage = "Enter a valid phone number.") }
            return
        }
        _uiState.update { state ->
            state.copy(
                trustedNumbers = (state.trustedNumbers + candidate).distinct(),
                trustedNumberInput = "",
                errorMessage = null
            )
        }
    }

    fun removeTrustedNumber(number: String) {
        _uiState.update { state ->
            state.copy(trustedNumbers = state.trustedNumbers - number)
        }
    }

    fun saveAndRegister() {
        val state = _uiState.value
        val cleanedOwnerPhone = state.ownerPhone.trim()
        if (state.deviceName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Device name cannot be empty.") }
            return
        }
        if (cleanedOwnerPhone.filter { it.isDigit() }.length < 4) {
            _uiState.update { it.copy(errorMessage = "Enter your owner/emergency contact phone number.") }
            return
        }
        if (state.pin.length < 4) {
            _uiState.update { it.copy(errorMessage = "Security PIN must be 4 to 8 digits.") }
            return
        }
        if (state.pin != state.confirmPin) {
            _uiState.update { it.copy(errorMessage = "PINs do not match.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }

            val deviceId = preferencesManager.ensureDeviceId()
            val allTrusted = buildList {
                add(cleanedOwnerPhone)
                addAll(state.trustedNumbers)
                if (state.trustedNumberInput.trim().filter { it.isDigit() }.length >= 4) {
                    add(state.trustedNumberInput.trim())
                }
            }.distinct()

            val regResult = securityRepository.registerDevice(
                deviceId = deviceId,
                deviceName = state.deviceName.trim(),
                ownerPhone = cleanedOwnerPhone,
                trustedNumbers = allTrusted,
                battery = connectivityHelper.getBatteryPercentage(),
                networkType = connectivityHelper.getNetworkType()
            )

            regResult.fold(
                onSuccess = {
                    preferencesManager.saveDeviceSetup(
                        deviceId = deviceId,
                        deviceName = state.deviceName.trim(),
                        ownerPhone = cleanedOwnerPhone,
                        trustedNumbers = allTrusted,
                        lockScreenMessage = state.lockScreenMessage,
                        allowTrustedWithoutPin = state.allowTrustedWithoutPin
                    )
                    // Store salted SHA-256 PIN + setupComplete locally in EncryptedSharedPreferences
                    pinManager.setPin(state.pin)
                    commandDispatcher.ensureProtectionServiceRunning()
                    _uiState.update { it.copy(isSaving = false, pin = "", confirmPin = "") }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            errorMessage = err.localizedMessage ?: "Failed to register device to Firestore."
                        )
                    }
                }
            )
        }
    }
}
