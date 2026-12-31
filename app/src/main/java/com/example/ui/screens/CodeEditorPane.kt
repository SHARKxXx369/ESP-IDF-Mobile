package com.example.ui.screens

import com.example.ui.components.isShortWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ProjectFileEntity
import com.example.domain.EspSnippets
import com.example.domain.ProjectPaths
import com.example.ui.components.SyntaxCodeViewer
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.EditorState

@Composable
fun CodeEditorPane(
    files: List<ProjectFileEntity>,
    editorState: EditorState,
    fileProblemLines: Map<String, Map<Int, Boolean>> = emptyMap(),
    onOpenFile: (ProjectFileEntity) -> Unit,
    onDraftChange: (String) -> Unit,
    onInsertSnippet: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTogglePreview: () -> Unit,
    onSaveFile: () -> Unit,
    onAddFile: (String) -> Unit,
    onDeleteFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var newFilePath by remember { mutableStateOf("main/sensor.c") }
    val vScrollState = rememberScrollState()
    val density = LocalDensity.current
    val activeProblemLines = remember(editorState.selectedFilePath, fileProblemLines) {
        val norm = editorState.selectedFilePath.replace('\\', '/').trimStart('/')
        fileProblemLines[norm]
            ?: fileProblemLines.entries.firstOrNull { norm.endsWith(it.key) }?.value
            ?: emptyMap()
    }
    LaunchedEffect(editorState.jumpEventId) {
        val line = editorState.highlightLine ?: return@LaunchedEffect
        if (editorState.jumpEventId > 0L && line > 1) {
            val targetPx = with(density) { ((line - 1).coerceAtLeast(0) * 18.dp.toPx()).toInt() }
            vScrollState.animateScrollTo(targetPx)
        }
    }

    val tabLabels = remember(files) { ProjectPaths.tabLabels(files.map { it.relativePath }) }
    val snippets = remember(editorState.selectedFilePath) {
        if (editorState.selectedFilePath.endsWith(".txt") || editorState.selectedFilePath.endsWith(".cmake")) {
            EspSnippets.cmakeSnippets
        } else {
            EspSnippets.cSnippets
        }
    }

    val isShort = isShortWindow()
    val isWide = LocalConfiguration.current.screenWidthDp >= 600

    Column(modifier = modifier.fillMaxSize()) {
        val fileTabs: @Composable (Modifier) -> Unit = { stripModifier ->
        // Minimalist VS Code / Eclipse file tab strip
        Row(
            modifier = stripModifier
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            files.forEach { file ->
                val selected = file.id == editorState.selectedFileId
                val shortName = tabLabels[file.relativePath] ?: file.relativePath
                val labelText = if (selected && editorState.isDirty) "$shortName ●" else shortName
                val requester = remember(file.id) { BringIntoViewRequester() }
                if (selected) LaunchedEffect(file.id) { requester.bringIntoView() }
                Column(
                    modifier = Modifier
                        .bringIntoViewRequester(requester)
                        .width(IntrinsicSize.Max)
                        .clickable { onOpenFile(file) }
                        .background(
                            if (selected) MaterialTheme.colorScheme.background
                            else MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = labelText,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.onBackground
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                if (selected) MaterialTheme.colorScheme.onSurface
                                else androidx.compose.ui.graphics.Color.Transparent
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
            IconButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_file_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.cd_add_file),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        }
        val historyButtons: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onUndo,
                        enabled = editorState.undoStack.isNotEmpty(),
                        modifier = Modifier.testTag("editor_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.cd_undo), modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = editorState.redoStack.isNotEmpty(),
                        modifier = Modifier.testTag("editor_redo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.cd_redo), modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = onTogglePreview,
                        modifier = Modifier.testTag("editor_toggle_preview")
                    ) {
                        Icon(
                            imageVector = if (editorState.isPreviewMode) Icons.Rounded.Edit else Icons.Rounded.Visibility,
                            contentDescription = stringResource(R.string.cd_toggle_preview),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = if (editorState.isPreviewMode) "Highlighted" else "Editing",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
        }
        val fileButtons: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (files.size > 1) {
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.testTag("delete_file_button")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                stringResource(R.string.cd_delete_file),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onSaveFile,
                        enabled = editorState.isDirty,
                        modifier = Modifier.testTag("save_file_button")
                    ) {
                        Icon(
                            Icons.Rounded.Save,
                            stringResource(R.string.cd_save_file),
                            tint = if (editorState.isDirty) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
        }

        if (isShort && isWide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                verticalAlignment = Alignment.CenterVertically
            ) {
                fileTabs(Modifier.weight(1f))
                historyButtons()
                fileButtons()
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        } else {
            fileTabs(Modifier.fillMaxWidth())
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            // Toolbar: Undo / Redo / Mode / Delete / Save
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                historyButtons()
                fileButtons()
            }
        }
        }

        // Main Code Surface
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("code_area")
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            val editorMinWidth = (maxWidth - 76.dp).coerceAtLeast(680.dp)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(vScrollState)
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                if (editorState.isPreviewMode) {
                    SyntaxCodeViewer(
                        content = editorState.draftContent,
                        filePath = editorState.selectedFilePath,
                        problemLines = activeProblemLines,
                        highlightLine = editorState.highlightLine
                    )
                } else {
                    val linesCount = editorState.draftContent.count { it == '\n' } + 1
                    Row {
                        Column(modifier = Modifier.width(38.dp).padding(end = 8.dp)) {
                            for (i in 1..linesCount) {
                                val isErr = activeProblemLines[i]
                                val numColor = when {
                                    isErr == true -> MaterialTheme.colorScheme.error
                                    isErr == false -> com.example.ui.theme.LocalCodeColors.current.warn
                                    editorState.highlightLine == i -> MaterialTheme.colorScheme.onBackground
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                }
                                Text(
                                    text = i.toString(),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = numColor
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height((linesCount * 18).dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        BasicTextField(
                            value = editorState.draftContent,
                            onValueChange = onDraftChange,
                            textStyle = TextStyle(
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .width(editorMinWidth)
                                .testTag("code_editor_textfield")
                        )
                    }
                }
            }
        }

        // No room for snippets in a low window
        if (!isShort) {
        // Snippet Quick-Insert Strip
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SNIPPETS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                snippets.forEach { snippet ->
                    SuggestionChip(
                        onClick = { onInsertSnippet(snippet.code) },
                        shape = RoundedCornerShape(6.dp),
                        label = {
                            Text(
                                text = snippet.label,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }
        }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Project File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a path relative to the project root (e.g., main/sensor.c or main/config.h).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedTextField(
                        value = newFilePath,
                        onValueChange = { newFilePath = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddFile(newFilePath)
                        showAddDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddDialog = false },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) { Text("Cancel") }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete file?") },
            text = { Text("Remove \"${editorState.selectedFilePath}\" from this project?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteFile()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) { Text("Cancel") }
            }
        )
    }
}
