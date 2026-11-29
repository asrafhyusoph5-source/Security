package com.security.app.ui.emergency

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.EventType
import com.security.app.data.repository.AuthRepository
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinVerifyResult
import com.security.app.domain.CommandDispatcher
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EmergencyUiState(
    val enteredPin: String = "",
    val lockScreenMessage: String = "Please contact the owner immediately to return this device.",
    val isSirenActive: Boolean = false,
    val isStrobeActive: Boolean = false,
    val emergencyActive: Boolean = true,
    val errorText: String? = null,
    val lockoutSecondsRemaining: Long = 0L,
    val isDisarmed: Boolean = false,
    val isResettingPin: Boolean = false,
    val resetPinError: String? = null
)

@HiltViewModel
class EmergencyViewModel @Inject constructor(
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val authRepository: AuthRepository,
    private val commandDispatcher: CommandDispatcher,
    private val securityRepository: SecurityRepository,
    sirenController: SirenController,
    torchController: TorchController
) : ViewModel() {

    private val localInput = MutableStateFlow(Triple("", null as String?, false))
    private val lockoutFlow = MutableStateFlow(pinManager.getLockoutRemainingSeconds())
    private val resetStateFlow = MutableStateFlow<Pair<Boolean, String?>>(false to null)

    val uiState: StateFlow<EmergencyUiState> = combine(
        preferencesManager.settingsFlow,
        sirenController.isPlaying,
        torchController.isStrobing,
        combine(localInput, lockoutFlow, resetStateFlow) { input, lockout, reset ->
            Triple(input, lockout, reset)
        }
    ) { settings, sirenOn, strobeOn, (inputTriple, lockoutSecs, resetPair) ->
        val (pin, err, disarmed) = inputTriple
        EmergencyUiState(
            enteredPin = pin,
            lockScreenMessage = settings.lockScreenMessage,
            isSirenActive = sirenOn,
            isStrobeActive = strobeOn,
            emergencyActive = settings.emergencyActive,
            errorText = err,
            lockoutSecondsRemaining = lockoutSecs,
            isDisarmed = disarmed || !settings.emergencyActive,
            isResettingPin = resetPair.first,
            resetPinError = resetPair.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = EmergencyUiState()
    )

    init {
        viewModelScope.launch {
            while (isActive) {
                lockoutFlow.value = pinManager.getLockoutRemainingSeconds()
                delay(1000L)
            }
        }
    }

    fun appendDigit(digit: Char) {
        if (lockoutFlow.value > 0L) return
        localInput.update { (pin, _, disarmed) ->
            if (pin.length < 8) Triple(pin + digit, null, disarmed)
            else Triple(pin, null, disarmed)
        }
    }

    fun backspace() {
        localInput.update { (pin, _, disarmed) ->
            Triple(pin.dropLast(1), null, disarmed)
        }
    }

    fun clearPin() {
        localInput.update { (_, _, disarmed) ->
            Triple("", null, disarmed)
        }
    }

    fun submitPin() {
        val candidate = localInput.value.first
        if (candidate.isEmpty()) return

        viewModelScope.launch {
            val settings = preferencesManager.getSettings()
            when (val result = pinManager.verifyPin(candidate)) {
                PinVerifyResult.Success, PinVerifyResult.NotConfigured -> {
                    commandDispatcher.deactivateEmergency(source = "PIN_KEYPAD")
                    localInput.value = Triple("", null, true)
                }
                is PinVerifyResult.Invalid -> {
                    if (settings.deviceId.isNotBlank()) {
                        securityRepository.logEvent(
                            deviceId = settings.deviceId,
                            type = EventType.PIN_FAILED,
                            details = "Failed PIN keypad attempt (${result.attemptsRemaining} left)",
                            success = false
                        )
                    }
                    localInput.value = Triple(
                        "",
                        "Incorrect PIN. ${result.attemptsRemaining} attempts left.",
                        false
                    )
                }
                is PinVerifyResult.LockedOut -> {
                    lockoutFlow.value = result.remainingSeconds
                    if (settings.deviceId.isNotBlank()) {
                        securityRepository.logEvent(
                            deviceId = settings.deviceId,
                            type = EventType.PIN_LOCKOUT,
                            details = "Keypad locked out for ${result.remainingSeconds}s after 5 failures",
                            success = false
                        )
                    }
                    localInput.value = Triple(
                        "",
                        "Too many failed attempts. Locked for ${result.remainingSeconds}s.",
                        false
                    )
                }
            }
        }
    }

    fun resetPinAndDisarmWithPassword(
        password: String,
        newPin: String,
        confirmPin: String,
        onDismiss: () -> Unit
    ) {
        if (password.isBlank()) {
            resetStateFlow.value = false to "Enter your signed-in account password."
            return
        }
        if (newPin.length !in 4..8 || !newPin.all { it.isDigit() }) {
            resetStateFlow.value = false to "New PIN must be 4 to 8 digits."
            return
        }
        if (newPin != confirmPin) {
            resetStateFlow.value = false to "New PINs do not match."
            return
        }

        viewModelScope.launch {
            resetStateFlow.value = true to null
            authRepository.verifyCurrentAccountPassword(password).fold(
                onSuccess = {
                    pinManager.setPin(newPin)
                    commandDispatcher.deactivateEmergency(source = "ACCOUNT_PASSWORD_RESET")
                    resetStateFlow.value = false to null
                    localInput.value = Triple("", null, true)
                    onDismiss()
                },
                onFailure = { err ->
                    resetStateFlow.value = false to (err.localizedMessage ?: "Incorrect account password.")
                }
            )
        }
    }

    fun clearResetError() {
        resetStateFlow.value = false to null
    }
}
