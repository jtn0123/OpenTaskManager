package com.jtn.opentaskmanager.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.InstrumentTab
import com.jtn.opentaskmanager.ui.components.ToggleRow
import com.jtn.opentaskmanager.ui.components.buildMonotoneCurvePaths
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.OtmTheme

@Composable
fun PairingScreen(
    ui: CompanionUiState,
    onPairLink: (String) -> Unit,
    onPairManual: (host: String, port: String, token: String, https: Boolean) -> Unit,
    onTrustCert: () -> Unit,
    onDismissTrust: () -> Unit,
    onConsumeSharedText: () -> Unit,
    onClearError: () -> Unit,
    updateCard: @Composable () -> Unit,
) {
    val ink = OtmTheme.ink
    val context = LocalContext.current
    var linkText by rememberSaveable { mutableStateOf("") }
    var hostText by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("8847") }
    var tokenText by remember { mutableStateOf("") }
    var useHttps by remember { mutableStateOf(true) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val portValid = portText.toIntOrNull() in 1024..65535
    val canSubmit = !ui.isConnecting && if (manual) {
        hostText.isNotBlank() && portValid && tokenText.isNotBlank()
    } else linkText.isNotBlank()
    val shape = RoundedCornerShape(10.dp)
    val buttonColors = ButtonDefaults.buttonColors(
        containerColor = ink.lamp,
        contentColor = if (ink.isDark) Color.Black else Color.White,
    )
    fun clearError() {
        scanError = null
        if (ui.pairingError != null) onClearError()
    }
    fun submit() {
        if (!canSubmit) return
        focus.clearFocus()
        if (manual) onPairManual(hostText, portText, tokenText, useHttps) else onPairLink(linkText)
    }
    fun acceptLink(raw: String) {
        focus.clearFocus()
        clearError()
        manual = false
        linkText = raw
        onPairLink(raw)
    }
    LaunchedEffect(ui.sharedPairingText) {
        ui.sharedPairingText?.takeIf { it.isNotBlank() }?.let {
            clearError()
            manual = false
            linkText = it
            onConsumeSharedText()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            InstrumentPulseBadge()
            Text("OpenTaskManager", style = MaterialTheme.typography.labelLarge, color = ink.ink2)
            Text(
                "Connect your Mac",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = ink.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
        }
        GlassCard(modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StepBadgeRow(1, "On your Mac, open OpenTaskManager and go to Settings → Phone.")
                StepBadgeRow(2, "Turn on “Allow Android companion access” to see the QR code.")
                Button(
                    onClick = {
                        focus.clearFocus()
                        clearError()
                        val options = GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                            .enableAutoZoom()
                            .build()
                        GmsBarcodeScanning.getClient(context, options).startScan()
                            .addOnSuccessListener { barcode ->
                                val raw = barcode.rawValue
                                if (!raw.isNullOrBlank()) acceptLink(raw)
                                else scanError = "Couldn’t read this code. Try again or paste the pairing link."
                            }
                            .addOnFailureListener {
                                scanError = "Scanner unavailable. Use Copy Link on your Mac and paste the link below."
                            }
                    },
                    enabled = !ui.isConnecting,
                    shape = shape,
                    colors = buttonColors,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR code", fontWeight = FontWeight.Bold)
                }
                scanError?.let { PairingError(it) }
            }
        }
        GlassCard(modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    listOf("Pairing link", "Manual").forEachIndexed { index, label ->
                        InstrumentTab(
                            label = label,
                            selected = manual == (index == 1),
                            accent = ink.lamp,
                            onClick = {
                                if (!ui.isConnecting && manual != (index == 1)) {
                                    focus.clearFocus()
                                    clearError()
                                    manual = index == 1
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (manual) {
                    OutlinedTextField(
                        value = hostText,
                        onValueChange = {
                            clearError()
                            hostText = it
                        },
                        enabled = !ui.isConnecting,
                        label = { Text("IP address or hostname") },
                        placeholder = { Text("192.168.1.50 or MacBook.local") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                            autoCorrectEnabled = false,
                        ),
                        singleLine = true,
                        shape = shape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = {
                            clearError()
                            portText = it.filter(Char::isDigit)
                        },
                        enabled = !ui.isConnecting,
                        label = { Text("Port") },
                        isError = !portValid,
                        supportingText = if (!portValid) ({ Text("Enter a port from 1024 to 65535.") }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        singleLine = true,
                        shape = shape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SecretField(
                        label = "Companion token",
                        value = tokenText,
                        onChange = {
                            clearError()
                            tokenText = it
                        },
                        enabled = !ui.isConnecting,
                        onDone = ::submit,
                    )
                    ToggleRow("Use HTTPS", useHttps, enabled = !ui.isConnecting) {
                        clearError()
                        useHttps = it
                    }
                    if (!useHttps) {
                        Text(
                            "HTTP sends the token without encryption. Only use it on a trusted local network.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.healthWarning,
                        )
                    }
                } else {
                    SecretField(
                        label = "Paste link from Mac",
                        value = linkText,
                        onChange = {
                            clearError()
                            linkText = it
                        },
                        enabled = !ui.isConnecting,
                        onDone = ::submit,
                    )
                }
                ui.pairingError?.let { PairingError(it) }
                if (manual || linkText.isNotBlank() || ui.isConnecting) {
                    Button(
                        onClick = ::submit,
                        enabled = canSubmit,
                        shape = shape,
                        colors = buttonColors,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        if (ui.isConnecting) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = ink.lamp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (ui.isConnecting) "Connecting…" else "Connect", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        updateCard()
        Text(
            "Direct connection. No cloud account required.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = ink.ink2,
            modifier = Modifier.widthIn(max = 300.dp),
        )
    }

    ui.pendingTrust?.let { pending ->
        AlertDialog(
            onDismissRequest = onDismissTrust,
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Security, contentDescription = null, tint = ink.cpu) },
            title = { Text("Trust this Mac?", color = ink.ink) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Match this SHA-256 fingerprint to the one in OpenTaskManager → Settings → Phone on your Mac.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ink.ink2,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ink.glass)
                            .border(1.dp, ink.edge, RoundedCornerShape(8.dp))
                            .padding(10.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = pending.probe.formattedFingerprint,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = ink.ink,
                            )
                        }
                    }
                    Text(
                        "Your token has not been sent yet. Only trust on your own network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ink.ink2,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onTrustCert,
                    colors = buttonColors,
                ) { Text("Trust and pair") }
            },
            dismissButton = {
                TextButton(onClick = onDismissTrust) { Text("Cancel", color = ink.ink) }
            },
        )
    }
}

@Composable
private fun SecretField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    onDone: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (visible) "Hide value" else "Show value",
                    )
                }
            }
        },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PairingError(error: String) {
    val ink = OtmTheme.ink
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.ErrorOutline, null, tint = ink.healthProblem, modifier = Modifier.size(20.dp))
        Text(error, color = ink.ink, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun InstrumentPulseBadge() {
    val ink = OtmTheme.ink
    GlassCard(radius = 16.dp, modifier = Modifier.size(60.dp)) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                val w = size.width
                val h = size.height
                drawLine(ink.rule.copy(alpha = 0.7f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1.dp.toPx())
                val pts = listOf(
                    Offset(0f, h * 0.62f),
                    Offset(w * 0.22f, h * 0.58f),
                    Offset(w * 0.36f, h * 0.22f),
                    Offset(w * 0.52f, h * 0.78f),
                    Offset(w * 0.70f, h * 0.36f),
                    Offset(w * 0.85f, h * 0.52f),
                    Offset(w, h * 0.46f),
                )
                val (linePath, _) = buildMonotoneCurvePaths(pts, h)
                if (ink.isDark) {
                    drawPath(
                        path = linePath,
                        color = ink.lamp.copy(alpha = 0.21f),
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                drawPath(
                    path = linePath,
                    color = ink.lamp,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawCircle(color = ink.lamp, radius = 2.8.dp.toPx(), center = pts.last())
            }
        }
    }
}

@Composable
private fun StepBadgeRow(
    number: Int,
    text: String,
) {
    val ink = OtmTheme.ink
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(ink.insetTile)
                .border(0.75.dp, ink.insetTileBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = ink.lamp,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = ink.ink,
            modifier = Modifier.weight(1f),
        )
    }
}
