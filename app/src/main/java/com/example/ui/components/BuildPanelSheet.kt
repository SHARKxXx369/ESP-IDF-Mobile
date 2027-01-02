package com.example.ui.components

import androidx.compose.material3.BottomSheetDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
        dragHandle = if (isShortWindow()) null else ({ BottomSheetDefaults.DragHandle() }),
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
            title = { Text(stringResource(R.string.build_cancel_flash_title)) },
            text = {
                Text(stringResource(R.string.build_cancel_flash_message))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelFlashDialog = false
                        onCancel()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.build_cancel_flash_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCancelFlashDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) {
                    Text(stringResource(R.string.build_keep_flashing))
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
    val isShort = isShortWindow()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(if (isShort) 1f else 0.84f)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (isShort) 4.dp else 10.dp)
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
                val stepsText = state.progress?.takeIf { it.total > 0 }?.let {
                    stringResource(R.string.build_steps_progress, it.done, it.total)
                }
                val subtitle = buildString {
                    if (stepsText != null) append(stepsText)
                    if (state.elapsedS > 0.0) {
                        if (isNotEmpty()) append(" • ")
                        append(String.format(Locale.US, "%.1fs", state.elapsedS))
                    }
                    state.size?.takeIf { isShort && it.partitionBytes > 0L }?.let {
                        if (isNotEmpty()) append(" • ")
                        append("${PartitionTable.formatBytes(it.appBytes)} (${it.usedPercent}%)")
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
        state.size?.takeIf { !isShort && it.partitionBytes > 0L }?.let { sz ->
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
                            text = stringResource(R.string.build_app_size),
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
                text = { Text(stringResource(R.string.build_tab_problems, problemsCount)) }
            )
            Tab(
                selected = state.activeTabIndex == 1,
                onClick = { onSelectTab(1) },
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("build_tab_log"),
                text = { Text(stringResource(R.string.build_tab_log, state.logLines.size)) }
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
                text = stringResource(R.string.build_no_problems),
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
                        contentDescription = stringResource(if (isError) R.string.label_error else R.string.label_warning),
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
    val tail = rememberFollowTail(listState, lines)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!tail.following && lines.isNotEmpty()) {
                FilterChip(
                    selected = true,
                    onClick = { tail.following = true },
                    label = { Text(stringResource(R.string.action_jump_to_latest)) }
                )
            } else {
                Text(
                    text = stringResource(R.string.build_log_count, lines.size),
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
                Text(stringResource(R.string.action_copy))
            }
        }

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("build_log_area")
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
        ) {
            if (lines.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.build_log_empty),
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
                        .nestedScroll(tail.connection)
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
                            line.startsWith("[ESP-IDF Mobile]") ->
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

@Composable
private fun runStateTitle(state: BuildRunState): String = when (state) {
    BuildRunState.Idle -> stringResource(R.string.build_state_idle)
    BuildRunState.Saving -> stringResource(R.string.build_state_saving)
    is BuildRunState.Uploading -> stringResource(R.string.build_state_uploading, state.projectName)
    is BuildRunState.Building -> stringResource(R.string.build_state_building, state.status)
    is BuildRunState.Downloading -> stringResource(R.string.build_state_downloading)
    is BuildRunState.Probing -> stringResource(R.string.build_state_probing, state.deviceLabel)
    is BuildRunState.Flashing -> state.segmentLabel?.let {
        stringResource(R.string.build_state_flashing_seg, it)
    } ?: stringResource(R.string.build_state_flashing)
    is BuildRunState.Verifying -> state.segmentLabel?.let {
        stringResource(R.string.build_state_verifying_seg, it)
    } ?: stringResource(R.string.build_state_verifying)
    is BuildRunState.Done -> stringResource(
        if (state.awaitingBoard) R.string.build_state_ready_to_flash else R.string.build_state_complete
    )
    is BuildRunState.Failed -> stringResource(R.string.build_state_failed, state.message)
    is BuildRunState.Cancelled -> state.message
}
