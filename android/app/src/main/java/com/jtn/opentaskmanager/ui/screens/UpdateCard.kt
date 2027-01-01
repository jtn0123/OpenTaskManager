package com.jtn.opentaskmanager.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jtn.opentaskmanager.ui.components.OtmFormat
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme
import com.jtn.opentaskmanager.update.AvailableUpdate
import com.jtn.opentaskmanager.update.InstallStep
import com.jtn.opentaskmanager.update.UpdateActions
import com.jtn.opentaskmanager.update.UpdateState
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.StateFlow

/** Reads the state itself, so a download's progress redraws this card and not the screen around it. */
@Composable
fun UpdateCard(updates: StateFlow<UpdateState>, actions: UpdateActions, modifier: Modifier = Modifier) {
    val state by updates.collectAsStateWithLifecycle()
    val ink = OtmTheme.ink
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsSectionHeader(
                icon = Icons.Default.SystemUpdate,
                tint = ink.slowerTier,
                title = "App updates",
                trailing = { UpdatePill(state) },
            )
            Text(
                "Version ${state.versionName} (build ${state.versionCode})",
                style = MaterialTheme.typography.bodyMedium,
                color = ink.ink,
            )
            when (state.supported) {
                true -> UpdateControls(state, actions)
                false -> Note("This build doesn’t update itself.")
                null -> Unit
            }
        }
    }
}

@Composable
private fun UpdatePill(state: UpdateState) {
    val ink = OtmTheme.ink
    when {
        state.checking -> SettingsStatusPill("Checking", ink.ink2)
        state.available != null -> SettingsStatusPill("Update available", ink.lamp)
        // The last answer may be out of date, and the error says more.
        state.checkError != null -> Unit
        state.lastCheckedMs > 0L -> SettingsStatusPill("Up to date", ink.healthOk)
    }
}

@Composable
private fun ColumnScope.UpdateControls(state: UpdateState, actions: UpdateActions) {
    Status(checkSummary(state))
    state.checkError?.let { Status(it, OtmTheme.ink.healthProblem) }
    val update = state.available
    if (update != null) {
        GlassRule()
        ReleaseInfo(update)
        InstallControls(state.install, actions)
    }
    if (state.install == InstallStep.Idle || state.install is InstallStep.Failed) {
        PlainButton(
            if (state.checking) "Checking…" else "Check now",
            onClick = actions::checkNow,
            enabled = !state.checking,
        )
    }
}

@Composable
private fun ReleaseInfo(update: AvailableUpdate) {
    val ink = OtmTheme.ink
    val size = if (update.apkSize > 0L) " · ${OtmFormat.bytes(update.apkSize)}" else ""
    Text(
        "Version ${update.versionName}$size",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = ink.ink,
    )
    if (update.releaseNotes.isBlank()) return
    var expanded by rememberSaveable(update.versionCode) { mutableStateOf(false) }
    var overflows by remember(update.versionCode) { mutableStateOf(false) }
    Text(
        update.releaseNotes,
        style = MaterialTheme.typography.bodySmall,
        color = ink.ink2,
        maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
    )
    if (overflows || expanded) {
        val label = if (expanded) "Show less" else "Show more"
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.semantics { contentDescription = "$label of the release notes" },
        ) { Text(label, color = ink.cpu) }
    }
}

@Composable
private fun ColumnScope.InstallControls(step: InstallStep, actions: UpdateActions) {
    val ink = OtmTheme.ink
    val context = LocalContext.current
    when (step) {
        InstallStep.Idle -> {
            MainButton("Update", actions::install)
            Note("Android asks you to confirm, then closes the app to update it.")
        }
        InstallStep.NeedsPermission -> {
            Status("Android needs your permission first. Turn on “Install unknown apps” for OpenTaskManager, then come back.")
            MainButton("Open settings") { openInstallPermission(context) }
            PlainButton("Not now", actions::cancel)
        }
        is InstallStep.Downloading -> {
            val done = OtmFormat.bytes(step.bytes)
            Note(if (step.totalBytes > 0L) "Downloading · $done of ${OtmFormat.bytes(step.totalBytes)}" else "Downloading · $done")
            Progress(step.fraction)
            PlainButton("Cancel", actions::cancel)
        }
        InstallStep.Preparing -> {
            Status("Checking the download…")
            Progress(null)
            PlainButton("Cancel", actions::cancel)
        }
        is InstallStep.Confirming -> {
            Status("Android is asking if you want to install the update.")
            MainButton("Show again", actions::showPromptAgain)
            PlainButton("Cancel", actions::cancel)
        }
        is InstallStep.Failed -> {
            Status(step.message, ink.healthProblem)
            MainButton("Try again", actions::install)
        }
    }
}

@Composable
private fun Progress(fraction: Float?) {
    val ink = OtmTheme.ink
    val modifier = Modifier.fillMaxWidth()
    if (fraction == null) {
        LinearProgressIndicator(modifier, color = ink.lamp, trackColor = ink.rule)
    } else {
        LinearProgressIndicator(progress = { fraction }, modifier, color = ink.lamp, trackColor = ink.rule)
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
        color = OtmTheme.ink.ink2,
    )
}

/** A line that a screen reader speaks when it appears. */
@Composable
private fun Status(text: String, color: Color = OtmTheme.ink.ink2) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun MainButton(label: String, onClick: () -> Unit) {
    val ink = OtmTheme.ink
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = ink.lamp,
            contentColor = if (ink.isDark) Color.Black else Color.White,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(label, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PlainButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val ink = OtmTheme.ink
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, ink.rule),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink, disabledContentColor = ink.ink2),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(label) }
}

private fun openInstallPermission(context: Context) {
    val app = "package:${context.packageName}".toUri()
    try {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }
}

private fun checkSummary(state: UpdateState): String {
    if (state.lastCheckedMs <= 0L) return "Not checked for updates yet."
    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(state.lastCheckedMs))
    val isLatest = state.available == null && state.checkError == null
    return if (isLatest) "You have the latest version. Last checked $time." else "Last checked $time."
}

private const val COLLAPSED_LINES = 6
