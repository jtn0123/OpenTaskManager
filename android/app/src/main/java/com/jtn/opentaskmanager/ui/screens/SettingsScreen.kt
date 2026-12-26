package com.jtn.opentaskmanager.ui.screens

import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.TlsPinning
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.remote.TunnelRuntimeStatus
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.OtmColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    connection: MacConnectionSettings,
    alerts: AlertSettings,
    wireGuard: WireGuardSettings,
    tunnelStatus: TunnelRuntimeStatus,
    theme: ThemeMode,
    prepareVpnIntent: () -> android.content.Intent?,
    onSaveAlerts: (AlertSettings) -> Unit,
    onImportWireGuard: (name: String, content: String) -> Unit,
    onToggleWireGuard: (Boolean) -> Unit,
    onRemoveWireGuard: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onDisconnect: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var confirmDisconnect by remember { mutableStateOf(false) }
    var confirmRemoveWireGuard by remember { mutableStateOf(false) }
    var cpuThresholdDraft by remember(alerts.cpuThresholdPercent) {
        mutableFloatStateOf(alerts.cpuThresholdPercent.toFloat())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onToggleWireGuard(true)
        }
    }

    val wireGuardFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                    } ?: "wireguard.conf"
                    val content = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    name to content
                }.getOrNull()
            }
            if (loaded != null && loaded.second.isNotBlank()) {
                onImportWireGuard(loaded.first, loaded.second)
            }
        }
    }

    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Computer,
                        tint = OtmColors.Cpu,
                        title = "Paired Mac",
                        trailing = {
                            SettingsStatusPill(
                                label = "Paired",
                                color = OtmColors.HealthOk,
                            )
                        },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = connection.hostName.ifBlank { connection.baseUrl },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = connection.baseUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (connection.certSha256.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Pinned TLS: ${TlsPinning.formatFingerprint(connection.certSha256).take(23)}…",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmDisconnect = true },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Disconnect This Phone")
                    }
                }
            }
        }

        item {
            val (tunnelLabel, tunnelColor) = when {
                !wireGuard.hasConfig -> "Not Set" to MaterialTheme.colorScheme.onSurfaceVariant
                tunnelStatus.isUp -> "Connected" to OtmColors.HealthOk
                !tunnelStatus.lastError.isNullOrBlank() -> "Error" to OtmColors.HealthProblem
                wireGuard.enabled -> "Standby" to OtmColors.HealthWarning
                else -> "Off" to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.VpnKey,
                        tint = OtmColors.Network,
                        title = "Remote Access (WireGuard)",
                        trailing = {
                            SettingsStatusPill(
                                label = tunnelLabel,
                                color = tunnelColor,
                            )
                        },
                    )
                    Text(
                        "Import a WireGuard .conf file from your router so OpenTaskManager can reach your Mac when away from home Wi-Fi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (wireGuard.hasConfig) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    wireGuard.configName.ifBlank { "WireGuard profile" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (tunnelStatus.isUp) {
                                        "Connected · ↑ ${OtmFormat.bytes(tunnelStatus.sentBytes)} ↓ ${OtmFormat.bytes(tunnelStatus.receivedBytes)}"
                                    } else {
                                        tunnelStatus.lastError ?: "Tunnel standby"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (!tunnelStatus.isUp && !tunnelStatus.lastError.isNullOrBlank()) {
                                        OtmColors.HealthProblem
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            Switch(
                                checked = wireGuard.enabled,
                                onCheckedChange = { wantOn ->
                                    if (wantOn) {
                                        val intent = prepareVpnIntent()
                                        if (intent != null) {
                                            vpnPermissionLauncher.launch(intent)
                                        } else {
                                            onToggleWireGuard(true)
                                        }
                                    } else {
                                        onToggleWireGuard(false)
                                    }
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { wireGuardFilePicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("Replace .conf") }
                            OutlinedButton(
                                onClick = { confirmRemoveWireGuard = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text("Remove") }
                        }
                    } else {
                        Button(
                            onClick = { wireGuardFilePicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Import WireGuard .conf") }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Notifications,
                        tint = OtmColors.Disk,
                        title = "Background Alerts",
                        trailing = {
                            SettingsStatusPill(
                                label = if (alerts.backgroundChecksEnabled) "${alerts.checkIntervalMinutes}m" else "Off",
                                color = if (alerts.backgroundChecksEnabled) OtmColors.Cpu else MaterialTheme.colorScheme.onSurfaceVariant,
                                showDot = alerts.backgroundChecksEnabled,
                            )
                        },
                    )
                    ToggleRow("Periodic background checks", alerts.backgroundChecksEnabled) { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        onSaveAlerts(alerts.copy(backgroundChecksEnabled = enabled))
                    }
                    if (alerts.backgroundChecksEnabled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 30, 60).forEach { minutes ->
                                FilterChip(
                                    selected = alerts.checkIntervalMinutes == minutes,
                                    onClick = { onSaveAlerts(alerts.copy(checkIntervalMinutes = minutes)) },
                                    label = { Text("${minutes}m") },
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        ToggleRow("High CPU alert (${cpuThresholdDraft.roundToInt()}%)", alerts.alertOnHighCpu) {
                            onSaveAlerts(alerts.copy(alertOnHighCpu = it))
                        }
                        if (alerts.alertOnHighCpu) {
                            Slider(
                                value = cpuThresholdDraft,
                                onValueChange = { cpuThresholdDraft = it },
                                onValueChangeFinished = {
                                    val committed = cpuThresholdDraft.roundToInt()
                                    if (committed != alerts.cpuThresholdPercent) {
                                        onSaveAlerts(alerts.copy(cpuThresholdPercent = committed))
                                    }
                                },
                                valueRange = 70f..98f,
                            )
                        }
                        ToggleRow("Memory pressure warning/critical", alerts.alertOnMemoryPressure) {
                            onSaveAlerts(alerts.copy(alertOnMemoryPressure = it))
                        }
                        ToggleRow("Thermal pressure serious/critical", alerts.alertOnThermalPressure) {
                            onSaveAlerts(alerts.copy(alertOnThermalPressure = it))
                        }
                        ToggleRow("Mac unreachable & recovery", alerts.alertOnOffline) {
                            onSaveAlerts(alerts.copy(alertOnOffline = it))
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Palette,
                        tint = OtmColors.Memory,
                        title = "Appearance",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = theme == mode,
                                onClick = { onSelectTheme(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = cardBorder,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Widgets,
                        tint = OtmColors.Gpu,
                        title = "Hub & Home-Screen Widget",
                    )
                    Text(
                        "Add the OpenTaskManager widget from your launcher's widget picker. " +
                            "Your com.jtn.hub launcher is also authorized to read the one-line Mac health status automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (confirmDisconnect) {
        val targetHost = connection.hostName.ifBlank { connection.baseUrl }
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Disconnect This Phone?") },
            text = {
                Text(
                    "This removes the paired connection to $targetHost, stops background health checks, " +
                        "and requires scanning the QR code again to reconnect.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisconnect = false
                        onDisconnect()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Disconnect") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmRemoveWireGuard) {
        val profileName = wireGuard.configName.ifBlank { "WireGuard profile" }
        AlertDialog(
            onDismissRequest = { confirmRemoveWireGuard = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Remove WireGuard Profile?") },
            text = {
                Text(
                    "This stops the active tunnel and deletes \"$profileName\" from encrypted storage on this phone.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRemoveWireGuard = false
                        onRemoveWireGuard()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveWireGuard = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    tint: Color,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun SettingsStatusPill(
    label: String,
    color: Color,
    showDot: Boolean = true,
) {
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.30f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
