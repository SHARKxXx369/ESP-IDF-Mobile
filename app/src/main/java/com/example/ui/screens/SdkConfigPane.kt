package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.SdkConfigCategory
import com.example.domain.SdkConfigEntry
import com.example.domain.SdkConfigParser
import com.example.domain.SdkConfigValue
import com.example.ui.theme.MonoFontFamily

@Composable
fun SdkConfigPane(
    sdkConfigContent: String,
    onUpdateEntry: (String, SdkConfigValue) -> Unit,
    onOpenMenuconfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<SdkConfigCategory?>(null) }

    val entries = remember(sdkConfigContent) { SdkConfigParser.parse(sdkConfigContent) }
    val choiceKeysSet = remember {
        (SdkConfigParser.flashSizeChoiceKeys +
            SdkConfigParser.flashModeChoiceKeys +
            SdkConfigParser.logLevelChoiceKeys).toSet()
    }
    val nonChoiceEntries = remember(entries) {
        entries.filterNot { it.key in choiceKeysSet }
    }

    val currentFlashSizeMb = remember(sdkConfigContent) { SdkConfigParser.readFlashSizeMb(sdkConfigContent) }
    val currentFlashMode = remember(sdkConfigContent) { SdkConfigParser.readFlashMode(sdkConfigContent) }
    val currentLogLevel = remember(sdkConfigContent) { SdkConfigParser.readLogLevel(sdkConfigContent) }

    val showFlashSizeChoice = (selectedCategory == null || selectedCategory == SdkConfigCategory.FLASHER) &&
        (query.isBlank() || "flash size".contains(query, true) || "CONFIG_ESPTOOLPY_FLASHSIZE".contains(query, true))
    val showFlashModeChoice = (selectedCategory == null || selectedCategory == SdkConfigCategory.FLASHER) &&
        (query.isBlank() || "flash mode".contains(query, true) || "CONFIG_ESPTOOLPY_FLASHMODE".contains(query, true))
    val showLogLevelChoice = (selectedCategory == null || selectedCategory == SdkConfigCategory.LOGGING) &&
        (query.isBlank() || "log level".contains(query, true) || "CONFIG_LOG_DEFAULT_LEVEL".contains(query, true))

    val filtered = remember(nonChoiceEntries, query, selectedCategory) {
        nonChoiceEntries.filter { entry ->
            val matchCat = selectedCategory == null || entry.category == selectedCategory
            val matchQuery = query.isBlank() ||
                entry.key.contains(query, ignoreCase = true) ||
                entry.label.contains(query, ignoreCase = true)
            matchCat && matchQuery
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Button(
            onClick = onOpenMenuconfig,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                .testTag("open_menuconfig")
        ) {
            Text(stringResource(R.string.menuconfig_open))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.sdkconfig_search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("sdkconfig_search_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text(stringResource(R.string.label_all)) }
            )
            SdkConfigCategory.entries.forEach { cat ->
                val count = nonChoiceEntries.count { it.category == cat } +
                    when (cat) {
                        SdkConfigCategory.FLASHER -> 2
                        SdkConfigCategory.LOGGING -> 1
                        else -> 0
                    }
                if (count > 0) {
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showFlashSizeChoice) {
                item(key = "choice_flash_size") {
                    ChoiceGroupCard(
                        title = stringResource(R.string.sdkconfig_flash_size_title),
                        subtitle = "CONFIG_ESPTOOLPY_FLASHSIZE_*MB=y",
                        options = SdkConfigParser.flashSizeMbOptions.map { "${it}MB" },
                        selectedOption = currentFlashSizeMb?.let { "${it}MB" } ?: "4MB",
                        onSelect = { opt ->
                            onUpdateEntry("CONFIG_ESPTOOLPY_FLASHSIZE_$opt", SdkConfigValue.BoolVal(true))
                        }
                    )
                }
            }
            if (showFlashModeChoice) {
                item(key = "choice_flash_mode") {
                    ChoiceGroupCard(
                        title = stringResource(R.string.sdkconfig_flash_mode_title),
                        subtitle = "CONFIG_ESPTOOLPY_FLASHMODE_*=y",
                        options = SdkConfigParser.flashModeOptions,
                        selectedOption = currentFlashMode ?: "DIO",
                        onSelect = { opt ->
                            onUpdateEntry("CONFIG_ESPTOOLPY_FLASHMODE_$opt", SdkConfigValue.BoolVal(true))
                        }
                    )
                }
            }
            if (showLogLevelChoice) {
                item(key = "choice_log_level") {
                    ChoiceGroupCard(
                        title = stringResource(R.string.sdkconfig_log_level_title),
                        subtitle = "CONFIG_LOG_DEFAULT_LEVEL_*=y",
                        options = SdkConfigParser.logLevelOptions,
                        selectedOption = currentLogLevel ?: "INFO",
                        onSelect = { opt ->
                            onUpdateEntry("CONFIG_LOG_DEFAULT_LEVEL_$opt", SdkConfigValue.BoolVal(true))
                        }
                    )
                }
            }
            items(filtered, key = { it.key }) { entry ->
                SdkConfigCard(
                    entry = entry,
                    onUpdate = { newValue -> onUpdateEntry(entry.key, newValue) }
                )
            }
            if (filtered.isEmpty() && !showFlashSizeChoice && !showFlashModeChoice && !showLogLevelChoice) {
                item {
                    Text(
                        text = stringResource(R.string.sdkconfig_no_matches),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChoiceGroupCard(
    title: String,
    subtitle: String,
    options: List<String>,
    selectedOption: String,
    onSelect: (String) -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Text(
                    text = selectedOption,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { opt ->
                    FilterChip(
                        selected = opt.equals(selectedOption, ignoreCase = true),
                        onClick = { onSelect(opt) },
                        label = {
                            Text(
                                text = opt,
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

@Composable
private fun SdkConfigCard(
    entry: SdkConfigEntry,
    onUpdate: (SdkConfigValue) -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = entry.key,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                when (val valObj = entry.value) {
                    is SdkConfigValue.BoolVal -> {
                        Switch(
                            checked = valObj.enabled,
                            onCheckedChange = { onUpdate(SdkConfigValue.BoolVal(it)) }
                        )
                    }
                    else -> {
                        Text(
                            text = when (valObj) {
                                is SdkConfigValue.StringVal -> valObj.value
                                is SdkConfigValue.IntVal -> if (valObj.isHex) "0x${valObj.value.toString(16)}" else valObj.value.toString()
                                else -> ""
                            },
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Enum chip selector when options exist
            if (entry.options.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                val currentStr = when (val v = entry.value) {
                    is SdkConfigValue.StringVal -> v.value
                    is SdkConfigValue.IntVal -> v.value.toString()
                    else -> ""
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    entry.options.forEach { opt ->
                        FilterChip(
                            selected = opt.equals(currentStr, ignoreCase = true),
                            onClick = {
                                val nextVal = when (entry.value) {
                                    is SdkConfigValue.IntVal -> SdkConfigValue.IntVal(opt.toLongOrNull() ?: 0L)
                                    else -> SdkConfigValue.StringVal(opt)
                                }
                                onUpdate(nextVal)
                            },
                            label = {
                                Text(
                                    text = opt,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            } else if (entry.value is SdkConfigValue.IntVal || entry.value is SdkConfigValue.StringVal) {
                var draft by remember(entry.value) {
                    mutableStateOf(
                        when (val v = entry.value) {
                            is SdkConfigValue.StringVal -> v.value
                            is SdkConfigValue.IntVal -> if (v.isHex) "0x${v.value.toString(16)}" else v.value.toString()
                            else -> ""
                        }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { next ->
                        draft = next
                        when (val orig = entry.value) {
                            is SdkConfigValue.StringVal -> onUpdate(SdkConfigValue.StringVal(next))
                            is SdkConfigValue.IntVal -> {
                                val parsed = if (next.startsWith("0x", ignoreCase = true)) {
                                    next.substring(2).toLongOrNull(16)
                                } else next.toLongOrNull()
                                if (parsed != null) onUpdate(SdkConfigValue.IntVal(parsed, orig.isHex || next.startsWith("0x", true)))
                            }
                            else -> {}
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
