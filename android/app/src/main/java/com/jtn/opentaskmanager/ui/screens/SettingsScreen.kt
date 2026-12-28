package com.jtn.opentaskmanager.ui.screens

import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.ui.theme.RecessedPlateBox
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
    val ink = OtmTheme.ink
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(2.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Computer,
                        tint = ink.cpu,
                        title = "Paired Mac",
                        trailing = {
                            SettingsStatusPill(
                                label = "Paired",
                                color = ink.healthOk,
                            )
                        },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = connection.hostName.ifBlank { connection.baseUrl },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = ink.ink,
                        )
                        Text(
                            text = connection.baseUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = ink.ink2,
                        )
                    }
                    if (connection.certSha256.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ink.insetTile)
                                .border(0.75.dp, ink.insetTileBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = "Pinned TLS: ${TlsPinning.formatFingerprint(connection.certSha256).take(23)}…",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = ink.ink2,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmDisconnect = true },
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.healthProblem),
                        border = BorderStroke(1.dp, ink.healthProblem.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Disconnect This Phone")
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Palette,
                        tint = ink.memory,
                        title = "Appearance",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            SettingsOptionTab(
                                label = mode.label,
                                selected = theme == mode,
                                accent = ink.lamp,
                                onClick = { onSelectTheme(mode) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        item {
            val (tunnelLabel, tunnelColor) = when {
                !wireGuard.hasConfig -> "Not Set" to ink.ink2
                tunnelStatus.isUp -> "Connected" to ink.healthOk
                !tunnelStatus.lastError.isNullOrBlank() -> "Error" to ink.healthProblem
                wireGuard.enabled -> "Standby" to ink.healthWarning
                else -> "Off" to ink.ink2
            }
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.VpnKey,
                        tint = ink.networkDown,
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
                        color = ink.ink2,
                    )
                    if (wireGuard.hasConfig) {
                        GlassRule()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            ) {
                                Text(
                                    wireGuard.configName.ifBlank { "WireGuard profile" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = ink.ink,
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
                                        ink.healthProblem
                                    } else {
                                        ink.ink2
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
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, ink.rule),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                                modifier = Modifier.weight(1f),
                            ) { Text("Replace .conf") }
                            OutlinedButton(
                                onClick = { confirmRemoveWireGuard = true },
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(1.dp, ink.rule),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                                modifier = Modifier.weight(1f),
                            ) { Text("Remove") }
                        }
                    } else {
                        Button(
                            onClick = { wireGuardFilePicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ink.cpu, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Import WireGuard .conf") }
                    }
                }
            }
        }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Notifications,
                        tint = ink.power,
                        title = "Background Alerts",
                        trailing = {
                            SettingsStatusPill(
                                label = if (alerts.backgroundChecksEnabled) "${alerts.checkIntervalMinutes}m" else "Off",
                                color = if (alerts.backgroundChecksEnabled) ink.cpu else ink.ink2,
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(15, 30, 60).forEach { minutes ->
                                SettingsOptionTab(
                                    label = "${minutes}m",
                                    selected = alerts.checkIntervalMinutes == minutes,
                                    accent = ink.cpu,
                                    onClick = { onSaveAlerts(alerts.copy(checkIntervalMinutes = minutes)) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        GlassRule()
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
                                colors = SliderDefaults.colors(
                                    thumbColor = ink.cpu,
                                    activeTrackColor = ink.cpu,
                                    inactiveTrackColor = ink.rule,
                                ),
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
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Widgets,
                        tint = ink.gpu,
                        title = "Hub & Home-Screen Widget",
                    )
                    Text(
                        "Add the OpenTaskManager widget from your launcher's widget picker. " +
                            "Your com.jtn.hub launcher is also authorized to read the one-line Mac health status automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.ink2,
                    )
                }
            }
        }

        item { Spacer(Modifier.height(10.dp)) }
    }

    if (confirmDisconnect) {
        val targetHost = connection.hostName.ifBlank { connection.baseUrl }
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ink.healthProblem) },
            title = { Text("Disconnect This Phone?", color = ink.ink) },
            text = {
                Text(
                    "This removes the paired connection to $targetHost, stops background health checks, " +
                        "and requires scanning the QR code again to reconnect.",
                    color = ink.ink2,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisconnect = false
                        onDisconnect()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ink.healthProblem, contentColor = Color.White),
                ) { Text("Disconnect") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel", color = ink.ink) }
            },
        )
    }

    if (confirmRemoveWireGuard) {
        val profileName = wireGuard.configName.ifBlank { "WireGuard profile" }
        AlertDialog(
            onDismissRequest = { confirmRemoveWireGuard = false },
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ink.healthProblem) },
            title = { Text("Remove WireGuard Profile?", color = ink.ink) },
            text = {
                Text(
                    "This stops the active tunnel and deletes \"$profileName\" from encrypted storage on this phone.",
                    color = ink.ink2,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRemoveWireGuard = false
                        onRemoveWireGuard()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ink.healthProblem, contentColor = Color.White),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveWireGuard = false }) { Text("Cancel", color = ink.ink) }
            },
        )
    }
}

@Composable
private fun SettingsOptionTab(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = OtmTheme.ink
    if (selected) {
        RecessedPlateBox(radius = 7.dp, onClick = onClick, modifier = modifier) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(10.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(accent),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ink.ink,
                )
            }
        }
    } else {
        val tabShape = RoundedCornerShape(7.dp)
        Box(
            modifier = modifier
                .clip(tabShape)
                .background(if (ink.isDark) ink.plate else ink.insetTile)
                .then(if (ink.isDark) Modifier.border(1.dp, ink.rule, tabShape) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = ink.ink2,
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    tint: Color,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = ink.ink,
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
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(ink.insetTile)
            .border(0.75.dp, ink.insetTileBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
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

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = ink.ink,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
