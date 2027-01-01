package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.example.domain.BuildMode

@Composable
fun BuildRunSplitButton(
    isBusy: Boolean,
    onRun: (BuildMode) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)

    Box(modifier = modifier) {
        Surface(
            shape = shape,
            color = if (isBusy) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onRun(BuildMode.BUILD_AND_RUN) },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 0.dp, bottomEnd = 0.dp),
                    contentPadding = PaddingValues(
                        horizontal = if (compact) 10.dp else 14.dp,
                        vertical = 8.dp
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.testTag("build_and_run_button")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 1.75.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (compact) stringResource(R.string.action_run_compact) else stringResource(R.string.action_build_and_run),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(
                            if (isBusy) MaterialTheme.colorScheme.outline
                            else MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.28f)
                        )
                )

                IconButton(
                    onClick = { expanded = true },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("build_options_menu_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = stringResource(R.string.cd_build_options),
                        tint = if (isBusy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_build_and_run)) },
                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    expanded = false
                    onRun(BuildMode.BUILD_AND_RUN)
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_build_only)) },
                leadingIcon = { Icon(Icons.Rounded.Build, null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    expanded = false
                    onRun(BuildMode.BUILD_ONLY)
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_clean_build)) },
                leadingIcon = { Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    expanded = false
                    onRun(BuildMode.CLEAN_BUILD_AND_RUN)
                }
            )
        }
    }
}
