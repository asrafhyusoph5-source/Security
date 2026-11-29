package com.security.app.ui

import android.content.Context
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

    private val permissionsFlow = MutableStateFlow(PermissionHelper.checkAll(context))

    val rootState: StateFlow<AppRootState> = combine(
        authRepository.currentUserFlow,
        preferencesManager.settingsFlow,
        permissionsFlow
    ) { user, settings, perms ->
        val dest = when {
            !settings.onboardingCompleted -> StartDestination.Onboarding
            user == null -> StartDestination.Auth
            !settings.deviceRegistered || !pinManager.hasPin() -> StartDestination.Setup
            else -> StartDestination.Home
        }
        AppRootState(
            startDestination = dest,
            isSignedIn = user != null,
            settings = settings,
            permissions = perms
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AppRootState()
    )

    fun refreshPermissions() {
        permissionsFlow.value = PermissionHelper.checkAll(context)
        viewModelScope.launch {
            val settings = preferencesManager.getSettings()
            if (settings.deviceRegistered && !settings.emergencyActive) {
                commandDispatcher.ensureProtectionServiceRunning()
            }
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            preferencesManager.setOnboardingCompleted(true)
        }
    }
}
