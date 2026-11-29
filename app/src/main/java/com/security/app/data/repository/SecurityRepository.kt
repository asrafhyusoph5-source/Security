package com.security.app.data.repository

import android.os.Build
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceDocument
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EventType
import com.security.app.data.model.LocationPoint
import com.security.app.data.model.SecurityEvent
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
    private val preferencesManager: PreferencesManager
) {
    private fun requireUid(): String =
        firebaseAuth.currentUser?.uid?.takeIf { it.isNotBlank() }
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
        val email = firebaseAuth.currentUser?.email.orEmpty()
        val fcmToken = runCatching { firebaseMessaging.token.await() }.getOrNull()

        return try {
            // Update user phone & profile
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
                "trustedNumbers" to trustedNumbers.map { it.trim() }.filter { it.isNotEmpty() }.take(20)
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
                details = "Device '$deviceName' registered for anti-theft protection",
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

            firestore.document("devices/$deviceId").update(
                mapOf(
                    "trustedNumbers" to trustedNumbers.map { it.trim() }.filter { it.isNotEmpty() }.take(20),
                    "lastSeen" to FieldValue.serverTimestamp()
                )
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
        val uid = firebaseAuth.currentUser?.uid ?: return
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank()) return
        val path = "devices/${settings.deviceId}"
        try {
            firestore.document(path).update(
                mapOf(
                    "ownerUid" to uid,
                    "fcmToken" to token,
                    "lastSeen" to FieldValue.serverTimestamp()
                )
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
        alarmOn: Boolean
    ): Result<Unit> {
        val uid = firebaseAuth.currentUser?.uid
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            return Result.failure(IllegalStateException("Missing auth or deviceId"))
        }
        val path = "devices/$deviceId"
        return try {
            val payload = mapOf(
                "ownerUid" to uid,
                "status" to status.value,
                "lastSeen" to FieldValue.serverTimestamp(),
                "battery" to battery.coerceIn(0, 100),
                "networkType" to networkType,
                "flashlightOn" to flashlightOn,
                "alarmOn" to alarmOn
            )
            // Use set(merge) so offline writes queue cleanly even if doc cache isn't warm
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
        val uid = firebaseAuth.currentUser?.uid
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
        val uid = firebaseAuth.currentUser?.uid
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
        val uid = firebaseAuth.currentUser?.uid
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
                val doc = snapshot?.takeIf { it.exists() }?.toObject(DeviceDocument::class.java)
                trySend(doc)
            }
        awaitClose { registration.remove() }
    }

    fun observeEvents(deviceId: String, limit: Long = 50L): Flow<List<SecurityEvent>> = callbackFlow {
        val uid = firebaseAuth.currentUser?.uid
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId/events"
        val registration = firestore.collection(path)
            .whereEqualTo("ownerUid", uid)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val events = snapshot?.documents
                    ?.mapNotNull { it.toObject(SecurityEvent::class.java) }
                    .orEmpty()
                trySend(events)
            }
        awaitClose { registration.remove() }
    }

    fun observeRecentLocations(deviceId: String, limit: Long = 20L): Flow<List<LocationPoint>> = callbackFlow {
        val uid = firebaseAuth.currentUser?.uid
        if (uid.isNullOrBlank() || deviceId.isBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "devices/$deviceId/locations"
        val registration = firestore.collection(path)
            .whereEqualTo("ownerUid", uid)
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    handleFirestoreError(error, OperationType.LIST, path)
                    close(error)
                    return@addSnapshotListener
                }
                val points = snapshot?.documents
                    ?.mapNotNull { it.toObject(LocationPoint::class.java) }
                    .orEmpty()
                trySend(points)
            }
        awaitClose { registration.remove() }
    }

    suspend fun deleteDevice(deviceId: String): Result<Unit> {
        val uid = runCatching { requireUid() }.getOrElse { return Result.failure(it) }
        return try {
            deleteDeviceTree(deviceId, uid)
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
                deleteDeviceTree(deviceDoc.id, uid)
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

    private suspend fun deleteDeviceTree(deviceId: String, uid: String) {
        deleteSubcollectionInBatches("devices/$deviceId/locations", uid)
        deleteSubcollectionInBatches("devices/$deviceId/events", uid)
        firestore.document("devices/$deviceId").delete().await()
    }

    private suspend fun deleteSubcollectionInBatches(collectionPath: String, uid: String) {
        while (true) {
            val snap = firestore.collection(collectionPath)
                .whereEqualTo("ownerUid", uid)
                .limit(200)
                .get()
                .await()
            if (snap.isEmpty) break
            val batch = firestore.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
    }
}
