package com.security.app.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.EventType
import com.security.app.data.model.LocationPoint
import com.security.app.data.model.SecurityEvent
import com.security.app.data.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

enum class ActivityFilter(val label: String) {
    ALL("All"),
    ALERTS("Alerts & PIN"),
    COMMANDS("Commands"),
    GPS("GPS Fixes")
}

enum class EventSeverity {
    CRITICAL,
    WARNING,
    SUCCESS,
    INFO
}

data class GroupedEventSection(
    val dayLabel: String,
    val events: List<SecurityEvent>
)

sealed interface LogUiState {
    data object Loading : LogUiState
    data class Success(
        val filter: ActivityFilter,
        val groupedEvents: List<GroupedEventSection>,
        val recentLocations: List<LocationPoint>,
        val totalEventCount: Int
    ) : LogUiState
    data class Error(val message: String) : LogUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityLogViewModel @Inject constructor(
    preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository
) : ViewModel() {

    private val filterFlow = MutableStateFlow(ActivityFilter.ALL)

    fun setFilter(filter: ActivityFilter) {
        filterFlow.value = filter
    }

    val uiState: StateFlow<LogUiState> = preferencesManager.settingsFlow
        .flatMapLatest { settings ->
            val deviceId = settings.deviceId
            if (!settings.deviceRegistered || deviceId.isBlank()) {
                flowOf<LogUiState>(
                    LogUiState.Success(
                        filter = filterFlow.value,
                        groupedEvents = emptyList(),
                        recentLocations = emptyList(),
                        totalEventCount = 0
                    )
                )
            } else {
                combine(
                    securityRepository.observeEvents(deviceId, limit = 80L),
                    securityRepository.observeRecentLocations(deviceId, limit = 20L),
                    filterFlow
                ) { events, locations, filter ->
                    val filteredEvents = when (filter) {
                        ActivityFilter.ALL -> events
                        ActivityFilter.ALERTS -> events.filter {
                            it.type == EventType.EMERGENCY_ACTIVATED.value ||
                                it.type == EventType.PIN_FAILED.value ||
                                it.type == EventType.PIN_LOCKOUT.value ||
                                it.type == EventType.SMS_IGNORED_UNAUTHORIZED.value ||
                                it.type == EventType.TEST_ALERT.value
                        }
                        ActivityFilter.COMMANDS -> events.filter {
                            it.type == EventType.REMOTE_COMMAND.value ||
                                it.type == EventType.FCM_COMMAND.value ||
                                it.type == EventType.LOCATE_REQUESTED.value ||
                                it.type == EventType.EMERGENCY_STOPPED.value ||
                                it.type == EventType.SETTINGS_UPDATED.value
                        }
                        ActivityFilter.GPS -> emptyList()
                    }

                    val showLocations = if (filter == ActivityFilter.ALL || filter == ActivityFilter.GPS) {
                        locations
                    } else {
                        emptyList()
                    }

                    LogUiState.Success(
                        filter = filter,
                        groupedEvents = groupEventsByDay(filteredEvents),
                        recentLocations = showLocations,
                        totalEventCount = events.size + locations.size
                    ) as LogUiState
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

    companion object {
        fun severityOf(event: SecurityEvent): EventSeverity {
            if (!event.success ||
                event.type == EventType.EMERGENCY_ACTIVATED.value ||
                event.type == EventType.PIN_LOCKOUT.value
            ) {
                return EventSeverity.CRITICAL
            }
            return when (event.type) {
                EventType.PIN_FAILED.value,
                EventType.SMS_IGNORED_UNAUTHORIZED.value -> EventSeverity.WARNING
                EventType.EMERGENCY_STOPPED.value,
                EventType.DEVICE_REGISTERED.value,
                EventType.DUPLICATES_CLEANED.value -> EventSeverity.SUCCESS
                else -> EventSeverity.INFO
            }
        }

        private fun groupEventsByDay(events: List<SecurityEvent>): List<GroupedEventSection> {
            if (events.isEmpty()) return emptyList()
            val todayCal = Calendar.getInstance()
            val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
            val dayFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())

            return events.groupBy { event ->
                val date: Date? = event.timestamp?.toDate()
                if (date == null) {
                    "Syncing"
                } else {
                    val c = Calendar.getInstance().apply { time = date }
                    when {
                        isSameDay(c, todayCal) -> "Today"
                        isSameDay(c, yesterdayCal) -> "Yesterday"
                        else -> dayFmt.format(date)
                    }
                }
            }.map { (label, list) ->
                GroupedEventSection(dayLabel = label, events = list)
            }
        }

        private fun isSameDay(a: Calendar, b: Calendar): Boolean =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }
}
