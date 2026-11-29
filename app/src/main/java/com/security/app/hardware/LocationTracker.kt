package com.security.app.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocationTracker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fusedLocationClient: FusedLocationProviderClient,
    private val connectivityHelper: ConnectivityHelper
) {
    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /**
     * Streams continuous location fixes using FusedLocationProviderClient, with a
     * LocationManager.NETWORK_PROVIDER fallback if GPS/Fused is unavailable.
     * Battery-aware: slows to 60s when battery < 15%.
     */
    @SuppressLint("MissingPermission")
    fun observeLocationUpdates(baseIntervalSeconds: Int): Flow<Location> = callbackFlow {
        if (!hasLocationPermission()) {
            close()
            return@callbackFlow
        }

        val battery = connectivityHelper.getBatteryPercentage()
        val effectiveIntervalMs = if (battery < 15) {
            60_000L
        } else {
            (baseIntervalSeconds.coerceIn(5, 300)) * 1000L
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, effectiveIntervalMs)
            .setMinUpdateIntervalMillis((effectiveIntervalMs / 2L).coerceAtLeast(5_000L))
            .setWaitForAccurateLocation(false)
            .build()

        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }

        var fusedRegistered = false
        try {
            fusedLocationClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            fusedRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "FusedLocation request failed, falling back to LocationManager: ${e.message}")
        }

        // Also attach LocationManager network/GPS fallback listener
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val fallbackListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(location)
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

        var fallbackRegistered = false
        if (locationManager != null) {
            runCatching {
                val provider = when {
                    locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) ->
                        LocationManager.NETWORK_PROVIDER
                    locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
                        LocationManager.GPS_PROVIDER
                    else -> null
                }
                if (provider != null) {
                    locationManager.requestLocationUpdates(
                        provider,
                        effectiveIntervalMs,
                        0f,
                        fallbackListener,
                        Looper.getMainLooper()
                    )
                    fallbackRegistered = true
                }
            }
        }

        // Emit immediate best-known location so first fix arrives right away
        runCatching {
            val quickFix = getSingleBestLocation()
            if (quickFix != null) trySend(quickFix)
        }

        awaitClose {
            if (fusedRegistered) {
                runCatching { fusedLocationClient.removeLocationUpdates(fusedCallback) }
            }
            if (fallbackRegistered && locationManager != null) {
                runCatching { locationManager.removeUpdates(fallbackListener) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun getSingleBestLocation(): Location? {
        if (!hasLocationPermission()) return null

        val cts = CancellationTokenSource()
        val current = withTimeoutOrNull(8_000L) {
            runCatching {
                fusedLocationClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
            }.getOrNull()
        }
        if (current != null) return current

        val lastFused = runCatching { fusedLocationClient.lastLocation.await() }.getOrNull()
        if (lastFused != null) return lastFused

        // Final fallback to LocationManager Network/GPS last known
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val netLoc = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
        val gpsLoc = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
        return when {
            gpsLoc != null && netLoc != null -> if (gpsLoc.time >= netLoc.time) gpsLoc else netLoc
            gpsLoc != null -> gpsLoc
            else -> netLoc
        }
    }

    companion object {
        private const val TAG = "LocationTracker"
    }
}
