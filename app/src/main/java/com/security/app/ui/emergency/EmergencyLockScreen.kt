package com.security.app.ui.emergency

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.security.app.ui.theme.CrimsonBright
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonDeep
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.PureWhite
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurface

@Composable
fun EmergencyLockScreen(
    onDisarmed: () -> Unit,
    viewModel: EmergencyViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var showForgotPinDialog by remember { mutableStateOf(false) }

    // Prevent hardware/gesture back from dismissing the theft lock screen without PIN
    BackHandler(enabled = true) { }

    LaunchedEffect(state.isDisarmed) {
        if (state.isDisarmed) {
            onDisarmed()
        }
    }

    LaunchedEffect(state.errorText) {
        if (!state.errorText.isNullOrBlank()) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "emergency_pulse")
    val borderColor by pulseTransition.animateColor(
        initialValue = CrimsonPrimary,
        targetValue = CrimsonDeep,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_border"
    )
    val glowAlpha by pulseTransition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.36f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_glow"
    )

    Scaffold(containerColor = SecurityBlack) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            CrimsonPrimary.copy(alpha = glowAlpha),
                            SecurityBlack,
                            CrimsonDeep.copy(alpha = glowAlpha * 0.8f)
                        )
                    )
                )
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Warning Banner
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = CrimsonContainer.copy(alpha = 0.85f)),
                    border = BorderStroke(2.dp, borderColor),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Emergency Warning",
                            tint = CrimsonBright,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "THIS PHONE HAS BEEN REPORTED STOLEN.",
                            style = MaterialTheme.typography.headlineMedium,
                            color = PureWhite,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "The owner is tracking this device. Please return it.",
                            style = MaterialTheme.typography.titleMedium,
                            color = CrimsonBright,
                            textAlign = TextAlign.Center
                        )
                        if (state.lockScreenMessage.isNotBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = SecurityBlack.copy(alpha = 0.72f),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = state.lockScreenMessage,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = PureWhite,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }

                // Active Deterrence Telemetry Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    StatusPill(
                        icon = Icons.Default.GpsFixed,
                        label = "GPS Live",
                        active = true
                    )
                    StatusPill(
                        icon = Icons.Default.NotificationsActive,
                        label = "Siren",
                        active = state.isSirenActive
                    )
                    StatusPill(
                        icon = Icons.Default.FlashlightOn,
                        label = "SOS Strobe",
                        active = state.isStrobeActive
                    )
                }

                // PIN Entry Display & Error / Lockout
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (state.lockoutSecondsRemaining > 0L) {
                            "LOCKED OUT (${state.lockoutSecondsRemaining}s)"
                        } else {
                            "ENTER OWNER PIN TO SILENCE & DISARM"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.lockoutSecondsRemaining > 0L) CrimsonBright else PureWhite.copy(alpha = 0.85f)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(28.dp)
                    ) {
                        val dots = state.enteredPin.length.coerceAtLeast(4)
                        repeat(dots) { index ->
                            val filled = index < state.enteredPin.length
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(if (filled) CrimsonPrimary else PureWhite.copy(alpha = 0.25f))
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = state.errorText ?: " ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrimsonBright,
                        textAlign = TextAlign.Center
                    )
                }

                // Numeric PIN Keypad
                val keypadDisabled = state.lockoutSecondsRemaining > 0L
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val rows = listOf(
                        listOf('1', '2', '3'),
                        listOf('4', '5', '6'),
                        listOf('7', '8', '9')
                    )
                    rows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { digit ->
                                KeypadDigitButton(
                                    label = digit.toString(),
                                    enabled = !keypadDisabled,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.appendDigit(digit)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("pin_key_$digit")
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.backspace()
                            },
                            enabled = !keypadDisabled && state.enteredPin.isNotEmpty(),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .testTag("pin_key_backspace")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                        }

                        KeypadDigitButton(
                            label = "0",
                            enabled = !keypadDisabled,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.appendDigit('0')
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pin_key_0")
                        )

                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.submitPin()
                            },
                            enabled = !keypadDisabled && state.enteredPin.length >= 4,
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .weight(1f)
                                .height(60.dp)
                                .testTag("pin_key_submit")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Disarm")
                        }
                    }

                    TextButton(
                        onClick = {
                            viewModel.clearResetError()
                            showForgotPinDialog = true
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = "Forgot PIN? Reset with account password",
                            color = PureWhite.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }

    if (showForgotPinDialog) {
        var password by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { if (!state.isResettingPin) showForgotPinDialog = false },
            title = { Text("Forgot PIN / Reset PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Owner Account Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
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
                    if (!state.resetPinError.isNullOrBlank()) {
                        Text(
                            text = state.resetPinError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrimsonBright
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetPinAndDisarmWithPassword(password, newPin, confirmPin) {
                            showForgotPinDialog = false
                        }
                    },
                    enabled = !state.isResettingPin,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonPrimary)
                ) { Text(if (state.isResettingPin) "Verifying..." else "Verify & Reset PIN") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showForgotPinDialog = false },
                    enabled = !state.isResettingPin
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun KeypadDigitButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = SecuritySurface,
            contentColor = PureWhite
        ),
        modifier = modifier.height(60.dp)
    ) {
        Text(
            text = label,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StatusPill(
    icon: ImageVector,
    label: String,
    active: Boolean
) {
    Surface(
        color = if (active) CrimsonContainer else SecuritySurface,
        shape = CircleShape,
        border = BorderStroke(
            1.dp,
            if (active) CrimsonPrimary else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) CrimsonBright else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) PureWhite else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
