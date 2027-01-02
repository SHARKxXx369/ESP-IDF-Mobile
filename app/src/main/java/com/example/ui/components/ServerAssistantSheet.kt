package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.ServerStatus
import com.example.hardware.AttachedUsbDevice
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.BuildServerController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerAssistantSheet(
    serverStatus: ServerStatus,
    idfMotorInstalled: Boolean,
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
    val codeColors = LocalCodeColors.current
    var pairingCode by remember { mutableStateOf("") }

    val serverResponding = serverStatus !is ServerStatus.Off
    val isPaired = serverStatus is ServerStatus.Connected || serverStatus is ServerStatus.Building
    val boardDetected = usbDevices.any { it.isKnownBridge }

    val openDownloadPage: () -> Unit = {
        val downloadErrorMsg = context.getString(R.string.msg_idf_motor_download_failed)
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(BuildServerController.IDF_MOTOR_RELEASE_URL))
            viewIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(viewIntent)
        } catch (_: ActivityNotFoundException) {
            onNotify(downloadErrorMsg)
        }
    }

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
                    text = stringResource(R.string.assistant_title),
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
                        label = stringResource(R.string.assistant_motor_installed),
                        detail = if (idfMotorInstalled) {
                            stringResource(R.string.assistant_motor_detected, BuildServerController.IDF_MOTOR_PACKAGE)
                        } else {
                            stringResource(R.string.assistant_motor_missing)
                        },
                        verified = idfMotorInstalled
                    )
                    WizardCheckRow(
                        label = stringResource(R.string.assistant_server_responding),
                        detail = when (serverStatus) {
                            ServerStatus.Off -> stringResource(R.string.assistant_server_no_response)
                            is ServerStatus.Unpaired -> stringResource(R.string.assistant_server_online_version, serverStatus.serverVersion ?: "?")
                            is ServerStatus.Connected -> stringResource(R.string.assistant_server_online_idf, serverStatus.idfVersion ?: "?")
                            is ServerStatus.Building -> stringResource(R.string.assistant_server_online_building)
                        },
                        verified = serverResponding
                    )
                    WizardCheckRow(
                        label = stringResource(R.string.assistant_paired),
                        detail = if (isPaired) {
                            stringResource(R.string.assistant_paired_detail)
                        } else {
                            stringResource(R.string.assistant_pair_hint)
                        },
                        verified = isPaired
                    )
                    WizardCheckRow(
                        label = stringResource(R.string.assistant_board_detected),
                        detail = if (boardDetected) {
                            usbDevices.first { it.isKnownBridge }.chipLabel
                        } else {
                            stringResource(R.string.assistant_board_optional)
                        },
                        verified = boardDetected
                    )
                }
            }

            // Actions when server is Off
            if (serverStatus is ServerStatus.Off) {
                if (idfMotorInstalled) {
                    val openedMsg = stringResource(R.string.msg_idf_motor_opened)
                    val notInstalledMsg = stringResource(R.string.msg_idf_motor_not_installed)
                    Button(
                        onClick = {
                            val launchIntent: Intent? = context.packageManager
                                .getLaunchIntentForPackage(BuildServerController.IDF_MOTOR_PACKAGE)
                            if (launchIntent != null) {
                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(launchIntent)
                                onNotify(openedMsg)
                            } else {
                                onNotify(notInstalledMsg)
                                openDownloadPage()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_idf_motor_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_open_idf_motor))
                    }
                    Text(
                        text = stringResource(R.string.assistant_open_motor_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Button(
                        onClick = openDownloadPage,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("download_idf_motor_button")
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_download_idf_motor))
                    }
                    Text(
                        text = stringResource(
                            R.string.assistant_install_motor_hint,
                            BuildServerController.IDF_MOTOR_PACKAGE,
                            BuildServerController.IDF_MOTOR_RELEASE_URL
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
                            text = stringResource(R.string.assistant_pair_title),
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
                                label = { Text(stringResource(R.string.assistant_pair_code_label)) },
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
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                                        MaterialTheme.shapes.small
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = stringResource(R.string.label_error),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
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
                            text = stringResource(R.string.assistant_ready_idf, serverStatus.idfVersion ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                            color = codeColors.ok,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (serverStatus.targets.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.assistant_targets, serverStatus.targets.joinToString(", ")),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Neutral retry button
            OutlinedButton(
                onClick = onRetryHealth,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.assistant_check_now))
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
            contentDescription = stringResource(
                if (verified) R.string.assistant_cd_verified else R.string.assistant_cd_not_verified
            ),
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
