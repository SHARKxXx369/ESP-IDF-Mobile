package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.EspProjectEntity
import com.example.domain.EspTarget
import com.example.domain.PinCaution
import com.example.domain.PinoutReference
import com.example.hardware.UsbBridgeDatabase
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@Composable
fun ToolsScreen(
    activeProject: EspProjectEntity?,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val codeColors = LocalCodeColors.current
    var selectedTarget by remember(activeProject?.targetId) {
        mutableStateOf(activeProject?.let { EspTarget.fromId(it.targetId) } ?: EspTarget.ESP32_S3)
    }
    var selectedPort by remember { mutableStateOf("/dev/ttyUSB0") }
    val pins = remember(selectedTarget) { PinoutReference.pinsFor(selectedTarget) }

    val cliCommands = remember(selectedTarget, selectedPort, activeProject?.baudRate) {
        val baud = activeProject?.baudRate ?: 115200
        listOf(
            "Set target" to "idf.py set-target ${selectedTarget.id}",
            "Configure" to "idf.py menuconfig",
            "Build firmware" to "idf.py build",
            "Flash + monitor" to "idf.py -p $selectedPort -b 460800 flash monitor",
            "Monitor only" to "idf.py -p $selectedPort -b $baud monitor",
            "Erase flash" to "idf.py -p $selectedPort erase-flash",
            "Flash via esptool" to "esptool.py --chip ${selectedTarget.id} -p $selectedPort -b 460800 write_flash 0x${selectedTarget.bootloaderOffset.toString(16)} bootloader.bin 0x8000 partition-table.bin 0x10000 app.bin"
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isTablet = maxWidth >= 720.dp
        val pinRows = remember(pins, isTablet) {
            if (isTablet) pins.chunked(2) else pins.map { listOf(it) }
        }
        val bridgeRows = remember(isTablet) {
            if (isTablet) UsbBridgeDatabase.knownBridges.chunked(2) else UsbBridgeDatabase.knownBridges.map { listOf(it) }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isTablet) 1140.dp else 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Theme Preference Card
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                                contentDescription = stringResource(R.string.cd_theme_toggle),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Column {
                                Text("Workbench Dark Theme", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (darkTheme) "VS Code Dark+ active" else "Eclipse Light+ active",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = darkTheme,
                            onCheckedChange = { onToggleTheme() },
                            modifier = Modifier.testTag("theme_toggle_switch")
                        )
                    }
                }
            }

            // Target Chip Selector
            item {
                Text(
                    text = "CHIP REFERENCE & CLI BUILDER",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(EspTarget.ESP32, EspTarget.ESP32_S3, EspTarget.ESP32_C3, EspTarget.ESP32_C6).forEach { chip ->
                        FilterChip(
                            selected = selectedTarget == chip,
                            onClick = {
                                selectedTarget = chip
                                selectedPort = if (chip.hasNativeUsb) "/dev/ttyACM0" else "/dev/ttyUSB0"
                            },
                            label = { Text(chip.displayName) }
                        )
                    }
                }
            }

            // Chip Specs Summary
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(selectedTarget.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            "${selectedTarget.arch} • ${selectedTarget.coresLabel} • Up to ${selectedTarget.maxMhz} MHz",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            "${selectedTarget.wirelessSummary} • Bootloader @ 0x${selectedTarget.bootloaderOffset.toString(16)}",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // idf.py CLI Command Builder
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            Text("idf.py Command Snippets", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        cliCommands.forEach { (title, cmd) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(cmd, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText(title, cmd))
                                        onCopied("Copied: $title")
                                    }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, stringResource(R.string.cd_copy_command), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            // GPIO Pinout & Strapping Pins
            item {
                Text(
                    text = "${selectedTarget.displayName} GPIO & STRAPPING PINS",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(pinRows, key = { row -> "${selectedTarget.id}_${row.joinToString("_") { it.gpio.toString() }}" }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { pin ->
                        val accent = when (pin.caution) {
                            PinCaution.SAFE -> codeColors.ok
                            PinCaution.STRAPPING -> codeColors.warn
                            PinCaution.USB -> MaterialTheme.colorScheme.secondary
                            PinCaution.FLASH_RESERVED -> MaterialTheme.colorScheme.error
                            PinCaution.INPUT_ONLY -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(56.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(accent.copy(alpha = 0.14f))
                                        .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "IO${pin.gpio}",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pin.primaryRole, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(pin.peripherals, fontFamily = MonoFontFamily, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (pin.note.isNotEmpty()) {
                                        Text(pin.note, style = MaterialTheme.typography.bodySmall, color = accent)
                                    }
                                }
                            }
                        }
                    }
                    if (isTablet && row.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // Supported USB Bridges
            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "SUPPORTED USB-TO-UART BRIDGES",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(bridgeRows, key = { row -> row.joinToString("_") { "${it.vendorId}_${it.productId}" } }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { bridge ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "%04X:%04X".format(bridge.vendorId, bridge.productId),
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bridge.chipName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                    Text(bridge.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (isTablet && row.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}
