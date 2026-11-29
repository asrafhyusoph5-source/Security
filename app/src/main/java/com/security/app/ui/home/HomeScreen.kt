package com.security.app.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.ProtectedGreen
import com.security.app.ui.theme.ProtectedGreenContainer
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurfaceElevated
import com.security.app.ui.theme.WarningAmber
import com.security.app.ui.theme.WarningAmberContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    onOpenPrivacy: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshStatus()
    }

    LaunchedEffect(state.testAlertFeedback) {
        state.testAlertFeedback?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    val isEmergency = state.settings.emergencyActive
    val isProtected = !isEmergency && state.permissions.allCriticalGranted

    Scaffold(
        containerColor = SecurityBlack,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = CrimsonPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Security",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenActivityLog,
                        modifier = Modifier.testTag("nav_activity_log_button")
                    ) {
                        Icon(Icons.Default.History, contentDescription = "Activity Log")
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("nav_settings_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SecurityBlack)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Hero Protection Status Card
                item {
                    val accentColor = when {
                        isEmergency -> CrimsonPrimary
                        isProtected -> ProtectedGreen
                        else -> WarningAmber
                    }
                    val containerBrush = when {
                        isEmergency -> Brush.linearGradient(
                            listOf(CrimsonContainer, SecuritySurfaceElevated)
                        )
                        isProtected -> Brush.linearGradient(
                            listOf(ProtectedGreenContainer, SecuritySurfaceElevated)
                        )
                        else -> Brush.linearGradient(
                            listOf(WarningAmberContainer, SecuritySurfaceElevated)
                        )
                    }

                    Card(
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.65f)),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_status_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(containerBrush)
                                .padding(20.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Surface(
                                    color = accentColor.copy(alpha = 0.16f),
                                    shape = CircleShape
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isEmergency -> Icons.Default.Warning
                                                isProtected -> Icons.Default.CheckCircle
                                                else -> Icons.Default.Warning
                                            },
                                            contentDescription = null,
                                            tint = accentColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                isEmergency -> "EMERGENCY ACTIVE"
                                                isProtected -> "PROTECTED"
                                                else -> "NEEDS ATTENTION"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = accentColor
                                        )
                                    }
                                }

                                Text(
                                    text = state.settings.deviceName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = when {
                                    isEmergency -> "Siren, GPS & Strobe Armed"
                                    isProtected -> "Anti-Theft Shield Armed"
                                    else -> "Missing Critical Permissions"
                                },
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = when {
                                    isEmergency -> "Device is actively transmitting location fixes. Enter your owner PIN on the Emergency Lock Screen to disarm."
                                    isProtected -> "Listening for encrypted SMS commands and FCM dashboard triggers with persistent notification active."
                                    else -> "${state.permissions.coreGrantedCount}/${state.permissions.totalSteps} permissions granted. Open OEM Guide or App Settings to finish granting SMS, Location, and Notifications."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            AnimatedVisibility(visible = isEmergency) {
                                Column {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Button(
                                        onClick = viewModel::openEmergencyScreen,
                                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("open_emergency_disarm_button")
                                    ) {
                                        Icon(Icons.Default.LockOpen, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Open Emergency Screen / Disarm via PIN")
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Telemetry Strip (Sync, Battery, Network)
                item {
                    val lastSyncLabel = remember(state.settings.lastSyncEpochMs) {
                        if (state.settings.lastSyncEpochMs <= 0L) "Pending"
                        else SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault())
                            .format(Date(state.settings.lastSyncEpochMs))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TelemetryTile(
                            icon = Icons.Default.BatteryChargingFull,
                            label = "Battery",
                            value = "${state.batteryPercent}%",
                            accent = if (state.batteryPercent < 15) CrimsonPrimary else ProtectedGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryTile(
                            icon = Icons.Default.Wifi,
                            label = "Network",
                            value = state.networkType,
                            accent = if (state.networkType == "NONE") WarningAmber else ProtectedGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryTile(
                            icon = Icons.Default.Sync,
                            label = "Last Sync",
                            value = lastSyncLabel,
                            accent = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1.3f)
                        )
                    }
                }

                // 3. SMS Commands Reference Card (Never displays PIN!)
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Sms,
                                    contentDescription = null,
                                    tint = CrimsonPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Remote SMS Commands",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "Send from any trusted number (or any phone with your PIN). Case-insensitive:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            CommandRow(
                                command = "STOLEN <PIN>",
                                description = "Starts siren, SOS strobe, lock screen & 10s GPS"
                            )
                            CommandRow(
                                command = "STOP <PIN>",
                                description = "Disarms emergency mode & restores PROTECTED"
                            )
                            CommandRow(
                                command = "LOCATE <PIN>",
                                description = "Sends single Maps link via SMS (no alarm)"
                            )
                        }
                    }
                }

                // 4. Test Alert & Emergency Simulation
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Diagnostics & Drill",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = viewModel::sendTestAlert,
                                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("send_test_alert_button")
                                ) {
                                    Icon(
                                        Icons.Default.NotificationsActive,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Send Test Alert")
                                }
                                OutlinedButton(
                                    onClick = viewModel::triggerEmergencyTest,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("simulate_emergency_button")
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = CrimsonPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Test Siren/Lock")
                                }
                            }
                        }
                    }
                }

                // 5. Quick Navigation Tiles
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickNavTile(
                            icon = Icons.Default.History,
                            title = "Activity & Command Log",
                            subtitle = "View SMS triggers, PIN failures & GPS events",
                            onClick = onOpenActivityLog,
                            testTag = "home_tile_activity_log"
                        )
                        QuickNavTile(
                            icon = Icons.Default.PowerSettingsNew,
                            title = "Android 13/14/15 & OEM Battery Guide",
                            subtitle = "Prevent Xiaomi, Samsung & Oppo from killing protection",
                            onClick = onOpenBatteryGuide,
                            testTag = "home_tile_oem_guide"
                        )
                        QuickNavTile(
                            icon = Icons.Default.Policy,
                            title = "Privacy, Transparency & Ethics",
                            subtitle = "What data is stored and why no covert mode exists",
                            onClick = onOpenPrivacy,
                            testTag = "home_tile_privacy"
                        )
                        QuickNavTile(
                            icon = Icons.Default.PhoneAndroid,
                            title = "Protection Settings",
                            subtitle = "Change PIN, trusted numbers, interval & account",
                            onClick = onOpenSettings,
                            testTag = "home_tile_settings"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CommandRow(command: String, description: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(SecurityBlack)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = CrimsonContainer,
            shape = MaterialTheme.shapes.small
        ) {
            Text(
                text = command,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun QuickNavTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CrimsonContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = CrimsonPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
