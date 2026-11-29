package com.security.app.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.security.PinManager
import com.security.app.domain.CommandDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReenterPinUiState(
    val pin: String = "",
    val confirmPin: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class ReenterPinViewModel @Inject constructor(
    private val pinManager: PinManager,
    private val preferencesManager: PreferencesManager,
    private val commandDispatcher: CommandDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(ReenterPinUiState())
    val uiState: StateFlow<ReenterPinUiState> = _uiState.asStateFlow()

    fun onPinChange(value: String) {
        if (value.length <= 8 && value.all { it.isDigit() }) {
            _uiState.update { it.copy(pin = value, errorMessage = null) }
        }
    }

    fun onConfirmPinChange(value: String) {
        if (value.length <= 8 && value.all { it.isDigit() }) {
            _uiState.update { it.copy(confirmPin = value, errorMessage = null) }
        }
    }

    fun savePin() {
        val state = _uiState.value
        if (state.pin.length < 4) {
            _uiState.update { it.copy(errorMessage = "PIN must be 4 to 8 digits.") }
            return
        }
        if (state.pin != state.confirmPin) {
            _uiState.update { it.copy(errorMessage = "PINs do not match.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            runCatching {
                val deviceId = preferencesManager.ensureDeviceId()
                val settings = preferencesManager.getSettings()
                if (!settings.deviceRegistered || !settings.setupComplete) {
                    preferencesManager.saveDeviceSetup(
                        deviceId = deviceId,
                        deviceName = settings.deviceName,
                        ownerPhone = settings.ownerPhone,
                        trustedNumbers = settings.trustedNumbers,
                        lockScreenMessage = settings.lockScreenMessage,
                        allowTrustedWithoutPin = settings.allowTrustedWithoutPin
                    )
                }
                pinManager.setPin(state.pin)
                commandDispatcher.ensureProtectionServiceRunning()
            }.onSuccess {
                _uiState.update { it.copy(isSaving = false, pin = "", confirmPin = "") }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = err.localizedMessage ?: "Could not save PIN."
                    )
                }
            }
        }
    }
}
