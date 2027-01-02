package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoFontFamily

@Composable
fun EditorSearchBar(
    query: String,
    replacement: String,
    showReplace: Boolean,
    status: String,
    onQueryChange: (String) -> Unit,
    onReplacementChange: (String) -> Unit,
    onToggleReplace: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReplace: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Esc closes the search and Shift+Enter goes back, as on a computer.
    val keys = Modifier.onPreviewKeyEvent { event ->
        val action = when {
            event.key == Key.Escape -> onClose
            event.key == Key.Enter && event.isShiftPressed -> onPrevious
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) action()
        true
    }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).then(keys)) {
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(
                value = query,
                hint = stringResource(R.string.editor_search_hint),
                onValueChange = onQueryChange,
                onSubmit = onNext,
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("editor_search_field")
            )
            Text(
                status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp).testTag("editor_search_status")
            )
            SmallButton(Icons.Rounded.KeyboardArrowUp, R.string.cd_search_previous, onPrevious)
            SmallButton(Icons.Rounded.KeyboardArrowDown, R.string.cd_search_next, onNext)
            SmallButton(Icons.Rounded.SwapHoriz, R.string.cd_search_replace, onToggleReplace)
            SmallButton(Icons.Rounded.Close, R.string.cd_search_close, onClose)
        }
        if (showReplace) {
            Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(
                    value = replacement,
                    hint = stringResource(R.string.editor_replace_hint),
                    onValueChange = onReplacementChange,
                    onSubmit = onReplace,
                    modifier = Modifier.weight(1f).testTag("editor_replace_field")
                )
                TextButton(onClick = onReplace, modifier = Modifier.testTag("editor_replace_one")) {
                    Text(stringResource(R.string.editor_replace_one))
                }
                TextButton(onClick = onReplaceAll, modifier = Modifier.testTag("editor_replace_all")) {
                    Text(stringResource(R.string.editor_replace_all))
                }
            }
        }
    }
}

@Composable
private fun SmallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, stringResource(label), modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SearchField(
    value: String,
    hint: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontFamily = MonoFontFamily, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = modifier,
        decorationBox = { field ->
            Box(
                Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                if (value.isEmpty()) {
                    Text(hint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                field()
            }
        }
    )
}
