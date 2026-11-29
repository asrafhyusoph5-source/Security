package com.security.app.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.security.app.R
import com.security.app.ui.permissions.PermissionChecklist
import com.security.app.ui.permissions.PermissionHelper
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.ProtectedGreen
import com.security.app.ui.theme.ProtectedGreenContainer
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurfaceElevated
import kotlinx.coroutines.launch

private data class OnboardingSlide(
    val title: String,
    val subtitle: String,
    val badge: String,
    val drawableRes: Int
)

private data class PermissionStep(
    val id: String,
    val title: String,
    val rationale: String,
    val icon: ImageVector,
    val isGranted: Boolean,
    val isRequired: Boolean,
    val enabled: Boolean = true,
    val onGrant: () -> Unit
)

@Composable
fun OnboardingScreen(
    permissions: PermissionChecklist,
    onRefreshPermissions: () -> Unit,
    onCompleteOnboarding: () -> Unit
) {
    var showPermissionWizard by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onRefreshPermissions()
    }

    Scaffold(
        containerColor = SecurityBlack
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (!showPermissionWizard) {
                OnboardingSlidesContent(
                    onProceedToPermissions = { showPermissionWizard = true }
                )
            } else {
                PermissionWizardContent(
                    permissions = permissions,
                    onRefreshPermissions = onRefreshPermissions,
                    onBackToSlides = { showPermissionWizard = false },
                    onFinish = onCompleteOnboarding
                )
            }
        }
    }
}

@Composable
private fun OnboardingSlidesContent(
    onProceedToPermissions: () -> Unit
) {
    val slides = remember {
        listOf(
            OnboardingSlide(
                title = "Instant SMS Emergency Trigger",
                subtitle = "Send STOLEN <PIN>, STOP <PIN>, or LOCATE <PIN> from any trusted phone—even when the stolen device has no internet.",
                badge = "STEP 01 • SMS COMMANDS",
                drawableRes = R.drawable.img_onboarding_sms
            ),
            OnboardingSlide(
                title = "Precision GPS & Offline Fallback",
                subtitle = "Streams high-accuracy GPS fixes to your Firebase dashboard every 10 seconds, auto-throttles below 15% battery, and replies by SMS if offline.",
                badge = "STEP 02 • LIVE TELEMETRY",
                drawableRes = R.drawable.img_onboarding_tracking
            ),
            OnboardingSlide(
                title = "Max-Volume Siren & SOS Strobe",
                subtitle = "Overrides silent mode, locks the alarm volume at max, strobes an SOS flashlight pattern, and displays a PIN-protected lock screen.",
                badge = "STEP 03 • DETERRENCE",
                drawableRes = R.drawable.img_onboarding_alarm
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Security emblem",
                    tint = CrimsonPrimary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "SECURITY",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold
                )
            }
            TextButton(
                onClick = onProceedToPermissions,
                modifier = Modifier.testTag("skip_slides_button")
            ) {
                Text("Skip to Setup")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f)
        ) { page ->
            val slide = slides[page]
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Card(
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(id = slide.drawableRes),
                            contentDescription = slide.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            SecurityBlack.copy(alpha = 0.05f),
                                            SecurityBlack.copy(alpha = 0.72f)
                                        )
                                    )
                                )
                        )
                        Surface(
                            color = CrimsonContainer.copy(alpha = 0.92f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(14.dp)
                        ) {
                            Text(
                                text = slide.badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                Text(
                    text = slide.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = slide.subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Pager indicator dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 20.dp)
        ) {
            repeat(slides.size) { idx ->
                val active = pagerState.currentPage == idx
                Box(
                    modifier = Modifier
                        .height(8.dp)
                        .width(if (active) 28.dp else 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) CrimsonPrimary else MaterialTheme.colorScheme.outline
                        )
                )
            }
        }

        val isLast = pagerState.currentPage == slides.lastIndex
        Button(
            onClick = {
                if (isLast) {
                    onProceedToPermissions()
                } else {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("onboarding_next_button"),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
        ) {
            Text(
                text = if (isLast) "Configure Permissions" else "Continue",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PermissionWizardContent(
    permissions: PermissionChecklist,
    onRefreshPermissions: () -> Unit,
    onBackToSlides: () -> Unit,
    onFinish: () -> Unit
) {
    val context = LocalContext.current

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshPermissions() }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshPermissions() }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onRefreshPermissions() }

    val steps = remember(permissions) {
        listOf(
            PermissionStep(
                id = "sms",
                title = "SMS Receive & Send",
                rationale = "Detects incoming STOLEN/STOP/LOCATE commands and sends confirmation or offline GPS replies.",
                icon = Icons.Default.Sms,
                isGranted = permissions.smsReceive && permissions.smsSend,
                isRequired = true,
                onGrant = {
                    runCatching {
                        smsLauncher.launch(
                            arrayOf(
                                Manifest.permission.RECEIVE_SMS,
                                Manifest.permission.SEND_SMS
                            )
                        )
                    }
                }
            ),
            PermissionStep(
                id = "fine_loc",
                title = "Precise Location",
                rationale = "Captures high-accuracy GPS coordinates when emergency or locate mode is triggered.",
                icon = Icons.Default.MyLocation,
                isGranted = permissions.fineLocation,
                isRequired = true,
                onGrant = {
                    runCatching {
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                }
            ),
            PermissionStep(
                id = "bg_loc",
                title = "Background Location (All the time)",
                rationale = if (permissions.fineLocation) {
                    "Keeps transmitting GPS coordinates even when the screen is off or the app is closed."
                } else {
                    "Grant Precise Location first, then enable Background Location ('Allow all the time')."
                },
                icon = Icons.Default.LocationOn,
                isGranted = permissions.backgroundLocation,
                isRequired = false,
                enabled = permissions.fineLocation,
                onGrant = {
                    // Never request ACCESS_BACKGROUND_LOCATION before ACCESS_FINE_LOCATION is granted
                    if (permissions.fineLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        runCatching {
                            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    }
                }
            ),
            PermissionStep(
                id = "notifications",
                title = "Notifications & Full-Screen Alerts",
                rationale = "Displays the transparent 'Protection active' badge and launches the emergency lock screen.",
                icon = Icons.Default.NotificationsActive,
                isGranted = permissions.notifications,
                isRequired = true,
                onGrant = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }
            ),
            PermissionStep(
                id = "camera",
                title = "Camera (SOS Flashlight Strobe)",
                rationale = "Controls the rear camera flash hardware to strobe an SOS pattern during theft emergencies.",
                icon = Icons.Default.FlashlightOn,
                isGranted = permissions.camera,
                isRequired = false,
                onGrant = {
                    runCatching {
                        cameraLauncher.launch(Manifest.permission.CAMERA)
                    }
                }
            ),
            PermissionStep(
                id = "battery",
                title = "Unrestricted Battery (Doze Exemption)",
                rationale = "Prevents Android Doze mode from killing emergency GPS tracking and SMS processing.",
                icon = Icons.Default.BatteryChargingFull,
                isGranted = permissions.batteryOptimizationIgnored,
                isRequired = false,
                onGrant = {
                    runCatching {
                        settingsLauncher.launch(PermissionHelper.batteryOptimizationIntent(context))
                    }.onFailure {
                        runCatching {
                            settingsLauncher.launch(PermissionHelper.appDetailsSettingsIntent(context))
                        }
                    }
                }
            ),
            PermissionStep(
                id = "overlay",
                title = "Display Over Other Apps",
                rationale = "Allows the emergency PIN lock screen to appear over other apps on Android 10–15.",
                icon = Icons.Default.Layers,
                isGranted = permissions.drawOverApps,
                isRequired = false,
                onGrant = {
                    runCatching {
                        settingsLauncher.launch(PermissionHelper.overlayPermissionIntent(context))
                    }
                }
            ),
            PermissionStep(
                id = "dnd",
                title = "Do-Not-Disturb Override Access",
                rationale = "Ensures the emergency siren can ring at maximum volume even if Do-Not-Disturb is active.",
                icon = Icons.Default.DoNotDisturbOff,
                isGranted = permissions.dndAccess,
                isRequired = false,
                onGrant = {
                    runCatching {
                        settingsLauncher.launch(PermissionHelper.dndAccessIntent())
                    }
                }
            )
        )
    }

    val nextPendingStep = steps.firstOrNull { !it.isGranted && it.enabled }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Permission Checklist",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${permissions.coreGrantedCount} of ${permissions.totalSteps} protections enabled",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (permissions.allRecommendedGranted) ProtectedGreen else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onBackToSlides) {
                Text("Slides")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { permissions.coreGrantedCount.toFloat() / permissions.totalSteps.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            color = if (permissions.allRecommendedGranted) ProtectedGreen else CrimsonPrimary,
            trackColor = SecuritySurfaceElevated
        )

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            itemsIndexed(steps, key = { _, item -> item.id }) { index, step ->
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = if (step.isGranted) ProtectedGreenContainer.copy(alpha = 0.45f) else SecuritySurfaceElevated
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (step.isGranted) ProtectedGreen.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(
                                    if (step.isGranted) ProtectedGreen.copy(alpha = 0.16f)
                                    else CrimsonContainer
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = step.icon,
                                contentDescription = step.title,
                                tint = if (step.isGranted) ProtectedGreen else CrimsonPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${index + 1}. ${step.title}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = step.rationale,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        if (step.isGranted) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "${step.title} granted",
                                tint = ProtectedGreen,
                                modifier = Modifier.size(28.dp)
                            )
                        } else {
                            FilledTonalButton(
                                onClick = step.onGrant,
                                enabled = step.enabled,
                                modifier = Modifier.testTag("grant_${step.id}_button")
                            ) {
                                Text(if (step.enabled) "Grant" else "Step 2 First")
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = nextPendingStep != null) {
            Column {
                OutlinedButton(
                    onClick = { nextPendingStep?.onGrant?.invoke() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("grant_next_permission_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Grant Next: ${nextPendingStep?.title.orEmpty()}")
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }

        Button(
            onClick = onFinish,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("finish_onboarding_button"),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (permissions.allCriticalGranted) ProtectedGreen else CrimsonPrimary,
                contentColor = if (permissions.allCriticalGranted) SecurityBlack else MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(
                text = if (permissions.allCriticalGranted) "Continue to Account Sign-In" else "Continue (Can Grant Later)",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
