package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * Minimalist VS Code / Eclipse-style workbench status bar with hairline divider.
 */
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
            val text = if (idf != null) {
                stringResource(R.string.server_building_idf, idf)
            } else {
                stringResource(R.string.server_building)
            }
            Triple(text, MaterialTheme.colorScheme.secondary, true)
        }
        serverStatus is ServerStatus.Connected -> {
            val idf = serverStatus.idfVersion?.takeIf { it.isNotBlank() }
            val text = if (idf != null) {
                stringResource(R.string.server_connected_idf, idf)
            } else {
                stringResource(R.string.server_connected)
            }
            Triple(text, codeColors.ok, false)
        }
        serverStatus is ServerStatus.Unpaired -> Triple(stringResource(R.string.server_unpaired), codeColors.warn, false)
        else -> Triple(stringResource(R.string.server_off), MaterialTheme.colorScheme.onSurfaceVariant, false)
    }

    val showPanelButton = runState !is BuildRunState.Idle || awaitingBoardToFlash

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onOpenAssistant)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .testTag("server_status_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        strokeWidth = 1.75.dp,
                        color = dotColor,
                        modifier = Modifier.size(11.dp)
                    )
                } else {
                    StatusLed(
                        active = serverStatus !is ServerStatus.Off,
                        activeColor = dotColor,
                        modifier = Modifier.size(8.dp)
                    )
                }
                Text(
                    text = label,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = stringResource(R.string.cd_server_status),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
            }

            if (showPanelButton) {
                val isFailed = runState is BuildRunState.Failed
                if (isFailed) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                                RoundedCornerShape(6.dp)
                            )
                            .clickable(onClick = onOpenBuildPanel)
                            .testTag("open_build_panel_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = stringResource(R.string.action_open_build_panel),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.server_problems_button),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    TextButton(
                        onClick = onOpenBuildPanel,
                        modifier = Modifier.testTag("open_build_panel_button")
                    ) {
                        val accent = if (awaitingBoardToFlash) codeColors.ok else MaterialTheme.colorScheme.onSurface
                        Icon(
                            imageVector = Icons.Rounded.Build,
                            contentDescription = stringResource(R.string.action_open_build_panel),
                            tint = accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = when {
                                awaitingBoardToFlash -> stringResource(R.string.server_flash_ready_button)
                                runState.isActive -> stringResource(R.string.server_output_button)
                                else -> stringResource(R.string.action_open_build_panel)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}
