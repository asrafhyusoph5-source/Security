package com.security.app.ui.privacy

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.ProtectedGreen
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurfaceElevated

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = SecurityBlack,
        topBar = {
            TopAppBar(
                title = { Text("Privacy & Anti-Abuse Policy") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("privacy_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                item {
                    PolicySectionCard(
                        icon = Icons.Default.VerifiedUser,
                        title = "1. Transparent & Non-Covert Guarantee",
                        body = "Security is strictly an owner-authorized anti-theft recovery tool. The app icon is always visible in your launcher, displays a persistent 'Protection active' notification whenever armed, and requires you to sign in directly on this physical device during registration. No covert mode or hidden surveillance exists."
                    )
                }
                item {
                    PolicySectionCard(
                        icon = Icons.Default.Policy,
                        title = "2. Exact Data Collected & Stored",
                        body = "• Account Info (users/{uid}): Your email, emergency phone number, and registration timestamp.\n• Device Telemetry (devices/{deviceId}): Device name/model, protection status, battery %, network type, trusted phone numbers, and FCM push token.\n• Location History (devices/{deviceId}/locations): Latitude, longitude, accuracy, speed, battery %, and timestamp—recorded ONLY when LOCATE or STOLEN emergency mode is triggered.\n• Audit Log (devices/{deviceId}/events): Command triggers, PIN failures, lockouts, and test alerts."
                    )
                }
                item {
                    PolicySectionCard(
                        icon = Icons.Default.Lock,
                        title = "3. Local-Only PIN Cryptography",
                        body = "Your security PIN is NEVER transmitted to or stored in Firestore. It is hashed with a unique 128-bit cryptographic salt using SHA-256 and stored inside hardware-backed AES-256-GCM EncryptedSharedPreferences on this device only. Five incorrect PIN attempts trigger a 10-minute lockout."
                    )
                }
                item {
                    PolicySectionCard(
                        icon = Icons.Default.NotificationsActive,
                        title = "4. Full User Control & Data Erasure",
                        body = "You can unregister your device or delete your entire account at any time in Settings. Deleting your account immediately removes your user profile, device document, all GPS location subcollections, all event logs from Firestore, and your local PIN vault."
                    )
                }
            }
        }
    }
}

@Composable
private fun PolicySectionCard(
    icon: ImageVector,
    title: String,
    body: String
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SecuritySurfaceElevated),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (title.startsWith("1.")) ProtectedGreen else CrimsonPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
