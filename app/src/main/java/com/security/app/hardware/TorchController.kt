package com.security.app.hardware

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.PowerManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Controls the rear camera LED flash via CameraManager.setTorchMode (steady ON or SOS strobe).
 * Holds a partial WakeLock while active so torch/strobe operation continues with screen off
 * or while the app is in the background.
 */
@Singleton
class TorchController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cameraManager: CameraManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var strobeJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val _isStrobing = MutableStateFlow(false)
    val isStrobing: StateFlow<Boolean> = _isStrobing.asStateFlow()

    @Volatile
    private var activeSpeedLevel: Int = 2

    fun hasFlashHardware(): Boolean {
        if (!runCatching { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) }.getOrDefault(false)) {
            return false
        }
        return findFlashCameraId() != null
    }

    /**
     * Turns the back camera flashlight ON steadily using CameraManager.setTorchMode(id, true).
     */
    fun startSteadyTorch(): Result<Unit> {
        strobeJob?.cancel()
        strobeJob = null

        val cameraId = findFlashCameraId()
            ?: return Result.failure(IllegalStateException("Flashlight hardware unavailable on this device."))

        acquireWakeLock()
        val result = setTorchSafe(cameraId, true)
        if (result.isSuccess) {
            _isStrobing.value = true
        } else {
            _isStrobing.value = false
            releaseWakeLock()
        }
        return result
    }

    fun startSosStrobe(speedLevel: Int = 2): Result<Unit> {
        val normalizedSpeed = speedLevel.coerceIn(1, 3)
        val speedChanged = activeSpeedLevel != normalizedSpeed
        activeSpeedLevel = normalizedSpeed

        if (strobeJob?.isActive == true) {
            if (!speedChanged) return Result.success(Unit)
            strobeJob?.cancel()
            strobeJob = null
        }

        val cameraId = findFlashCameraId()
        if (cameraId == null) {
            Log.w(TAG, "No camera flash hardware available; skipping SOS strobe.")
            _isStrobing.value = false
            releaseWakeLock()
            return Result.failure(IllegalStateException("Flashlight hardware unavailable on this device."))
        }

        val dotMs: Long
        val dashMs: Long
        val gapMs: Long
        val letterGapMs: Long
        val wordGapMs: Long
        when (normalizedSpeed) {
            1 -> { // Slow
                dotMs = 240L
                dashMs = 680L
                gapMs = 220L
                letterGapMs = 450L
                wordGapMs = 1200L
            }
            3 -> { // Rapid
                dotMs = 90L
                dashMs = 260L
                gapMs = 90L
                letterGapMs = 180L
                wordGapMs = 500L
            }
            else -> { // Standard SOS
                dotMs = 150L
                dashMs = 450L
                gapMs = 150L
                letterGapMs = 300L
                wordGapMs = 900L
            }
        }

        acquireWakeLock()
        _isStrobing.value = true
        strobeJob = scope.launch {
            try {
                while (isActive) {
                    repeat(3) { pulse(cameraId, dotMs, gapMs) }
                    delay(letterGapMs)
                    repeat(3) { pulse(cameraId, dashMs, gapMs) }
                    delay(letterGapMs)
                    repeat(3) { pulse(cameraId, dotMs, gapMs) }
                    delay(wordGapMs)
                }
            } finally {
                setTorchSafe(cameraId, false)
                _isStrobing.value = false
                releaseWakeLock()
            }
        }
        return Result.success(Unit)
    }

    fun stopSosStrobe() {
        strobeJob?.cancel()
        strobeJob = null
        findFlashCameraId()?.let { setTorchSafe(it, false) }
        _isStrobing.value = false
        releaseWakeLock()
    }

    private suspend fun pulse(cameraId: String, onMs: Long, offMs: Long) {
        setTorchSafe(cameraId, true)
        delay(onMs)
        setTorchSafe(cameraId, false)
        delay(offMs)
    }

    private fun setTorchSafe(cameraId: String, enabled: Boolean): Result<Unit> {
        return try {
            cameraManager.setTorchMode(cameraId, enabled)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle torch ($enabled): ${e.message}")
            Result.failure(e)
        }
    }

    private fun findFlashCameraId(): String? = try {
        cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
            hasFlash && lensFacing == CameraCharacteristics.LENS_FACING_BACK
        } ?: cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) {
        Log.w(TAG, "Error querying camera flash hardware: ${e.message}")
        null
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Security:TorchWakeLock").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L)
            }
        }.onFailure {
            Log.w(TAG, "Failed acquiring torch WakeLock: ${it.message}")
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    companion object {
        private const val TAG = "TorchController"
    }
}
