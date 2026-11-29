package com.security.app.hardware

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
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
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a piercing, continuous dual-tone alarm siren over AudioAttributes.USAGE_ALARM
 * so it bypasses silent/vibrate mode, and continuously enforces maximum STREAM_ALARM volume.
 */
@Singleton
class SirenController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioManager: AudioManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var sirenJob: Job? = null
    private var volumeGuardJob: Job? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private var savedAlarmVolume: Int? = null

    fun startSiren() {
        if (sirenJob?.isActive == true) return
        _isPlaying.value = true

        // Save previous volume once before overriding to max
        if (savedAlarmVolume == null) {
            savedAlarmVolume = runCatching {
                audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            }.getOrNull()
        }

        raiseAlarmVolumeToMax()

        // Volume watchdog: if thief presses hardware volume-down, immediately restore max alarm volume
        volumeGuardJob = scope.launch {
            while (isActive) {
                raiseAlarmVolumeToMax()
                delay(400L)
            }
        }

        sirenJob = scope.launch(Dispatchers.IO) {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22050
                val pcmBuffer = generateDualToneSirenPcm(sampleRate = sampleRate, durationSeconds = 2)
                val minBufBytes = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(pcmBuffer.size * 2)

                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()

                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                while (isActive) {
                    val written = track.write(pcmBuffer, 0, pcmBuffer.size)
                    if (written < 0) {
                        Log.w(TAG, "AudioTrack write error: $written")
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error running siren AudioTrack: ${e.message}", e)
            } finally {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.release()
                }
                _isPlaying.value = false
            }
        }
    }

    fun stopSiren() {
        volumeGuardJob?.cancel()
        volumeGuardJob = null
        sirenJob?.cancel()
        sirenJob = null
        _isPlaying.value = false

        savedAlarmVolume?.let { prev ->
            runCatching {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0)
            }
            savedAlarmVolume = null
        }
    }

    private fun raiseAlarmVolumeToMax() {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (nm?.isNotificationPolicyAccessGranted == true &&
                nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE
            ) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            if (currentVol < maxVol) {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
            }
        }.onFailure {
            Log.w(TAG, "Failed raising alarm volume: ${it.message}")
        }
    }

    /**
     * Generates a 2-second swept high-decibel emergency siren waveform (700Hz <-> 1650Hz)
     * with harmonics for strong audibility through small phone speakers.
     */
    private fun generateDualToneSirenPcm(sampleRate: Int, durationSeconds: Int): ShortArray {
        val totalSamples = sampleRate * durationSeconds
        val buffer = ShortArray(totalSamples)
        var phase = 0.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate
            // 2 sweeps per second between 750 Hz and 1650 Hz
            val lfo = 0.5 * (1.0 + sin(2.0 * PI * 1.5 * t))
            val freq = 750.0 + (900.0 * lfo)
            phase += 2.0 * PI * freq / sampleRate
            // Fundamental + 2nd harmonic clipped slightly for high perceived loudness
            val raw = 0.78 * sin(phase) + 0.22 * sin(2.0 * phase)
            buffer[i] = (raw.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return buffer
    }

    companion object {
        private const val TAG = "SirenController"
    }
}
