package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.BuildRunState
import com.example.domain.ServerStatus
import com.example.ui.theme.LocalCodeColors
import com.example.ui.theme.MonoFontFamily

@Composable
fun ServerStatusBar(
    serverStatus: ServerStatus,
    runState: BuildRunState,
    awaitingBoardToFlash: Boolean,
    onOpenAssistant: () -> Unit,
    onOpenBuildPanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val codeColors = LocalCodeColors.current

    val (label, dotColor, isBusy) = when {
        serverStatus is ServerStatus.Building || runState is BuildRunState.Building || runState is BuildRunState.Uploading -> {
            val idf = (serverStatus as? ServerStatus.Building)?.idfVersion?.takeIf { it.isNotBlank() }
            val text = if (idf != null) "Building • IDF $idf" else "Building..."
            Triple(text, MaterialTheme.colorScheme.secondary, true)
        }
        serverStatus is ServerStatus.Connected -> {
            val idf = serverStatus.idfVersion?.takeIf { it.isNotBlank() }
            val text = if (idf != null) "Connected • IDF $idf" else "Connected"
            Triple(text, codeColors.ok, false)
        }
        serverStatus is ServerStatus.Unpaired -> Triple("Unpaired", codeColors.warn, false)
        else -> Triple("Server off", MaterialTheme.colorScheme.outline, false)
    }

    val showPanelButton = runState !is BuildRunState.Idle || awaitingBoardToFlash

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = dotColor.copy(alpha = 0.12f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, dotColor.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenAssistant)
                    .testTag("server_status_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = dotColor,
                            modifier = Modifier.size(12.dp)
                        )
                    } else {
                        StatusLed(
                            active = serverStatus !is ServerStatus.Off,
                            activeColor = dotColor
                        )
                    }
                    Text(
                        text = label,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (showPanelButton) {
                TextButton(
                    onClick = onOpenBuildPanel,
                    modifier = Modifier.testTag("open_build_panel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = stringResource(R.string.action_open_build_panel),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            awaitingBoardToFlash -> "Flash ready"
                            runState is BuildRunState.Failed -> "Errors"
                            runState.isActive -> "Progress"
                            else -> stringResource(R.string.action_open_build_panel)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
