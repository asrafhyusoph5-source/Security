package com.security.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.security.app.ui.AppRootState
import com.security.app.ui.StartDestination
import com.security.app.ui.auth.AuthScreen
import com.security.app.ui.guide.OemBatteryGuideScreen
import com.security.app.ui.home.HomeScreen
import com.security.app.ui.log.ActivityLogScreen
import com.security.app.ui.onboarding.OnboardingScreen
import com.security.app.ui.privacy.PrivacyScreen
import com.security.app.ui.settings.SettingsScreen
import com.security.app.ui.setup.SetupScreen
import com.security.app.ui.theme.CrimsonPrimary
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object SettingsRoute
@Serializable data object ActivityLogRoute
@Serializable data object PrivacyRoute
@Serializable data object OemBatteryGuideRoute

@Composable
fun SecurityAppRoot(
    rootState: AppRootState,
    onRefreshPermissions: () -> Unit,
    onCompleteOnboarding: () -> Unit
) {
    when (rootState.startDestination) {
        StartDestination.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CrimsonPrimary)
            }
        }
        StartDestination.Onboarding -> {
            OnboardingScreen(
                permissions = rootState.permissions,
                onRefreshPermissions = onRefreshPermissions,
                onCompleteOnboarding = onCompleteOnboarding
            )
        }
        StartDestination.Auth -> {
            AuthScreen()
        }
        StartDestination.Setup -> {
            SetupScreen()
        }
        StartDestination.Home -> {
            val navController = rememberNavController()
            NavHost(
                navController = navController,
                startDestination = HomeRoute
            ) {
                composable<HomeRoute> {
                    HomeScreen(
                        onOpenSettings = { navController.navigate(SettingsRoute) },
                        onOpenActivityLog = { navController.navigate(ActivityLogRoute) },
                        onOpenBatteryGuide = { navController.navigate(OemBatteryGuideRoute) },
                        onOpenPrivacy = { navController.navigate(PrivacyRoute) }
                    )
                }
                composable<SettingsRoute> {
                    SettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenBatteryGuide = { navController.navigate(OemBatteryGuideRoute) },
                        onOpenPrivacy = { navController.navigate(PrivacyRoute) }
                    )
                }
                composable<ActivityLogRoute> {
                    ActivityLogScreen(onBack = { navController.popBackStack() })
                }
                composable<OemBatteryGuideRoute> {
                    OemBatteryGuideScreen(onBack = { navController.popBackStack() })
                }
                composable<PrivacyRoute> {
                    PrivacyScreen(onBack = { navController.popBackStack() })
                }
            }
        }
    }
}
