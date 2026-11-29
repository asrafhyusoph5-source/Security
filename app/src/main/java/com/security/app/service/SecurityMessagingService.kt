package com.security.app.service

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.security.app.data.repository.SecurityRepository
import com.security.app.domain.CommandDispatcher
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Handles Firebase Cloud Messaging (FCM) token updates and remote dashboard commands
 * (STOLEN / STOP / LOCATE) when the device has internet connectivity.
 */
@AndroidEntryPoint
class SecurityMessagingService : FirebaseMessagingService() {

    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var commandDispatcher: CommandDispatcher

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
        scope.launch {
            runCatching {
                securityRepository.updateFcmToken(token)
            }.onFailure {
                Log.e(TAG, "Failed to update FCM token: ${it.message}", it)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val command = message.data["command"] ?: return
        Log.d(TAG, "Received FCM command: $command")
        scope.launch {
            runCatching {
                commandDispatcher.handleFcmCommand(command)
            }.onFailure {
                Log.e(TAG, "Failed to handle FCM command: ${it.message}", it)
            }
        }
    }

    companion object {
        private const val TAG = "SecurityMessaging"
    }
}
