package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.domain.Diagnostics
import com.example.domain.UpdateCheck
import com.example.engine.Engine
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun openApk(context: Context) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(UpdateCheck.APK_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: ActivityNotFoundException) {
    }
}

private fun diagnostics(context: Context): String {
    val chips = File(context.filesDir, "rootfs/root/.espressif/chips").list()?.joinToString { it.removeSuffix(".txt") }
    return Diagnostics.report(
        listOf(
            "ESP-IDF Mobile" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "ABI" to Build.SUPPORTED_ABIS.joinToString(),
            "Free space" to "${context.filesDir.usableSpace / (1024 * 1024)} MB",
            "Engine" to Engine.states.value.name,
            "Extra chips" to chips.orEmpty().ifEmpty { "-" }
        ),
        Engine.log()
    )
}

/** Version, updates, bug report text, licenses and what the app does with data. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutCard(onCopied: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var update by remember { mutableStateOf("") }
    val copied = stringResource(R.string.about_copied)
    val checking = stringResource(R.string.about_checking)
    val failed = stringResource(R.string.about_check_failed)
    val current = stringResource(R.string.about_up_to_date)
    val privacy = stringResource(R.string.about_privacy_text)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "ESP-IDF Mobile ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (update.isNotEmpty()) Text(update, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val plain = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                OutlinedButton(
                    colors = plain,
                    onClick = {
                        update = checking
                        scope.launch {
                            val latest = withContext(Dispatchers.IO) { UpdateCheck.latest() }
                            update = when {
                                latest == null -> failed
                                latest.code > BuildConfig.VERSION_CODE -> {
                                    openApk(context)
                                    context.getString(R.string.update_message, latest.name)
                                }
                                else -> current
                            }
                        }
                    }
                ) { Text(stringResource(R.string.about_check_updates)) }
                OutlinedButton(
                    colors = plain,
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            ?.setPrimaryClip(ClipData.newPlainText("diagnostics", diagnostics(context)))
                        onCopied(copied)
                    },
                    modifier = Modifier.testTag("copy_diagnostics")
                ) { Text(stringResource(R.string.about_copy_diagnostics)) }
                TextButton(onClick = {
                    info = privacy + "\n\n" +
                        context.resources.openRawResource(R.raw.third_party).bufferedReader().use { it.readText() }
                }) { Text(stringResource(R.string.about_privacy_licenses)) }
            }
        }
    }
    info?.let { text ->
        AlertDialog(
            onDismissRequest = { info = null },
            confirmButton = { TextButton(onClick = { info = null }) { Text(stringResource(R.string.engine_close)) } },
            title = { Text(stringResource(R.string.about_privacy_licenses)) },
            text = {
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            }
        )
    }
}

/** Checks once when the app opens and offers the download if there is a newer version. */
@Composable
fun UpdateNotice() {
    val context = LocalContext.current
    var latest by remember { mutableStateOf<UpdateCheck.Version?>(null) }
    LaunchedEffect(Unit) {
        latest = withContext(Dispatchers.IO) { UpdateCheck.latest() }?.takeIf { it.code > BuildConfig.VERSION_CODE }
    }
    latest?.let { version ->
        AlertDialog(
            onDismissRequest = { latest = null },
            title = { Text(stringResource(R.string.update_title)) },
            text = { Text(stringResource(R.string.update_message, version.name)) },
            confirmButton = {
                TextButton(onClick = { openApk(context); latest = null }) { Text(stringResource(R.string.update_download)) }
            },
            dismissButton = {
                TextButton(onClick = { latest = null }) { Text(stringResource(R.string.update_later)) }
            }
        )
    }
}
