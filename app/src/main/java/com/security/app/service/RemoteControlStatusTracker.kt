package com.security.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class RemoteControlStatus(
    val isServiceRunning: Boolean = false,
    val isListening: Boolean = false,
    val lastCommandAction: String? = null,
    val lastCommandStatus: String? = null,
    val lastCommandResult: String? = null,
    val lastCommandAtMs: Long? = null,
    val lastError: String? = null,
    val missingPermissions: List<String> = emptyList()
)

@Singleton
class RemoteControlStatusTracker @Inject constructor() {
    private val _status = MutableStateFlow(RemoteControlStatus())
    val status: StateFlow<RemoteControlStatus> = _status.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _status.update {
            it.copy(
                isServiceRunning = running,
                isListening = if (running) it.isListening else false
            )
        }
    }

    fun setListening(listening: Boolean, error: String? = null) {
        _status.update {
            it.copy(
                isListening = listening,
                lastError = if (listening && error == null) null else (error ?: it.lastError)
            )
        }
    }

    fun recordCommand(action: String, status: String, result: String) {
        _status.update {
            it.copy(
                lastCommandAction = action,
                lastCommandStatus = status,
                lastCommandResult = result,
                lastCommandAtMs = System.currentTimeMillis(),
                lastError = if (status == "failed") result else it.lastError
            )
        }
    }

    fun setError(error: String?) {
        _status.update { it.copy(lastError = error) }
    }

    fun setMissingPermissions(missing: List<String>) {
        _status.update {
            it.copy(
                missingPermissions = missing,
                lastError = if (missing.isNotEmpty()) {
                    "Missing permission(s): ${missing.joinToString(", ")}"
                } else {
                    it.lastError
                }
            )
        }
    }
}
