package com.example.ui.components

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.ServerStatus
import com.example.hardware.AttachedUsbDevice
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerAssistantSheet(
    serverStatus: ServerStatus,
    termuxInstalled: Boolean,
    usbDevices: List<AttachedUsbDevice>,
    isPairing: Boolean,
    pairingError: String?,
    onPair: (String) -> Unit,
    onRetryHealth: () -> Unit,
    onNotify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val codeColors = LocalCodeColors.current
    var pairingCode by remember { mutableStateOf("") }

    val serverResponding = serverStatus !is ServerStatus.Off
    val isPaired = serverStatus is ServerStatus.Connected || serverStatus is ServerStatus.Building
    val boardDetected = usbDevices.any { it.isKnownBridge }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Build Server Setup",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_close_dialog))
                }
            }

            // Verifiable checklist (green ONLY when actually verified)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WizardCheckRow(
                        label = "Termux installed",
                        detail = if (termuxInstalled) "com.termux detected" else "Install Termux to run idf-server",
                        verified = termuxInstalled
                    )
                    WizardCheckRow(
                        label = "Server responding",
                        detail = when (serverStatus) {
                            ServerStatus.Off -> "No response on http://127.0.0.1:8765 (retrying every 2s)"
                            is ServerStatus.Unpaired -> "Online (v${serverStatus.serverVersion ?: "?"})"
                            is ServerStatus.Connected -> "Online • IDF ${serverStatus.idfVersion ?: "?"}"
                            is ServerStatus.Building -> "Online • Building"
                        },
                        verified = serverResponding
                    )
                    WizardCheckRow(
                        label = "Paired",
                        detail = if (isPaired) "Bearer token accepted" else "Enter the 6-digit code shown by idf-server",
                        verified = isPaired
                    )
                    WizardCheckRow(
                        label = "Board detected",
                        detail = if (boardDetected) {
                            usbDevices.first { it.isKnownBridge }.chipLabel
                        } else {
                            "Optional for Build only; connect via USB-OTG to flash"
                        },
                        verified = boardDetected
                    )
                }
            }

            // Actions when server is Off
            if (serverStatus is ServerStatus.Off) {
                val copiedMsg = stringResource(R.string.msg_idf_server_copied)
                val notInstalledMsg = stringResource(R.string.msg_termux_not_installed)
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString("idf-server"))
                        val launchIntent: Intent? = context.packageManager.getLaunchIntentForPackage("com.termux")
                        if (launchIntent != null) {
                            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(launchIntent)
                            onNotify(copiedMsg)
                        } else {
                            onNotify(notInstalledMsg)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_termux_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.action_copy_and_open_termux))
                }
                Text(
                    text = "Paste \"idf-server\" in Termux and press Enter. This screen retries /health automatically every 2 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 6-digit pairing code entry when Unpaired
            if (serverStatus is ServerStatus.Unpaired) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Pair with idf-server",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = pairingCode,
                                onValueChange = { input ->
                                    pairingCode = input.filter { it.isDigit() }.take(6)
                                },
                                label = { Text("6-digit code") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pairing_code_input")
                            )
                            Button(
                                onClick = { onPair(pairingCode) },
                                enabled = pairingCode.length == 6 && !isPairing,
                                modifier = Modifier.testTag("pair_submit_button")
                            ) {
                                if (isPairing) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Text(stringResource(R.string.action_pair_server))
                                }
                            }
                        }
                        val err = pairingError ?: serverStatus.errorMessage
                        if (!err.isNullOrBlank()) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Connected summary
            if (serverStatus is ServerStatus.Connected) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = codeColors.ok.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Ready to build • ESP-IDF ${serverStatus.idfVersion ?: ""}",
                            style = MaterialTheme.typography.titleSmall,
                            color = codeColors.ok,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (serverStatus.targets.isNotEmpty()) {
                            Text(
                                text = "Targets: ${serverStatus.targets.joinToString(", ")}",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Retry button
            OutlinedButton(
                onClick = onRetryHealth,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Check server now")
            }

            // signal 9 guide
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = codeColors.warn.copy(alpha = 0.1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, codeColors.warn.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = codeColors.warn, modifier = Modifier.size(18.dp))
                        Text(
                            text = "If Termux closes with \"signal 9\"",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "1. Android Developer Options → Disable child process restrictions.\n2. App Info → Termux → Battery → Unrestricted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun WizardCheckRow(
    label: String,
    detail: String,
    verified: Boolean
) {
    val codeColors = LocalCodeColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (verified) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = if (verified) "Verified" else "Not verified",
            tint = if (verified) codeColors.ok else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
