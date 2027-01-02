package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.domain.MenuNode
import com.example.domain.MenuRow
import com.example.domain.MenuValues
import com.example.domain.Menuconfig
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.MenuPhase
import com.example.ui.viewmodel.MenuconfigState

@Composable
fun MenuconfigDialog(
    state: MenuconfigState,
    onEnter: (MenuNode) -> Unit,
    onUp: () -> Boolean,
    onSet: (String, Any) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MenuNode?>(null) }
    var choosing by remember { mutableStateOf<MenuNode?>(null) }
    var helping by remember { mutableStateOf<MenuNode?>(null) }

    val leave = { if (state.dirty) confirmDiscard = true else onClose() }
    // Back and Esc go up one menu before leaving.
    val back = {
        if (query.isNotEmpty()) query = "" else if (!onUp()) leave()
    }

    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag("menuconfig"), color = MaterialTheme.colorScheme.surface) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 960.dp).fillMaxSize().padding(horizontal = 12.dp)) {
                    val current = state.path.lastOrNull()?.let { Menuconfig.find(state.menus, it) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = back) {
                            Icon(
                                if (state.path.isEmpty()) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                current?.title ?: "menuconfig",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                state.projectName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.phase == MenuPhase.READY) {
                            Button(onClick = onSave, enabled = state.dirty, modifier = Modifier.testTag("menuconfig_save")) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }

                    when (state.phase) {
                        MenuPhase.LOADING, MenuPhase.SAVING -> Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(state.message, style = MaterialTheme.typography.bodySmall)
                        }

                        MenuPhase.FAILED -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)
                        ) {
                            Text(
                                state.message,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            TextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
                        }

                        else -> {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                placeholder = { Text(stringResource(R.string.menuconfig_search)) },
                                modifier = Modifier.fillMaxWidth().testTag("menuconfig_search")
                            )
                            if (state.message.isNotEmpty()) {
                                Text(
                                    state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            val rows = if (query.isNotBlank()) {
                                Menuconfig.search(state.menus, state.values, query)
                            } else {
                                Menuconfig.shown(current?.children ?: state.menus, state.values).map { MenuRow(it) }
                            }
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(rows, key = { it.node.id }) { row ->
                                    MenuLine(
                                        row = row,
                                        values = state.values,
                                        onEnter = { query = ""; onEnter(it) },
                                        onSet = onSet,
                                        onEdit = { editing = it },
                                        onChoose = { choosing = it },
                                        onHelp = { helping = it }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { node ->
        var draft by remember(node.id) { mutableStateOf(state.values.text(node)) }
        val range = state.values.ranges[node.name]
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(node.title) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (node.type == "int") KeyboardType.Number else KeyboardType.Ascii,
                        autoCorrectEnabled = false
                    ),
                    supportingText = range?.let { (low, high) ->
                        {
                            val show = { n: Double ->
                                if (node.type == "hex") "0x" + java.lang.Long.toHexString(n.toLong()) else n.toLong().toString()
                            }
                            Text("${show(low)} – ${show(high)}")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("menuconfig_value")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    node.name?.let { onSet(it, if (node.type == "string") draft else draft.trim()) }
                    editing = null
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    choosing?.let { choice ->
        AlertDialog(
            onDismissRequest = { choosing = null },
            title = { Text(choice.title) },
            text = {
                LazyColumn {
                    items(Menuconfig.shown(choice.children, state.values), key = { it.id }) { option ->
                        val pick = {
                            option.name?.let { onSet(it, true) }
                            choosing = null
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = pick),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = state.values.isOn(option), onClick = pick)
                            Text(option.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { choosing = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    helping?.let { node ->
        AlertDialog(
            onDismissRequest = { helping = null },
            title = { Text(node.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    node.name?.let {
                        Text("CONFIG_$it", fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(node.help.orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { helping = null }) { Text(stringResource(R.string.action_ok)) }
            }
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.menuconfig_discard)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onClose() }) {
                    Text(stringResource(R.string.action_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun MenuLine(
    row: MenuRow,
    values: MenuValues,
    onEnter: (MenuNode) -> Unit,
    onSet: (String, Any) -> Unit,
    onEdit: (MenuNode) -> Unit,
    onChoose: (MenuNode) -> Unit,
    onHelp: (MenuNode) -> Unit
) {
    val node = row.node
    val opens = Menuconfig.opens(node, values)
    val isBool = node.type == "bool" || (node.type == "menu" && values.values[node.name] is Boolean)
    // An option of a choice, found by searching: it can only be turned on.
    val option = row.choice != null
    val tap: () -> Unit = {
        when {
            opens -> onEnter(node)
            node.type == "choice" -> onChoose(node)
            option -> node.name?.let { onSet(it, true) }
            isBool -> node.name?.let { onSet(it, !values.isOn(node)) }
            node.type != "menu" -> onEdit(node)
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = tap).padding(vertical = 4.dp)
            .testTag("menu_${node.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(node.title, style = MaterialTheme.typography.bodyLarge)
            val below = when {
                node.type == "choice" -> values.selected(node)?.title
                node.type in listOf("int", "hex", "string", "float") -> values.text(node)
                else -> null
            }
            if (below != null) {
                Text(
                    below.ifEmpty { "\"\"" },
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (row.place.isNotEmpty()) {
                Text(
                    row.place,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (node.help != null) {
            IconButton(onClick = { onHelp(node) }) {
                Icon(
                    Icons.Rounded.Info,
                    contentDescription = stringResource(R.string.menuconfig_help),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (option) {
            RadioButton(selected = values.isOn(node), onClick = { node.name?.let { onSet(it, true) } })
        } else if (isBool) {
            Switch(checked = values.isOn(node), onCheckedChange = { on -> node.name?.let { onSet(it, on) } })
        }
        if (opens) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}
