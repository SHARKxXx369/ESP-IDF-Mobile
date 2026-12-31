package com.example.ui.screens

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
    val coroutineScope = rememberCoroutineScope()
    var autoScrollEnabled by remember { mutableStateOf(true) }

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf true
            lastVisible >= info.totalItemsCount - 2
        }
    }

    // Pause autoscroll when user scrolls up; resume automatically when back at bottom
    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress && !isAtBottom) {
            autoScrollEnabled = false
        } else if (isAtBottom) {
            autoScrollEnabled = true
        }
    }

    val lastVisibleId = filteredLogs.lastOrNull()?.id
    LaunchedEffect(lastVisibleId, isPaused, autoScrollEnabled) {
        if (!isPaused && autoScrollEnabled && filteredLogs.isNotEmpty()) {
            listState.animateScrollToItem(filteredLogs.lastIndex)
        }
    }

    val isNativeUsbDevice = (connectedDevice ?: devices.firstOrNull())?.isNativeUsb == true

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) onExportLogs(uri)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isWide = maxWidth >= 840.dp
        val maxContentWidth = if (isWide) 1280.dp else 900.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = maxContentWidth)
                .padding(horizontal = if (isWide) 16.dp else 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
                                    text = connectedDevice?.chipLabel ?: devices.firstOrNull()?.chipLabel ?: "Serial Monitor",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        connectedDevice != null && connectedDevice.isNativeUsb ->
                                            "${connectedDevice.vidPidHex} • Native USB"
                                        connectedDevice != null ->
                                            "${connectedDevice.vidPidHex} • $baudRate 8N1"
                                        devices.isNotEmpty() ->
                                            "${devices.size} device(s) detected • ${devices.first().vidPidHex}"
                                        else -> "Disconnected • Waiting for USB-OTG"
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
                                                text = { Text("$rate baud", fontFamily = MonoFontFamily) },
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
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = (if (isWide) Modifier else Modifier.weight(1.2f))
                                        .testTag("monitor_connect_button")
                                ) {
                                    Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isUsbExclusiveBusy) "Flashing" else "Connect",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Button(
                                    onClick = onDisconnect,
                                    shape = RoundedCornerShape(6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = (if (isWide) Modifier else Modifier.weight(1.2f))
                                        .testTag("monitor_disconnect_button")
                                ) {
                                    Icon(Icons.Rounded.LinkOff, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Disconnect",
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
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("EN", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = onEnterBootloader,
                                enabled = connectedDevice != null,
                                shape = RoundedCornerShape(6.dp),
                                modifier = if (isWide) Modifier else Modifier.weight(0.95f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Rounded.SystemUpdateAlt, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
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

            // Search + Log Filter Chips + Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Filter tag or text...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("monitor_search_input")
                )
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
                    label = { Text("ALL") }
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
                                text = if (hiddenWhilePaused > 0) "PAUSED (+$hiddenWhilePaused)" else "PAUSED",
                                fontFamily = MonoFontFamily
                            )
                        }
                    )
                } else if (!autoScrollEnabled && filteredLogs.isNotEmpty()) {
                    FilterChip(
                        selected = true,
                        onClick = {
                            autoScrollEnabled = true
                            coroutineScope.launch {
                                listState.animateScrollToItem(filteredLogs.lastIndex)
                            }
                        },
                        label = {
                            Text("Jump to latest", fontFamily = MonoFontFamily)
                        }
                    )
                }
            }

            // Console Viewport
            if (devices.isEmpty() && logs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    NoUsbDeviceEmptyState(onRefresh = onRefreshUsb)
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                ) {
                    if (filteredLogs.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Listening on serial... Connect a board to view live output.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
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
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                        )
                                        Text(
                                            text = line.level.code,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = levelColor
                                        )
                                        Text(
                                            text = "${line.tag}: ${line.text}",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp,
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

            // TX Command Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = txInput,
                    onValueChange = { txInput = it },
                    placeholder = { Text("Send serial command...", style = MaterialTheme.typography.bodySmall) },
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
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
