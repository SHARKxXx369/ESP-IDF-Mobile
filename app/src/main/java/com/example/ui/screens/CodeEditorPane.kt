package com.example.ui.screens

import com.example.ui.components.isShortWindow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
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

@OptIn(ExperimentalLayoutApi::class)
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

    val configuration = LocalConfiguration.current
    // With the keyboard open in landscape there is as little room as in a low window.
    val isShort = isShortWindow() ||
        (WindowInsets.isImeVisible && configuration.screenWidthDp > configuration.screenHeightDp)
    val isWide = configuration.screenWidthDp >= 600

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
                        text = stringResource(
                            if (editorState.isPreviewMode) R.string.editor_mode_highlighted else R.string.editor_mode_editing
                        ),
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
            // Viewport of the code: padding, numbers, divider and gap take 73 dp.
            val editorMinWidth = (maxWidth - 73.dp).coerceAtLeast(0.dp)
            val hScrollState = rememberScrollState()
            val viewportHeight = constraints.maxHeight
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(vScrollState)
                    .padding(12.dp)
            ) {
                if (editorState.isPreviewMode) {
                    Box(Modifier.horizontalScroll(hScrollState)) {
                        SyntaxCodeViewer(
                            content = editorState.draftContent,
                            filePath = editorState.selectedFilePath,
                            problemLines = activeProblemLines,
                            highlightLine = editorState.highlightLine
                        )
                    }
                } else {
                    val linesCount = editorState.draftContent.count { it == '\n' } + 1
                    val codeStyle = TextStyle(fontFamily = MonoFontFamily, fontSize = 12.sp, lineHeight = 18.sp)
                    var field by remember(editorState.selectedFileId) {
                        mutableStateOf(TextFieldValue(editorState.draftContent))
                    }
                    // Undo, snippets and reloads change the draft from outside; keep the cursor.
                    val value = if (field.text == editorState.draftContent) field
                    else field.copy(text = editorState.draftContent, composition = null)
                    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                    var focused by remember { mutableStateOf(false) }
                    val cursor = remember { BringIntoViewRequester() }
                    // Follow the cursor when it moves and when the keyboard shrinks the viewport.
                    LaunchedEffect(value.selection, layout, viewportHeight, focused) {
                        val result = layout ?: return@LaunchedEffect
                        if (!focused) return@LaunchedEffect
                        val offset = value.selection.end.coerceIn(0, result.layoutInput.text.length)
                        val margin = with(density) { 24.dp.toPx() }
                        cursor.bringIntoView(result.getCursorRect(offset).inflate(margin))
                    }
                    val errorColor = MaterialTheme.colorScheme.error
                    val warnColor = com.example.ui.theme.LocalCodeColors.current.warn
                    val currentColor = MaterialTheme.colorScheme.onBackground
                    val numberColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    Row {
                        // One Text with the same style as the code, so numbers can never drift.
                        Text(
                            text = buildAnnotatedString {
                                for (i in 1..linesCount) {
                                    val isErr = activeProblemLines[i]
                                    val color = when {
                                        isErr == true -> errorColor
                                        isErr == false -> warnColor
                                        editorState.highlightLine == i -> currentColor
                                        else -> numberColor
                                    }
                                    withStyle(SpanStyle(color = color)) { append(i.toString()) }
                                    if (i < linesCount) append('\n')
                                }
                            },
                            style = codeStyle,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(38.dp).padding(end = 8.dp).testTag("line_numbers")
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(layout?.let { with(density) { it.size.height.toDp() } } ?: (linesCount * 18).dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        // Only the code scrolls sideways; the numbers stay put.
                        Box(Modifier.weight(1f).horizontalScroll(hScrollState)) {
                            BasicTextField(
                                value = value,
                                onValueChange = {
                                    field = it
                                    if (it.text != editorState.draftContent) onDraftChange(it.text)
                                },
                                textStyle = codeStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                onTextLayout = { layout = it },
                                // Only a minimum width: long lines scroll sideways instead of wrapping.
                                modifier = Modifier
                                    .widthIn(min = editorMinWidth)
                                    .bringIntoViewRequester(cursor)
                                    .onFocusChanged { focused = it.isFocused }
                                    .testTag("code_editor_textfield")
                            )
                        }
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
                    text = stringResource(R.string.editor_snippets_label),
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
            title = { Text(stringResource(R.string.editor_add_file_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.editor_add_file_hint),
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
                ) { Text(stringResource(R.string.action_create)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAddDialog = false },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.editor_delete_file_title)) },
            text = { Text(stringResource(R.string.editor_delete_file_message, editorState.selectedFilePath)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteFile()
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}
