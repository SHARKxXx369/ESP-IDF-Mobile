package com.example.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.FlasherArgsParser
import com.example.domain.PartitionTable
import com.example.hardware.AttachedUsbDevice
import com.example.hardware.FlashSegment
import com.example.hardware.FlasherUiState
import com.example.ui.components.ChipTargetBadge
import com.example.ui.components.NoUsbDeviceEmptyState
import com.example.ui.components.StatusLed
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@Composable
fun FlasherScreen(
    devices: List<AttachedUsbDevice>,
    flasherState: FlasherUiState,
    onRefreshUsb: () -> Unit,
    onProbeChip: (AttachedUsbDevice) -> Unit,
    onFlash: (AttachedUsbDevice) -> Unit,
    onPickFile: (String, android.net.Uri, String) -> Unit,
    onImportBuildFolder: (android.net.Uri) -> Unit,
    onClearImportedBuild: () -> Unit,
    onUpdateOffset: (String, String) -> Unit,
    onClearFile: (String) -> Unit,
    onAddCustomSegment: () -> Unit,
    onRemoveCustomSegment: (String) -> Unit,
    onUpdateOptions: (Int, String, String, Boolean) -> Unit,
    onClearConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val codeColors = LocalCodeColors.current
    var pendingSegmentId by remember { mutableStateOf<String?>(null) }

    val binPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val segId = pendingSegmentId
        pendingSegmentId = null
        if (uri != null && segId != null) {
            var fileName = uri.lastPathSegment ?: "firmware.bin"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) fileName = c.getString(idx)
                }
            }
            onPickFile(segId, uri, fileName)
        }
    }

    val buildFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onImportBuildFolder(uri)
        }
    }

    val activeDevice = devices.firstOrNull()
    val hasSelectedFiles = flasherState.segments.any { it.uri != null && it.parsedOffset != null }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isWide = maxWidth >= 840.dp
        val isNarrow = maxWidth < 380.dp
        val segmentRows = remember(flasherState.segments, isWide) {
            if (isWide) flasherState.segments.chunked(2) else flasherState.segments.map { listOf(it) }
        }

        LazyColumn(
            modifier = Modifier
                .widthIn(max = if (isWide) 1160.dp else 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isNarrow) 12.dp else 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Target Hardware Card
            item {
                if (activeDevice == null) {
                    NoUsbDeviceEmptyState(onRefresh = onRefreshUsb)
                } else {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StatusLed(active = true)
                                    Column {
                                        Text(
                                            text = activeDevice.chipLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${activeDevice.vidPidHex} • ${activeDevice.driverType.displayName}",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(onClick = onRefreshUsb) {
                                    Icon(Icons.Rounded.Refresh, stringResource(R.string.cd_refresh_usb))
                                }
                            }

                            if (flasherState.detectedTarget != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ChipTargetBadge(
                                        label = flasherState.detectedTarget.displayName,
                                        accent = codeColors.ok
                                    )
                                    Text(
                                        text = if (flasherState.detectedFlashSizeMb != null) {
                                            stringResource(
                                                R.string.flasher_rom_magic_size,
                                                flasherState.detectedMagicHex ?: "",
                                                flasherState.detectedFlashSizeMb
                                            )
                                        } else {
                                            stringResource(
                                                R.string.flasher_rom_magic,
                                                flasherState.detectedMagicHex ?: ""
                                            )
                                        },
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = codeColors.ok
                                    )
                                }
                            }

                            FilledTonalButton(
                                onClick = { onProbeChip(activeDevice) },
                                enabled = !flasherState.isBusy,
                                modifier = Modifier.testTag("probe_chip_button")
                            ) {
                                Icon(Icons.Rounded.Memory, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.flasher_probe_chip), maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Flash Segments Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.flasher_segments_header),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { buildFolderLauncher.launch(null) },
                            enabled = !flasherState.isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            contentPadding = PaddingValues(horizontal = if (isNarrow) 10.dp else 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("import_build_folder_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_import_build_folder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onAddCustomSegment,
                            enabled = !flasherState.isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            contentPadding = PaddingValues(horizontal = if (isNarrow) 10.dp else 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.flasher_add_offset), maxLines = 1)
                        }
                    }

                    if (
                        flasherState.importedFolderName != null ||
                        flasherState.expectedChipId != null ||
                        flasherState.flashSizeLabel != null
                    ) {
                        val chipMismatch = flasherState.expectedChipId != null &&
                            flasherState.detectedTarget != null &&
                            !FlasherArgsParser.matchesChip(flasherState.expectedChipId, flasherState.detectedTarget)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (chipMismatch) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (chipMismatch) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                                    MaterialTheme.shapes.medium
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (chipMismatch) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = stringResource(R.string.flasher_cd_chip_mismatch),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = buildString {
                                            append("flasher_args.json")
                                            flasherState.importedFolderName?.let { append(" • $it") }
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (chipMismatch) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    val mismatchText = if (chipMismatch) {
                                        stringResource(
                                            R.string.flasher_chip_mismatch,
                                            flasherState.detectedTarget?.displayName ?: ""
                                        )
                                    } else null
                                    Text(
                                        text = buildList {
                                            flasherState.expectedChipId?.let { add("chip: $it") }
                                            flasherState.flashSizeLabel?.let { add("flash: $it") }
                                            if (mismatchText != null) add(mismatchText)
                                        }.joinToString(" • "),
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (chipMismatch) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = onClearImportedBuild,
                                    enabled = !flasherState.isBusy
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_clear_imported_build),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(
                items = segmentRows,
                key = { row -> row.joinToString("_") { it.id } }
            ) { row ->
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        row.forEach { segment ->
                            FlashSegmentCard(
                                segment = segment,
                                isRemovable = segment.id.startsWith("custom_"),
                                isNarrow = false,
                                onPick = {
                                    pendingSegmentId = segment.id
                                    binPickerLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                                },
                                onOffsetChange = { onUpdateOffset(segment.id, it) },
                                onClear = { onClearFile(segment.id) },
                                onRemove = { onRemoveCustomSegment(segment.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (row.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                } else {
                    val segment = row.first()
                    FlashSegmentCard(
                        segment = segment,
                        isRemovable = segment.id.startsWith("custom_"),
                        isNarrow = isNarrow,
                        onPick = {
                            pendingSegmentId = segment.id
                            binPickerLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        },
                        onOffsetChange = { onUpdateOffset(segment.id, it) },
                        onClear = { onClearFile(segment.id) },
                        onRemove = { onRemoveCustomSegment(segment.id) }
                    )
                }
            }

            // Flash Parameters
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.flasher_options_header),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (activeDevice?.isNativeUsb == true) {
                            Text(
                                text = stringResource(R.string.flasher_native_usb_note),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(115200, 230400, 460800, 921600).forEach { rate ->
                                    FilterChip(
                                        selected = flasherState.flashBaud == rate,
                                        onClick = {
                                            onUpdateOptions(rate, flasherState.flashMode, flasherState.flashFreq, flasherState.rebootAfterFlash)
                                        },
                                        label = { Text("$rate", fontFamily = MonoFontFamily) }
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(stringResource(R.string.flasher_hard_reset_title), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    stringResource(R.string.flasher_hard_reset_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = flasherState.rebootAfterFlash,
                                onCheckedChange = {
                                    onUpdateOptions(flasherState.flashBaud, flasherState.flashMode, flasherState.flashFreq, it)
                                }
                            )
                        }
                    }
                }
            }

            // Flash Button + Progress
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { activeDevice?.let { onFlash(it) } },
                        enabled = activeDevice != null && hasSelectedFiles && !flasherState.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("flash_firmware_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Rounded.FlashOn, null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (flasherState.isBusy) R.string.flasher_button_busy else R.string.flasher_button_idle
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (flasherState.isBusy || flasherState.progress > 0f) {
                        LinearProgressIndicator(
                            progress = { flasherState.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    flasherState.statusError?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                                    RoundedCornerShape(8.dp)
                                )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = stringResource(R.string.label_error),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                    flasherState.statusSuccess?.let { ok ->
                        Text(ok, style = MaterialTheme.typography.bodySmall, color = codeColors.ok)
                    }
                }
            }

            // ROM Protocol Console Log
            if (flasherState.consoleLines.isNotEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.flasher_console_header),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(onClick = onClearConsole) {
                                    Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.cd_clear_logs), modifier = Modifier.size(18.dp))
                                }
                            }
                            flasherState.consoleLines.forEach { line ->
                                Text(
                                    text = line,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = when {
                                        line.startsWith("ERROR") -> MaterialTheme.colorScheme.error
                                        line.startsWith("OK") || line.startsWith("Flash complete") -> codeColors.ok
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun FlashSegmentCard(
    segment: FlashSegment,
    isRemovable: Boolean,
    isNarrow: Boolean = false,
    onPick: () -> Unit,
    onOffsetChange: (String) -> Unit,
    onClear: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val codeColors = LocalCodeColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = segment.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isRemovable) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.cd_remove_segment), modifier = Modifier.size(18.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = segment.offsetHex,
                    onValueChange = onOffsetChange,
                    label = { Text(stringResource(R.string.flasher_offset_label)) },
                    singleLine = true,
                    isError = segment.parsedOffset == null,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.width(if (isNarrow) 104.dp else 120.dp)
                )
                FilledTonalButton(
                    onClick = onPick,
                    contentPadding = PaddingValues(horizontal = if (isNarrow) 10.dp else 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pick_bin_${segment.id}")
                ) {
                    Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = segment.fileName ?: stringResource(R.string.flasher_select_bin),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (segment.uri != null) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.cd_clear_segment_file), modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (segment.uri != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val icon = when (segment.hasValidEspMagic) {
                        true -> Icons.Rounded.Verified
                        false -> Icons.Rounded.WarningAmber
                        null -> null
                    }
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (segment.hasValidEspMagic == true) codeColors.ok else codeColors.warn,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    val sizeLabel = PartitionTable.formatBytes(segment.sizeBytes)
                    Text(
                        text = when (segment.hasValidEspMagic) {
                            true -> stringResource(R.string.flasher_magic_valid, sizeLabel)
                            false -> stringResource(R.string.flasher_magic_invalid, sizeLabel)
                            null -> stringResource(R.string.flasher_magic_ready, sizeLabel)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
