package com.jtn.opentaskmanager.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.jtn.opentaskmanager.ui.CompanionUiState
import com.jtn.opentaskmanager.ui.components.buildMonotoneCurvePaths
import com.jtn.opentaskmanager.ui.theme.GlassCard
import com.jtn.opentaskmanager.ui.theme.GlassRule
import com.jtn.opentaskmanager.ui.theme.OtmTheme

@Composable
fun PairingScreen(
    ui: CompanionUiState,
    onPairLink: (String) -> Unit,
    onPairManual: (host: String, port: String, token: String, https: Boolean) -> Unit,
    onTrustCert: () -> Unit,
    onDismissTrust: () -> Unit,
    onConsumeSharedText: () -> Unit,
) {
    val ink = OtmTheme.ink
    val context = LocalContext.current
    var linkText by remember { mutableStateOf("") }
    var hostText by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("8847") }
    var tokenText by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var useHttps by remember { mutableStateOf(true) }
    var showManual by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ui.sharedPairingText) {
        val shared = ui.sharedPairingText
        if (!shared.isNullOrBlank()) {
            linkText = shared
            onConsumeSharedText()
            onPairLink(shared)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(6.dp))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InstrumentPulseBadge()
            Text(
                text = "OpenTaskManager",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = ink.ink,
            )
            Text(
                text = "Connect to your Mac companion",
                style = MaterialTheme.typography.bodyMedium,
                color = ink.ink2,
                textAlign = TextAlign.Center,
            )
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                StepBadgeRow(
                    number = 1,
                    text = "On your Mac, open OpenTaskManager → Settings → Phone / Remote Companion.",
                )
                StepBadgeRow(
                    number = 2,
                    text = "Turn on Allow Android companion access, then scan the QR code or paste the link below.",
                )

                Button(
                    onClick = {
                        scanError = null
                        val options = GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                            .enableAutoZoom()
                            .build()
                        val scanner = GmsBarcodeScanning.getClient(context, options)
                        scanner.startScan()
                            .addOnSuccessListener { barcode ->
                                val raw = barcode.rawValue.orEmpty()
                                if (raw.isNotBlank()) {
                                    linkText = raw
                                    onPairLink(raw)
                                }
                            }
                            .addOnFailureListener { err ->
                                scanError = err.message ?: "QR scanner unavailable; paste the link instead."
                            }
                    },
                    enabled = !ui.isConnecting,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ink.cpu, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR Code from Mac", fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassRule(modifier = Modifier.weight(1f))
                    Text(
                        text = "or paste link",
                        style = MaterialTheme.typography.labelSmall,
                        color = ink.ink2,
                    )
                    GlassRule(modifier = Modifier.weight(1f))
                }

                OutlinedTextField(
                    value = linkText,
                    onValueChange = { linkText = it },
                    label = { Text("Pairing link") },
                    placeholder = { Text("https://192.168.1.50:8847/?t=…&ca=…") },
                    leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedButton(
                    onClick = { onPairLink(linkText) },
                    enabled = linkText.isNotBlank() && !ui.isConnecting,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ink.rule),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ink.ink),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp),
                ) {
                    if (ui.isConnecting) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = ink.lamp)
                        Spacer(Modifier.width(8.dp))
                        Text("Connecting…")
                    } else {
                        Text("Connect with Link")
                    }
                }
            }
        }

        GlassCard(radius = 10.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = ink.healthOk,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Pinned SHA-256 TLS · Android Keystore encrypted · No cloud",
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.ink2,
                )
            }
        }

        TextButton(onClick = { showManual = !showManual }) {
            Text(
                text = if (showManual) "Hide manual host & token entry" else "Enter host, port and token manually",
                color = ink.cpu,
            )
        }

        if (showManual) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = hostText,
                        onValueChange = { hostText = it },
                        label = { Text("Mac IP or .local hostname") },
                        placeholder = { Text("192.168.1.50 or MacBook.local") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = tokenText,
                        onValueChange = { tokenText = it },
                        label = { Text("Companion token") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    imageVector = if (tokenVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (tokenVisible) "Hide token" else "Show token",
                                )
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Use HTTPS (pinned TLS)", style = MaterialTheme.typography.bodyMedium, color = ink.ink)
                        Switch(checked = useHttps, onCheckedChange = { useHttps = it })
                    }
                    Button(
                        onClick = { onPairManual(hostText, portText, tokenText, useHttps) },
                        enabled = hostText.isNotBlank() && tokenText.isNotBlank() && !ui.isConnecting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ink.cpu, contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp),
                    ) {
                        Text("Connect Manually", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        (ui.pairingError ?: scanError)?.let { error ->
            GlassCard(
                radius = 10.dp,
                accentEdge = ink.healthProblem.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ink.healthProblem.copy(alpha = 0.10f))
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = ink.healthProblem,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = error,
                        color = ink.ink,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    ui.pendingTrust?.let { pending ->
        AlertDialog(
            onDismissRequest = onDismissTrust,
            containerColor = ink.sheetSurface,
            icon = { Icon(Icons.Default.Security, contentDescription = null, tint = ink.cpu) },
            title = { Text("Trust Mac Certificate?", color = ink.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Compare this SHA-256 fingerprint with OpenTaskManager → Settings → Phone / Remote Companion on your Mac:",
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
                        Text(
                            text = pending.probe.formattedFingerprint,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = ink.ink,
                        )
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
                    colors = ButtonDefaults.buttonColors(containerColor = ink.cpu, contentColor = Color.White),
                ) { Text("Trust & Pair") }
            },
            dismissButton = {
                TextButton(onClick = onDismissTrust) { Text("Cancel", color = ink.ink) }
            },
        )
    }
}

@Composable
private fun InstrumentPulseBadge() {
    val ink = OtmTheme.ink
    val transition = rememberInfiniteTransition(label = "pairingGlow")
    val glowAlpha by transition.animateFloat(
        initialValue = 0.20f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glowAlpha",
    )

    GlassCard(radius = 16.dp, modifier = Modifier.size(68.dp)) {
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
                        color = ink.lamp.copy(alpha = glowAlpha),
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
                color = ink.cpu,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = ink.ink2,
            modifier = Modifier.weight(1f),
        )
    }
}
