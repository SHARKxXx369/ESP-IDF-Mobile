package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.git.GitChange
import com.example.git.GitUiState

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    tag: String,
    keyboard: KeyboardType = KeyboardType.Text,
    secret: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

@Composable
private fun Status(state: GitUiState) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.message.isNotEmpty()) {
        Text(state.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("git_message"))
    }
}

/** Commit, push and pull of one project. */
@Composable
fun GitDialog(
    projectName: String,
    state: GitUiState,
    onCommit: (message: String, name: String, email: String) -> Unit,
    onPush: (url: String, token: String) -> Unit,
    onPull: (url: String, token: String) -> Unit,
    onForgetToken: (url: String) -> Unit,
    onDismiss: () -> Unit
) {
    var url by remember(state.url) { mutableStateOf(state.url) }
    var token by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    // Kept while a commit fails; cleared once there is a new one.
    LaunchedEffect(state.lastCommit) { message = "" }
    var name by remember(state.name) { mutableStateOf(state.name) }
    var email by remember(state.email) { mutableStateOf(state.email) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Git · $projectName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Outside the scroll: the answer to a button is seen wherever the button is.
            Status(state)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${state.branch} · " + (state.lastCommit ?: stringResource(R.string.git_no_commits)),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    if (state.changes.isEmpty()) stringResource(R.string.git_clean)
                    else stringResource(R.string.git_changes, state.changes.size),
                    style = MaterialTheme.typography.titleSmall
                )
                state.changes.take(20).forEach { change ->
                    val mark = when (change.kind) {
                        GitChange.Kind.NEW -> "+"
                        GitChange.Kind.MODIFIED -> "~"
                        GitChange.Kind.DELETED -> "−"
                    }
                    Text("$mark ${change.path}", style = MaterialTheme.typography.labelSmall)
                }
                Field(message, { message = it }, R.string.git_message_label, "git_commit_message")
                Field(name, { name = it }, R.string.git_author, "git_author")
                Field(email, { email = it }, R.string.git_email, "git_email", KeyboardType.Email)
                Button(
                    onClick = { onCommit(message, name, email) },
                    enabled = !state.busy && state.changes.isNotEmpty(),
                    modifier = Modifier.testTag("git_commit")
                ) { Text(stringResource(R.string.git_commit)) }
                Field(url, { url = it }, R.string.git_url, "git_url", KeyboardType.Uri)
                Field(token, { token = it }, R.string.git_token, "git_token", KeyboardType.Password, secret = true)
                Text(
                    stringResource(if (state.hasToken) R.string.git_token_saved else R.string.git_token_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.hasToken) {
                    TextButton(onClick = { onForgetToken(url) }) { Text(stringResource(R.string.git_forget_token)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onPull(url, token); token = "" },
                        enabled = !state.busy && url.isNotBlank(),
                        modifier = Modifier.testTag("git_pull")
                    ) { Text(stringResource(R.string.git_pull)) }
                    Button(
                        onClick = { onPush(url, token); token = "" },
                        enabled = !state.busy && url.isNotBlank(),
                        modifier = Modifier.testTag("git_push")
                    ) { Text(stringResource(R.string.git_push)) }
                }
            }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.engine_close)) } }
    )
}

@Composable
fun CloneDialog(state: GitUiState, onClone: (url: String, token: String) -> Unit, onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!state.busy) onDismiss() },
        title = { Text(stringResource(R.string.git_clone_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(stringResource(R.string.import_trust_text), style = MaterialTheme.typography.bodySmall)
                Field(url, { url = it }, R.string.git_url, "clone_url", KeyboardType.Uri)
                Field(token, { token = it }, R.string.git_token_optional, "clone_token", KeyboardType.Password, secret = true)
                Status(state)
            }
        },
        confirmButton = {
            Button(
                onClick = { onClone(url, token) },
                enabled = !state.busy && url.isNotBlank(),
                modifier = Modifier.testTag("clone_confirm")
            ) { Text(stringResource(R.string.git_clone)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.busy) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
