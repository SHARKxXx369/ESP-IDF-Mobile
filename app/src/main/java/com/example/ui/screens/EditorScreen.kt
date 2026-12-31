package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
    onUpdateSdkConfig: (String, SdkConfigValue) -> Unit,
    onSavePartitions: (List<PartitionEntry>) -> Unit,
    onChangeFlashSize: (Int) -> Unit,
    onConfirmPartitionResize: (Boolean) -> Unit,
    onDismissPartitionResize: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (activeProject == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.error_no_active_project),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 900.dp)
        ) {
            // Project Context Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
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
                        text = buildString {
                            if (idfLabel != null) append("IDF $idfLabel • ")
                            append("${activeProject.flashSizeMb} MB Flash")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ChipTargetBadge(label = target.displayName)
                Spacer(modifier = Modifier.width(8.dp))
                BuildRunSplitButton(
                    isBusy = isBuildBusy,
                    onRun = onBuildRun,
                    compact = true
                )
            }

            PrimaryTabRow(
                selectedTabIndex = tabIndex,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                listOf("Code", "sdkconfig.defaults", "Partitions").forEachIndexed { idx, label ->
                    Tab(
                        selected = tabIndex == idx,
                        onClick = { tabIndex = idx },
                        modifier = Modifier.testTag("editor_tab_${label.lowercase()}"),
                        text = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    )
                }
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
                    modifier = Modifier.weight(1f)
                )
                1 -> SdkConfigPane(
                    sdkConfigContent = sdkConfigContent,
                    onUpdateEntry = onUpdateSdkConfig,
                    modifier = Modifier.weight(1f)
                )
                else -> PartitionTablePane(
                    partitionsCsv = partitionsContent,
                    flashSizeMb = activeProject.flashSizeMb,
                    onChangeFlashSize = onChangeFlashSize,
                    onSavePartitions = onSavePartitions,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (pendingPartitionResize != null) {
        AlertDialog(
            onDismissRequest = onDismissPartitionResize,
            title = { Text("Custom partition table detected") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Changing flash size to ${pendingPartitionResize.newFlashSizeMb} MB will NOT silently overwrite your custom partitions.csv. Review the proposed table below:",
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Keep current partitions.csv")
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmPartitionResize(true) }) {
                    Text("Replace table")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissPartitionResize) {
                    Text("Cancel")
                }
            }
        )
    }
}
