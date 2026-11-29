package com.security.app.di

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.util.Log
import androidx.work.WorkManager
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.firestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.messaging
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    private const val TAG = "AppModule"

    private fun ensureFirebaseInitialized(context: Context) {
        runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
        }.onFailure { Log.e(TAG, "FirebaseApp.initializeApp failed: ${it.message}", it) }
    }

    @Provides
    @Singleton
    fun provideFirebaseAuth(@ApplicationContext context: Context): FirebaseAuth {
        ensureFirebaseInitialized(context)
        return try {
            Firebase.auth
        } catch (t: Throwable) {
            Log.e(TAG, "FirebaseAuth init failed: ${t.message}", t)
            FirebaseAuth.getInstance()
        }
    }

    @Provides
    @Singleton
    fun provideFirebaseFirestore(@ApplicationContext context: Context): FirebaseFirestore {
        ensureFirebaseInitialized(context)
        val db = try {
            Firebase.firestore
        } catch (t: Throwable) {
            Log.e(TAG, "FirebaseFirestore init failed: ${t.message}", t)
            FirebaseFirestore.getInstance()
        }
        runCatching {
            val settings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(
                    PersistentCacheSettings.newBuilder()
                        .setSizeBytes(50L * 1024L * 1024L)
                        .build()
                )
                .build()
            db.firestoreSettings = settings
        }.onFailure {
            Log.w(TAG, "Could not apply Firestore cache settings: ${it.message}")
        }
        return db
    }

    @Provides
    @Singleton
    fun provideFirebaseMessaging(@ApplicationContext context: Context): FirebaseMessaging {
        ensureFirebaseInitialized(context)
        return try {
            Firebase.messaging
        } catch (t: Throwable) {
            Log.e(TAG, "FirebaseMessaging init failed: ${t.message}", t)
            FirebaseMessaging.getInstance()
        }
    }

    @Provides
    @Singleton
    fun provideFusedLocationClient(
        @ApplicationContext context: Context
    ): FusedLocationProviderClient = LocationServices.getFusedLocationProviderClient(context)

    @Provides
    @Singleton
    fun provideWorkManager(
        @ApplicationContext context: Context
    ): WorkManager = WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideConnectivityManager(
        @ApplicationContext context: Context
    ): ConnectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Provides
    @Singleton
    fun provideAudioManager(
        @ApplicationContext context: Context
    ): AudioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Provides
    @Singleton
    fun provideCameraManager(
        @ApplicationContext context: Context
    ): CameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
}
