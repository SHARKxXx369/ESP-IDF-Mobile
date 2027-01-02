package com.example.ui.components

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SemanticCodeColors

@Composable
fun ChipTargetBadge(
    label: String,
    accent: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Memory,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun StatusLed(
    active: Boolean,
    activeColor: Color = MaterialTheme.colorScheme.tertiary,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(
                if (active) activeColor else MaterialTheme.colorScheme.outline
            )
    )
}

@Composable
fun NoUsbDeviceEmptyState(
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_usb_empty_state_1798701163840)
    } else null

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.large,
            tonalElevation = 1.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // In low windows the picture would push the button out of view.
                if (LocalConfiguration.current.screenHeightDp >= 700) AsyncImage(
                    model = R.drawable.img_usb_empty_state_1798701163840,
                    contentDescription = stringResource(R.string.cd_usb_empty),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .heightIn(max = 200.dp)
                        .aspectRatio(16f / 10f)
                        .clip(MaterialTheme.shapes.medium)
                )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.usb_no_device_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.usb_no_device_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onRefresh,
                modifier = Modifier.testTag("usb_refresh_empty_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_scan_usb))
            }
        }
    }
    }
}

private val C_KEYWORDS = setOf(
    "if", "else", "for", "while", "do", "switch", "case", "break", "continue",
    "return", "static", "const", "typedef", "struct", "enum", "sizeof", "volatile",
    "extern", "NULL", "true", "false"
)

private val C_TYPES = setOf(
    "void", "int", "char", "uint8_t", "uint16_t", "uint32_t", "int8_t", "int32_t",
    "size_t", "bool", "esp_err_t", "esp_event_base_t", "QueueHandle_t",
    "wifi_init_config_t", "wifi_config_t", "gpio_config_t", "esp_chip_info_t"
)

fun highlightCodeLine(
    line: String,
    filePath: String,
    colors: SemanticCodeColors
): AnnotatedString = buildAnnotatedString {
    val trimmed = line.trimStart()
    val lower = filePath.lowercase()

    // Full-line comments
    if (trimmed.startsWith("//") || (trimmed.startsWith("#") && (lower.endsWith(".csv") || lower.endsWith("sdkconfig") || lower.endsWith(".txt")))) {
        append(line)
        addStyle(SpanStyle(color = colors.comment), 0, line.length)
        return@buildAnnotatedString
    }

    // C Preprocessor directive
    if (trimmed.startsWith("#") && (lower.endsWith(".c") || lower.endsWith(".h") || lower.endsWith(".cpp"))) {
        val incIdx = line.indexOf('"')
        val angIdx = line.indexOf('<')
        val split = listOf(incIdx, angIdx).filter { it >= 0 }.minOrNull()
        if (split != null) {
            append(line)
            addStyle(SpanStyle(color = colors.macro, fontWeight = FontWeight.Medium), 0, split)
            addStyle(SpanStyle(color = colors.string), split, line.length)
        } else {
            append(line)
            addStyle(SpanStyle(color = colors.macro, fontWeight = FontWeight.Medium), 0, line.length)
        }
        return@buildAnnotatedString
    }

    append(line)

    // Inline strings
    val strRegex = Regex("\"(\\\\.|[^\"\\\\])*\"")
    strRegex.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = colors.string), m.range.first, m.range.last + 1)
    }

    // Numbers & hex
    val numRegex = Regex("\\b(0x[0-9a-fA-F]+|\\d+)\\b")
    numRegex.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = colors.number), m.range.first, m.range.last + 1)
    }

    // Words
    val wordRegex = Regex("\\b[A-Za-z_][A-Za-z0-9_]*\\b")
    wordRegex.findAll(line).forEach { m ->
        val w = m.value
        when {
            w in C_KEYWORDS -> addStyle(
                SpanStyle(color = colors.keyword, fontWeight = FontWeight.SemiBold),
                m.range.first, m.range.last + 1
            )
            w in C_TYPES -> addStyle(
                SpanStyle(color = colors.type),
                m.range.first, m.range.last + 1
            )
            w.startsWith("ESP_") || w.startsWith("CONFIG_") || w.startsWith("GPIO_") -> addStyle(
                SpanStyle(color = colors.macro),
                m.range.first, m.range.last + 1
            )
        }
    }

    // Inline // comment overrides styling
    val slashIdx = line.indexOf("//")
    if (slashIdx >= 0) {
        addStyle(SpanStyle(color = colors.comment), slashIdx, line.length)
    }
}

@Composable
fun SyntaxCodeViewer(
    content: String,
    filePath: String,
    problemLines: Map<Int, Boolean> = emptyMap(),
    highlightLine: Int? = null,
    modifier: Modifier = Modifier
) {
    val codeColors = LocalCodeColors.current
    val lines = content.split("\n")
    Column(modifier = modifier) {
        lines.forEachIndexed { idx, line ->
            val lineNumber = idx + 1
            val problemIsError = problemLines[lineNumber]
            val isJumpTarget = highlightLine == lineNumber
            val rowBg = when {
                problemIsError == true -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.50f)
                problemIsError == false -> codeColors.warn.copy(alpha = 0.14f)
                isJumpTarget -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.70f)
                else -> Color.Transparent
            }
            val numColor = when {
                problemIsError == true -> MaterialTheme.colorScheme.error
                problemIsError == false -> codeColors.warn
                isJumpTarget -> MaterialTheme.colorScheme.onBackground
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(rowBg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = lineNumber.toString(),
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall.copy(
                        lineHeight = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)
                    ),
                    textAlign = TextAlign.End,
                    color = numColor,
                    modifier = Modifier
                        .width(38.dp)
                        .padding(end = 8.dp)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = highlightCodeLine(line, filePath, codeColors),
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodySmall.copy(
                        lineHeight = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
