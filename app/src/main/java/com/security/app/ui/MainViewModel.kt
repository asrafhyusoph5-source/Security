package com.security.app.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.ProtectionSettings
import com.security.app.data.repository.AuthRepository
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinStorageState
import com.security.app.domain.CommandDispatcher
import com.security.app.ui.permissions.PermissionChecklist
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface StartDestination {
    data object Loading : StartDestination
    data object Onboarding : StartDestination
    data object Auth : StartDestination
    data object CheckingDevice : StartDestination
    data class ReenterPin(
        val storageCorrupted: Boolean = false,
        val existingDeviceName: String? = null
    ) : StartDestination
    data object Setup : StartDestination
    data object Home : StartDestination
}

data class AppRootState(
    val startDestination: StartDestination = StartDestination.Loading,
    val isSignedIn: Boolean = false,
    val settings: ProtectionSettings = ProtectionSettings(),
    val permissions: PermissionChecklist = PermissionChecklist()
)

private sealed interface DeviceLookupState {
    data object Idle : DeviceLookupState
    data class Checking(val uid: String) : DeviceLookupState
    data class Resolved(
        val uid: String,
        val foundExistingDevice: Boolean,
        val existingDeviceName: String? = null
    ) : DeviceLookupState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    authRepository: AuthRepository,
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val securityRepository: SecurityRepository,
    private val commandConfigStore: CommandConfigStore,
    private val commandDispatcher: CommandDispatcher
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(
        runCatching { PermissionHelper.checkAll(context) }.getOrDefault(PermissionChecklist())
    )
    private val deviceLookupState = MutableStateFlow<DeviceLookupState>(DeviceLookupState.Idle)

    val rootState: StateFlow<AppRootState> = combine(
        authRepository.currentUserFlow.catch { emit(null) },
        preferencesManager.settingsFlow.catch { emit(ProtectionSettings()) },
        permissionsFlow,
        pinManager.pinRevision,
        deviceLookupState
    ) { user, settings, perms, _, lookup ->
        if (user == null) {
            if (deviceLookupState.value != DeviceLookupState.Idle) {
                deviceLookupState.value = DeviceLookupState.Idle
            }
            val dest = if (!settings.onboardingCompleted) StartDestination.Onboarding else StartDestination.Auth
            return@combine AppRootState(
                startDestination = dest,
                isSignedIn = false,
                settings = settings,
                permissions = perms
            )
        }

        if (!settings.onboardingCompleted) {
            return@combine AppRootState(
                startDestination = StartDestination.Onboarding,
                isSignedIn = true,
                settings = settings,
                permissions = perms
            )
        }

        val storageState = runCatching { pinManager.getStorageState() }.getOrDefault(PinStorageState.UNREADABLE)
        val localSetupDone = settings.setupComplete || settings.deviceRegistered || pinManager.isSetupComplete()

        val dest: StartDestination = when (storageState) {
            PinStorageState.UNREADABLE -> {
                StartDestination.ReenterPin(
                    storageCorrupted = true,
                    existingDeviceName = settings.deviceName.ifBlank { null }
                )
            }
            PinStorageState.READY -> {
                StartDestination.Home
            }
            PinStorageState.NOT_CONFIGURED -> {
                if (localSetupDone) {
                    StartDestination.ReenterPin(
                        storageCorrupted = false,
                        existingDeviceName = settings.deviceName.ifBlank { null }
                    )
                } else {
                    when {
                        lookup is DeviceLookupState.Resolved && lookup.uid == user.uid -> {
                            if (lookup.foundExistingDevice) {
                                StartDestination.ReenterPin(
                                    storageCorrupted = false,
                                    existingDeviceName = lookup.existingDeviceName
                                )
                            } else {
                                StartDestination.Setup
                            }
                        }
                        lookup is DeviceLookupState.Checking && lookup.uid == user.uid -> {
                            StartDestination.CheckingDevice
                        }
                        else -> {
                            triggerExistingDeviceLookup(user.uid)
                            StartDestination.CheckingDevice
                        }
                    }
                }
            }
        }

        AppRootState(
            startDestination = dest,
            isSignedIn = true,
            settings = settings,
            permissions = perms
        )
    }.catch { err ->
        Log.e(TAG, "Root state error: ${err.message}", err)
        emit(AppRootState(startDestination = StartDestination.Onboarding))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AppRootState()
    )

    init {
        viewModelScope.launch {
            rootState
                .distinctUntilChanged { old, new ->
                    old.startDestination == new.startDestination &&
                        old.isSignedIn == new.isSignedIn &&
                        old.settings.deviceRegistered == new.settings.deviceRegistered
                }
                .collect { state ->
                    if (state.startDestination == StartDestination.Home && state.isSignedIn) {
                        runCatching { commandDispatcher.ensureProtectionServiceRunning() }
                    }
                }
        }
    }

    private fun triggerExistingDeviceLookup(uid: String) {
        val current = deviceLookupState.value
        if (current is DeviceLookupState.Checking && current.uid == uid) return
        if (current is DeviceLookupState.Resolved && current.uid == uid) return

        deviceLookupState.value = DeviceLookupState.Checking(uid)
        viewModelScope.launch {
            val deviceId = preferencesManager.ensureDeviceId()
            securityRepository.findOwnedDevice(deviceId).fold(
                onSuccess = { match ->
                    if (match != null) {
                        val currentSettings = preferencesManager.getSettings()
                        preferencesManager.saveDeviceSetup(
                            deviceId = deviceId,
                            deviceName = match.device.name.ifBlank { currentSettings.deviceName },
                            ownerPhone = match.ownerPhone.ifBlank { currentSettings.ownerPhone },
                            trustedNumbers = match.device.trustedNumbers.ifEmpty { currentSettings.trustedNumbers },
                            lockScreenMessage = currentSettings.lockScreenMessage,
                            allowTrustedWithoutPin = currentSettings.allowTrustedWithoutPin
                        )
                        match.config?.let { restoredConfig ->
                            commandConfigStore.updateConfig { restoredConfig }
                            preferencesManager.updateFeatureToggles(
                                trackingIntervalSeconds = restoredConfig.gpsIntervalSeconds
                            )
                        }
                        pinManager.setSetupComplete(true)
                        deviceLookupState.value = DeviceLookupState.Resolved(
                            uid = uid,
                            foundExistingDevice = true,
                            existingDeviceName = match.device.name.ifBlank { null }
                        )
                    } else {
                        deviceLookupState.value = DeviceLookupState.Resolved(
                            uid = uid,
                            foundExistingDevice = false
                        )
                    }
                },
                onFailure = { err ->
                    Log.w(TAG, "Existing device check skipped (${err.message}); defaulting to Setup")
                    deviceLookupState.value = DeviceLookupState.Resolved(
                        uid = uid,
                        foundExistingDevice = false
                    )
                }
            )
        }
    }

    fun refreshPermissions() {
        runCatching {
            permissionsFlow.value = PermissionHelper.checkAll(context)
        }.onFailure { Log.e(TAG, "refreshPermissions failed: ${it.message}", it) }

        viewModelScope.launch {
            runCatching {
                val settings = preferencesManager.getSettings()
                if (settings.deviceRegistered) {
                    commandDispatcher.ensureProtectionServiceRunning()
                }
            }.onFailure { Log.e(TAG, "Post-permission service check failed: ${it.message}", it) }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            runCatching { preferencesManager.setOnboardingCompleted(true) }
                .onFailure { Log.e(TAG, "completeOnboarding failed: ${it.message}", it) }
        }
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
