package com.security.app.ui.commands

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.BuiltInCommandRole
import com.security.app.data.model.CommandConfig
import com.security.app.data.model.CommandProfile
import com.security.app.data.model.EventType
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class CommandsUiState(
    val config: CommandConfig = CommandConfig(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isSyncing: Boolean = false
)

@HiltViewModel
class CommandsViewModel @Inject constructor(
    private val commandConfigStore: CommandConfigStore,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository
) : ViewModel() {

    private val transientFlow = MutableStateFlow(Triple(false, null as String?, null as String?))

    val uiState: StateFlow<CommandsUiState> = combine(
        commandConfigStore.configFlow,
        transientFlow
    ) { config, (syncing, status, err) ->
        CommandsUiState(
            config = config,
            isSyncing = syncing,
            statusMessage = status,
            errorMessage = err
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CommandsUiState(config = commandConfigStore.getConfig())
    )

    fun validateKeyword(rawKeyword: String, editingProfileId: String?): String? =
        commandConfigStore.validateKeyword(rawKeyword, editingProfileId)

    fun toggleProfileEnabled(profile: CommandProfile, enabled: Boolean) {
        val result = commandConfigStore.upsertProfile(profile.copy(enabled = enabled))
        result.fold(
            onSuccess = { updated ->
                mirrorConfigToCloud(updated, "${profile.keyword} ${if (enabled) "enabled" else "disabled"}")
            },
            onFailure = { err ->
                transientFlow.value = Triple(false, null, err.localizedMessage)
            }
        )
    }

    fun saveProfile(profile: CommandProfile): Boolean {
        val isNew = commandConfigStore.getConfig().profiles.none { it.id == profile.id }
        val targetProfile = if (isNew && profile.id.isBlank()) {
            profile.copy(id = "cmd_${UUID.randomUUID().toString().take(8)}")
        } else {
            profile
        }
        val result = commandConfigStore.upsertProfile(targetProfile)
        return result.fold(
            onSuccess = { updated ->
                mirrorConfigToCloud(updated, "Saved command ${CommandConfigStore.normalizeKeyword(targetProfile.keyword)}")
                true
            },
            onFailure = { err ->
                transientFlow.value = Triple(false, null, err.localizedMessage)
                false
            }
        )
    }

    fun addPreset(template: CommandProfile) {
        val candidate = template.copy(id = "cmd_${UUID.randomUUID().toString().take(8)}")
        val result = commandConfigStore.upsertProfile(candidate)
        result.fold(
            onSuccess = { updated ->
                mirrorConfigToCloud(updated, "Added ${template.keyword} <PIN> command")
            },
            onFailure = { err ->
                transientFlow.value = Triple(false, null, err.localizedMessage)
            }
        )
    }

    fun deleteProfile(profileId: String) {
        val result = commandConfigStore.deleteProfile(profileId)
        result.fold(
            onSuccess = { updated ->
                mirrorConfigToCloud(updated, "Custom command deleted")
            },
            onFailure = { err ->
                transientFlow.value = Triple(false, null, err.localizedMessage)
            }
        )
    }

    fun updateSliders(
        gpsIntervalSeconds: Int? = null,
        sirenVolumePercent: Int? = null,
        strobeSpeedLevel: Int? = null
    ) {
        val updated = commandConfigStore.updateConfig { cfg ->
            cfg.copy(
                gpsIntervalSeconds = gpsIntervalSeconds ?: cfg.gpsIntervalSeconds,
                sirenVolumePercent = sirenVolumePercent ?: cfg.sirenVolumePercent,
                strobeSpeedLevel = strobeSpeedLevel ?: cfg.strobeSpeedLevel
            )
        }
        if (gpsIntervalSeconds != null) {
            viewModelScope.launch {
                preferencesManager.updateFeatureToggles(trackingIntervalSeconds = updated.gpsIntervalSeconds)
            }
        }
        mirrorConfigToCloud(updated, message = null)
    }

    fun resetToDefaults() {
        val defaults = commandConfigStore.resetToDefaults()
        viewModelScope.launch {
            preferencesManager.updateFeatureToggles(trackingIntervalSeconds = defaults.gpsIntervalSeconds)
        }
        mirrorConfigToCloud(defaults, "Commands and sliders reset to defaults")
    }

    fun clearMessages() {
        transientFlow.value = Triple(false, null, null)
    }

    private fun mirrorConfigToCloud(config: CommandConfig, message: String?) {
        viewModelScope.launch {
            val settings = preferencesManager.getSettings()
            if (settings.deviceRegistered && settings.deviceId.isNotBlank()) {
                transientFlow.value = Triple(true, null, null)
                securityRepository.syncDeviceConfig(settings.deviceId, config).fold(
                    onSuccess = {
                        if (message != null) {
                            securityRepository.logEvent(
                                deviceId = settings.deviceId,
                                type = EventType.SETTINGS_UPDATED,
                                details = "Command profile config synced: $message",
                                success = true
                            )
                        }
                        transientFlow.value = Triple(false, message, null)
                    },
                    onFailure = {
                        // Local encrypted save succeeded; Firestore sync will catch up
                        transientFlow.value = Triple(
                            false,
                            message ?: "Saved locally (offline sync queued)",
                            null
                        )
                    }
                )
            } else if (message != null) {
                transientFlow.value = Triple(false, message, null)
            }
        }
    }

    fun createBlankCustomProfile(): CommandProfile = CommandProfile(
        id = "cmd_${UUID.randomUUID().toString().take(8)}",
        role = BuiltInCommandRole.CUSTOM,
        keyword = "",
        enabled = true,
        siren = false,
        flashlightSos = false,
        gpsTracking = true,
        lockScreenMessage = false,
        smsLocationReply = true,
        useDataIfAvailable = true,
        notifyOwnerDashboard = true,
        description = "Custom SMS command profile"
    )
}
