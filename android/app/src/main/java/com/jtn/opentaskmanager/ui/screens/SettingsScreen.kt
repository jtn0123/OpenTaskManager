package com.jtn.opentaskmanager.ui.screens

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jtn.opentaskmanager.data.AlertSettings
import com.jtn.opentaskmanager.data.MacConnectionSettings
import com.jtn.opentaskmanager.data.ThemeMode
import com.jtn.opentaskmanager.data.TlsPinning
import com.jtn.opentaskmanager.data.WireGuardSettings
import com.jtn.opentaskmanager.ui.components.InstrumentTab
import com.jtn.opentaskmanager.ui.components.RemoteAccessSummary
import com.jtn.opentaskmanager.ui.components.RemoteAccessTone
import com.jtn.opentaskmanager.ui.components.ToggleRow
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    listState: LazyListState,
    connection: MacConnectionSettings,
    controlsAllowed: Boolean?,
    alerts: AlertSettings,
    wireGuard: WireGuardSettings,
    remoteAccess: RemoteAccessSummary,
    asksVpnPermission: Boolean,
    theme: ThemeMode,
    vpnPermissionIntent: (overOtherVpn: Boolean) -> android.content.Intent?,
    onVpnPermissionAsked: () -> Unit,
    onVpnPermissionRefused: () -> Unit,
    onSaveAlerts: (AlertSettings) -> Unit,
    onImportWireGuard: (name: String, content: String) -> Unit,
    onUseWireGuard: (overOtherVpn: Boolean) -> Unit,
    onStopUsingWireGuard: () -> Unit,
    onRemoveWireGuard: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onDisconnect: () -> Unit,
    updateCard: @Composable () -> Unit,
) {
    val ink = OtmTheme.ink
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    var confirmRemoveWireGuard by rememberSaveable { mutableStateOf(false) }
    var cpuThresholdDraft by remember(alerts.cpuThresholdPercent) {
        mutableFloatStateOf(alerts.cpuThresholdPercent.toFloat())
    }

    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    var notificationsEnabled by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    var fileError by remember { mutableStateOf(false) }
    LifecycleResumeEffect(manager) {
        notificationsEnabled = manager.areNotificationsEnabled()
        onPauseOrDispose { }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { notificationsEnabled = manager.areNotificationsEnabled() }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        // Android has already ended any other VPN by then.
        if (result.resultCode == Activity.RESULT_OK) onUseWireGuard(true) else onVpnPermissionRefused()
    }
    fun useWireGuard(overOtherVpn: Boolean) {
        val permission = vpnPermissionIntent(overOtherVpn)
        if (permission != null) vpnPermissionLauncher.launch(permission) else onUseWireGuard(overOtherVpn)
    }
    LaunchedEffect(asksVpnPermission) {
        if (!asksVpnPermission) return@LaunchedEffect
        onVpnPermissionAsked()
        vpnPermissionIntent(false)?.let(vpnPermissionLauncher::launch)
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
            fileError = loaded == null || loaded.second.isBlank()
            if (loaded != null && loaded.second.isNotBlank()) {
                onImportWireGuard(loaded.first, loaded.second)
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Computer,
                        tint = ink.cpu,
                        title = connection.hostName.ifBlank { "Paired Mac" },
                        trailing = {
                            SettingsStatusPill(
                                label = when (controlsAllowed) {
                                    true -> "Controls on"
                                    false -> "Read-only"
                                    null -> "Paired"
                                },
                                color = if (controlsAllowed == true) ink.lamp else ink.ink2,
                                showDot = controlsAllowed == true,
                            )
                        },
                    )
                    SelectionContainer {
                        Text(
                            text = connection.baseUrl,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = ink.ink2,
                        )
                    }
                    if (controlsAllowed == false) {
                        Text(
                            "Manage remote actions in Settings → Phone on your Mac.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.ink2,
                        )
                    }
                    if (connection.certSha256.isNotBlank()) {
                        var expanded by remember { mutableStateOf(false) }
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Hide fingerprint" else "Show certificate fingerprint", color = ink.cpu)
                        }
                        if (expanded) {
                            SelectionContainer {
                                Text(
                                    text = TlsPinning.formatFingerprint(connection.certSha256),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = ink.ink,
                                )
                            }
                        }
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
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            InstrumentTab(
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
            val accessColor = when (remoteAccess.tone) {
                RemoteAccessTone.QUIET -> ink.ink2
                RemoteAccessTone.GOOD -> ink.healthOk
                RemoteAccessTone.WAITING -> ink.healthWarning
                RemoteAccessTone.PROBLEM -> ink.healthProblem
            }
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.VpnKey,
                        tint = ink.networkDown,
                        title = "Remote access",
                        trailing = {
                            SettingsStatusPill(
                                label = remoteAccess.label,
                                color = accessColor,
                            )
                        },
                    )
                    Text(
                        "Use a WireGuard profile to reach your Mac away from your home network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.ink2,
                    )
                    if (fileError) {
                        Text(
                            "Couldn’t read that file. Choose a WireGuard .conf file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.healthProblem,
                        )
                    }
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
                                    remoteAccess.detail,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = if (remoteAccess.tone == RemoteAccessTone.PROBLEM) ink.healthProblem else ink.ink2,
                                )
                            }
                            Switch(
                                modifier = Modifier.semantics { contentDescription = "Use WireGuard" },
                                checked = wireGuard.enabled,
                                onCheckedChange = { wantOn ->
                                    if (wantOn) useWireGuard(overOtherVpn = false) else onStopUsingWireGuard()
                                },
                            )
                        }
                        if (remoteAccess.canConnect) {
                            OutlinedButton(
                                onClick = { useWireGuard(overOtherVpn = true) },
                                shape = RoundedCornerShape(9.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                                border = BorderStroke(1.dp, ink.edge),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("Connect") }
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
                        OutlinedButton(
                            onClick = { wireGuardFilePicker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                            border = BorderStroke(1.dp, ink.edge),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("Import WireGuard profile") }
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
                        title = "Background alerts",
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
                        if (!notificationsEnabled) {
                            Text(
                                "Checks are running, but Android has notifications turned off for this app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ink.ink2,
                            )
                            TextButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                },
                            ) { Text("Open notification settings", color = ink.cpu) }
                        }
                        Text("Check interval", style = MaterialTheme.typography.labelMedium, color = ink.ink2)
                        Row(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(15, 30, 60).forEach { minutes ->
                                InstrumentTab(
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
                        ToggleRow("Memory pressure warnings", alerts.alertOnMemoryPressure) {
                            onSaveAlerts(alerts.copy(alertOnMemoryPressure = it))
                        }
                        ToggleRow("Serious thermal pressure", alerts.alertOnThermalPressure) {
                            onSaveAlerts(alerts.copy(alertOnThermalPressure = it))
                        }
                        ToggleRow("Mac offline and back online", alerts.alertOnOffline) {
                            onSaveAlerts(alerts.copy(alertOnOffline = it))
                        }
                    }
                }
            }
        }

        item { updateCard() }

        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Default.Widgets,
                        tint = ink.gpu,
                        title = "Home screen widget",
                    )
                    Text(
                        "Touch and hold your home screen, then open Widgets and choose OpenTaskManager. " +
                            "Hub can also read a one-line summary of your Mac’s health.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.ink2,
                    )
                }
            }
        }

        item {
            TextButton(
                onClick = { confirmDisconnect = true },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) { Text("Disconnect this phone", color = ink.healthProblem) }
        }
    }

    if (confirmDisconnect) {
        val targetHost = connection.hostName.ifBlank { connection.baseUrl }
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = ink.healthProblem) },
            title = { Text("Disconnect this phone?", color = ink.ink) },
            text = {
                Text(
                    "This removes the connection to $targetHost and stops background checks. " +
                        "You’ll need to pair again to reconnect.",
                    color = ink.ink2,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDisconnect = false
                        onDisconnect()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ink.healthProblem,
                        contentColor = if (ink.isDark) Color.Black else Color.White,
                    ),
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
            title = { Text("Remove WireGuard profile?", color = ink.ink) },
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ink.healthProblem,
                        contentColor = if (ink.isDark) Color.Black else Color.White,
                    ),
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveWireGuard = false }) { Text("Cancel", color = ink.ink) }
            },
        )
    }
}

@Composable
internal fun SettingsSectionHeader(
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
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

@Composable
internal fun SettingsStatusPill(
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
