package com.example.ui.screens

import com.example.ui.components.isShortWindow
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import androidx.compose.foundation.clickable
import com.example.domain.DecodeFrame
import com.example.hardware.AttachedUsbDevice
import com.example.hardware.SerialLogLevel
import com.example.hardware.SerialLogLine
import com.example.ui.components.NoUsbDeviceEmptyState
import com.example.ui.components.StatusLed
import com.example.ui.components.rememberFollowTail
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@Composable
fun MonitorScreen(
    devices: List<AttachedUsbDevice>,
    connectedDevice: AttachedUsbDevice?,
    baudRate: Int,
    logs: List<SerialLogLine>,
    statusMessage: String?,
    isUsbExclusiveBusy: Boolean = false,
    decodedBacktraces: Map<Long, List<DecodeFrame>> = emptyMap(),
    backtraceWarnings: Map<Long, String> = emptyMap(),
    onOpenDecodedFrame: (DecodeFrame) -> Unit = {},
    onRefreshUsb: () -> Unit,
    onConnect: (AttachedUsbDevice, Int) -> Unit,
    onDisconnect: () -> Unit,
    onChangeBaud: (Int) -> Unit,
    onPulseReset: () -> Unit,
    onEnterBootloader: () -> Unit,
    onSendCommand: (String, String) -> Unit,
    onClearLogs: () -> Unit,
    onExportLogs: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val codeColors = LocalCodeColors.current
    var selectedLevel by remember { mutableStateOf<SerialLogLevel?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var txInput by remember { mutableStateOf("") }
    var lineEnding by remember { mutableStateOf("\r\n") }
    var showBaudMenu by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var pausedSnapshot by remember { mutableStateOf<List<SerialLogLine>>(emptyList()) }

    val activeDisplayLogs = if (isPaused) pausedSnapshot else logs
    val hiddenWhilePaused = if (isPaused) {
        val lastSnapshotId = pausedSnapshot.lastOrNull()?.id ?: 0L
        logs.count { it.id > lastSnapshotId }
    } else 0

    val filteredLogs = remember(activeDisplayLogs, selectedLevel, searchQuery) {
        activeDisplayLogs.filter { line ->
            val matchLevel = selectedLevel == null || line.level == selectedLevel
            val matchSearch = searchQuery.isBlank() ||
                line.text.contains(searchQuery, ignoreCase = true) ||
                line.tag.contains(searchQuery, ignoreCase = true)
            matchLevel && matchSearch
        }
    }

    val listState = rememberLazyListState()
    val tail = rememberFollowTail(listState, filteredLogs, enabled = !isPaused)

    val isNativeUsbDevice = (connectedDevice ?: devices.firstOrNull())?.isNativeUsb == true

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onExportLogs(uri)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isShort = isShortWindow()
        val isWide = maxWidth >= 840.dp && !isShort
        val maxContentWidth = if (isWide) 1280.dp else 900.dp
        val twoPanes = isShort && maxWidth >= 480.dp

        val connectionCard: @Composable () -> Unit = {
            // Connection Header Card (single-row on wide tablets, stacked on phones)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val deviceInfoBlock: @Composable (Modifier) -> Unit = { m ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = m
                        ) {
                            StatusLed(active = connectedDevice != null)
                            Column {
                                Text(
                                    text = connectedDevice?.chipLabel ?: devices.firstOrNull()?.chipLabel ?: stringResource(R.string.monitor_title_fallback),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        connectedDevice != null && connectedDevice.isNativeUsb ->
                                            stringResource(R.string.monitor_status_native_usb, connectedDevice.vidPidHex)
                                        connectedDevice != null ->
                                            stringResource(R.string.monitor_status_uart, connectedDevice.vidPidHex, baudRate)
                                        devices.isNotEmpty() ->
                                            stringResource(
                                                R.string.monitor_status_detected,
                                                pluralStringResource(R.plurals.devices_detected, devices.size, devices.size),
                                                devices.first().vidPidHex
                                            )
                                        else -> stringResource(R.string.monitor_status_disconnected)
                                    },
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    val baudAndRefreshBlock: @Composable () -> Unit = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!isNativeUsbDevice) {
                                Box {
                                    OutlinedButton(
                                        onClick = { showBaudMenu = true },
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("baud_rate_button")
                                    ) {
                                        Text(
                                            text = "$baudRate",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showBaudMenu,
                                        onDismissRequest = { showBaudMenu = false }
                                    ) {
                                        listOf(9600, 57600, 115200, 230400, 460800, 921600).forEach { rate ->
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.monitor_baud_item, rate), fontFamily = MonoFontFamily) },
                                                onClick = {
                                                    onChangeBaud(rate)
                                                    showBaudMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = onRefreshUsb,
                                modifier = Modifier.testTag("monitor_refresh_usb_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, stringResource(R.string.cd_refresh_usb))
                            }
                        }
                    }

                    val connectControlsBlock: @Composable (Modifier) -> Unit = { m ->
                        Row(
                            modifier = m,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (connectedDevice == null) {
                                Button(
                                    onClick = { devices.firstOrNull()?.let { onConnect(it, baudRate) } },
                                    enabled = devices.isNotEmpty() && !isUsbExclusiveBusy,
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = if (isShort) 6.dp else 12.dp, vertical = 8.dp),
                                    modifier = (if (isWide) Modifier else Modifier.weight(1.2f))
                                        .testTag("monitor_connect_button")
                                ) {
                                    if (!isShort) {
                                        Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = stringResource(if (isUsbExclusiveBusy) R.string.monitor_flashing else R.string.action_connect),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Button(
                                    onClick = onDisconnect,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = if (isShort) 6.dp else 12.dp, vertical = 8.dp),
                                    modifier = (if (isWide) Modifier else Modifier.weight(1.2f))
                                        .testTag("monitor_disconnect_button")
                                ) {
                                    if (!isShort) {
                                        Icon(Icons.Rounded.LinkOff, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = stringResource(R.string.action_disconnect),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = onPulseReset,
                                enabled = connectedDevice != null,
                                shape = RoundedCornerShape(6.dp),
                                modifier = if (isWide) Modifier else Modifier.weight(0.85f),
                                contentPadding = PaddingValues(horizontal = if (isShort) 6.dp else 10.dp, vertical = 8.dp)
                            ) {
                                if (!isShort) {
                                    Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text("EN", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = onEnterBootloader,
                                enabled = connectedDevice != null,
                                shape = RoundedCornerShape(6.dp),
                                modifier = if (isWide) Modifier else Modifier.weight(0.95f),
                                contentPadding = PaddingValues(horizontal = if (isShort) 6.dp else 10.dp, vertical = 8.dp)
                            ) {
                                if (!isShort) {
                                    Icon(Icons.Rounded.SystemUpdateAlt, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                }
                                Text("BOOT", maxLines = 1)
                            }
                        }
                    }

                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            deviceInfoBlock(Modifier.weight(1f))
                            baudAndRefreshBlock()
                            connectControlsBlock(Modifier)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            deviceInfoBlock(Modifier.weight(1f))
                            baudAndRefreshBlock()
                        }
                        connectControlsBlock(Modifier.fillMaxWidth())
                    }

                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        val logActions: @Composable () -> Unit = {
                IconButton(
                    onClick = {
                        if (!isPaused) {
                            pausedSnapshot = logs
                            isPaused = true
                        } else {
                            isPaused = false
                        }
                    },
                    modifier = Modifier.testTag("monitor_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = stringResource(
                            if (isPaused) R.string.cd_resume_logs else R.string.cd_pause_logs
                        ),
                        tint = if (isPaused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = {
                    onClearLogs()
                    pausedSnapshot = emptyList()
                }, modifier = Modifier.testTag("clear_logs_button")) {
                    Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.cd_clear_logs))
                }
                IconButton(
                    onClick = { exportLauncher.launch("esp_serial_${System.currentTimeMillis()}.log") },
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier.testTag("export_logs_button")
                ) {
                    Icon(Icons.Rounded.Download, stringResource(R.string.cd_export_logs))
                }
        }
        val searchRow: @Composable () -> Unit = {
            // Search + Log Filter Chips + Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = stringResource(
                                if (isShort) R.string.monitor_filter_short else R.string.monitor_filter_placeholder
                            ),
                            maxLines = 1,
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("monitor_search_input")
                )
                if (!isShort || twoPanes) logActions()
            }
        }
        val chipsRow: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedLevel == null,
                    onClick = { selectedLevel = null },
                    label = { Text(stringResource(R.string.label_all_upper)) }
                )
                listOf(
                    SerialLogLevel.ERROR,
                    SerialLogLevel.WARN,
                    SerialLogLevel.INFO,
                    SerialLogLevel.DEBUG
                ).forEach { lvl ->
                    FilterChip(
                        selected = selectedLevel == lvl,
                        onClick = { selectedLevel = if (selectedLevel == lvl) null else lvl },
                        label = { Text(lvl.code, fontFamily = MonoFontFamily) }
                    )
                }
                if (isPaused) {
                    FilterChip(
                        selected = true,
                        onClick = { isPaused = false },
                        label = {
                            Text(
                                text = if (hiddenWhilePaused > 0) {
                                    stringResource(R.string.monitor_paused_count, hiddenWhilePaused)
                                } else {
                                    stringResource(R.string.monitor_paused)
                                },
                                fontFamily = MonoFontFamily
                            )
                        }
                    )
                }
                if (isShort && !twoPanes) logActions()
            }
        }
        val console: @Composable (Modifier) -> Unit = { m ->
            Box(modifier = m.testTag("monitor_log_area")) {
            // Console Viewport
            if (devices.isEmpty() && logs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    NoUsbDeviceEmptyState(onRefresh = onRefreshUsb)
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxSize()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(
                                    if (connectedDevice != null) R.string.monitor_empty_connected else R.string.monitor_empty_listening
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().nestedScroll(tail.connection),
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(filteredLogs, key = { it.id }) { line ->
                                val levelColor = when (line.level) {
                                    SerialLogLevel.ERROR -> MaterialTheme.colorScheme.error
                                    SerialLogLevel.WARN -> codeColors.warn
                                    SerialLogLevel.INFO -> codeColors.ok
                                    SerialLogLevel.DEBUG -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = line.timeLabel.take(8),
                                            fontFamily = MonoFontFamily,
                                            fontSize = 10.sp,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.alignByBaseline(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                        )
                                        Text(
                                            text = line.level.code,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.alignByBaseline(),
                                            color = levelColor
                                        )
                                        Text(
                                            text = "${line.tag}: ${line.text}",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.alignByBaseline(),
                                            color = levelColor
                                        )
                                    }
                                    val frames = decodedBacktraces[line.id]
                                    if (!frames.isNullOrEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Min)
                                                .padding(start = if (isWide) 52.dp else 16.dp, top = 4.dp, bottom = 4.dp)
                                                .background(
                                                    MaterialTheme.colorScheme.surfaceContainer,
                                                    RoundedCornerShape(4.dp)
                                                )
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .width(2.dp)
                                                    .fillMaxHeight()
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                frames.forEachIndexed { idx, frame ->
                                                    val loc = buildString {
                                                        if (!frame.file.isNullOrBlank()) {
                                                            append(frame.file)
                                                            if (frame.line != null) append(":${frame.line}")
                                                        }
                                                    }
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .then(
                                                                if (frame.isNavigable) {
                                                                    Modifier.clickable { onOpenDecodedFrame(frame) }
                                                                } else Modifier
                                                            )
                                                            .padding(vertical = 2.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Text(
                                                            text = "#$idx ${frame.function.ifBlank { frame.address }}",
                                                            fontFamily = MonoFontFamily,
                                                            fontSize = 10.sp,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        if (loc.isNotEmpty()) {
                                                            Text(
                                                                text = loc,
                                                                fontFamily = MonoFontFamily,
                                                                fontSize = 10.sp,
                                                                color = if (frame.isNavigable) MaterialTheme.colorScheme.secondary
                                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        val btWarning = backtraceWarnings[line.id]
                                        if (!btWarning.isNullOrBlank()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(IntrinsicSize.Min)
                                                    .padding(start = if (isWide) 52.dp else 16.dp, top = 4.dp, bottom = 4.dp)
                                                    .background(
                                                        codeColors.warn.copy(alpha = 0.12f),
                                                        RoundedCornerShape(4.dp)
                                                    )
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(2.dp)
                                                        .fillMaxHeight()
                                                        .background(codeColors.warn)
                                                )
                                                Text(
                                                    text = btWarning,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = codeColors.warn,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
                if (!isPaused && !tail.following && filteredLogs.isNotEmpty()) {
                    // Over the log: in the chip row it was cut off on phones.
                    FilledTonalButton(
                        onClick = { tail.following = true },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp)
                            .testTag("jump_to_latest_button")
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_jump_to_latest), maxLines = 1)
                    }
                }
            }
        }
        val commandBar: @Composable () -> Unit = {
            // TX Command Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = txInput,
                    onValueChange = { txInput = it },
                    placeholder = {
                        Text(
                            text = stringResource(
                                if (isShort) R.string.monitor_command_short else R.string.monitor_command_placeholder
                            ),
                            maxLines = 1,
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("serial_tx_input")
                )
                OutlinedButton(
                    onClick = {
                        lineEnding = when (lineEnding) {
                            "\r\n" -> "\n"
                            "\n" -> ""
                            else -> "\r\n"
                        }
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = when (lineEnding) {
                            "\r\n" -> "CRLF"
                            "\n" -> "LF"
                            else -> "RAW"
                        },
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Button(
                    onClick = {
                        if (txInput.isNotEmpty()) {
                            onSendCommand(txInput, lineEnding)
                            txInput = ""
                        }
                    },
                    enabled = connectedDevice != null && txInput.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = Modifier.testTag("serial_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.cd_send_command), modifier = Modifier.size(18.dp))
                }
            }
        }

        if (twoPanes) {
            // Phone in landscape: controls on the left, log at full height on the right.
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(0.42f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    connectionCard()
                    commandBar()
                    searchRow()
                }
                Column(modifier = Modifier.weight(0.58f)) {
                    chipsRow()
                    console(Modifier.weight(1f).fillMaxWidth())
                }
            }
        } else if (isShort) {
            // Half of a split screen: only what is needed to follow the log.
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusLed(active = connectedDevice != null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = connectedDevice?.chipLabel ?: devices.firstOrNull()?.chipLabel ?: stringResource(R.string.monitor_title_fallback),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onPulseReset, enabled = connectedDevice != null) {
                        Icon(Icons.Rounded.RestartAlt, "EN")
                    }
                    if (connectedDevice != null) {
                        IconButton(onClick = onDisconnect) {
                            Icon(Icons.Rounded.LinkOff, stringResource(R.string.action_disconnect))
                        }
                    } else {
                        IconButton(
                            onClick = { devices.firstOrNull()?.let { onConnect(it, baudRate) } },
                            enabled = devices.isNotEmpty() && !isUsbExclusiveBusy
                        ) {
                            Icon(Icons.Rounded.Link, stringResource(R.string.action_connect))
                        }
                    }
                }
                chipsRow()
                console(Modifier.weight(1f).fillMaxWidth().padding(bottom = 6.dp))
            }
        } else {
        Column(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxSize()
                .padding(horizontal = if (isWide) 16.dp else 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
                connectionCard()
                searchRow()
                chipsRow()
                console(Modifier.weight(1f).fillMaxWidth())
                commandBar()
            Spacer(modifier = Modifier.height(2.dp))
        }
        }
    }
}
