package com.example.ui.screens

import com.example.ui.components.FirstStepsState
import com.example.ui.components.FirstStepsCard
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.EspProjectEntity
import com.example.domain.BoardProfile
import com.example.domain.BuildMode
import com.example.domain.EspTarget
import com.example.domain.LedType
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import com.example.hardware.AttachedUsbDevice
import com.example.ui.components.BuildRunSplitButton
import com.example.ui.components.ChipTargetBadge
import com.example.ui.components.StatusLed
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    projects: List<EspProjectEntity>,
    activeProjectId: Long?,
    fileCounts: Map<Long, Int>,
    usbDevices: List<AttachedUsbDevice>,
    detectedFlashMb: Int?,
    supportedTargets: List<String> = emptyList(),
    isBuildBusy: Boolean = false,
    onBuildRun: (BuildMode) -> Unit = {},
    onSelectProject: (EspProjectEntity) -> Unit,
    onCreateProject: (String, EspTarget, ProjectTemplateType, Int, Int, LedType) -> Unit,
    onDeleteProject: (EspProjectEntity) -> Unit,
    onImportZip: (android.net.Uri) -> Unit,
    onExportZip: (EspProjectEntity, android.net.Uri) -> Unit,
    onOpenFlasher: () -> Unit,
    onCloneGit: () -> Unit = {},
    onOpenGit: (EspProjectEntity) -> Unit = {},
    firstSteps: FirstStepsState? = null,
    onOpenEngine: () -> Unit = {},
    onDismissFirstSteps: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showNewSheet by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<EspProjectEntity?>(null) }
    var pendingExport by remember { mutableStateOf<EspProjectEntity?>(null) }

    val importZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportZip(uri)
    }
    var confirmImport by remember { mutableStateOf(false) }
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text(stringResource(R.string.import_trust_title)) },
            text = { Text(stringResource(R.string.import_trust_text)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmImport = false
                        importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                    }
                ) { Text(stringResource(R.string.import_trust_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmImport = false }) { Text(stringResource(R.string.action_cancel)) }
                TextButton(
                    onClick = {
                        confirmImport = false
                        onCloneGit()
                    },
                    modifier = Modifier.testTag("import_from_git")
                ) { Text(stringResource(R.string.git_from)) }
            }
        )
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val project = pendingExport
        pendingExport = null
        if (uri != null && project != null) {
            onExportZip(project, uri)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val isTablet = maxWidth >= 600.dp
        val isNarrowPhone = maxWidth < 440.dp
        val projectRows = remember(projects, isTablet) {
            if (isTablet) projects.chunked(2) else projects.map { listOf(it) }
        }

        LazyColumn(
            modifier = Modifier
                .widthIn(max = if (isTablet) 1140.dp else 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isNarrowPhone) 12.dp else 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Workbench Header
            item {
                HeroBannerCard(
                    usbCount = usbDevices.size,
                    projectCount = projects.size,
                    isNarrow = isNarrowPhone,
                    onNewProject = { showNewSheet = true },
                    onImportZip = { confirmImport = true },
                    onOpenFlasher = onOpenFlasher
                )
            }

            if (firstSteps != null) {
                item(key = "first_steps") {
                    FirstStepsCard(
                        state = firstSteps,
                        onOpenEngine = onOpenEngine,
                        onNewProject = { showNewSheet = true },
                        onRun = { onBuildRun(BuildMode.BUILD_AND_RUN) },
                        onDismiss = onDismissFirstSteps
                    )
                }
            }

            // Section Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.projects_section_workspace),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.projects_total_count, projects.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            if (projects.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = { showNewSheet = true }) {
                                Text(stringResource(R.string.steps_project_action))
                            }
                        }
                    }
                }
            } else {
                items(
                    items = projectRows,
                    key = { row -> row.joinToString("_") { it.id.toString() } }
                ) { row ->
                    if (isTablet) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            row.forEach { project ->
                                ProjectCard(
                                    project = project,
                                    fileCount = fileCounts[project.id] ?: 0,
                                    isActive = project.id == activeProjectId,
                                    isBuildBusy = isBuildBusy,
                                    onBuildRun = onBuildRun,
                                    onOpen = { onSelectProject(project) },
                                    onExport = {
                                        pendingExport = project
                                        exportZipLauncher.launch("${project.name}.zip")
                                    },
                                    onDelete = { pendingDelete = project },
                                    onGit = { onOpenGit(project) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (row.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        val project = row.first()
                        ProjectCard(
                            project = project,
                            fileCount = fileCounts[project.id] ?: 0,
                            isActive = project.id == activeProjectId,
                            isBuildBusy = isBuildBusy,
                            onBuildRun = onBuildRun,
                            onOpen = { onSelectProject(project) },
                            onExport = {
                                pendingExport = project
                                exportZipLauncher.launch("${project.name}.zip")
                            },
                            onDelete = { pendingDelete = project },
                            onGit = { onOpenGit(project) }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    if (showNewSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showNewSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            NewProjectSheetContent(
                detectedFlashMb = detectedFlashMb,
                supportedTargets = supportedTargets,
                onCancel = { showNewSheet = false },
                onCreate = { name, target, template, flashMb, ledGpio, ledType ->
                    showNewSheet = false
                    onCreateProject(name, target, template, flashMb, ledGpio, ledType)
                }
            )
        }
    }

    pendingDelete?.let { proj ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.projects_delete_title)) },
            text = { Text(stringResource(R.string.projects_delete_message, proj.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(proj)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                ) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun HeroBannerCard(
    usbCount: Int,
    projectCount: Int,
    isNarrow: Boolean,
    onNewProject: () -> Unit,
    onImportZip: () -> Unit,
    onOpenFlasher: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (isNarrow) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val usbBadge: @Composable () -> Unit = {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (usbCount > 0) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (usbCount > 0) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusLed(active = usbCount > 0, modifier = Modifier.size(7.dp))
                        Text(
                            text = if (usbCount > 0) {
                                stringResource(R.string.projects_usb_ready, usbCount)
                            } else {
                                stringResource(R.string.projects_usb_standby)
                            },
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (usbCount > 0) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            if (isNarrow) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.projects_hero_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                R.string.projects_local_workspace,
                                pluralStringResource(R.plurals.projects_count, projectCount, projectCount)
                            ),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    usbBadge()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.projects_hero_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                R.string.projects_local_workspace,
                                pluralStringResource(R.plurals.projects_count, projectCount, projectCount)
                            ),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    usbBadge()
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 6.dp else 8.dp)
            ) {
                Button(
                    onClick = onNewProject,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .testTag("new_project_button"),
                    contentPadding = PaddingValues(horizontal = if (isNarrow) 8.dp else 12.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(if (isNarrow) 4.dp else 6.dp))
                    Text(
                        text = if (isNarrow) stringResource(R.string.action_new_compact) else stringResource(R.string.action_new_project),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = onImportZip,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_zip_button"),
                    contentPadding = PaddingValues(horizontal = if (isNarrow) 6.dp else 10.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(if (isNarrow) 3.dp else 5.dp))
                    Text(stringResource(R.string.action_import_compact), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenFlasher,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("quick_flasher_button"),
                    contentPadding = PaddingValues(horizontal = if (isNarrow) 6.dp else 10.dp, vertical = 9.dp)
                ) {
                    Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(if (isNarrow) 3.dp else 4.dp))
                    Text(stringResource(R.string.action_flash_compact), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: EspProjectEntity,
    fileCount: Int,
    isActive: Boolean,
    isBuildBusy: Boolean,
    onBuildRun: (BuildMode) -> Unit,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onGit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val target = EspTarget.fromId(project.targetId)
    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val dateStr = remember(project.updatedAt) {
        SimpleDateFormat(
            android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdHm"),
            Locale.getDefault()
        ).format(Date(project.updatedAt))
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = if (isActive) 3.dp else 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .border(if (isActive) 1.5.dp else 1.dp, borderColor, MaterialTheme.shapes.large)
            .clickable(onClick = onOpen)
            .testTag("project_card_${project.name}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ChipTargetBadge(
                        label = target.displayName,
                        accent = if (isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${project.flashSizeMb} MB",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onGit,
                        modifier = Modifier.testTag("git_${project.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Commit,
                            contentDescription = stringResource(R.string.cd_git),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onExport,
                        modifier = Modifier.testTag("export_zip_${project.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Archive,
                            contentDescription = stringResource(R.string.cd_export_zip),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_project_${project.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_project),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = project.name,
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = project.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.projects_card_meta,
                            project.templateName,
                            pluralStringResource(R.plurals.files_count, fileCount, fileCount)
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val idfLabel = project.idfVersion.takeIf { it.isNotBlank() && it != "v5.3.1" }
                    Text(
                        text = if (idfLabel != null) "IDF $idfLabel • $dateStr" else dateStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isActive) {
                    BuildRunSplitButton(
                        isBusy = isBuildBusy,
                        onRun = onBuildRun,
                        compact = true
                    )
                }
            }
        }
    }
}

@Composable
private fun NewProjectSheetContent(
    detectedFlashMb: Int?,
    supportedTargets: List<String>,
    onCancel: () -> Unit,
    onCreate: (String, EspTarget, ProjectTemplateType, Int, Int, LedType) -> Unit
) {
    var selectedTarget by remember { mutableStateOf(EspTarget.ESP32_S3) }
    var selectedProfile by remember { mutableStateOf(BoardProfile.defaultFor(EspTarget.ESP32_S3)) }
    var selectedTemplate by remember { mutableStateOf(ProjectTemplateType.BLINK) }
    var projectName by remember { mutableStateOf("esp32s3_blink") }
    var ledGpioText by remember { mutableStateOf(selectedProfile.ledGpio.toString()) }
    var ledType by remember { mutableStateOf(selectedProfile.ledType) }
    var flashSizeMb by remember { mutableStateOf(detectedFlashMb ?: selectedProfile.defaultFlashMb) }

    val availableTemplates = remember(selectedTarget) { ProjectTemplates.templatesFor(selectedTarget) }
    val targetProfiles = remember(selectedTarget) { BoardProfile.profilesFor(selectedTarget) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.new_project_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        OutlinedTextField(
            value = projectName,
            onValueChange = { projectName = it },
            label = { Text(stringResource(R.string.new_project_name_label)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_project_name_input")
        )

        Text(
            text = stringResource(R.string.new_project_target_chip),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EspTarget.entries.forEach { target ->
                FilterChip(
                    selected = target == selectedTarget,
                    enabled = supportedTargets.isEmpty() || supportedTargets.any { it.equals(target.id, ignoreCase = true) },
                    onClick = {
                        selectedTarget = target
                        val nextProfile = BoardProfile.defaultFor(target)
                        selectedProfile = nextProfile
                        ledGpioText = nextProfile.ledGpio.toString()
                        ledType = nextProfile.ledType
                        flashSizeMb = detectedFlashMb ?: nextProfile.defaultFlashMb
                        val templates = ProjectTemplates.templatesFor(target)
                        if (selectedTemplate !in templates) {
                            selectedTemplate = templates.first()
                        }
                        projectName = "${target.id}_${selectedTemplate.defaultName.substringAfter('_')}"
                    },
                    label = { Text(target.displayName) },
                    leadingIcon = if (target == selectedTarget) {
                        { Icon(Icons.Rounded.Memory, null, modifier = Modifier.size(16.dp)) }
                    } else null
                )
            }
        }

        if (supportedTargets.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.new_project_server_targets,
                    EspTarget.entries
                        .filter { t -> supportedTargets.any { it.equals(t.id, ignoreCase = true) } }
                        .joinToString(", ") { it.displayName }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (EspTarget.entries.any { t -> supportedTargets.none { it.equals(t.id, ignoreCase = true) } }) {
                Text(
                    text = stringResource(R.string.new_project_more_chips),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (targetProfiles.isNotEmpty()) {
            Text(
                text = stringResource(R.string.new_project_board_profile),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                targetProfiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == selectedProfile.id,
                        onClick = {
                            selectedProfile = profile
                            ledGpioText = profile.ledGpio.toString()
                            ledType = profile.ledType
                            flashSizeMb = detectedFlashMb ?: profile.defaultFlashMb
                        },
                        label = { Text(profile.name) }
                    )
                }
            }
            Text(
                text = if (detectedFlashMb != null) {
                    stringResource(R.string.new_project_detected_flash, selectedProfile.notes, detectedFlashMb)
                } else {
                    stringResource(R.string.new_project_flash_mb, selectedProfile.notes, flashSizeMb)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Text(
            text = stringResource(R.string.new_project_starter_template),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            availableTemplates.forEach { template ->
                val selected = template == selectedTemplate
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .border(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.shapes.medium
                        )
                        .clickable {
                            selectedTemplate = template
                            projectName = "${selectedTarget.id}_${template.defaultName.substringAfter('_')}"
                        }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = template.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = template.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (selectedTemplate == ProjectTemplateType.BLINK) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = ledGpioText,
                    onValueChange = { ledGpioText = it.filter { ch -> ch.isDigit() }.take(2) },
                    label = { Text(stringResource(R.string.new_project_led_gpio)) },
                    singleLine = true,
                    modifier = Modifier
                        .width(104.dp)
                        .testTag("blink_led_gpio_input")
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LedType.entries.forEach { type ->
                        FilterChip(
                            selected = ledType == type,
                            onClick = { ledType = type },
                            label = { Text(if (type == LedType.WS2812) "WS2812" else "GPIO") }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
            Button(
                onClick = {
                    val gpio = ledGpioText.toIntOrNull() ?: selectedProfile.ledGpio
                    onCreate(projectName, selectedTarget, selectedTemplate, flashSizeMb, gpio, ledType)
                },
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("confirm_create_project_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_create_project))
            }
        }
    }
}
