package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

private enum class AddKind(val label: Int, val hint: Int) {
    FILE(R.string.add_kind_file, R.string.editor_add_file_hint),
    COMPONENT(R.string.add_kind_component, R.string.add_component_hint),
    DEPENDENCY(R.string.add_kind_dependency, R.string.add_dependency_hint)
}

/** One place to add a file or folder, a component of the project, or one from the registry. */
@Composable
fun AddToProjectDialog(
    onAddFile: (String) -> Unit,
    onCreateComponent: (String) -> Unit,
    onAddDependency: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var kind by remember { mutableIntStateOf(0) }
    var path by remember { mutableStateOf("main/sensor.c") }
    var component by remember { mutableStateOf("") }
    var dependency by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("*") }
    val selected = AddKind.entries[kind]
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_add_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AddKind.entries.forEach {
                        FilterChip(
                            selected = it == selected,
                            onClick = { kind = it.ordinal },
                            label = { Text(stringResource(it.label)) },
                            modifier = Modifier.testTag("add_kind_${it.name}")
                        )
                    }
                }
                Text(
                    stringResource(selected.hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val field = Modifier.fillMaxWidth().testTag("add_field")
                when (selected) {
                    AddKind.FILE -> OutlinedTextField(path, { path = it }, singleLine = true, modifier = field)
                    AddKind.COMPONENT -> OutlinedTextField(component, { component = it }, singleLine = true, modifier = field)
                    AddKind.DEPENDENCY -> {
                        OutlinedTextField(
                            dependency, { dependency = it }, singleLine = true, modifier = field,
                            placeholder = { Text("espressif/button") }
                        )
                        OutlinedTextField(
                            version, { version = it }, singleLine = true,
                            label = { Text(stringResource(R.string.add_dependency_version)) },
                            modifier = Modifier.fillMaxWidth().testTag("add_version_field")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (selected) {
                        AddKind.FILE -> onAddFile(path)
                        AddKind.COMPONENT -> onCreateComponent(component)
                        AddKind.DEPENDENCY -> onAddDependency(dependency, version)
                    }
                    onDismiss()
                },
                modifier = Modifier.testTag("add_confirm")
            ) { Text(stringResource(R.string.action_create.takeIf { selected != AddKind.DEPENDENCY } ?: R.string.action_add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
fun RenameFileDialog(current: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var path by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.editor_rename_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(path, { path = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("rename_field"))
            }
        },
        confirmButton = {
            Button(onClick = { onRename(path); onDismiss() }, modifier = Modifier.testTag("rename_confirm")) {
                Text(stringResource(R.string.action_rename))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}
