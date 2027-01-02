package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

enum class FirstStep { ENGINE, PROJECT, BOARD, RUN }

data class FirstStepsState(
    val engineReady: Boolean,
    val engineBusy: Boolean,
    val hasProject: Boolean,
    val boardConnected: Boolean
) {
    /** The first thing still missing; Run is the last step and closes the guide. */
    val current: FirstStep
        get() = when {
            !engineReady -> FirstStep.ENGINE
            !hasProject -> FirstStep.PROJECT
            !boardConnected -> FirstStep.BOARD
            else -> FirstStep.RUN
        }

    fun isDone(step: FirstStep): Boolean = when (step) {
        FirstStep.ENGINE -> engineReady
        FirstStep.PROJECT -> hasProject
        FirstStep.BOARD -> boardConnected
        FirstStep.RUN -> false
    }
}

/** Four steps from a fresh install to a running board, driven by the real state of the app. */
@Composable
fun FirstStepsCard(
    state: FirstStepsState,
    onOpenEngine: () -> Unit,
    onNewProject: () -> Unit,
    onRun: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("first_steps")
            .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f), MaterialTheme.shapes.large)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.steps_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("first_steps_skip")) {
                    Text(stringResource(R.string.steps_skip))
                }
            }
            FirstStep.entries.forEach { step ->
                val (title, hint) = when (step) {
                    FirstStep.ENGINE -> R.string.steps_engine to
                        (if (state.engineBusy) R.string.steps_engine_busy else R.string.steps_engine_hint)
                    FirstStep.PROJECT -> R.string.steps_project to R.string.steps_project_hint
                    FirstStep.BOARD -> R.string.steps_board to R.string.steps_board_hint
                    FirstStep.RUN -> R.string.steps_run to R.string.steps_run_hint
                }
                val done = state.isDone(step)
                val current = step == state.current
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(
                        if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = stringResource(if (done) R.string.steps_done else R.string.steps_pending),
                        tint = when {
                            done -> MaterialTheme.colorScheme.tertiary
                            current -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(22.dp)
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (current) {
                            Text(
                                stringResource(hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val action: Pair<Int, () -> Unit>? = when (step) {
                                FirstStep.ENGINE -> R.string.steps_engine_action to onOpenEngine
                                FirstStep.PROJECT -> R.string.steps_project_action to onNewProject
                                FirstStep.BOARD -> null
                                FirstStep.RUN -> R.string.steps_run_action to onRun
                            }
                            action?.let { (label, onClick) ->
                                Button(onClick = onClick, modifier = Modifier.testTag("first_steps_action")) {
                                    Text(stringResource(label))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
