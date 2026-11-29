package com.security.app

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.ui.MainViewModel
import com.security.app.ui.emergency.EmergencyLockActivity
import com.security.app.ui.navigation.SecurityAppRoot
import com.security.app.ui.theme.SecurityTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { enableEdgeToEdge() }
            .onFailure { Log.w(TAG, "enableEdgeToEdge failed: ${it.message}") }

        setContent {
            SecurityTheme(darkTheme = true) {
                val rootState by mainViewModel.rootState.collectAsStateWithLifecycle()

                // If emergency mode is active when user opens launcher, immediately route to lock screen
                LaunchedEffect(rootState.settings.emergencyActive) {
                    if (rootState.settings.emergencyActive) {
                        runCatching {
                            startActivity(
                                Intent(this@MainActivity, EmergencyLockActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                                }
                            )
                        }.onFailure {
                            Log.e(TAG, "Failed launching EmergencyLockActivity: ${it.message}", it)
                        }
                    }
                }

                SecurityAppRoot(
                    rootState = rootState,
                    onRefreshPermissions = mainViewModel::refreshPermissions,
                    onCompleteOnboarding = mainViewModel::completeOnboarding
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { mainViewModel.refreshPermissions() }
            .onFailure { Log.w(TAG, "onResume refreshPermissions failed: ${it.message}") }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
