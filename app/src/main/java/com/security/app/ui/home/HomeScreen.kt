package com.security.app.ui.home

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.service.RemoteControlStatus
import com.security.app.ui.permissions.PermissionChecklist
import com.security.app.ui.permissions.PermissionHelper
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.ProtectedGreen
import com.security.app.ui.theme.PureWhite
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecurityBorder
import com.security.app.ui.theme.SecuritySurface
import com.security.app.ui.theme.SecuritySurfaceHigh
import com.security.app.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class MissingPermissionFix(
    val id: String,
    val title: String,
    val critical: Boolean,
    val onFix: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onOpenBatteryGuide: () -> Unit,
    onOpenPrivacy: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val smsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshStatus() }

    val singlePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshStatus() }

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
    val isTranssion = remember { PermissionHelper.isTranssionDevice() }

    val missingFixes = remember(state.permissions, isTranssion) {
        buildMissingFixes(
            perms = state.permissions,
            onRequestSms = {
                smsPermLauncher.launch(
                    arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
                )
            },
            onRequestFineLocation = {
                singlePermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            },
            onRequestBackgroundLocation = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (state.permissions.fineLocation) {
                        singlePermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        singlePermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                }
            },
            onRequestNotifications = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    singlePermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    PermissionHelper.launchSafely(context, PermissionHelper.notificationSettingsIntent(context))
                }
            },
            onRequestCamera = {
                singlePermLauncher.launch(Manifest.permission.CAMERA)
            },
            onOpenBattery = {
                PermissionHelper.launchSafely(context, PermissionHelper.batteryOptimizationIntent(context))
            },
            onOpenOverlay = {
                PermissionHelper.launchSafely(context, PermissionHelper.overlayPermissionIntent(context))
            },
            onOpenDnd = {
                PermissionHelper.launchSafely(context, PermissionHelper.dndAccessIntent())
            }
        )
    }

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
                    Text(
                        text = state.settings.deviceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 16.dp)
                    )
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
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Animated Shield Ring + 1-line status sentence
                item {
                    ShieldHeroCard(
                        isEmergency = isEmergency,
                        isProtected = isProtected,
                        grantedCount = state.permissions.coreGrantedCount,
                        totalCount = state.permissions.totalSteps,
                        onOpenEmergencyScreen = viewModel::openEmergencyScreen
                    )
                }

                // 2. Quick-Action Chips (Test siren, Locate me, Send test alert)
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Quick Actions",
                                style = MaterialTheme.typography.titleMedium
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AssistChip(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.toggleQuickSirenTest()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.VolumeUp,
                                            contentDescription = null,
                                            tint = if (state.isSirenPlaying) CrimsonPrimary else PureWhite,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    label = {
                                        Text(if (state.isSirenPlaying) "Stop siren" else "Test siren")
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = SecuritySurfaceHigh,
                                        labelColor = PureWhite
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("quick_chip_test_siren")
                                )

                                AssistChip(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.triggerLocateMe()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.MyLocation,
                                            contentDescription = null,
                                            tint = ProtectedGreen,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    label = { Text("Locate me") },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = SecuritySurfaceHigh,
                                        labelColor = PureWhite
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("quick_chip_locate_me")
                                )

                                AssistChip(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.sendTestAlert()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.NotificationsActive,
                                            contentDescription = null,
                                            tint = WarningAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    label = { Text("Send test alert") },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = SecuritySurfaceHigh,
                                        labelColor = PureWhite
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("send_test_alert_button")
                                )

                                AssistChip(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.triggerEmergencyTest()
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = CrimsonPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    label = { Text("Emergency drill") },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = SecuritySurfaceHigh,
                                        labelColor = PureWhite
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("simulate_emergency_button")
                                )
                            }
                        }
                    }
                }

                // 3. Compact Telemetry Chips (Battery, Network, Last Sync)
                item {
                    val lastSyncLabel = remember(state.settings.lastSyncEpochMs) {
                        if (state.settings.lastSyncEpochMs <= 0L) "Pending"
                        else SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                            .format(Date(state.settings.lastSyncEpochMs))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryChip(
                            icon = Icons.Default.BatteryChargingFull,
                            label = "Battery",
                            value = "${state.batteryPercent}%",
                            accent = if (state.batteryPercent < 15) CrimsonPrimary else ProtectedGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryChip(
                            icon = Icons.Default.Wifi,
                            label = "Network",
                            value = state.networkType,
                            accent = if (state.networkType == "NONE") WarningAmber else ProtectedGreen,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryChip(
                            icon = Icons.Default.Sync,
                            label = "Last sync",
                            value = lastSyncLabel,
                            accent = PureWhite,
                            modifier = Modifier.weight(1.1f)
                        )
                    }
                }

                // 3.5 Remote Control Status Row (Listening: Yes/No, last command, last error)
                item {
                    RemoteControlStatusCard(
                        status = state.remoteControlStatus,
                        firestoreServiceError = state.deviceDoc?.serviceError
                    )
                }

                // 4. Compact Permission Checklist + One-Tap Fix List
                item {
                    PermissionChecklistCard(
                        perms = state.permissions,
                        missingFixes = missingFixes,
                        isTranssion = isTranssion,
                        onOpenTranssionAutostart = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            PermissionHelper.openTranssionAutostartOrAppSettings(context)
                        },
                        onOpenBatteryGuide = onOpenBatteryGuide
                    )
                }

                // 5. Compact OEM & Privacy Shortcut Row
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenPrivacy)
                            .testTag("home_tile_privacy")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Transparency & Privacy Policy",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open privacy policy",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun ShieldHeroCard(
    isEmergency: Boolean,
    isProtected: Boolean,
    grantedCount: Int,
    totalCount: Int,
    onOpenEmergencyScreen: () -> Unit
) {
    val targetAccent = when {
        isEmergency -> CrimsonPrimary
        isProtected -> ProtectedGreen
        else -> WarningAmber
    }
    val accent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(400),
        label = "shield_accent"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "shield_ring_anim")
    val pulseFraction by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isEmergency) 750 else 2200,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_fraction"
    )

    val statusTitle = when {
        isEmergency -> "EMERGENCY ACTIVE"
        isProtected -> "PROTECTED"
        else -> "NEEDS ATTENTION"
    }
    val statusSentence = when {
        isEmergency -> "Siren, strobe & live GPS active; disarm with PIN."
        isProtected -> "Anti-theft listener, GPS & dashboard sync armed."
        else -> "$grantedCount/$totalCount permissions active — fix missing items below."
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_status_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.14f), Color.Transparent),
                        radius = 650f
                    )
                )
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(152.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 10.dp.toPx()
                    val outerRadius = (size.minDimension / 2f) - 4.dp.toPx()
                    val ringRadius = (size.minDimension / 2f) - 18.dp.toPx()
                    val center = Offset(size.width / 2f, size.height / 2f)

                    // Soft radial glow halo
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.22f + 0.14f * pulseFraction),
                                Color.Transparent
                            ),
                            center = center,
                            radius = outerRadius
                        ),
                        radius = outerRadius,
                        center = center
                    )

                    // Base track
                    drawCircle(
                        color = accent.copy(alpha = 0.20f),
                        radius = ringRadius,
                        center = center,
                        style = Stroke(width = strokePx)
                    )

                    // Animated progress / status arc
                    drawArc(
                        color = accent,
                        startAngle = -90f + (pulseFraction * if (isEmergency) 120f else 24f),
                        sweepAngle = if (isEmergency) 270f else 300f,
                        useCenter = false,
                        topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                        size = androidx.compose.ui.geometry.Size(ringRadius * 2f, ringRadius * 2f),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when {
                            isEmergency -> Icons.Default.Warning
                            isProtected -> Icons.Default.Shield
                            else -> Icons.Default.GpsFixed
                        },
                        contentDescription = statusTitle,
                        tint = accent,
                        modifier = Modifier.size(42.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = CircleShape
            ) {
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = statusSentence,
                style = MaterialTheme.typography.bodyLarge,
                color = PureWhite,
                textAlign = TextAlign.Center,
                maxLines = 2
            )

            AnimatedVisibility(visible = isEmergency) {
                Column {
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onOpenEmergencyScreen,
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("open_emergency_disarm_button")
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Lock Screen & Disarm")
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.dp, SecurityBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    color = PureWhite,
                    maxLines = 1
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun RemoteControlStatusCard(
    status: RemoteControlStatus,
    firestoreServiceError: String?
) {
    val listeningYes = status.isListening && status.isServiceRunning
    val effectiveError = status.lastError?.takeIf { it.isNotBlank() }
        ?: firestoreServiceError?.takeIf { it.isNotBlank() }

    val lastCmdText = remember(status.lastCommandAction, status.lastCommandStatus, status.lastCommandAtMs) {
        if (status.lastCommandAction.isNullOrBlank()) {
            "None yet"
        } else {
            val timeStr = status.lastCommandAtMs?.let {
                SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it))
            }.orEmpty()
            val outcome = status.lastCommandStatus ?: "done"
            if (timeStr.isNotEmpty()) "${status.lastCommandAction} ($outcome • $timeStr)"
            else "${status.lastCommandAction} ($outcome)"
        }
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(
            1.dp,
            when {
                listeningYes -> ProtectedGreen.copy(alpha = 0.45f)
                effectiveError != null -> WarningAmber.copy(alpha = 0.55f)
                else -> SecurityBorder
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_remote_control_status_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Remote Control Status",
                    style = MaterialTheme.typography.titleMedium,
                    color = PureWhite
                )
                Surface(
                    color = (if (listeningYes) ProtectedGreen else WarningAmber).copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Text(
                        text = if (listeningYes) "Listening for commands: Yes" else "Listening for commands: No",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (listeningYes) ProtectedGreen else WarningAmber,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("remote_listening_badge")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Last command received",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = lastCmdText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PureWhite
                )
            }

            if (status.missingPermissions.isNotEmpty()) {
                Text(
                    text = "Blocked by missing permission(s): ${status.missingPermissions.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CrimsonPrimary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Last error",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = effectiveError ?: "None",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (effectiveError != null) WarningAmber else ProtectedGreen,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun PermissionChecklistCard(
    perms: PermissionChecklist,
    missingFixes: List<MissingPermissionFix>,
    isTranssion: Boolean,
    onOpenTranssionAutostart: () -> Unit,
    onOpenBatteryGuide: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.dp, SecurityBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Protection Readiness",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${perms.coreGrantedCount}/${perms.totalSteps}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (perms.allRecommendedGranted) ProtectedGreen else WarningAmber
                )
            }

            LinearProgressIndicator(
                progress = { perms.progressFraction },
                color = if (perms.allCriticalGranted) ProtectedGreen else WarningAmber,
                trackColor = SecuritySurfaceHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )

            if (missingFixes.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = ProtectedGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "All system permissions active.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ProtectedGreen
                    )
                }
            } else {
                missingFixes.forEach { fix ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(SecuritySurfaceHigh)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (fix.critical) CrimsonPrimary else WarningAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = fix.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PureWhite
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = fix.onFix,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("fix_perm_${fix.id}")
                        ) {
                            Text("Fix")
                        }
                    }
                }
            }

            if (isTranssion) {
                FilledTonalButton(
                    onClick = onOpenTranssionAutostart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("home_transsion_autostart_button")
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tecno / Infinix Autostart Settings")
                }
            }

            TextButton(
                onClick = onOpenBatteryGuide,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("home_tile_oem_guide")
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("OEM Autostart & Battery Guide")
            }
        }
    }
}

private fun buildMissingFixes(
    perms: PermissionChecklist,
    onRequestSms: () -> Unit,
    onRequestFineLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestCamera: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenDnd: () -> Unit
): List<MissingPermissionFix> = buildList {
    if (!perms.smsReceive || !perms.smsSend) {
        add(MissingPermissionFix("sms", "SMS Receive & Send", critical = true, onFix = onRequestSms))
    }
    if (!perms.fineLocation) {
        add(MissingPermissionFix("fine_loc", "Precise GPS Location", critical = true, onFix = onRequestFineLocation))
    }
    if (!perms.backgroundLocation) {
        val label = if (perms.fineLocation) "Background Location (All the time)" else "Background Location (Grant GPS first)"
        add(MissingPermissionFix("bg_loc", label, critical = false, onFix = onRequestBackgroundLocation))
    }
    if (!perms.notifications) {
        add(MissingPermissionFix("notifications", "Notifications (Service & Alarm)", critical = true, onFix = onRequestNotifications))
    }
    if (!perms.camera) {
        add(MissingPermissionFix("camera", "Camera (SOS Strobe)", critical = true, onFix = onRequestCamera))
    }
    if (!perms.batteryOptimizationIgnored) {
        add(MissingPermissionFix("battery", "Unrestricted Battery Usage", critical = false, onFix = onOpenBattery))
    }
    if (!perms.drawOverApps) {
        add(MissingPermissionFix("overlay", "Display Over Lock Screen", critical = false, onFix = onOpenOverlay))
    }
    if (!perms.dndAccess) {
        add(MissingPermissionFix("dnd", "Do Not Disturb Siren Override", critical = false, onFix = onOpenDnd))
    }
}
