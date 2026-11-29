package com.security.app.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.ProtectionSettings
import com.security.app.data.repository.AuthRepository
import com.security.app.data.security.PinManager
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface StartDestination {
    data object Loading : StartDestination
    data object Onboarding : StartDestination
    data object Auth : StartDestination
    data object Setup : StartDestination
    data object Home : StartDestination
}

data class AppRootState(
    val startDestination: StartDestination = StartDestination.Loading,
    val isSignedIn: Boolean = false,
    val settings: ProtectionSettings = ProtectionSettings(),
    val permissions: PermissionChecklist = PermissionChecklist()
)

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    authRepository: AuthRepository,
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val commandDispatcher: CommandDispatcher
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(
        runCatching { PermissionHelper.checkAll(context) }.getOrDefault(PermissionChecklist())
    )

    val rootState: StateFlow<AppRootState> = combine(
        authRepository.currentUserFlow.catch { emit(null) },
        preferencesManager.settingsFlow.catch { emit(ProtectionSettings()) },
        permissionsFlow
    ) { user, settings, perms ->
        val hasPin = runCatching { pinManager.hasPin() }.getOrDefault(false)
        val dest = when {
            !settings.onboardingCompleted -> StartDestination.Onboarding
            user == null -> StartDestination.Auth
            !settings.deviceRegistered || !hasPin -> StartDestination.Setup
            else -> StartDestination.Home
        }
        AppRootState(
            startDestination = dest,
            isSignedIn = user != null,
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

    fun refreshPermissions() {
        runCatching {
            permissionsFlow.value = PermissionHelper.checkAll(context)
        }.onFailure { Log.e(TAG, "refreshPermissions failed: ${it.message}", it) }

        viewModelScope.launch {
            runCatching {
                val settings = preferencesManager.getSettings()
                if (settings.deviceRegistered && !settings.emergencyActive) {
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
