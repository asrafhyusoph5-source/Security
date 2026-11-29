package com.security.app.hardware

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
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
 * Controls the rear camera LED flash to strobe an international SOS pattern (... --- ...).
 * Supports configurable speed levels (1 = Slow, 2 = Standard SOS, 3 = Rapid) and gracefully
 * handles devices lacking flash hardware or camera access errors.
 */
@Singleton
class TorchController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cameraManager: CameraManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var strobeJob: Job? = null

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

    fun startSosStrobe(speedLevel: Int = 2) {
        val normalizedSpeed = speedLevel.coerceIn(1, 3)
        val speedChanged = activeSpeedLevel != normalizedSpeed
        activeSpeedLevel = normalizedSpeed

        if (strobeJob?.isActive == true) {
            if (!speedChanged) return
            strobeJob?.cancel()
            strobeJob = null
        }

        val cameraId = findFlashCameraId()
        if (cameraId == null) {
            Log.w(TAG, "No camera flash hardware available; skipping SOS strobe.")
            _isStrobing.value = false
            return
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
            }
        }
    }

    fun stopSosStrobe() {
        strobeJob?.cancel()
        strobeJob = null
        findFlashCameraId()?.let { setTorchSafe(it, false) }
        _isStrobing.value = false
    }

    private suspend fun pulse(cameraId: String, onMs: Long, offMs: Long) {
        setTorchSafe(cameraId, true)
        delay(onMs)
        setTorchSafe(cameraId, false)
        delay(offMs)
    }

    private fun setTorchSafe(cameraId: String, enabled: Boolean) {
        try {
            cameraManager.setTorchMode(cameraId, enabled)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle torch ($enabled): ${e.message}")
        }
    }

    private fun findFlashCameraId(): String? = try {
        cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
            hasFlash && (lensFacing == CameraCharacteristics.LENS_FACING_BACK || lensFacing == null)
        } ?: cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) {
        Log.w(TAG, "Error querying camera flash hardware: ${e.message}")
        null
    }

    companion object {
        private const val TAG = "TorchController"
    }
}
