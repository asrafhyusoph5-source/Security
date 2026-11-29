package com.security.app.ui.log

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.data.model.EventType
import com.security.app.data.model.LocationPoint
import com.security.app.data.model.SecurityEvent
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.ProtectedGreen
import com.security.app.ui.theme.ProtectedGreenContainer
import com.security.app.ui.theme.PureWhite
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecurityBorder
import com.security.app.ui.theme.SecuritySurface
import com.security.app.ui.theme.SecuritySurfaceHigh
import com.security.app.ui.theme.WarningAmber
import com.security.app.ui.theme.WarningAmberContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityLogScreen(
    showBackButton: Boolean = false,
    onBack: (() -> Unit)? = null,
    viewModel: ActivityLogViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    Scaffold(
        containerColor = SecurityBlack,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = CrimsonPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Activity Timeline")
                    }
                },
                navigationIcon = {
                    if (showBackButton && onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("log_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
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
            when (val ui = state) {
                LogUiState.Loading -> {
                    ActivityLoadingSkeletons()
                }

                is LogUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                            border = BorderStroke(1.dp, CrimsonPrimary.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Default.Error,
                                    contentDescription = "Error",
                                    tint = CrimsonPrimary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = ui.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                is LogUiState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 600.dp)
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(ActivityFilter.entries) { filter ->
                                FilterChip(
                                    selected = ui.filter == filter,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.setFilter(filter)
                                    },
                                    label = { Text(filter.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CrimsonContainer,
                                        selectedLabelColor = PureWhite
                                    ),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("filter_${filter.name.lowercase()}")
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = ui.groupedEvents.isEmpty() && ui.recentLocations.isEmpty(),
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            EmptyActivityState(filter = ui.filter)
                        }

                        AnimatedVisibility(
                            visible = ui.groupedEvents.isNotEmpty() || ui.recentLocations.isNotEmpty(),
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (ui.recentLocations.isNotEmpty()) {
                                    item {
                                        Text(
                                            text = "Recent GPS Fixes (${ui.recentLocations.size})",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = PureWhite
                                        )
                                    }
                                    items(ui.recentLocations.take(6), key = { "loc_${it.id}" }) { loc ->
                                        LocationLogCard(loc)
                                    }
                                }

                                ui.groupedEvents.forEach { section ->
                                    item(key = "header_${section.dayLabel}") {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = section.dayLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    items(
                                        items = section.events,
                                        key = { "ev_${it.id}" }
                                    ) { event ->
                                        TimelineEventCard(event)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivityLoadingSkeletons() {
    val transition = rememberInfiniteTransition(label = "skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(5) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                border = BorderStroke(1.dp, SecurityBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(alpha)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(SecuritySurfaceHigh)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.45f)
                                .height(14.dp)
                                .clip(CircleShape)
                                .background(SecuritySurfaceHigh)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(SecuritySurfaceHigh)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyActivityState(filter: ActivityFilter) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(SecuritySurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = if (filter == ActivityFilter.ALL) "No activity recorded yet" else "No matching ${filter.label.lowercase()}",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "SMS triggers, remote web commands, failed PIN attempts, and GPS fixes stream here in real time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun TimelineEventCard(event: SecurityEvent) {
    val severity = ActivityLogViewModel.severityOf(event)
    val accent = when (severity) {
        EventSeverity.CRITICAL -> CrimsonPrimary
        EventSeverity.WARNING -> WarningAmber
        EventSeverity.SUCCESS -> ProtectedGreen
        EventSeverity.INFO -> PureWhite
    }
    val container = when (severity) {
        EventSeverity.CRITICAL -> CrimsonContainer
        EventSeverity.WARNING -> WarningAmberContainer
        EventSeverity.SUCCESS -> ProtectedGreenContainer
        EventSeverity.INFO -> SecuritySurfaceHigh
    }
    val icon = eventIcon(event.type)
    val timeText = event.timestamp?.toDate()?.let { formatTimestamp(it) } ?: "Syncing..."

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.dp, SecurityBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = event.type,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = accent.copy(alpha = 0.14f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = event.type,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = event.details,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PureWhite
                )
                if (!event.sender.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Source: ${event.sender}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LocationLogCard(loc: LocationPoint) {
    val timeText = loc.timestamp?.toDate()?.let { formatTimestamp(it) } ?: "Queued offline..."
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.dp, SecurityBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(ProtectedGreenContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = "GPS Fix",
                    tint = ProtectedGreen,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = String.format(Locale.US, "%.5f, %.5f", loc.lat, loc.lng),
                    style = MaterialTheme.typography.labelMedium,
                    color = PureWhite
                )
                Text(
                    text = "Acc ${loc.accuracy.toInt()}m • Batt ${loc.battery}% • ${loc.networkType}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun eventIcon(type: String): ImageVector = when (type) {
    EventType.EMERGENCY_ACTIVATED.value -> Icons.Default.Warning
    EventType.EMERGENCY_STOPPED.value -> Icons.Default.CheckCircle
    EventType.LOCATE_REQUESTED.value -> Icons.Default.MyLocation
    EventType.PIN_FAILED.value,
    EventType.PIN_LOCKOUT.value,
    EventType.SMS_IGNORED_UNAUTHORIZED.value -> Icons.Default.Lock
    EventType.REMOTE_COMMAND.value,
    EventType.FCM_COMMAND.value -> Icons.Default.Terminal
    EventType.TEST_ALERT.value -> Icons.Default.NotificationsActive
    EventType.SETTINGS_UPDATED.value -> Icons.Default.Settings
    EventType.DUPLICATES_CLEANED.value -> Icons.Default.CleaningServices
    else -> Icons.Default.CloudQueue
}

private fun formatTimestamp(date: Date): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(date)
