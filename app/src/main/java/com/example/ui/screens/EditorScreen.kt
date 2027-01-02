package com.example.ui.screens

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.example.domain.CodeAssist
import com.example.ui.components.isKeyboardTakingRoom
import androidx.compose.ui.platform.LocalConfiguration
import com.example.ui.components.isShortWindow
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.EspProjectEntity
import com.example.data.local.ProjectFileEntity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import com.example.domain.BuildMode
import com.example.domain.EspTarget
import com.example.domain.PartitionEntry
import com.example.domain.SdkConfigValue
import com.example.ui.components.BuildRunSplitButton
import com.example.ui.components.ChipTargetBadge
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.EditorState
import com.example.ui.viewmodel.PendingPartitionResize

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    activeProject: EspProjectEntity?,
    files: List<ProjectFileEntity>,
    editorState: EditorState,
    pendingPartitionResize: PendingPartitionResize?,
    isBuildBusy: Boolean = false,
    fileProblemLines: Map<String, Map<Int, Boolean>> = emptyMap(),
    onBuildRun: (BuildMode) -> Unit = {},
    onOpenFile: (ProjectFileEntity) -> Unit,
    onDraftChange: (String) -> Unit,
    onInsertSnippet: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTogglePreview: () -> Unit,
    onSaveFile: () -> Unit,
    onAddFile: (String) -> Unit,
    onDeleteFile: () -> Unit,
    onRenameFile: (String) -> Unit = {},
    onCreateComponent: (String) -> Unit = {},
    onAddDependency: (String, String) -> Unit = { _, _ -> },
    onUpdateSdkConfig: (String, SdkConfigValue) -> Unit,
    onOpenMenuconfig: () -> Unit = {},
    assist: CodeAssist = CodeAssist(),
    onAssist: (String, Int) -> Unit = { _, _ -> },
    onSavePartitions: (List<PartitionEntry>) -> Unit,
    onChangeFlashSize: (Int) -> Unit,
    onConfirmPartitionResize: (Boolean) -> Unit,
    onDismissPartitionResize: () -> Unit,
    onOpenProjects: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (activeProject == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.error_no_active_project),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                androidx.compose.material3.Button(onClick = onOpenProjects) {
                    Text(stringResource(R.string.editor_go_projects))
                }
            }
        }
        return
    }

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(editorState.jumpEventId) {
        if (editorState.jumpEventId > 0L) tabIndex = 0
    }
    val target = EspTarget.fromId(activeProject.targetId)
    val sdkConfigContent = files.firstOrNull { it.relativePath == "sdkconfig.defaults" }?.content
        ?: files.firstOrNull { it.relativePath == "sdkconfig" }?.content.orEmpty()
    val partitionsContent = files.firstOrNull { it.relativePath == "partitions.csv" }?.content.orEmpty()

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isCompactPhone = maxWidth < 460.dp
        val isVeryNarrow = maxWidth < 360.dp
        val isWide = maxWidth >= 840.dp
        val isShort = isShortWindow()
        val typingInLowWindow = isKeyboardTakingRoom() &&
            LocalConfiguration.current.screenHeightDp < 600

        Column(modifier = Modifier.fillMaxSize()) {
            if (!isShort && !typingInLowWindow) {
            // Project Context Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isCompactPhone) 12.dp else 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = activeProject.name,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val idfLabel = activeProject.idfVersion.takeIf { it.isNotBlank() && it != "v5.3.1" }
                    Text(
                        text = if (idfLabel != null) {
                            stringResource(R.string.editor_idf_flash_mb, idfLabel, activeProject.flashSizeMb)
                        } else {
                            stringResource(R.string.editor_flash_mb, activeProject.flashSizeMb)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isVeryNarrow) {
                    ChipTargetBadge(label = target.displayName)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                BuildRunSplitButton(
                    isBusy = isBuildBusy,
                    onRun = onBuildRun,
                    compact = true
                )
            }
            }

            val tabLabels = if (isCompactPhone) {
                listOf(
                    stringResource(R.string.editor_tab_code),
                    "sdkconfig",
                    stringResource(R.string.editor_tab_partitions)
                )
            } else {
                listOf(
                    stringResource(R.string.editor_tab_code),
                    "sdkconfig.defaults",
                    stringResource(R.string.editor_tab_partitions)
                )
            }
            val tabs: @Composable () -> Unit = {
                tabLabels.forEachIndexed { idx, label ->
                    Tab(
                        selected = tabIndex == idx,
                        onClick = { tabIndex = idx },
                        selectedContentColor = MaterialTheme.colorScheme.onSurface,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("editor_tab_${listOf("code", "sdkconfig.defaults", "partitions")[idx]}"),
                        text = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
            val indicator: @Composable TabIndicatorScope.() -> Unit = {
                TabRowDefaults.PrimaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabIndex, matchContentSize = true),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (typingInLowWindow) {
                // Tabs and Run come back when the keyboard closes.
            } else if (isShort) {
                // One row instead of two: in a low window every row counts for the code.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrimaryScrollableTabRow(
                        selectedTabIndex = tabIndex,
                        modifier = Modifier.weight(1f),
                        edgePadding = 0.dp,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        indicator = indicator,
                        tabs = tabs
                    )
                    BuildRunSplitButton(isBusy = isBuildBusy, onRun = onBuildRun, compact = true)
                }
            } else {
                PrimaryTabRow(
                    selectedTabIndex = tabIndex,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    indicator = indicator,
                    tabs = tabs
                )
            }

            when (tabIndex) {
                0 -> CodeEditorPane(
                    files = files,
                    editorState = editorState,
                    fileProblemLines = fileProblemLines,
                    onOpenFile = onOpenFile,
                    onDraftChange = onDraftChange,
                    onInsertSnippet = onInsertSnippet,
                    onUndo = onUndo,
                    onRedo = onRedo,
                    onTogglePreview = onTogglePreview,
                    onSaveFile = onSaveFile,
                    onAddFile = onAddFile,
                    onDeleteFile = onDeleteFile,
                    onRenameFile = onRenameFile,
                    onCreateComponent = onCreateComponent,
                    onAddDependency = onAddDependency,
                    assist = assist,
                    onAssist = onAssist,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
                1 -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    SdkConfigPane(
                        sdkConfigContent = sdkConfigContent,
                        onUpdateEntry = onUpdateSdkConfig,
                        onOpenMenuconfig = onOpenMenuconfig,
                        modifier = Modifier
                            .widthIn(max = if (isWide) 1040.dp else 900.dp)
                            .fillMaxSize()
                    )
                }
                else -> Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    PartitionTablePane(
                        partitionsCsv = partitionsContent,
                        flashSizeMb = activeProject.flashSizeMb,
                        onChangeFlashSize = onChangeFlashSize,
                        onSavePartitions = onSavePartitions,
                        modifier = Modifier
                            .widthIn(max = if (isWide) 1040.dp else 900.dp)
                            .fillMaxSize()
                    )
                }
            }
        }
    }

    if (pendingPartitionResize != null) {
        AlertDialog(
            onDismissRequest = onDismissPartitionResize,
            title = { Text(stringResource(R.string.partition_resize_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.partition_resize_message, pendingPartitionResize.newFlashSizeMb),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = pendingPartitionResize.proposedCsv.trimEnd(),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onConfirmPartitionResize(false) },
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.partition_resize_keep))
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmPartitionResize(true) }) {
                    Text(stringResource(R.string.partition_resize_replace))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissPartitionResize,
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
