package com.security.app.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecurityBorder
import com.security.app.ui.theme.SecuritySurface

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    showBackButton: Boolean = false,
    onBack: (() -> Unit)? = null,
    onOpenCommands: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    onOpenPrivacy: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showChangePinDialog by remember { mutableStateOf(false) }
    var showForgotPinDialog by remember { mutableStateOf(false) }
    var showRemoveDuplicatesDialog by remember { mutableStateOf(false) }
    var showDeleteDeviceDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    var ownerPhoneDraft by remember(state.settings.ownerPhone) {
        mutableStateOf(state.settings.ownerPhone)
    }
    var trustedDraft by remember(state.settings.trustedNumbers) {
        mutableStateOf(state.settings.trustedNumbers)
    }
    var trustedInput by remember { mutableStateOf("") }
    var lockMsgDraft by remember(state.settings.lockScreenMessage) {
        mutableStateOf(state.settings.lockScreenMessage)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshDuplicateCount()
    }

    LaunchedEffect(state.statusMessage, state.errorMessage) {
        val msg = state.statusMessage ?: state.errorMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    Scaffold(
        containerColor = SecurityBlack,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            tint = CrimsonPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Settings")
                    }
                },
                navigationIcon = {
                    if (showBackButton && onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Commands Link Card (Settings -> Commands)
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, CrimsonPrimary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenCommands)
                            .testTag("settings_open_commands_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Terminal,
                                contentDescription = null,
                                tint = CrimsonPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Commands & Response Sliders", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Edit SMS triggers, custom profiles, GPS interval, siren volume & strobe",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Open Commands"
                            )
                        }
                    }
                }

                // Emergency Features
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Emergency Response Modules", style = MaterialTheme.typography.titleMedium)

                            SettingsSwitchRow(
                                title = "SOS Flashlight Strobe",
                                subtitle = "Strobe ... --- ... using rear camera flash",
                                checked = state.settings.flashlightEnabled,
                                onCheckedChange = viewModel::toggleFlashlight
                            )
                            HorizontalDivider(color = SecurityBorder)
                            SettingsSwitchRow(
                                title = "Max-Volume Alarm Siren",
                                subtitle = "Overrides silent mode & enforces siren volume",
                                checked = state.settings.alarmEnabled,
                                onCheckedChange = viewModel::toggleAlarm
                            )
                            HorizontalDivider(color = SecurityBorder)
                            SettingsSwitchRow(
                                title = "Offline SMS Location Fallback",
                                subtitle = "Send GPS coordinates by SMS when offline",
                                checked = state.settings.smsFallbackEnabled,
                                onCheckedChange = viewModel::toggleSmsFallback
                            )
                            HorizontalDivider(color = SecurityBorder)
                            SettingsSwitchRow(
                                title = "Allow Trusted Numbers Without PIN",
                                subtitle = "Accept commands from trusted senders without PIN",
                                checked = state.settings.allowTrustedWithoutPin,
                                onCheckedChange = viewModel::toggleTrustedWithoutPin
                            )
                        }
                    }
                }

                // Tracking Interval Quick Chips
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Quick GPS Interval", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Automatically slows to 60s when battery drops below 15%. Fine-tune (5s–120s) in Commands.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(10, 30, 60).forEach { secs ->
                                    FilterChip(
                                        selected = state.settings.trackingIntervalSeconds == secs,
                                        onClick = { viewModel.setTrackingInterval(secs) },
                                        label = { Text("${secs}s") },
                                        modifier = Modifier.height(48.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Trusted Contacts & Lock Message
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Owner & Trusted Numbers", style = MaterialTheme.typography.titleMedium)

                            OutlinedTextField(
                                value = ownerPhoneDraft,
                                onValueChange = { ownerPhoneDraft = it },
                                label = { Text("Owner Emergency Phone") },
                                leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = trustedInput,
                                    onValueChange = { trustedInput = it },
                                    label = { Text("Add trusted number") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                FilledTonalIconButton(
                                    onClick = {
                                        val cleaned = trustedInput.trim()
                                        if (cleaned.filter { it.isDigit() }.length >= 4) {
                                            trustedDraft = (trustedDraft + cleaned).distinct()
                                            trustedInput = ""
                                        }
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Add trusted number")
                                }
                            }

                            if (trustedDraft.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    trustedDraft.forEach { num ->
                                        InputChip(
                                            selected = true,
                                            onClick = { trustedDraft = trustedDraft - num },
                                            label = { Text(num) },
                                            trailingIcon = {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "Remove $num",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = { viewModel.saveContacts(ownerPhoneDraft, trustedDraft) },
                                enabled = !state.isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_save_contacts_button")
                            ) {
                                Text("Save Trusted Contacts")
                            }

                            HorizontalDivider(color = SecurityBorder)

                            OutlinedTextField(
                                value = lockMsgDraft,
                                onValueChange = { lockMsgDraft = it },
                                label = { Text("Custom Lock-Screen Return Message") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(
                                onClick = { viewModel.updateLockMessage(lockMsgDraft) },
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Update Lock Message")
                            }
                        }
                    }
                }

                // Security PIN & Guides
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(1.dp, SecurityBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Security & Documentation", style = MaterialTheme.typography.titleMedium)

                            FilledTonalButton(
                                onClick = { showChangePinDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_change_pin_button")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Change Local Security PIN")
                            }

                            OutlinedButton(
                                onClick = { showForgotPinDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_forgot_pin_button")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Forgot PIN / Reset PIN")
                            }

                            OutlinedButton(
                                onClick = onOpenBatteryGuide,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.Default.PowerSettingsNew, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("OEM Autostart & Battery Guide")
                            }

                            OutlinedButton(
                                onClick = onOpenPrivacy,
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.Default.Policy, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Privacy & Anti-Abuse Policy")
                            }
                        }
                    }
                }

                // Device Identity, Duplicates & Danger Zone
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = CrimsonContainer.copy(alpha = 0.42f)),
                        border = BorderStroke(1.dp, CrimsonPrimary.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Device & Account Control", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Stable Device ID: ${state.settings.deviceId.ifBlank { "Pending" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            val dupCount = state.duplicateDevicesCount
                            FilledTonalButton(
                                onClick = { showRemoveDuplicatesDialog = true },
                                enabled = !state.isBusy,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_remove_duplicates_button")
                            ) {
                                Icon(Icons.Default.CleaningServices, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    when {
                                        dupCount == null -> "Remove Duplicates"
                                        dupCount > 0 -> "Remove Duplicates ($dupCount found)"
                                        else -> "Remove Duplicates (0 found)"
                                    }
                                )
                            }

                            OutlinedButton(
                                onClick = viewModel::signOut,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sign Out")
                            }

                            OutlinedButton(
                                onClick = { showDeleteDeviceDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_delete_device_button")
                            ) {
                                Text("Unregister & Delete This Device", color = CrimsonPrimary)
                            }

                            Button(
                                onClick = { showDeleteAccountDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_delete_account_button")
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Delete Account & Wipe All Cloud Data")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onDismiss = { showChangePinDialog = false },
            onForgotPin = {
                showChangePinDialog = false
                showForgotPinDialog = true
            },
            onConfirm = { oldPin, newPin, confirmPin ->
                viewModel.changePin(oldPin, newPin, confirmPin)
                showChangePinDialog = false
            }
        )
    }

    if (showForgotPinDialog) {
        ForgotPinResetDialog(
            accountEmail = state.currentEmail,
            isBusy = state.isBusy,
            onDismiss = { showForgotPinDialog = false },
            onConfirm = { password, newPin, confirmPin ->
                viewModel.resetPinWithAccountPassword(
                    accountPassword = password,
                    newPin = newPin,
                    confirmNewPin = confirmPin,
                    onSuccessDismiss = { showForgotPinDialog = false }
                )
            }
        )
    }

    if (showRemoveDuplicatesDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveDuplicatesDialog = false },
            title = { Text("Remove Duplicate Devices?") },
            text = {
                Text("Keeps only this phone's deterministic device record (${state.settings.deviceId}) and deletes older duplicate device entries under your account.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveDuplicatesDialog = false
                        viewModel.removeDuplicateDevices()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Remove Duplicates") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveDuplicatesDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDeviceDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDeviceDialog = false },
            title = { Text("Delete Device Registration?") },
            text = {
                Text("This removes this device, its GPS history, and its event logs from Firestore and disables SMS protection on this phone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDeviceDialog = false
                        viewModel.deleteDevice()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Delete Device") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDeviceDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete Account Permanently?") },
            text = {
                Text("All registered devices, GPS locations, event logs, your user profile in Firestore, and your Firebase Auth account will be permanently deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        viewModel.deleteAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text("Delete Everything") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ChangePinDialog(
    onDismiss: () -> Unit,
    onForgotPin: () -> Unit,
    onConfirm: (String, String, String) -> Unit
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Security PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) currentPin = it },
                    label = { Text("Current PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it },
                    label = { Text("New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it },
                    label = { Text("Confirm New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
                TextButton(onClick = onForgotPin) {
                    Text("Forgot PIN? Reset with account password")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentPin, newPin, confirmPin) },
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
            ) { Text("Save PIN") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ForgotPinResetDialog(
    accountEmail: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit
) {
    var accountPassword by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Forgot PIN / Reset PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (accountEmail.isNotBlank()) {
                        "Verify password for $accountEmail to set a new PIN. All other settings stay unchanged."
                    } else {
                        "Verify your signed-in account password to set a new PIN. All other settings stay unchanged."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = accountPassword,
                    onValueChange = { accountPassword = it },
                    label = { Text("Account Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.testTag("forgot_pin_password_input")
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) newPin = it },
                    label = { Text("New PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.testTag("forgot_pin_new_pin_input")
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it },
                    label = { Text("Confirm New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.testTag("forgot_pin_confirm_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(accountPassword, newPin, confirmPin) },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                modifier = Modifier.testTag("forgot_pin_confirm_button")
            ) { Text(if (isBusy) "Verifying..." else "Verify & Reset PIN") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Cancel") }
        }
    )
}
