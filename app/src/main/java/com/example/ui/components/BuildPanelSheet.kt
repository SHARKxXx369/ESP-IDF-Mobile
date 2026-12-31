package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.BuildProblem
import com.example.domain.BuildRunState
import com.example.domain.PartitionTable
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.BuildPanelUiState
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildPanelSheet(
    state: BuildPanelUiState,
    onSelectTab: (Int) -> Unit,
    onOpenProblem: (BuildProblem) -> Unit,
    onCancel: () -> Unit,
    onFlashNow: () -> Unit,
    onCopiedLog: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCancelFlashDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 840.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        BuildPanelContent(
            state = state,
            onSelectTab = onSelectTab,
            onOpenProblem = onOpenProblem,
            onCancelClicked = {
                if (state.runState.isFlashPhase) {
                    showCancelFlashDialog = true
                } else {
                    onCancel()
                }
            },
            onFlashNow = onFlashNow,
            onCopiedLog = onCopiedLog,
            onDismiss = onDismiss
        )
    }

    if (showCancelFlashDialog) {
        AlertDialog(
            onDismissRequest = { showCancelFlashDialog = false },
            title = { Text("Cancel flashing?") },
            text = {
                Text("Interrupting a flash in progress leaves incomplete firmware on the chip. You can re-flash safely afterwards.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelFlashDialog = false
                        onCancel()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Cancel flash")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCancelFlashDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) {
                    Text("Keep flashing")
                }
            }
        )
    }
}

@Composable
private fun BuildPanelContent(
    state: BuildPanelUiState,
    onSelectTab: (Int) -> Unit,
    onOpenProblem: (BuildProblem) -> Unit,
    onCancelClicked: () -> Unit,
    onFlashNow: () -> Unit,
    onCopiedLog: () -> Unit,
    onDismiss: () -> Unit
) {
    val codeColors = LocalCodeColors.current
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.84f)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Cancel/Close
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = runStateTitle(state.runState),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    state.progress?.takeIf { it.total > 0 }?.let {
                        append("${it.done}/${it.total} steps")
                    }
                    if (state.elapsedS > 0.0) {
                        if (isNotEmpty()) append(" • ")
                        append(String.format(Locale.US, "%.1fs", state.elapsedS))
                    }
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.runState.isActive) {
                OutlinedButton(
                    onClick = onCancelClicked,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.testTag("cancel_build_button")
                ) {
                    Icon(Icons.Rounded.Cancel, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_cancel_build))
                }
            } else {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_close_dialog))
                }
            }
        }

        // Progress Indicator
        if (state.runState.isActive) {
            val fraction = when (val r = state.runState) {
                is BuildRunState.Building -> r.progress?.takeIf { it.total > 0 }?.fraction
                is BuildRunState.Flashing -> r.progress
                else -> null
            }
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // Prominent hint banner when present
        if (!state.hint.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = state.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // App size / partition usage when build finished
        state.size?.takeIf { it.partitionBytes > 0L }?.let { sz ->
            val pct = sz.usedPercent
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "App size",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${PartitionTable.formatBytes(sz.appBytes)} / ${PartitionTable.formatBytes(sz.partitionBytes)} ($pct%)",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (pct > 95) MaterialTheme.colorScheme.error else codeColors.ok
                        )
                    }
                    LinearProgressIndicator(
                        progress = { sz.usedFraction.coerceIn(0f, 1f) },
                        color = if (pct > 95) MaterialTheme.colorScheme.error else codeColors.ok,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // No-board banner with manual Flash now button (never auto-flashes on attach)
        if (state.awaitingBoardToFlash) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = codeColors.ok.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, codeColors.ok.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Usb, null, tint = codeColors.ok, modifier = Modifier.size(20.dp))
                        Text(
                            text = stringResource(R.string.msg_compiled_connect_board),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onFlashNow,
                        modifier = Modifier.testTag("flash_compiled_now_button")
                    ) {
                        Icon(Icons.Rounded.FlashOn, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_flash_now), maxLines = 1)
                    }
                }
            }
        }

        // Tabs: Problems / Log
        val problemsCount = state.errors.size + state.warnings.size
        PrimaryTabRow(
            selectedTabIndex = state.activeTabIndex,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            indicator = {
                TabRowDefaults.PrimaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(state.activeTabIndex, matchContentSize = true),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        ) {
            Tab(
                selected = state.activeTabIndex == 0,
                onClick = { onSelectTab(0) },
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("build_tab_problems"),
                text = { Text("Problems ($problemsCount)") }
            )
            Tab(
                selected = state.activeTabIndex == 1,
                onClick = { onSelectTab(1) },
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("build_tab_log"),
                text = { Text("Log (${state.logLines.size})") }
            )
        }

        if (state.activeTabIndex == 0) {
            ProblemsList(
                errors = state.errors,
                warnings = state.warnings,
                onOpenProblem = onOpenProblem,
                modifier = Modifier.weight(1f)
            )
        } else {
            BuildLogView(
                lines = state.logLines,
                onCopy = {
                    clipboard.setText(AnnotatedString(state.logLines.joinToString("\n")))
                    onCopiedLog()
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ProblemsList(
    errors: List<BuildProblem>,
    warnings: List<BuildProblem>,
    onOpenProblem: (BuildProblem) -> Unit,
    modifier: Modifier = Modifier
) {
    val all = remember(errors, warnings) { errors + warnings }
    val codeColors = LocalCodeColors.current

    if (all.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                text = "No compiler errors or warnings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        items(all) { problem ->
            val isError = problem.severity.equals("error", ignoreCase = true) ||
                problem.severity.equals("fatal", ignoreCase = true)
            val accent = if (isError) MaterialTheme.colorScheme.error else codeColors.warn
            val cardBg = if (isError) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            } else {
                codeColors.warn.copy(alpha = 0.10f)
            }
            val msgColor = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val navigable = problem.isNavigable

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = cardBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .then(
                        if (navigable) Modifier.clickable { onOpenProblem(problem) } else Modifier
                    )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.WarningAmber,
                        contentDescription = if (isError) "Error" else "Warning",
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = problem.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = msgColor
                        )
                        val loc = buildString {
                            if (!problem.projectName.isNullOrBlank()) {
                                append("[${problem.projectName}] ")
                            }
                            if (!problem.file.isNullOrBlank()) {
                                append(problem.file)
                                if (problem.line != null) append(":${problem.line}")
                                if (problem.column != null) append(":${problem.column}")
                                if (!navigable) append(" (ESP-IDF)")
                            }
                        }
                        if (loc.isNotEmpty()) {
                            Text(
                                text = loc,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (navigable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildLogView(
    lines: List<String>,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var autoScroll by remember { mutableStateOf(true) }

    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf true
            lastVisible >= info.totalItemsCount - 2
        }
    }

    LaunchedEffect(listState.isScrollInProgress, isAtBottom) {
        if (listState.isScrollInProgress && !isAtBottom) {
            autoScroll = false
        } else if (isAtBottom) {
            autoScroll = true
        }
    }

    LaunchedEffect(lines.size, autoScroll) {
        if (autoScroll && lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!autoScroll && lines.isNotEmpty()) {
                FilterChip(
                    selected = true,
                    onClick = {
                        autoScroll = true
                        coroutineScope.launch { listState.animateScrollToItem(lines.lastIndex) }
                    },
                    label = { Text("Jump to latest") }
                )
            } else {
                Text(
                    text = "Showing last ${lines.size} lines (cap 2000)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalButton(
                onClick = onCopy,
                enabled = lines.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("copy_build_log_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.cd_copy_build_log), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copy")
            }
        }

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
        ) {
            if (lines.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No build output yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(lines) { _, line ->
                        val color = when {
                            line.contains("error:", ignoreCase = true) || line.startsWith("[ERROR]") ->
                                MaterialTheme.colorScheme.error
                            line.contains("warning:", ignoreCase = true) ->
                                LocalCodeColors.current.warn
                            line.startsWith("[IDF Studio]") ->
                                MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Text(
                            text = line,
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = color
                        )
                    }
                }
            }
        }
    }
}

private fun runStateTitle(state: BuildRunState): String = when (state) {
    BuildRunState.Idle -> "Build Panel"
    BuildRunState.Saving -> "Saving draft..."
    is BuildRunState.Uploading -> "Uploading ${state.projectName}..."
    is BuildRunState.Building -> "Building (${state.status})..."
    is BuildRunState.Downloading -> "Downloading artifacts..."
    is BuildRunState.Probing -> "Probing ${state.deviceLabel}..."
    is BuildRunState.Flashing -> state.segmentLabel?.let { "Flashing $it..." } ?: "Flashing..."
    is BuildRunState.Verifying -> state.segmentLabel?.let { "Verifying $it MD5..." } ?: "Verifying MD5..."
    is BuildRunState.Done -> if (state.awaitingBoard) "Build ready to flash" else "Build & Run complete"
    is BuildRunState.Failed -> "Failed: ${state.message}"
    is BuildRunState.Cancelled -> state.message
}
