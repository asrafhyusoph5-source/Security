package com.security.app.data.repository

import android.location.Location
import android.os.Build
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.CommandConfig
import com.security.app.data.model.DeviceDocument
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EventType
import com.security.app.data.model.LocationPoint
import com.security.app.data.model.RemoteCommand
import com.security.app.data.model.SecurityEvent
import com.security.app.data.security.CommandConfigStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SecurityRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val firebaseAuth: FirebaseAuth,
    private val firebaseMessaging: FirebaseMessaging,
    private val preferencesManager: PreferencesManager,
    private val commandConfigStore: CommandConfigStore
) {
    private fun requireUid(): String =
        runCatching { firebaseAuth.currentUser?.uid }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Owner must be signed in")

    suspend fun createUserProfile(uid: String, email: String, phone: String): Result<Unit> {
        val path = "users/$uid"
        return try {
            val payload = mapOf(
                "uid" to uid,
                "email" to email,
                "phone" to phone,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.document(path).set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun registerDevice(
        deviceId: String,
        deviceName: String,
        ownerPhone: String,
        trustedNumbers: List<String>,
        battery: Int,
        networkType: String
    ): Result<Unit> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        val email = runCatching { firebaseAuth.currentUser?.email.orEmpty() }.getOrDefault("")
        val fcmToken = runCatching { firebaseMessaging.token.await() }.getOrNull()

        return try {
            val userPath = "users/$uid"
            val userDoc = firestore.document(userPath).get().await()
            val userPayload = mutableMapOf<String, Any>(
                "uid" to uid,
                "email" to email,
                "phone" to ownerPhone.trim(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!userDoc.exists()) {
                userPayload["createdAt"] = FieldValue.serverTimestamp()
            }
            firestore.document(userPath).set(userPayload, SetOptions.merge()).await()

            val devicePath = "devices/$deviceId"
            val existingDevice = firestore.document(devicePath).get().await()
            val modelName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val configMap = commandConfigStore.getConfig().toFirestoreConfigMap()
            val devicePayload = mutableMapOf<String, Any>(
                "ownerUid" to uid,
                "name" to deviceName.trim(),
                "model" to modelName,
                "status" to DeviceStatus.PROTECTED.value,
                "lastSeen" to FieldValue.serverTimestamp(),
                "battery" to battery.coerceIn(0, 100),
                "networkType" to networkType,
                "flashlightOn" to false,
                "alarmOn" to false,
                "trustedNumbers" to trustedNumbers.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
                "config" to configMap
            )
            if (!fcmToken.isNullOrBlank()) {
                devicePayload["fcmToken"] = fcmToken
            }
            if (!existingDevice.exists()) {
                devicePayload["createdAt"] = FieldValue.serverTimestamp()
            }

            firestore.document(devicePath).set(devicePayload, SetOptions.merge()).await()
            logEvent(
                deviceId = deviceId,
                type = EventType.DEVICE_REGISTERED,
                details = "Device '$deviceName' registered ($deviceId)",
                success = true
            )
            preferencesManager.recordLastSync()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "devices/$deviceId")
            Result.failure(e)
        }
    }

    suspend fun syncDeviceConfig(deviceId: String, config: CommandConfig): Result<Unit> {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            return Result.failure(IllegalStateException("Missing auth or deviceId"))
        }
        val path = "devices/$deviceId"
        return try {
            val payload = mapOf(
                "ownerUid" to uid,
                "config" to config.toFirestoreConfigMap(),
                "lastSeen" to FieldValue.serverTimestamp()
            )
            firestore.document(path).set(payload, SetOptions.merge()).await()
            preferencesManager.recordLastSync()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateDeviceSettings(
        deviceId: String,
        ownerPhone: String,
        trustedNumbers: List<String>
    ): Result<Unit> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            firestore.document("users/$uid").set(
                mapOf(
                    "phone" to ownerPhone.trim(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()

            firestore.document("devices/$deviceId").set(
                mapOf(
                    "ownerUid" to uid,
                    "trustedNumbers" to trustedNumbers.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
                    "lastSeen" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            logEvent(
                deviceId = deviceId,
                type = EventType.SETTINGS_UPDATED,
                details = "Trusted numbers (${trustedNumbers.size}) and owner phone updated",
                success = true
            )
            preferencesManager.recordLastSync()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "devices/$deviceId")
            Result.failure(e)
        }
    }

    suspend fun updateFcmToken(token: String) {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull() ?: return
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank()) return
        val path = "devices/${settings.deviceId}"
        try {
            firestore.document(path).set(
                mapOf(
                    "ownerUid" to uid,
                    "fcmToken" to token,
                    "lastSeen" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
        }
    }

    suspend fun updateDeviceStatus(
        deviceId: String,
        status: DeviceStatus,
        battery: Int,
        networkType: String,
        flashlightOn: Boolean,
        alarmOn: Boolean,
        lastLocation: Location? = null
    ): Result<Unit> {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            return Result.failure(IllegalStateException("Missing auth or deviceId"))
        }
        val path = "devices/$deviceId"
        return try {
            val payload = buildMap<String, Any> {
                put("ownerUid", uid)
                put("status", status.value)
                put("lastSeen", FieldValue.serverTimestamp())
                put("battery", battery.coerceIn(0, 100))
                put("networkType", networkType)
                put("flashlightOn", flashlightOn)
                put("alarmOn", alarmOn)
                if (lastLocation != null) {
                    put(
                        "lastLocation",
                        mapOf(
                            "lat" to lastLocation.latitude,
                            "lng" to lastLocation.longitude,
                            "accuracy" to lastLocation.accuracy.toDouble(),
                            "timestamp" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
            firestore.document(path).set(payload, SetOptions.merge()).await()
            preferencesManager.recordLastSync(lastLocation?.latitude, lastLocation?.longitude)
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Writes a GPS fix to devices/{deviceId}/locations/{autoId} and updates devices/{deviceId}
     * summary doc. Queues automatically in Firestore offline cache when offline.
     */
    fun queueOrWriteLocationFix(
        deviceId: String,
        lat: Double,
        lng: Double,
        accuracy: Float,
        speed: Float,
        battery: Int,
        networkType: String,
        status: DeviceStatus,
        flashlightOn: Boolean,
        alarmOn: Boolean
    ) {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) return

        val locPayload = mapOf(
            "ownerUid" to uid,
            "lat" to lat,
            "lng" to lng,
            "accuracy" to accuracy.toDouble(),
            "speed" to speed.toDouble(),
            "timestamp" to FieldValue.serverTimestamp(),
            "battery" to battery.coerceIn(0, 100),
            "networkType" to networkType
        )
        firestore.collection("devices/$deviceId/locations")
            .add(locPayload)
            .addOnFailureListener { e ->
                handleFirestoreError(e, OperationType.CREATE, "devices/$deviceId/locations")
            }

        val summaryPayload = mapOf(
            "ownerUid" to uid,
            "status" to status.value,
            "lastSeen" to FieldValue.serverTimestamp(),
            "battery" to battery.coerceIn(0, 100),
            "networkType" to networkType,
            "flashlightOn" to flashlightOn,
            "alarmOn" to alarmOn,
            "lastLocation" to mapOf(
                "lat" to lat,
                "lng" to lng,
                "accuracy" to accuracy.toDouble(),
                "timestamp" to FieldValue.serverTimestamp()
            )
        )
        firestore.document("devices/$deviceId")
            .set(summaryPayload, SetOptions.merge())
            .addOnFailureListener { e ->
                handleFirestoreError(e, OperationType.UPDATE, "devices/$deviceId")
            }
    }

    /**
     * Logs every command, PIN failure, lockout, and alert event to Firestore.
     * Fire-and-forget safe when offline (Firestore queues automatically).
     */
    fun logEvent(
        deviceId: String,
        type: EventType,
        details: String,
        sender: String? = null,
        success: Boolean = true
    ) {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) return

        val payload = buildMap<String, Any> {
            put("ownerUid", uid)
            put("type", type.value)
            put("timestamp", FieldValue.serverTimestamp())
            put("details", details.take(500))
            if (!sender.isNullOrBlank()) {
                put("sender", sender.take(64))
            }
            put("success", success)
        }
        firestore.collection("devices/$deviceId/events")
            .add(payload)
            .addOnFailureListener { e ->
                handleFirestoreError(e, OperationType.CREATE, "devices/$deviceId/events")
            }
    }

    fun observeDevice(deviceId: String): Flow<DeviceDocument?> = callbackFlow {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(null)
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId"
        val registration = firestore.document(path)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.GET, path)
                    close(error)
                    return@addSnapshotListener
                }
                val doc = runCatching {
                    snapshot?.takeIf { it.exists() }?.toObject(DeviceDocument::class.java)
                }.getOrNull()
                trySend(doc)
            }
        awaitClose { registration.remove() }
    }

    /**
     * Queries events ordered by timestamp ONLY (no ownerUid filter inside subcollection)
     * so no composite Firestore index is required (fixes FAILED_PRECONDITION).
     */
    fun observeEvents(deviceId: String, limit: Long = 50L): Flow<List<SecurityEvent>> = callbackFlow {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId/events"
        val registration = firestore.collection(path)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val events = snapshot?.documents
                    ?.mapNotNull { doc ->
                        runCatching { doc.toObject(SecurityEvent::class.java) }.getOrNull()
                    }
                    .orEmpty()
                trySend(events)
            }
        awaitClose { registration.remove() }
    }

    /**
     * Queries locations ordered by timestamp ONLY (no ownerUid filter inside subcollection)
     * so no composite Firestore index is required (fixes FAILED_PRECONDITION).
     */
    fun observeRecentLocations(deviceId: String, limit: Long = 20L): Flow<List<LocationPoint>> = callbackFlow {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId/locations"
        val registration = firestore.collection(path)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val points = snapshot?.documents
                    ?.mapNotNull { doc ->
                        runCatching { doc.toObject(LocationPoint::class.java) }.getOrNull()
                    }
                    .orEmpty()
                trySend(points)
            }
        awaitClose { registration.remove() }
    }

    /**
     * Real-time listener on devices/{deviceId}/commands for web dashboard remote actions.
     * Uses single equality filter on "status" without composite orderBy to avoid index requirements.
     */
    fun observePendingCommands(deviceId: String): Flow<List<RemoteCommand>> = callbackFlow {
        val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId/commands"
        val registration = firestore.collection(path)
            .whereEqualTo("status", "pending")
            .limit(25L)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    return@addSnapshotListener
                }
                val commands = snapshot?.documents
                    ?.mapNotNull { doc ->
                        runCatching {
                            @Suppress("UNCHECKED_CAST")
                            RemoteCommand(
                                id = doc.id,
                                action = doc.getString("action").orEmpty(),
                                params = (doc.get("params") as? Map<String, Any?>).orEmpty(),
                                createdAt = doc.getTimestamp("createdAt"),
                                status = doc.getString("status") ?: "pending",
                                result = doc.getString("result")
                            )
                        }.getOrNull()
                    }
                    ?.sortedBy { it.createdAt?.toDate()?.time ?: 0L }
                    .orEmpty()
                trySend(commands)
            }
        awaitClose { registration.remove() }
    }

    suspend fun updateCommandStatus(
        deviceId: String,
        commandId: String,
        status: String,
        result: String
    ): Result<Unit> {
        if (deviceId.isBlank() || commandId.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing deviceId or commandId"))
        }
        val path = "devices/$deviceId/commands/$commandId"
        return try {
            firestore.document(path).set(
                mapOf(
                    "status" to status,
                    "result" to result.take(500),
                    "executedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun countDuplicateDevices(currentDeviceId: String): Result<Int> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            val snap = firestore.collection("devices")
                .whereEqualTo("ownerUid", uid)
                .get()
                .await()
            val duplicates = snap.documents.count { it.id != currentDeviceId }
            Result.success(duplicates)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "devices")
            Result.failure(e)
        }
    }

    suspend fun removeDuplicateDevices(currentDeviceId: String): Result<Int> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            val snap = firestore.collection("devices")
                .whereEqualTo("ownerUid", uid)
                .get()
                .await()
            val staleDocs = snap.documents.filter { it.id != currentDeviceId }
            for (doc in staleDocs) {
                deleteDeviceTree(doc.id)
            }
            if (staleDocs.isNotEmpty() && currentDeviceId.isNotBlank()) {
                logEvent(
                    deviceId = currentDeviceId,
                    type = EventType.DUPLICATES_CLEANED,
                    details = "Removed ${staleDocs.size} duplicate device registration(s)",
                    success = true
                )
            }
            Result.success(staleDocs.size)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "devices")
            Result.failure(e)
        }
    }

    suspend fun deleteDevice(deviceId: String): Result<Unit> {
        runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            deleteDeviceTree(deviceId)
            preferencesManager.clearDeviceRegistration()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "devices/$deviceId")
            Result.failure(e)
        }
    }

    suspend fun deleteAllUserData(uid: String): Result<Unit> {
        return try {
            val devicesSnapshot = firestore.collection("devices")
                .whereEqualTo("ownerUid", uid)
                .get()
                .await()
            for (deviceDoc in devicesSnapshot.documents) {
                deleteDeviceTree(deviceDoc.id)
            }
            firestore.document("users/$uid").delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }

    private suspend fun deleteDeviceTree(deviceId: String) {
        deleteSubcollectionInBatches("devices/$deviceId/locations")
        deleteSubcollectionInBatches("devices/$deviceId/events")
        deleteSubcollectionInBatches("devices/$deviceId/commands")
        firestore.document("devices/$deviceId").delete().await()
    }

    private suspend fun deleteSubcollectionInBatches(collectionPath: String) {
        while (true) {
            val snap = firestore.collection(collectionPath)
                .limit(200)
                .get()
                .await()
            if (snap.isEmpty) break
            val batch = firestore.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            Log.d(TAG, "Deleted ${snap.size()} docs from $collectionPath")
        }
    }

    companion object {
        private const val TAG = "SecurityRepository"
    }
}
