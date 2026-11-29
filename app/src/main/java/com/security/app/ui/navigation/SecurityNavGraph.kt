package com.security.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.security.app.ui.AppRootState
import com.security.app.ui.StartDestination
import com.security.app.ui.auth.AuthScreen
import com.security.app.ui.commands.CommandsScreen
import com.security.app.ui.guide.OemBatteryGuideScreen
import com.security.app.ui.home.HomeScreen
import com.security.app.ui.log.ActivityLogScreen
import com.security.app.ui.onboarding.OnboardingScreen
import com.security.app.ui.privacy.PrivacyScreen
import com.security.app.ui.settings.SettingsScreen
import com.security.app.ui.setup.ReenterPinScreen
import com.security.app.ui.setup.SetupScreen
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.MutedSlate
import com.security.app.ui.theme.PureWhite
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurface
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object CommandsRoute
@Serializable data object ActivityLogRoute
@Serializable data object SettingsRoute
@Serializable data object PrivacyRoute
@Serializable data object OemBatteryGuideRoute

private data class BottomTabItem<T : Any>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun SecurityAppRoot(
    rootState: AppRootState,
    onRefreshPermissions: () -> Unit,
    onCompleteOnboarding: () -> Unit
) {
    when (val dest = rootState.startDestination) {
        StartDestination.Loading,
        StartDestination.CheckingDevice -> {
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
        is StartDestination.ReenterPin -> {
            ReenterPinScreen(
                storageCorrupted = dest.storageCorrupted,
                existingDeviceName = dest.existingDeviceName
            )
        }
        StartDestination.Setup -> {
            SetupScreen()
        }
        StartDestination.Home -> {
            MainTabbedScaffold()
        }
    }
}

@Composable
private fun MainTabbedScaffold() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val haptics = LocalHapticFeedback.current

    val topLevelTabs = listOf(
        BottomTabItem(HomeRoute, "Home", Icons.Filled.Shield, Icons.Outlined.Shield, "tab_home"),
        BottomTabItem(CommandsRoute, "Commands", Icons.Filled.Terminal, Icons.Outlined.Terminal, "tab_commands"),
        BottomTabItem(ActivityLogRoute, "Activity", Icons.Filled.History, Icons.Outlined.History, "tab_activity"),
        BottomTabItem(SettingsRoute, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "tab_settings")
    )

    val showBottomBar = currentDest == null ||
        topLevelTabs.any { tab -> currentDest.hasRoute(tab.route::class) }

    Scaffold(
        containerColor = SecurityBlack,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = SecuritySurface,
                    contentColor = PureWhite
                ) {
                    topLevelTabs.forEach { tab ->
                        val selected = currentDest?.hasRoute(tab.route::class) == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = CrimsonPrimary,
                                selectedTextColor = PureWhite,
                                indicatorColor = CrimsonContainer,
                                unselectedIconColor = MutedSlate,
                                unselectedTextColor = MutedSlate
                            ),
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            enterTransition = { fadeIn(animationSpec = tween(220)) },
            exitTransition = { fadeOut(animationSpec = tween(180)) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    onOpenBatteryGuide = { navController.navigate(OemBatteryGuideRoute) },
                    onOpenPrivacy = { navController.navigate(PrivacyRoute) }
                )
            }
            composable<CommandsRoute> {
                CommandsScreen()
            }
            composable<ActivityLogRoute> {
                ActivityLogScreen()
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    onOpenCommands = {
                        navController.navigate(CommandsRoute) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenBatteryGuide = { navController.navigate(OemBatteryGuideRoute) },
                    onOpenPrivacy = { navController.navigate(PrivacyRoute) }
                )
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
