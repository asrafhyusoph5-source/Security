package com.security.app.ui.commands

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.data.model.BuiltInCommandRole
import com.security.app.data.model.CommandConfig
import com.security.app.data.model.CommandProfile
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
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CommandsScreen(
    showBackButton: Boolean = false,
    onBack: (() -> Unit)? = null,
    viewModel: CommandsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    var editingProfile by remember { mutableStateOf<CommandProfile?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage, state.errorMessage) {
        val msg = state.statusMessage ?: state.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    val existingKeywords = remember(state.config.profiles) {
        state.config.profiles.map { it.keyword.uppercase() }.toSet()
    }
    val availablePresets = remember(existingKeywords) {
        CommandConfig.presetTemplates().filter { it.keyword.uppercase() !in existingKeywords }
    }

    Scaffold(
        containerColor = SecurityBlack,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = CrimsonPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Command Profiles")
                    }
                },
                navigationIcon = {
                    if (showBackButton && onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("commands_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showResetDialog = true },
                        modifier = Modifier.testTag("commands_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Reset commands to defaults"
                        )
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Mobile Data Constraint Note
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = WarningAmberContainer.copy(alpha = 0.45f)),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Android does not allow apps to switch mobile data on or off programmatically. 'Use mobile data/Wi-Fi' uses data when online and falls back to SMS when offline.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = PureWhite.copy(alpha = 0.9f)
                            )
                        }
                    }
                }

                // Header + Add Custom Button
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SMS Command Triggers",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "PIN is never synced to Firestore or shown in commands.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        FilledTonalButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                editingProfile = viewModel.createBlankCustomProfile()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("commands_add_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New")
                        }
                    }
                }

                // Preset Quick-Add Row
                if (availablePresets.isNotEmpty()) {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                            border = BorderStroke(1.dp, SecurityBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Quick-Add Presets",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    availablePresets.forEach { preset ->
                                        AssistChip(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                viewModel.addPreset(preset)
                                            },
                                            label = { Text("+ ${preset.keyword} <PIN>") },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = SecuritySurfaceHigh,
                                                labelColor = PureWhite
                                            ),
                                            modifier = Modifier.testTag("preset_${preset.keyword.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Command Profile Cards
                items(state.config.profiles, key = { it.id }) { profile ->
                    CommandProfileCard(
                        profile = profile,
                        onToggleEnabled = { enabled ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.toggleProfileEnabled(profile, enabled)
                        },
                        onEdit = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingProfile = profile
                        }
                    )
                }

                // Global Hardware & GPS Sliders
                item {
                    SlidersCard(
                        config = state.config,
                        onCommitSliders = { interval, volume, strobe ->
                            viewModel.updateSliders(interval, volume, strobe)
                        }
                    )
                }

                // Reset to Defaults Footer Action
                item {
                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("commands_reset_footer_button")
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reset Commands & Sliders to Defaults")
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    editingProfile?.let { profileToEdit ->
        CommandEditBottomSheet(
            initialProfile = profileToEdit,
            isNew = state.config.profiles.none { it.id == profileToEdit.id },
            validateKeyword = { keyword -> viewModel.validateKeyword(keyword, profileToEdit.id) },
            onDismiss = { editingProfile = null },
            onSave = { updated ->
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (viewModel.saveProfile(updated)) {
                    editingProfile = null
                }
            },
            onDelete = if (profileToEdit.role == BuiltInCommandRole.CUSTOM &&
                state.config.profiles.any { it.id == profileToEdit.id }
            ) {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.deleteProfile(profileToEdit.id)
                    editingProfile = null
                }
            } else {
                null
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset Command Profiles?") },
            text = {
                Text("This restores STOLEN, STOP, and LOCATE to default actions, removes custom commands, and resets GPS interval, siren volume, and strobe speed.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetDialog = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.resetToDefaults()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) {
                    Text("Reset Defaults")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommandProfileCard(
    profile: CommandProfile,
    onToggleEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit
) {
    val activeBadges = remember(profile) {
        buildList {
            if (profile.isDisarmCommand) add("Disarm")
            if (profile.siren) add("Siren")
            if (profile.flashlightSos) add("SOS Flash")
            if (profile.gpsTracking) add("GPS Track")
            if (profile.lockScreenMessage) add("Lock Screen")
            if (profile.smsLocationReply) add("SMS Reply")
            if (profile.useDataIfAvailable) add("Data/Wi-Fi")
            if (profile.notifyOwnerDashboard) add("Dashboard")
        }
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(
            1.dp,
            if (profile.enabled) SecurityBorder else SecurityBorder.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("command_card_${profile.keyword.lowercase()}")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (profile.isDisarmCommand) ProtectedGreenContainer else CrimsonContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = "${profile.keyword} <PIN>",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (profile.isDisarmCommand) ProtectedGreen else PureWhite,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (profile.role != BuiltInCommandRole.CUSTOM) {
                        Surface(
                            color = SecuritySurfaceHigh,
                            shape = CircleShape
                        ) {
                            Text(
                                text = "CORE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("edit_command_${profile.keyword.lowercase()}")
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit ${profile.keyword}",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = profile.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.testTag("toggle_command_${profile.keyword.lowercase()}")
                    )
                }
            }

            if (profile.description.isNotBlank()) {
                Text(
                    text = profile.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                activeBadges.forEach { badge ->
                    Surface(
                        color = SecuritySurfaceHigh,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, SecurityBorder)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (profile.enabled) PureWhite else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlidersCard(
    config: CommandConfig,
    onCommitSliders: (gpsIntervalSeconds: Int?, sirenVolumePercent: Int?, strobeSpeedLevel: Int?) -> Unit
) {
    var gpsSlider by remember(config.gpsIntervalSeconds) {
        mutableFloatStateOf(config.gpsIntervalSeconds.toFloat())
    }
    var volumeSlider by remember(config.sirenVolumePercent) {
        mutableFloatStateOf(config.sirenVolumePercent.toFloat())
    }
    var strobeSlider by remember(config.strobeSpeedLevel) {
        mutableFloatStateOf(config.strobeSpeedLevel.toFloat())
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
        border = BorderStroke(1.dp, SecurityBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Response Tuning Sliders", style = MaterialTheme.typography.titleMedium)

            // GPS Interval (5s - 120s)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("GPS Interval", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "${gpsSlider.roundToInt()}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonPrimary
                    )
                }
                Slider(
                    value = gpsSlider,
                    onValueChange = { gpsSlider = it },
                    onValueChangeFinished = {
                        onCommitSliders(gpsSlider.roundToInt().coerceIn(5, 120), null, null)
                    },
                    valueRange = 5f..120f,
                    colors = SliderDefaults.colors(
                        thumbColor = CrimsonPrimary,
                        activeTrackColor = CrimsonPrimary
                    ),
                    modifier = Modifier.testTag("slider_gps_interval")
                )
            }

            HorizontalDivider(color = SecurityBorder)

            // Siren Volume (10% - 100%)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Siren Volume", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "${volumeSlider.roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonPrimary
                    )
                }
                Slider(
                    value = volumeSlider,
                    onValueChange = { volumeSlider = it },
                    onValueChangeFinished = {
                        onCommitSliders(null, volumeSlider.roundToInt().coerceIn(10, 100), null)
                    },
                    valueRange = 10f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = CrimsonPrimary,
                        activeTrackColor = CrimsonPrimary
                    ),
                    modifier = Modifier.testTag("slider_siren_volume")
                )
            }

            HorizontalDivider(color = SecurityBorder)

            // Strobe Speed (1 = Slow, 2 = Standard SOS, 3 = Rapid)
            Column {
                val speedLabel = when (strobeSlider.roundToInt()) {
                    1 -> "Slow"
                    3 -> "Rapid"
                    else -> "Standard SOS"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Flashlight Strobe Speed", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = speedLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = CrimsonPrimary
                    )
                }
                Slider(
                    value = strobeSlider,
                    onValueChange = { strobeSlider = it },
                    onValueChangeFinished = {
                        onCommitSliders(null, null, strobeSlider.roundToInt().coerceIn(1, 3))
                    },
                    valueRange = 1f..3f,
                    steps = 1,
                    colors = SliderDefaults.colors(
                        thumbColor = CrimsonPrimary,
                        activeTrackColor = CrimsonPrimary
                    ),
                    modifier = Modifier.testTag("slider_strobe_speed")
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommandEditBottomSheet(
    initialProfile: CommandProfile,
    isNew: Boolean,
    validateKeyword: (String) -> String?,
    onDismiss: () -> Unit,
    onSave: (CommandProfile) -> Unit,
    onDelete: (() -> Unit)?
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var keyword by remember(initialProfile) { mutableStateOf(initialProfile.keyword) }
    var description by remember(initialProfile) { mutableStateOf(initialProfile.description) }
    var enabled by remember(initialProfile) { mutableStateOf(initialProfile.enabled) }
    var siren by remember(initialProfile) { mutableStateOf(initialProfile.siren) }
    var flashlightSos by remember(initialProfile) { mutableStateOf(initialProfile.flashlightSos) }
    var gpsTracking by remember(initialProfile) { mutableStateOf(initialProfile.gpsTracking) }
    var lockScreenMessage by remember(initialProfile) { mutableStateOf(initialProfile.lockScreenMessage) }
    var smsLocationReply by remember(initialProfile) { mutableStateOf(initialProfile.smsLocationReply) }
    var useDataIfAvailable by remember(initialProfile) { mutableStateOf(initialProfile.useDataIfAvailable) }
    var notifyOwnerDashboard by remember(initialProfile) { mutableStateOf(initialProfile.notifyOwnerDashboard) }

    val keywordError = remember(keyword) { validateKeyword(keyword) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SecuritySurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isNew) "New Command Profile" else "Edit ${initialProfile.keyword}",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it.uppercase().replace(" ", "") },
                label = { Text("Trigger Keyword (e.g. ALARM, SILENT)") },
                supportingText = {
                    Text(keywordError ?: "Case-insensitive SMS prefix followed by <PIN>")
                },
                isError = keywordError != null,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sheet_keyword_input")
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Short note (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            ActionToggleRow(
                icon = Icons.Default.Terminal,
                title = "Command Enabled",
                subtitle = "Respond to incoming SMS matching this keyword",
                checked = enabled,
                onCheckedChange = { enabled = it }
            )

            if (!initialProfile.isDisarmCommand) {
                HorizontalDivider(color = SecurityBorder)
                Text(
                    text = "Triggered Actions",
                    style = MaterialTheme.typography.titleMedium
                )
                ActionToggleRow(
                    icon = Icons.Default.VolumeUp,
                    title = "Siren",
                    subtitle = "Sound loud alarm over STREAM_ALARM",
                    checked = siren,
                    onCheckedChange = { siren = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.FlashlightOn,
                    title = "Flashlight SOS",
                    subtitle = "Strobe rear flash LED (... --- ...)",
                    checked = flashlightSos,
                    onCheckedChange = { flashlightSos = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.GpsFixed,
                    title = "GPS Tracking",
                    subtitle = "Stream continuous GPS/network location fixes",
                    checked = gpsTracking,
                    onCheckedChange = { gpsTracking = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.Lock,
                    title = "Lock-Screen Message",
                    subtitle = "Show stolen alert & PIN keypad over lock screen",
                    checked = lockScreenMessage,
                    onCheckedChange = { lockScreenMessage = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.Sms,
                    title = "SMS Location Reply",
                    subtitle = "Reply with Google Maps coordinates via SMS",
                    checked = smsLocationReply,
                    onCheckedChange = { smsLocationReply = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.CellTower,
                    title = "Use Mobile Data / Wi-Fi if Available",
                    subtitle = "Sync via data/Wi-Fi when online, else SMS fallback",
                    checked = useDataIfAvailable,
                    onCheckedChange = { useDataIfAvailable = it }
                )
                ActionToggleRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Notify Owner on Dashboard",
                    subtitle = "Write live status & audit event to Firestore",
                    checked = notifyOwnerDashboard,
                    onCheckedChange = { notifyOwnerDashboard = it }
                )
            } else {
                HorizontalDivider(color = SecurityBorder)
                ActionToggleRow(
                    icon = Icons.Default.NotificationsActive,
                    title = "Notify Owner on Dashboard",
                    subtitle = "Update device status to PROTECTED on disarm",
                    checked = notifyOwnerDashboard,
                    onCheckedChange = { notifyOwnerDashboard = it }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = {
                    onSave(
                        initialProfile.copy(
                            keyword = keyword.trim().uppercase(),
                            description = description.trim(),
                            enabled = enabled,
                            siren = siren,
                            flashlightSos = flashlightSos,
                            gpsTracking = gpsTracking,
                            lockScreenMessage = lockScreenMessage,
                            smsLocationReply = smsLocationReply,
                            useDataIfAvailable = useDataIfAvailable,
                            notifyOwnerDashboard = notifyOwnerDashboard
                        )
                    )
                },
                enabled = keywordError == null,
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sheet_save_command_button")
            ) {
                Text("Save Command Profile")
            }

            if (onDelete != null) {
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sheet_delete_command_button")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = CrimsonPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Delete Custom Command", color = CrimsonPrimary)
                }
            }
        }
    }
}

@Composable
private fun ActionToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) CrimsonPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
