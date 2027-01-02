package com.example.engine

import com.example.domain.EspTarget
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import com.example.R
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

fun startEngine(context: Context) {
    Engine.stoppedByUser = false
    ContextCompat.startForegroundService(context, Intent(context, EngineService::class.java))
}

private fun installPack(context: Context, id: String) {
    Engine.stoppedByUser = false
    ContextCompat.startForegroundService(
        context, Intent(context, EngineService::class.java).putExtra(EngineService.PACK, id)
    )
}

private fun stopEngine(context: Context) {
    Engine.stoppedByUser = true
    ContextCompat.startForegroundService(
        context, Intent(context, EngineService::class.java).setAction(EngineService.STOP)
    )
}

/** Instalar, encender y apagar el motor integrado. Sustituye al emparejamiento con IDF Motor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EngineSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val changes by Engine.changes.collectAsStateWithLifecycle()
    val state = remember(changes) { Engine.state }
    val installed = remember(state) { Engine.installed(context) }
    val running = state != Engine.State.STOPPED && state != Engine.State.ERROR
    val lastLines = remember(changes) { Engine.log().lines()
        // Avisos pensados para Termux: aquí la app se conecta sola.
        .filterNot { line -> listOf("emparejar", "solo la primera vez", "Deja esta sesion").any { it in line } }
        .filter { it.isNotBlank() }.takeLast(8).joinToString("\n") }
    var showLicenses by remember { mutableStateOf(false) }
    // La notificación es opcional: el motor arranca se conceda o no.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        startEngine(context)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.engine_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(state.label),
                style = MaterialTheme.typography.titleMedium,
                color = when (state) {
                    Engine.State.READY -> androidx.compose.ui.graphics.Color(0xFF2E9E46)
                    Engine.State.ERROR -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            if (!installed && !running) {
                Text(
                    stringResource(R.string.engine_download_note),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Button(
                onClick = {
                    if (running) stopEngine(context)
                    else if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else startEngine(context)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (running) stringResource(R.string.engine_turn_off) else if (installed) stringResource(R.string.engine_turn_on) else stringResource(R.string.engine_install_start))
            }
            if (installed) ChipPacks(changes)
            if (lastLines.isNotBlank()) {
                Text(lastLines, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(
                        ClipData.newPlainText("registro", "${Build.MODEL} API ${Build.VERSION.SDK_INT}\n${Engine.log()}")
                    )
                }) { Text(stringResource(R.string.engine_copy_log)) }
                TextButton(onClick = { showLicenses = true }) { Text(stringResource(R.string.engine_licenses)) }
            }
        }
    }

    if (showLicenses) {
        val text = remember {
            context.assets.list("licencias").orEmpty()
                .sortedBy { if (it == "AVISOS.txt") "" else it }
                .joinToString("\n\n") { name ->
                    "===== $name =====\n" + context.assets.open("licencias/$name").bufferedReader().use { it.readText() }
                }
        }
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            confirmButton = { TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.engine_close)) } },
            title = { Text(stringResource(R.string.engine_licenses)) },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.labelSmall)
                }
            }
        )
    }
}

/** Chips que se pueden añadir al motor. Los que no se han probado en una placa real se marcan como experimentales. */
@Composable
private fun ChipPacks(changes: Long) {
    val context = LocalContext.current
    val packs = remember { Engine.packs(context) }
    if (packs.isEmpty()) return
    val installing by Engine.installingPack.collectAsStateWithLifecycle()
    Text(stringResource(R.string.engine_chips_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.engine_chips_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    packs.forEach { pack ->
        val state = remember(changes, installing) { Engine.packState(context, pack) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (pack.targets.isEmpty()) stringResource(R.string.engine_clangd)
                    else pack.targets.joinToString(", ") { EspTarget.fromId(it).displayName },
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    stringResource(R.string.engine_chips_size, pack.size / 1_000_000, pack.unpacked / 1_000_000),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            when {
                installing == pack.id -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                state == Engine.PackState.INSTALLED -> Text(stringResource(R.string.engine_chips_installed), color = MaterialTheme.colorScheme.tertiary)
                else -> OutlinedButton(
                    enabled = installing == null,
                    onClick = { installPack(context, pack.id) }
                ) {
                    Text(
                        stringResource(
                            if (state == Engine.PackState.OUTDATED) R.string.engine_chips_update else R.string.engine_chips_install
                        )
                    )
                }
            }
        }
    }
}
