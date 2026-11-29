package com.security.app.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.LocationPoint
import com.security.app.data.model.SecurityEvent
import com.security.app.data.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface LogUiState {
    data object Loading : LogUiState
    data class Success(
        val events: List<SecurityEvent>,
        val recentLocations: List<LocationPoint>
    ) : LogUiState
    data class Error(val message: String) : LogUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityLogViewModel @Inject constructor(
    preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository
) : ViewModel() {

    val uiState: StateFlow<LogUiState> = preferencesManager.settingsFlow
        .flatMapLatest { settings ->
            val deviceId = settings.deviceId
            if (!settings.deviceRegistered || deviceId.isBlank()) {
                flowOf<LogUiState>(LogUiState.Success(emptyList(), emptyList()))
            } else {
                combine(
                    securityRepository.observeEvents(deviceId, limit = 50L),
                    securityRepository.observeRecentLocations(deviceId, limit = 15L)
                ) { events, locations ->
                    LogUiState.Success(events = events, recentLocations = locations) as LogUiState
                }.catch { err ->
                    if (err is CancellationException) throw err
                    emit(LogUiState.Error(err.localizedMessage ?: "Failed to load activity log"))
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = LogUiState.Loading
        )
}
