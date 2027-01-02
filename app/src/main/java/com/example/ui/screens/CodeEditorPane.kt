package com.example.ui.screens

import com.example.ui.components.isShortWindow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.example.ui.components.isKeyboardTakingRoom
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ProjectFileEntity
import com.example.domain.EditorTools
import com.example.domain.EspSnippets
import com.example.domain.ProjectPaths
import com.example.ui.components.EditorSearchBar
import com.example.ui.components.AddToProjectDialog
import com.example.ui.components.RenameFileDialog
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import com.example.ui.components.CodeEditorController
import com.example.ui.components.EditorShortcut
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import com.example.ui.components.LineMarks
import com.example.ui.components.SoraCodeEditor
import com.example.domain.Assist
import androidx.compose.ui.text.style.TextOverflow
import com.example.domain.CodeAssist
import com.example.ui.theme.LocalCodeColors
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.mutableIntStateOf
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
    onRenameFile: (String) -> Unit = {},
    onCreateComponent: (String) -> Unit = {},
    onAddDependency: (String, String) -> Unit = { _, _ -> },
    assist: CodeAssist = CodeAssist(),
    onAssist: (String, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    val activeProblemLines = remember(editorState.selectedFilePath, fileProblemLines) {
        val norm = editorState.selectedFilePath.replace('\\', '/').trimStart('/')
        fileProblemLines[norm]
            ?: fileProblemLines.entries.firstOrNull { norm.endsWith(it.key) }?.value
            ?: emptyMap()
    }
    val editor = remember { CodeEditorController() }
    LaunchedEffect(editorState.jumpEventId) {
        val line = editorState.highlightLine ?: return@LaunchedEffect
        if (editorState.jumpEventId > 0L) editor.jumpToLine(line)
    }
    var cursor by remember(editorState.selectedFileId) { mutableIntStateOf(0) }
    var selecting by remember(editorState.selectedFileId) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Where the keyboard lands when it leaves the code.
    val leaveTarget = remember { FocusRequester() }
    val hostView = LocalView.current
    val inputMode = LocalInputModeManager.current

    var searchOpen by remember { mutableStateOf(false) }
    var showReplace by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var matchIndex by remember { mutableIntStateOf(0) }
    val matches = remember(editorState.draftContent, query, searchOpen) {
        if (searchOpen && EditorTools.gotoLine(query) == null) EditorTools.findMatches(editorState.draftContent, query)
        else emptyList()
    }
    val current = if (matches.isEmpty()) -1 else matchIndex.coerceIn(0, matches.lastIndex)
    val searching = if (searchOpen && EditorTools.gotoLine(query) == null) query else ""
    LaunchedEffect(searching, editorState.selectedFileId) { editor.search(searching) }

    fun showMatch(index: Int, list: List<IntRange> = matches) {
        if (list.isEmpty()) return
        matchIndex = Math.floorMod(index, list.size)
        editor.select(list[matchIndex].first, list[matchIndex].last + 1)
    }
    fun apply(edit: EditorTools.Edit) {
        editor.expect(edit.text, edit.cursor)
        onDraftChange(edit.text)
    }

    val cmake = editorState.selectedFilePath.endsWith(".txt") || editorState.selectedFilePath.endsWith(".cmake")
    val draft = editorState.draftContent
    val path = editorState.selectedFilePath
    val suggestions = remember(draft, cursor, selecting, cmake, focused, editorState.isPreviewMode, assist, path) {
        val at = cursor.coerceAtMost(draft.length)
        if (!focused || editorState.isPreviewMode || selecting) emptyList()
        else Assist.suggestions(assist, path, draft, at).ifEmpty { EditorTools.completions(draft, at, cmake) }
    }
    LaunchedEffect(path, draft, cursor) { onAssist(draft, cursor.coerceAtMost(draft.length)) }
    val diagnostics = if (assist.diagnosticsPath == path) assist.diagnostics else emptyList()
    val cursorLine = remember(draft, cursor) { Assist.position(draft, cursor).first + 1 }

    val configuration = LocalConfiguration.current
    val tabLabels = remember(files) { ProjectPaths.tabLabels(files.map { it.relativePath }) }
    val snippets = remember(editorState.selectedFilePath) {
        if (editorState.selectedFilePath.endsWith(".txt") || editorState.selectedFilePath.endsWith(".cmake")) {
            EspSnippets.cmakeSnippets
        } else {
            EspSnippets.cSnippets
        }
    }

    // With the keyboard open in landscape there is as little room as in a low window.
    val isShort = isShortWindow() ||
        (isKeyboardTakingRoom() && configuration.screenWidthDp > configuration.screenHeightDp)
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
                        enabled = editorState.undoStack.isNotEmpty() && !editorState.isPreviewMode,
                        modifier = Modifier.testTag("editor_undo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.cd_undo), modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = editorState.redoStack.isNotEmpty() && !editorState.isPreviewMode,
                        modifier = Modifier.testTag("editor_redo_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.cd_redo), modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            searchOpen = !searchOpen
                        },
                        modifier = Modifier
                            .focusRequester(leaveTarget)
                            .testTag("editor_search_button")
                    ) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.cd_search), modifier = Modifier.size(20.dp))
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
                    if (configuration.screenWidthDp >= 420) Text(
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
                    IconButton(
                        onClick = { showRenameDialog = true },
                        enabled = editorState.selectedFileId != null,
                        modifier = Modifier.testTag("rename_file_button")
                    ) {
                        Icon(
                            Icons.Rounded.DriveFileRenameOutline,
                            stringResource(R.string.cd_rename_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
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

        val searchBar: @Composable () -> Unit = {
            val line = EditorTools.gotoLine(query)
            EditorSearchBar(
                query = query,
                replacement = replacement,
                showReplace = showReplace,
                status = when {
                    line != null -> "↵"
                    query.isEmpty() -> ""
                    else -> "${current + 1}/${matches.size}"
                },
                onQueryChange = {
                    query = it
                    matchIndex = 0
                    val target = EditorTools.gotoLine(it)
                    if (target != null) {
                        val start = EditorTools.lineStart(editorState.draftContent, target)
                        editor.select(start, start)
                    } else {
                        showMatch(0, EditorTools.findMatches(editorState.draftContent, it))
                    }
                },
                onReplacementChange = { replacement = it },
                onToggleReplace = { showReplace = !showReplace },
                onPrevious = { showMatch(current - 1) },
                onNext = { showMatch(current + 1) },
                onReplace = {
                    if (current >= 0 && editorState.isPreviewMode) onTogglePreview()
                    if (current >= 0) apply(EditorTools.replaceRange(editorState.draftContent, matches[current], replacement))
                },
                onReplaceAll = {
                    if (matches.isNotEmpty()) {
                        if (editorState.isPreviewMode) onTogglePreview()
                        val text = EditorTools.replaceAll(editorState.draftContent, query, replacement)
                        apply(EditorTools.Edit(text, cursor.coerceAtMost(text.length)))
                    }
                },
                onClose = {
                    searchOpen = false
                    editor.focus()
                }
            )
        }
        val suggestionStrip: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp)
                    .testTag("editor_suggestions"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                suggestions.forEach { word ->
                    SuggestionChip(
                        onClick = { apply(EditorTools.complete(draft, cursor.coerceAtMost(draft.length), word)) },
                        shape = RoundedCornerShape(6.dp),
                        label = { Text(word, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }

        // In a low window search and suggestions take the file row, never extra height.
        if (isShort && searchOpen) {
            // The header gives its room to the search bar, drawn below.
        } else if (isShort && suggestions.isNotEmpty()) {
            suggestionStrip()
        } else if (isShort && isWide) {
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

        // Always at this one place: drawn elsewhere it would be a new field and lose its cursor.
        if (searchOpen) searchBar()

        // Main Code Surface
        val errorMark = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.50f).toArgb()
        val warnMark = LocalCodeColors.current.warn.copy(alpha = 0.14f).toArgb()
        val targetMark = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.70f).toArgb()
        val marks = remember(activeProblemLines, diagnostics, editorState.highlightLine, errorMark, warnMark, targetMark) {
            val target = editorState.highlightLine?.let { mapOf(it to targetMark) }.orEmpty()
            val problems = activeProblemLines + Assist.marks(diagnostics)
            LineMarks(target + problems.mapValues { if (it.value) errorMark else warnMark })
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("code_area")
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            SoraCodeEditor(
                controller = editor,
                fileKey = editorState.selectedFileId,
                text = editorState.draftContent,
                filePath = editorState.selectedFilePath,
                readOnly = editorState.isPreviewMode,
                marks = marks,
                onTextChange = onDraftChange,
                onCursorChange = { at, range ->
                    cursor = at
                    selecting = range
                },
                onFocusChange = { focused = it },
                onShortcut = { shortcut ->
                    when (shortcut) {
                        EditorShortcut.LEAVE -> {
                            // Buttons refuse the focus in touch mode, and Esc alone does not leave it.
                            inputMode.requestInputMode(InputMode.Keyboard)
                            hostView.findFocus()?.clearFocus()
                            // The button is not on screen while search takes the toolbar's place.
                            runCatching { leaveTarget.requestFocus() }
                        }
                        EditorShortcut.UNDO -> if (!editorState.isPreviewMode) onUndo()
                        EditorShortcut.REDO -> if (!editorState.isPreviewMode) onRedo()
                        EditorShortcut.SAVE -> onSaveFile()
                        EditorShortcut.SEARCH -> searchOpen = true
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("code_editor")
            )
        }

        // One line of clangd: the problem under the cursor, or why there is no help yet.
        val problem = Assist.highlight(diagnostics, cursorLine)
        val assistLine = problem?.let { stringResource(R.string.editor_problem_line, it.line, it.message) }
            ?: assist.notice
        if (!isShort && assistLine.isNotEmpty() && Assist.isSource(path)) {
            Text(
                text = assistLine,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (problem?.severity == "error") MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("editor_diagnostic")
            )
        }

        if (!isShort && suggestions.isNotEmpty()) suggestionStrip()

        // No room for snippets in a low window
        if (!isShort && suggestions.isEmpty()) {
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
                        onClick = {
                            if (editorState.isPreviewMode) onTogglePreview()
                            onInsertSnippet(snippet.code)
                        },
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
        AddToProjectDialog(
            onAddFile = onAddFile,
            onCreateComponent = onCreateComponent,
            onAddDependency = onAddDependency,
            onDismiss = { showAddDialog = false }
        )
    }

    if (showRenameDialog) {
        RenameFileDialog(editorState.selectedFilePath, onRenameFile) { showRenameDialog = false }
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
