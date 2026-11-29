package com.security.app.ui.guide

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.security.app.ui.permissions.PermissionHelper
import com.security.app.ui.theme.CrimsonContainer
import com.security.app.ui.theme.CrimsonPrimary
import com.security.app.ui.theme.SecurityBlack
import com.security.app.ui.theme.SecuritySurface

private data class OemGuideItem(
    val id: String,
    val title: String,
    val tag: String,
    val steps: List<String>,
    val actionLabel: String?,
    val launchAction: ((Context) -> Unit)?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OemBatteryGuideScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val manufacturer = remember { Build.MANUFACTURER.lowercase() }
    val isTranssion = remember { PermissionHelper.isTranssionDevice() }

    val guides = remember {
        listOf(
            OemGuideItem(
                id = "transsion",
                title = "Tecno / Infinix / Itel (HiOS & XOS / Transsion)",
                tag = if (isTranssion) "YOUR DEVICE" else "OEM",
                steps = listOf(
                    "Open Phone Master → Toolbox / App Management → Auto-start management → Enable 'Security'.",
                    "Settings → Battery → Battery Optimization → All apps → Security → Select 'Don't optimize'.",
                    "Settings → App management → Security → Battery usage → Choose 'Unrestricted' / 'Allow background activity'.",
                    "Open Recents view, tap the down arrow / lock icon on Security so HiOS/XOS does not force-stop it when clearing RAM.",
                    "If SMS or Overlay switches are greyed out on Android 14+, tap App Info → ⋮ (top right) → 'Allow restricted settings'."
                ),
                actionLabel = "Open Autostart / App Info",
                launchAction = { ctx ->
                    PermissionHelper.openTranssionAutostartOrAppSettings(ctx)
                }
            ),
            OemGuideItem(
                id = "android13_15",
                title = "Android 13, 14 & 15 Restrictions + Doze",
                tag = "SYSTEM",
                steps = listOf(
                    "Restricted Settings (Android 13–15): If sideloaded, open App Info → ⋮ (top right) → 'Allow restricted settings' so SMS & Notification permissions remain active.",
                    "Doze & App Standby: Set Battery usage to 'Unrestricted' so background SMS triggers and location fixes are never deferred.",
                    "Full-Screen Intent (Android 14+): Ensure 'Display over other apps' and 'Notifications' are enabled so EmergencyLockActivity wakes over the lock screen.",
                    "Background Location: Set Location permission to 'Allow all the time'."
                ),
                actionLabel = "Open App Info Settings",
                launchAction = { ctx ->
                    PermissionHelper.launchSafely(ctx, PermissionHelper.appDetailsSettingsIntent(ctx))
                }
            ),
            OemGuideItem(
                id = "xiaomi",
                title = "Xiaomi / Redmi / POCO (MIUI & HyperOS)",
                tag = if (manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco")) "YOUR DEVICE" else "OEM",
                steps = listOf(
                    "Open Security app → Permissions → Autostart → Enable 'Security'.",
                    "Settings → Apps → Manage apps → Security → Battery saver → Select 'No restrictions'.",
                    "In Recents overview, long-press Security card and tap the Lock icon so MIUI doesn't swipe-kill the service.",
                    "Settings → Apps → Manage apps → Security → Other permissions → Enable 'Display pop-up windows while running in the background' and 'Show on Lock screen'."
                ),
                actionLabel = "Open Battery Exemption",
                launchAction = { ctx ->
                    PermissionHelper.launchSafely(ctx, PermissionHelper.batteryOptimizationIntent(ctx))
                }
            ),
            OemGuideItem(
                id = "samsung",
                title = "Samsung Galaxy (One UI)",
                tag = if (manufacturer.contains("samsung")) "YOUR DEVICE" else "OEM",
                steps = listOf(
                    "Settings → Battery → Background usage limits → Tap 'Never auto sleeping apps' → Add 'Security'.",
                    "Settings → Apps → Security → Battery → Choose 'Unrestricted'.",
                    "Settings → Battery → More battery settings → Turn OFF 'Adaptive battery' if aggressive killing occurs.",
                    "Ensure 'Appear on top' is enabled under Special Access."
                ),
                actionLabel = "Open Overlay / App Settings",
                launchAction = { ctx ->
                    PermissionHelper.launchSafely(ctx, PermissionHelper.overlayPermissionIntent(ctx))
                }
            ),
            OemGuideItem(
                id = "oppo",
                title = "Oppo / Realme / OnePlus (ColorOS & OxygenOS)",
                tag = if (manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus")) "YOUR DEVICE" else "OEM",
                steps = listOf(
                    "Settings → Apps → App management → Security → Battery usage → Enable 'Allow background activity' and 'Allow auto-launch'.",
                    "Settings → Battery → More settings → Sleep standby optimization → Disable or exclude Security.",
                    "In Recents view, tap the 3 dots on Security → Lock app in memory.",
                    "Enable 'Display over other apps' in App Info."
                ),
                actionLabel = "Open App Settings",
                launchAction = { ctx ->
                    PermissionHelper.launchSafely(
                        ctx,
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    )
                }
            )
        )
    }

    var expandedId by remember {
        mutableStateOf(
            guides.firstOrNull { it.tag == "YOUR DEVICE" }?.id ?: "transsion"
        )
    }

    Scaffold(
        containerColor = SecurityBlack,
        topBar = {
            TopAppBar(
                title = { Text("OEM & Autostart Guide") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("guide_back_button")) {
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = CrimsonContainer.copy(alpha = 0.55f)),
                        border = BorderStroke(1.dp, CrimsonPrimary.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = CrimsonPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Detected: ${Build.MANUFACTURER.uppercase()} ${Build.MODEL} (API ${Build.VERSION.SDK_INT})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Aggressive OEM task killers can pause background SMS receivers and GPS services. Follow the checklist for your device below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                items(guides, key = { it.id }) { guide ->
                    val expanded = expandedId == guide.id
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = SecuritySurface),
                        border = BorderStroke(
                            1.dp,
                            if (expanded) CrimsonPrimary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedId = if (expanded) "" else guide.id }
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = CrimsonPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = guide.title,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = CrimsonContainer,
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Text(
                                            text = guide.tag,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (expanded) "Collapse" else "Expand"
                                    )
                                }
                            }

                            AnimatedVisibility(visible = expanded) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    guide.steps.forEachIndexed { idx, step ->
                                        Text(
                                            text = "${idx + 1}. $step",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (guide.actionLabel != null && guide.launchAction != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        FilledTonalButton(
                                            onClick = { guide.launchAction.invoke(context) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(guide.actionLabel)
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
}
