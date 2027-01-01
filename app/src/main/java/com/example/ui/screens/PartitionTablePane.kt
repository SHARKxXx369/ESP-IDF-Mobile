package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.PartitionEntry
import com.example.domain.PartitionTable
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@Composable
fun PartitionTablePane(
    partitionsCsv: String,
    flashSizeMb: Int,
    onChangeFlashSize: (Int) -> Unit,
    onSavePartitions: (List<PartitionEntry>) -> Unit,
    modifier: Modifier = Modifier
) {
    val entries = remember(partitionsCsv) { PartitionTable.parseCsv(partitionsCsv) }
    val issues = remember(entries, flashSizeMb) { PartitionTable.validate(entries, flashSizeMb) }
    val totalFlashBytes = flashSizeMb.toLong() * 1024L * 1024L
    val usedBytes = entries.maxOfOrNull { it.endOffset } ?: PartitionTable.PARTITION_TABLE_END
    val codeColors = LocalCodeColors.current

    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDeleteIndex by remember { mutableStateOf<Int?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Flash Size Selector + Visual Map
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.partitions_map_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${PartitionTable.formatBytes(usedBytes)} / ${flashSizeMb} MB",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (usedBytes > totalFlashBytes) MaterialTheme.colorScheme.error else codeColors.ok
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Proportional visual memory bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    ) {
                        entries.forEachIndexed { idx, p ->
                            val frac = (p.size.toFloat() / totalFlashBytes.toFloat()).coerceAtLeast(0.02f)
                            val color = when {
                                p.type == "app" -> MaterialTheme.colorScheme.primary
                                p.subType == "nvs" || p.subType == "phy" || p.subType == "ota" -> codeColors.warn
                                else -> MaterialTheme.colorScheme.secondary
                            }
                            Box(
                                modifier = Modifier
                                    .weight(frac)
                                    .fillMaxSize()
                                    .padding(end = if (idx < entries.lastIndex) 1.5.dp else 0.dp)
                                    .background(color)
                            )
                        }
                        val remaining = (totalFlashBytes - usedBytes).coerceAtLeast(0L)
                        if (remaining > 0L) {
                            Spacer(modifier = Modifier.weight(remaining.toFloat() / totalFlashBytes.toFloat()))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LegendItem(stringResource(R.string.partitions_legend_app), MaterialTheme.colorScheme.primary)
                        LegendItem(stringResource(R.string.partitions_legend_nvs), codeColors.warn)
                        LegendItem(stringResource(R.string.partitions_legend_data), MaterialTheme.colorScheme.secondary)
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(2, 4, 8, 16).forEach { mb ->
                            FilterChip(
                                selected = flashSizeMb == mb,
                                onClick = { onChangeFlashSize(mb) },
                                label = { Text("${mb} MB") }
                            )
                        }
                    }
                }
            }
        }

        // Validation Status Banner
        item {
            if (issues.isEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = codeColors.ok, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.partitions_all_aligned),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        issues.forEach { issue ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                Text(
                                    text = issue.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showAddDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_partition_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.partitions_action_add))
                }
                FilledTonalButton(
                    onClick = { onSavePartitions(PartitionTable.autoAlign(entries)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("auto_align_partitions_button")
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.partitions_action_auto_align))
                }
            }
        }

        // Partition Rows
        itemsIndexed(entries, key = { idx, p -> "${idx}_${p.name}" }) { index, entry ->
            val accent = when {
                entry.type == "app" -> MaterialTheme.colorScheme.primary
                entry.subType == "nvs" || entry.subType == "phy" || entry.subType == "ota" -> codeColors.warn
                else -> MaterialTheme.colorScheme.secondary
            }
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(40.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(accent)
                        )
                        Column {
                            Text(
                                text = entry.name,
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${entry.type} / ${entry.subType}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent
                            )
                            Text(
                                text = "@ ${PartitionTable.formatHex(entry.offset)}  •  ${PartitionTable.formatBytes(entry.size)} (${PartitionTable.formatHex(entry.size)})",
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = { pendingDeleteIndex = index }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_partition),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddPartitionDialog(
            nextSuggestedOffset = PartitionTable.alignUp(usedBytes, PartitionTable.DATA_ALIGN),
            onDismiss = { showAddDialog = false },
            onAdd = { newEntry ->
                showAddDialog = false
                onSavePartitions(entries + newEntry)
            }
        )
    }

    pendingDeleteIndex?.let { delIdx ->
        val entry = entries.getOrNull(delIdx)
        if (entry != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteIndex = null },
                title = { Text(stringResource(R.string.partitions_delete_title)) },
                text = { Text(stringResource(R.string.partitions_delete_message, entry.name, entry.type, entry.subType)) },
                confirmButton = {
                    Button(
                        onClick = {
                            onSavePartitions(entries.filterIndexed { i, _ -> i != delIdx })
                            pendingDeleteIndex = null
                        },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) { Text(stringResource(R.string.action_delete)) }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingDeleteIndex = null },
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) { Text(stringResource(R.string.action_cancel)) }
                }
            )
        }
    }
}

@Composable
private fun LegendItem(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AddPartitionDialog(
    nextSuggestedOffset: Long,
    onDismiss: () -> Unit,
    onAdd: (PartitionEntry) -> Unit
) {
    var name by remember { mutableStateOf("littlefs") }
    var type by remember { mutableStateOf("data") }
    var subType by remember { mutableStateOf("littlefs") }
    var sizeText by remember { mutableStateOf("0x100000") }
    var offsetText by remember { mutableStateOf(PartitionTable.formatHex(nextSuggestedOffset)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.partitions_add_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.partitions_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PartitionTable.validTypes.forEach { t ->
                        FilterChip(
                            selected = type == t,
                            onClick = {
                                type = t
                                subType = if (t == "app") "ota_0" else "spiffs"
                            },
                            label = { Text(t) }
                        )
                    }
                }
                OutlinedTextField(
                    value = subType,
                    onValueChange = { subType = it },
                    label = { Text(stringResource(R.string.partitions_field_subtype)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = offsetText,
                        onValueChange = { offsetText = it },
                        label = { Text(stringResource(R.string.partitions_field_offset)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sizeText,
                        onValueChange = { sizeText = it },
                        label = { Text(stringResource(R.string.partitions_field_size)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedOff = PartitionTable.parseSizeOrOffset(offsetText) ?: nextSuggestedOffset
                    val parsedSize = PartitionTable.parseSizeOrOffset(sizeText) ?: 0x10000L
                    onAdd(
                        PartitionEntry(
                            id = "${System.currentTimeMillis()}_$name",
                            name = name.trim().ifBlank { "custom" },
                            type = type,
                            subType = subType.trim().ifBlank { if (type == "app") "ota_0" else "spiffs" },
                            offset = parsedOff,
                            size = parsedSize
                        )
                    )
                }
            ) { Text(stringResource(R.string.action_add)) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
