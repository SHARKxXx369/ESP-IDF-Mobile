package com.example.ui.viewmodel

import com.example.domain.EditorTools
import com.example.R
import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.EspProjectEntity
import com.example.data.local.ProjectFileEntity
import com.example.domain.BacktraceStatus
import com.example.domain.BoardProfile
import com.example.domain.BuildMode
import com.example.domain.EspTarget
import com.example.domain.LedType
import com.example.domain.PartitionEntry
import com.example.domain.PartitionTable
import com.example.domain.ProjectFilesEdit
import com.example.domain.ProjectPaths
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectZipManager
import com.example.domain.SdkConfigParser
import com.example.domain.SdkConfigValue
import com.example.hardware.AttachedUsbDevice
import com.example.hardware.BuildFolderImporter
import com.example.hardware.FlashSegment
import com.example.hardware.FlasherUiState
import com.example.hardware.SerialLogLine
import com.example.engine.Engine
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppDestination(val route: String) {
    PROJECTS("projects"),
    EDITOR("editor"),
    MONITOR("monitor"),
    FLASHER("flasher"),
    TOOLS("tools")
}

data class EditorState(
    val selectedFileId: Long? = null,
    val selectedFilePath: String = "",
    val draftContent: String = "",
    val savedContent: String = "",
    val isPreviewMode: Boolean = false,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList(),
    val highlightLine: Int? = null,
    val highlightColumn: Int? = null,
    val jumpEventId: Long = 0L,
    val pendingProjectId: Long? = null
) {
    val isDirty: Boolean get() = draftContent != savedContent
}

data class PendingPartitionResize(
    val projectId: Long,
    val newFlashSizeMb: Int,
    val currentCsv: String,
    val proposedCsv: String
)

private const val UNDO_STEPS = 100

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val repo = container.projectRepository
    val usbManager = container.usbSerialManager
    val flasher = container.flasherEngine

    private val _darkTheme = MutableStateFlow(container.prefs.getBoolean("dark_theme", true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    /** The guide stays until the first successful flash or until the user skips it. */
    private val _showFirstSteps = MutableStateFlow(!container.prefs.getBoolean("first_steps_done", false))
    val showFirstSteps: StateFlow<Boolean> = _showFirstSteps.asStateFlow()

    fun finishFirstSteps() {
        if (!_showFirstSteps.value) return
        container.prefs.edit().putBoolean("first_steps_done", true).apply()
        _showFirstSteps.value = false
    }

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _openMonitorEvent = MutableStateFlow(0L)
    val openMonitorEvent: StateFlow<Long> = _openMonitorEvent.asStateFlow()

    private val _lastDetectedFlashMb = MutableStateFlow(
        container.prefs.getInt("last_detected_flash_mb", 0).takeIf { it > 0 }
    )
    val lastDetectedFlashMb: StateFlow<Int?> = _lastDetectedFlashMb.asStateFlow()

    private val _pendingPartitionResize = MutableStateFlow<PendingPartitionResize?>(null)
    val pendingPartitionResize: StateFlow<PendingPartitionResize?> = _pendingPartitionResize.asStateFlow()

    private val _showBuildPanel = MutableStateFlow(false)
    val showBuildPanel: StateFlow<Boolean> = _showBuildPanel.asStateFlow()

    private val _showServerAssistant = MutableStateFlow(false)
    val showServerAssistant: StateFlow<Boolean> = _showServerAssistant.asStateFlow()

    val buildController: BuildServerController = BuildServerController(
        appContext = container.appContext,
        scope = viewModelScope,
        client = container.buildServerClient,
        tokenStore = container.buildServerTokenStore,
        repo = repo,
        usbManager = usbManager,
        flasher = flasher,
        onNotify = { msg -> emitMessage(msg) },
        onRequestOpenBuildPanel = { tabIdx ->
            buildController.setActiveTab(tabIdx)
            _showBuildPanel.value = true
        },
        onSaveDraftBeforeBuild = { saveDirtyDraftNow() }
    )
    val buildPanelState: StateFlow<BuildPanelUiState> = buildController.state

    val assist = AssistController(container.appContext, viewModelScope, container.buildServerClient)

    fun requestAssist(draft: String, cursor: Int) {
        val project = activeProject.value ?: return
        if (buildPanelState.value.runState.isActive) return
        assist.request(project.name, _editorState.value.selectedFilePath, draft, cursor)
    }

    val menuconfig = MenuconfigController(
        appContext = container.appContext,
        scope = viewModelScope,
        client = container.buildServerClient,
        tokenStore = container.buildServerTokenStore,
        repo = repo,
        beforeOpen = { saveDirtyDraftNow() },
        onNotify = { emitMessage(it) }
    )

    fun openMenuconfig() {
        val project = activeProject.value ?: return
        if (buildPanelState.value.runState.isActive) {
            emitMessage(str(R.string.msg_busy))
            return
        }
        menuconfig.open(project)
    }

    @Volatile private var reconnectingAfterFlash: Boolean = false

    val projects: StateFlow<List<EspProjectEntity>> = repo.projects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allFilesCounts: StateFlow<Map<Long, Int>> = repo.allFiles
        .combine(projects) { files, _ ->
            files.groupingBy { it.projectId }.eachCount()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _activeProjectId = MutableStateFlow<Long?>(null)
    val activeProjectId: StateFlow<Long?> = _activeProjectId.asStateFlow()

    val activeProject: StateFlow<EspProjectEntity?> = combine(projects, _activeProjectId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeProjectFiles: StateFlow<List<ProjectFileEntity>> = activeProject
        .flatMapLatest { proj ->
            if (proj == null) flowOf(emptyList()) else repo.observeFiles(proj.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _editorState = MutableStateFlow(EditorState())
    val editorState: StateFlow<EditorState> = _editorState.asStateFlow()

    // USB & Flasher pass-through flows
    val usbDevices: StateFlow<List<AttachedUsbDevice>> = usbManager.devices
    val connectedDevice: StateFlow<AttachedUsbDevice?> = usbManager.connectedDevice
    val monitorBaudRate: StateFlow<Int> = usbManager.baudRate
    val serialLogs: StateFlow<List<SerialLogLine>> = usbManager.logs
    val usbStatusMessage: StateFlow<String?> = usbManager.statusMessage
    val flasherState: StateFlow<FlasherUiState> = flasher.state

    init {
        // Motor integrado: al quedar listo se conecta solo, sin abrir ningún diálogo.
        viewModelScope.launch {
            Engine.states.collect { if (it == Engine.State.READY) buildController.refreshHealth() }
        }
        viewModelScope.launch {
            Engine.packsReady.collect { if (it > 0) buildController.refreshHealth() }
        }
        viewModelScope.launch {
            repo.ensureInitialStarterProject()
            val migrated = repo.migrateLegacySdkConfigIfNeeded()
            if (migrated > 0) {
                emitMessage(str(R.string.msg_migrated, migrated))
            }
        }
        flasher.onFlashSizeDetected = { mb ->
            _lastDetectedFlashMb.value = mb
            container.prefs.edit().putInt("last_detected_flash_mb", mb).apply()
        }
        flasher.onFlashSucceeded = { rebooted ->
            finishFirstSteps()
            reconnectingAfterFlash = rebooted
            _openMonitorEvent.value = System.currentTimeMillis()
            viewModelScope.launch {
                // If board doesn't re-enumerate (or hard reset was off), connect Monitor without touching DTR/RTS
                delay(if (rebooted) 1100L else 350L)
                if (usbManager.connectedDevice.value == null && !flasher.state.value.isBusy) {
                    val dev = usbManager.devices.value.firstOrNull { it.hasPermission && it.isKnownBridge }
                    if (dev != null) {
                        reconnectingAfterFlash = false
                        // A bridge stays connected through a reset: restart now that we are listening, so
                        // the boot messages are not lost (idf.py monitor does the same).
                        usbManager.connect(
                            dev,
                            touchControlLines = false,
                            resetAfterOpen = rebooted && !dev.isNativeUsb
                        )
                    }
                }
            }
        }
        usbManager.onDeviceReadyForAutoAction = { device ->
            viewModelScope.launch {
                handleAutoDeviceReady(device)
            }
        }
        // Automatically select the first file when project files change
        viewModelScope.launch {
            activeProjectFiles.collect { files ->
                val current = _editorState.value
                if (files.isEmpty()) {
                    if (current.pendingProjectId == null) {
                        _editorState.value = EditorState()
                    }
                    return@collect
                }
                val emittedProjectId = files.first().projectId
                if (current.pendingProjectId != null && emittedProjectId != current.pendingProjectId) {
                    // Waiting for target project's files after cross-project jump
                    return@collect
                }
                val match = files.firstOrNull { it.id == current.selectedFileId }
                if (match == null) {
                    val preferred = files.firstOrNull { it.relativePath == "main/main.c" } ?: files.first()
                    _editorState.value = EditorState(
                        selectedFileId = preferred.id,
                        selectedFilePath = preferred.relativePath,
                        draftContent = preferred.content,
                        savedContent = preferred.content,
                        isPreviewMode = current.isPreviewMode
                    )
                } else {
                    var updated = if (!current.isDirty && match.content != current.savedContent) {
                        current.copy(draftContent = match.content, savedContent = match.content)
                    } else current
                    if (updated.pendingProjectId != null) {
                        updated = updated.copy(pendingProjectId = null)
                    }
                    if (updated != current) {
                        _editorState.value = updated
                    }
                }
                // Keep manual flasher app offset synced with active project's partitions.csv
                if (flasher.state.value.importedFolderName == null) {
                    val proj = activeProject.value
                    if (proj != null) {
                        val csv = files.firstOrNull { it.relativePath == "partitions.csv" }?.content.orEmpty()
                        val appOff = PartitionTable.firstAppOffset(csv)
                        flasher.applyTargetOffsets(EspTarget.fromId(proj.targetId), appOff)
                    }
                }
            }
        }
        // Inspect new serial monitor lines for ESP-IDF Backtrace lines (decodes only if ELF matches flashed board, otherwise warns)
        viewModelScope.launch {
            var lastSeenId = 0L
            serialLogs.collect { lines ->
                val newLines = if (lastSeenId == 0L) lines.takeLast(5) else lines.filter { it.id > lastSeenId }
                newLines.forEach { buildController.inspectLogLineForBacktrace(it) }
                lines.lastOrNull()?.id?.let { if (it > lastSeenId) lastSeenId = it }
            }
        }
    }

    /**
     * Safe attach handler: NEVER resets or probes the board automatically (it may be driving motors).
     * Opens the serial monitor ONLY for known bridges and WITHOUT toggling DTR/RTS lines.
     */
    private suspend fun handleAutoDeviceReady(device: AttachedUsbDevice) {
        if (!device.isKnownBridge) return
        if (flasher.state.value.isBusy || usbManager.isExclusiveFlashActive.value) return
        if (reconnectingAfterFlash || usbManager.shouldReconnectAfterDetach) {
            reconnectingAfterFlash = false
            usbManager.clearReconnectFlag()
            delay(500L)
        }
        if (!flasher.state.value.isBusy &&
            !usbManager.isExclusiveFlashActive.value &&
            usbManager.connectedDevice.value == null
        ) {
            usbManager.connect(device, touchControlLines = false)
        }
    }

    fun onUsbAttachIntent(device: android.hardware.usb.UsbDevice?) {
        usbManager.handleUsbAttached(device)
    }

    fun reloadLastBuildFolderIfNeeded(resolver: ContentResolver) {
        val savedUriStr = container.prefs.getString("last_build_folder_uri", null) ?: return
        if (flasher.state.value.importedFolderName != null) return
        val uri = Uri.parse(savedUriStr)
        viewModelScope.launch {
            BuildFolderImporter.importBuildFolder(resolver, uri)
                .onSuccess { imported ->
                    flasher.applyImportedBuild(imported)
                }
                .onFailure {
                    // Permission revoked or folder removed; clear stale saved URI honestly
                    container.prefs.edit().remove("last_build_folder_uri").apply()
                    flasher.reportImportError(str(R.string.msg_reload_build))
                }
        }
    }

    fun consumeOpenMonitorEvent() {
        _openMonitorEvent.value = 0L
    }

    fun toggleTheme() {
        val next = !_darkTheme.value
        _darkTheme.value = next
        container.prefs.edit().putBoolean("dark_theme", next).apply()
    }

    private fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) container.appContext.getString(id) else container.appContext.getString(id, *args)

    fun emitMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun clearMessage() {
        _snackbarMessage.value = null
    }

    fun selectProject(project: EspProjectEntity) {
        autosaveDirtyDraft()
        _activeProjectId.value = project.id
        if (flasher.state.value.importedFolderName == null) {
            flasher.applyTargetOffsets(EspTarget.fromId(project.targetId), force = true)
        }
    }

    fun createProject(
        name: String,
        target: EspTarget,
        template: ProjectTemplateType,
        flashSizeMb: Int = _lastDetectedFlashMb.value ?: target.defaultFlashMb,
        ledGpio: Int = BoardProfile.defaultFor(target).ledGpio,
        ledType: LedType = BoardProfile.defaultFor(target).ledType
    ) {
        autosaveDirtyDraft()
        viewModelScope.launch {
            val id = repo.createProject(
                name = name,
                target = target,
                template = template,
                flashSizeMb = flashSizeMb,
                ledGpio = ledGpio,
                ledType = ledType
            )
            _activeProjectId.value = id
            if (flasher.state.value.importedFolderName == null) {
                flasher.applyTargetOffsets(target, force = true)
            }
            emitMessage(str(R.string.msg_created, name.trim().ifBlank { template.defaultName }, target.displayName, flashSizeMb))
        }
    }

    /** Makes a project that was just created outside this class the active one. */
    fun showProject(projectId: Long) {
        autosaveDirtyDraft()
        _activeProjectId.value = projectId
    }

    fun deleteProject(project: EspProjectEntity) {
        viewModelScope.launch {
            repo.deleteProject(project.id)
            java.io.File(container.appContext.filesDir, "git/${project.id}").deleteRecursively()
            if (_activeProjectId.value == project.id) _activeProjectId.value = null
            emitMessage(str(R.string.msg_deleted, project.name))
        }
    }

    fun exportProjectZip(resolver: ContentResolver, project: EspProjectEntity, destUri: Uri) {
        viewModelScope.launch {
            val files = repo.getFiles(project.id).map { it.relativePath to it.content }
            val result = ProjectZipManager.exportProjectToZip(resolver, destUri, project.name, files)
            result.onSuccess { count ->
                emitMessage(str(R.string.msg_zip_exported, count))
            }.onFailure { err ->
                emitMessage(str(R.string.msg_zip_failed, err.message.toString()))
            }
        }
    }

    fun importProjectZip(resolver: ContentResolver, sourceUri: Uri) {
        autosaveDirtyDraft()
        viewModelScope.launch {
            val result = ProjectZipManager.importProjectFromZip(resolver, sourceUri)
            result.onSuccess { imported ->
                val id = repo.importProject(imported)
                _activeProjectId.value = id
                val skippedSuffix = if (imported.skippedFiles.isNotEmpty()) {
                    str(R.string.msg_skipped, imported.skippedFiles.size)
                } else ""
                val missing = imported.unsupportedFiles
                val missingSuffix = if (missing.isNotEmpty()) {
                    val names = missing.take(3).joinToString() + if (missing.size > 3) "…" else ""
                    str(R.string.msg_missing, missing.size, names)
                } else ""
                val chipSuffix = if (imported.targetAssumed) str(R.string.msg_target_assumed) else ""
                emitMessage(str(R.string.msg_imported, imported.name, imported.files.size, skippedSuffix, missingSuffix) + chipSuffix)
            }.onFailure { err ->
                emitMessage(str(R.string.msg_import_failed, err.message.toString()))
            }
        }
    }

    // --- Code Editor ---
    private fun autosaveDirtyDraft() {
        val cur = _editorState.value
        if (!cur.isDirty) return
        val fileId = cur.selectedFileId ?: return
        val projectId = activeProject.value?.id ?: return
        val path = cur.selectedFilePath
        val contentToSave = cur.draftContent
        // Snapshot saved content optimistically for the active file before switching
        _editorState.update { state ->
            if (state.selectedFileId == fileId) state.copy(savedContent = contentToSave) else state
        }
        viewModelScope.launch {
            repo.saveFileById(fileId, projectId, path, contentToSave)
        }
    }

    suspend fun saveDirtyDraftNow() {
        val cur = _editorState.value
        if (!cur.isDirty) return
        val fileId = cur.selectedFileId ?: return
        val projectId = activeProject.value?.id ?: return
        val path = cur.selectedFilePath
        val contentToSave = cur.draftContent
        repo.saveFileById(fileId, projectId, path, contentToSave)
        _editorState.update { state ->
            if (state.selectedFileId == fileId) state.copy(savedContent = contentToSave) else state
        }
    }

    fun autosaveOnBackground() {
        autosaveDirtyDraft()
        buildController.onAppPause()
    }

    fun onAppForeground() {
        buildController.onAppResume()
        buildController.refreshIdfMotorInstalled()
    }

    fun setShowBuildPanel(visible: Boolean) {
        _showBuildPanel.value = visible
    }

    fun setShowServerAssistant(visible: Boolean) {
        _showServerAssistant.value = visible
        buildController.setAssistantVisible(visible)
    }

    fun startBuild(resolver: ContentResolver, mode: BuildMode) {
        val project = activeProject.value ?: run {
            emitMessage(str(R.string.msg_select_project))
            return
        }
        buildController.startBuild(resolver, project, mode)
    }

    fun jumpToProjectFileLocation(
        relativePath: String,
        line: Int?,
        column: Int? = null,
        targetProjectId: Long? = null
    ): Boolean {
        val currentProjId = activeProject.value?.id
        if (targetProjectId != null && currentProjId != null && targetProjectId != currentProjId) {
            return false
        }
        val target = resolveProjectFileMatch(activeProjectFiles.value, relativePath) ?: return false
        if (_editorState.value.selectedFileId != target.id) {
            autosaveDirtyDraft()
        }
        _editorState.value = EditorState(
            selectedFileId = target.id,
            selectedFilePath = target.relativePath,
            draftContent = target.content,
            savedContent = target.content,
            isPreviewMode = _editorState.value.isPreviewMode,
            highlightLine = line,
            highlightColumn = column,
            jumpEventId = System.currentTimeMillis()
        )
        _showBuildPanel.value = false
        return true
    }

    /**
     * Opens a compiler problem or backtrace frame in the exact project that owns it,
     * switching projects cleanly when the user changed active project after building.
     */
    fun openProjectFileLocation(
        relativePath: String,
        line: Int?,
        column: Int? = null,
        targetProjectId: Long? = null,
        onOpened: () -> Unit = {}
    ) {
        val currentProj = activeProject.value
        if (targetProjectId == null || currentProj?.id == targetProjectId) {
            if (jumpToProjectFileLocation(relativePath, line, column, targetProjectId)) {
                onOpened()
            } else {
                emitMessage(str(R.string.msg_file_missing, currentProj?.name.orEmpty(), relativePath))
            }
            return
        }

        viewModelScope.launch {
            val targetProj = projects.value.firstOrNull { it.id == targetProjectId }
            if (targetProj == null) {
                emitMessage(str(R.string.msg_project_gone))
                return@launch
            }
            val files = repo.getFiles(targetProj.id)
            val targetFile = resolveProjectFileMatch(files, relativePath)
            if (targetFile == null) {
                emitMessage(str(R.string.msg_file_missing, targetProj.name, relativePath))
                return@launch
            }
            saveDirtyDraftNow()
            _activeProjectId.value = targetProj.id
            if (flasher.state.value.importedFolderName == null) {
                flasher.applyTargetOffsets(EspTarget.fromId(targetProj.targetId), force = true)
            }
            _editorState.value = EditorState(
                selectedFileId = targetFile.id,
                selectedFilePath = targetFile.relativePath,
                draftContent = targetFile.content,
                savedContent = targetFile.content,
                isPreviewMode = _editorState.value.isPreviewMode,
                highlightLine = line,
                highlightColumn = column,
                jumpEventId = System.currentTimeMillis(),
                pendingProjectId = targetProj.id
            )
            _showBuildPanel.value = false
            onOpened()
        }
    }

    fun openFile(file: ProjectFileEntity) {
        if (_editorState.value.selectedFileId != file.id) {
            autosaveDirtyDraft()
        }
        _editorState.value = EditorState(
            selectedFileId = file.id,
            selectedFilePath = file.relativePath,
            draftContent = file.content,
            savedContent = file.content,
            isPreviewMode = _editorState.value.isPreviewMode
        )
    }

    /** The draft and the spot where the word being typed goes on, to undo it in one step. */
    private var typing: Pair<String, EditorTools.TypingPoint>? = null

    fun updateDraft(newText: String) {
        val cur = _editorState.value
        if (newText == cur.draftContent) return
        val change = EditorTools.change(cur.draftContent, newText) ?: return
        val removed = cur.draftContent.substring(change.start, change.end)
        // Only while nothing else touched the draft: undo, redo or another file end the word.
        val at = typing?.takeIf { it.first == cur.draftContent }?.second
        val sameWord = cur.undoStack.isNotEmpty() && EditorTools.continuesTyping(at, change, removed)
        val newUndo = if (sameWord) cur.undoStack else (cur.undoStack + cur.draftContent).takeLast(UNDO_STEPS)
        typing = EditorTools.typingPoint(change, removed)?.let { newText to it }
        _editorState.value = cur.copy(
            draftContent = newText,
            undoStack = newUndo,
            redoStack = emptyList()
        )
    }

    fun insertSnippet(snippet: String) {
        val cur = _editorState.value
        val sep = if (cur.draftContent.endsWith("\n") || cur.draftContent.isEmpty()) "" else "\n"
        updateDraft("${cur.draftContent}$sep$snippet\n")
    }

    fun undo() {
        val cur = _editorState.value
        if (cur.undoStack.isEmpty()) return
        typing = null
        val previous = cur.undoStack.last()
        _editorState.value = cur.copy(
            draftContent = previous,
            undoStack = cur.undoStack.dropLast(1),
            redoStack = (cur.redoStack + cur.draftContent).takeLast(UNDO_STEPS)
        )
    }

    fun redo() {
        val cur = _editorState.value
        if (cur.redoStack.isEmpty()) return
        typing = null
        val next = cur.redoStack.last()
        _editorState.value = cur.copy(
            draftContent = next,
            undoStack = (cur.undoStack + cur.draftContent).takeLast(UNDO_STEPS),
            redoStack = cur.redoStack.dropLast(1)
        )
    }

    fun togglePreviewMode() {
        _editorState.value = _editorState.value.copy(isPreviewMode = !_editorState.value.isPreviewMode)
    }

    fun saveActiveFile() {
        val cur = _editorState.value
        val fileId = cur.selectedFileId ?: return
        val file = activeProjectFiles.value.firstOrNull { it.id == fileId } ?: return
        val contentToSave = cur.draftContent
        viewModelScope.launch {
            repo.saveFile(file, contentToSave)
            _editorState.update { state ->
                if (state.selectedFileId == fileId) {
                    state.copy(savedContent = contentToSave)
                } else state
            }
            emitMessage(str(R.string.msg_saved, file.relativePath))
        }
    }

    fun addNewFile(relativePath: String) {
        val project = activeProject.value ?: return
        val clean = ProjectFilesEdit.cleanPath(relativePath) ?: run {
            emitMessage(str(R.string.msg_bad_path))
            return
        }
        // Creating over an existing file would empty it.
        if (activeProjectFiles.value.any { it.relativePath == clean }) {
            emitMessage(str(R.string.msg_file_exists, clean))
            return
        }
        val starter = when {
            clean.endsWith(".h") -> "#pragma once\n\n// Header generated by ESP-IDF Mobile\n"
            clean.endsWith(".c") -> "#include \"esp_log.h\"\n\n// For ESP_LOGI(TAG, ...):\n// static const char *TAG = \"${clean.substringAfterLast('/').removeSuffix(".c")}\";\n"
            clean.endsWith(".txt") -> "# CMakeLists.txt\n"
            else -> ""
        }
        viewModelScope.launch {
            repo.saveFileByPath(project.id, clean, starter)
            val cmake = syncComponentSources(project.id, clean, add = true)
            emitMessage(if (cmake != null) str(R.string.msg_added_cmake, clean, cmake) else str(R.string.msg_added, clean))
        }
    }

    fun renameActiveFile(newPath: String) {
        val cur = _editorState.value
        val file = activeProjectFiles.value.firstOrNull { it.id == cur.selectedFileId } ?: return
        val clean = ProjectFilesEdit.cleanPath(newPath) ?: run {
            emitMessage(str(R.string.msg_bad_path))
            return
        }
        if (clean == file.relativePath) return
        if (activeProjectFiles.value.any { it.relativePath == clean }) {
            emitMessage(str(R.string.msg_file_exists, clean))
            return
        }
        viewModelScope.launch {
            saveDirtyDraftNow()
            repo.renameFile(file.id, file.projectId, clean)
            _editorState.update { if (it.selectedFileId == file.id) it.copy(selectedFilePath = clean) else it }
            syncComponentSources(file.projectId, file.relativePath, add = false)
            syncComponentSources(file.projectId, clean, add = true)
            emitMessage(str(R.string.msg_renamed, clean))
        }
    }

    fun createComponent(name: String) {
        val project = activeProject.value ?: return
        val clean = name.trim()
        if (!ProjectFilesEdit.isComponentName(clean)) {
            emitMessage(str(R.string.msg_bad_component))
            return
        }
        if (activeProjectFiles.value.any { it.relativePath.startsWith("components/$clean/") }) {
            emitMessage(str(R.string.msg_file_exists, "components/$clean"))
            return
        }
        viewModelScope.launch {
            saveDirtyDraftNow()
            ProjectFilesEdit.componentFiles(clean).forEach { (path, content) ->
                repo.saveFileByPath(project.id, path, content)
            }
            emitMessage(str(R.string.msg_component_created, clean))
        }
    }

    fun addDependency(name: String, version: String) {
        val project = activeProject.value ?: return
        val dependency = name.trim().lowercase()
        val wanted = version.trim().ifEmpty { "*" }
        if (!ProjectFilesEdit.isDependency(dependency, wanted)) {
            emitMessage(str(R.string.msg_bad_dependency))
            return
        }
        viewModelScope.launch {
            saveDirtyDraftNow()
            val path = "main/idf_component.yml"
            val current = repo.getFiles(project.id).firstOrNull { it.relativePath == path }?.content.orEmpty()
            val updated = ProjectFilesEdit.addDependency(current, dependency, wanted)
            if (updated == null) {
                emitMessage(str(R.string.msg_dependency_by_hand, path))
            } else {
                repo.saveFileByPath(project.id, path, updated)
                // The open file may be this one: show the new line.
                _editorState.update {
                    if (it.selectedFilePath == path) it.copy(draftContent = updated, savedContent = updated) else it
                }
                emitMessage(str(R.string.msg_dependency_added, dependency))
            }
        }
    }

    fun deleteActiveFile() {
        val cur = _editorState.value
        val file = activeProjectFiles.value.firstOrNull { it.id == cur.selectedFileId } ?: return
        viewModelScope.launch {
            repo.deleteFile(file.id, file.projectId)
            val cmake = syncComponentSources(file.projectId, file.relativePath, add = false)
            emitMessage(
                if (cmake != null) str(R.string.msg_removed_cmake, file.relativePath, cmake) else str(R.string.msg_removed, file.relativePath)
            )
        }
    }

    /** Adds or removes a source in its component's SRCS. Returns the CMakeLists.txt changed, if any. */
    private suspend fun syncComponentSources(projectId: Long, path: String, add: Boolean): String? {
        if (!ProjectPaths.isSource(path)) return null
        // Keep unsaved edits when the CMakeLists.txt is the open file. Not on removal: the open file
        // is then the deleted one, and saving its draft would bring it back.
        if (add) saveDirtyDraftNow()
        val contents = repo.getFiles(projectId)
            .filter { it.relativePath.endsWith("CMakeLists.txt") }
            .associate { it.relativePath to it.content }
        val cmake = ProjectPaths.owningCmake(path, contents) ?: return null
        val source = path.removePrefix(cmake.removeSuffix("CMakeLists.txt"))
        val updated = ProjectPaths.updateSrcs(contents.getValue(cmake), source, add) ?: return null
        repo.saveFileByPath(projectId, cmake, updated)
        return cmake
    }

    // --- sdkconfig.defaults ---
    private fun currentConfigDefaultsContent(): String {
        val files = activeProjectFiles.value
        return files.firstOrNull { it.relativePath == "sdkconfig.defaults" }?.content
            ?: files.firstOrNull { it.relativePath == "sdkconfig" }?.content.orEmpty()
    }

    fun updateSdkConfigEntry(key: String, value: SdkConfigValue) {
        val project = activeProject.value ?: return
        val currentSdk = currentConfigDefaultsContent()
        val updated = SdkConfigParser.updateEntry(currentSdk, key, value)
        viewModelScope.launch {
            repo.saveFileByPath(project.id, "sdkconfig.defaults", updated)
            if (key == "CONFIG_IDF_TARGET" && value is SdkConfigValue.StringVal) {
                repo.updateProject(project.copy(targetId = value.value))
                if (flasher.state.value.importedFolderName == null) {
                    val csv = activeProjectFiles.value.firstOrNull { it.relativePath == "partitions.csv" }?.content.orEmpty()
                    flasher.applyTargetOffsets(EspTarget.fromId(value.value), PartitionTable.firstAppOffset(csv))
                }
            } else if (key.startsWith("CONFIG_ESPTOOLPY_FLASHSIZE_") && value is SdkConfigValue.BoolVal && value.enabled) {
                val mb = key.removePrefix("CONFIG_ESPTOOLPY_FLASHSIZE_").removeSuffix("MB").toIntOrNull()
                if (mb != null && mb != project.flashSizeMb) {
                    requestProjectFlashSizeChange(project, mb, updatedSdk = updated)
                }
            }
        }
    }

    // --- partitions.csv ---
    fun savePartitions(entries: List<PartitionEntry>) {
        val project = activeProject.value ?: return
        val csv = PartitionTable.toCsv(entries)
        viewModelScope.launch {
            repo.saveFileByPath(project.id, "partitions.csv", csv)
            // Custom partitions.csv must enable CONFIG_PARTITION_TABLE_CUSTOM in sdkconfig.defaults
            var cfg = currentConfigDefaultsContent()
            cfg = SdkConfigParser.updateEntry(cfg, "CONFIG_PARTITION_TABLE_CUSTOM", SdkConfigValue.BoolVal(true))
            cfg = SdkConfigParser.updateEntry(cfg, "CONFIG_PARTITION_TABLE_CUSTOM_FILENAME", SdkConfigValue.StringVal("partitions.csv"))
            cfg = SdkConfigParser.updateEntry(cfg, "CONFIG_PARTITION_TABLE_OFFSET", SdkConfigValue.IntVal(0x8000L, isHex = true))
            repo.saveFileByPath(project.id, "sdkconfig.defaults", cfg)
            if (flasher.state.value.importedFolderName == null) {
                flasher.applyTargetOffsets(EspTarget.fromId(project.targetId), PartitionTable.firstAppOffset(csv))
            }
        }
    }

    fun setProjectFlashSize(flashSizeMb: Int) {
        val project = activeProject.value ?: return
        requestProjectFlashSizeChange(project, flashSizeMb, updatedSdk = null)
    }

    private fun requestProjectFlashSizeChange(
        project: EspProjectEntity,
        flashSizeMb: Int,
        updatedSdk: String?
    ) {
        val detectedMb = _lastDetectedFlashMb.value
        if (detectedMb != null && flashSizeMb > detectedMb) {
            emitMessage(str(R.string.msg_flash_exceeds, flashSizeMb, detectedMb.toString()))
        }
        val existingCsv = activeProjectFiles.value.firstOrNull { it.relativePath == "partitions.csv" }?.content.orEmpty()
        val isCustom = !PartitionTable.isDefaultCsv(existingCsv, project.flashSizeMb)
        val proposedEntries = PartitionTable.recomputeForFlashSize(
            PartitionTable.parseCsv(existingCsv),
            flashSizeMb
        )
        val proposedCsv = PartitionTable.toCsv(proposedEntries)

        if (isCustom) {
            _pendingPartitionResize.value = PendingPartitionResize(
                projectId = project.id,
                newFlashSizeMb = flashSizeMb,
                currentCsv = existingCsv,
                proposedCsv = proposedCsv
            )
            return
        }

        viewModelScope.launch {
            applyFlashSizeUpdate(project, flashSizeMb, updatedSdk, newPartitionsCsv = proposedCsv)
        }
    }

    fun confirmPartitionResize(replaceTable: Boolean) {
        val pending = _pendingPartitionResize.value ?: return
        _pendingPartitionResize.value = null
        val project = projects.value.firstOrNull { it.id == pending.projectId } ?: return
        viewModelScope.launch {
            applyFlashSizeUpdate(
                project = project,
                flashSizeMb = pending.newFlashSizeMb,
                precomputedSdk = null,
                newPartitionsCsv = if (replaceTable) pending.proposedCsv else null
            )
            emitMessage(
                if (replaceTable) str(R.string.msg_flash_replaced, pending.newFlashSizeMb)
                else str(R.string.msg_flash_kept, pending.newFlashSizeMb)
            )
        }
    }

    fun dismissPartitionResize() {
        val pending = _pendingPartitionResize.value ?: return
        _pendingPartitionResize.value = null
        // Revert sdkconfig.defaults choice if user triggered via sdkconfig tab
        val project = projects.value.firstOrNull { it.id == pending.projectId } ?: return
        viewModelScope.launch {
            val currentSdk = currentConfigDefaultsContent()
            val reverted = SdkConfigParser.setFlashSizeChoice(currentSdk, project.flashSizeMb)
            if (reverted != currentSdk) {
                repo.saveFileByPath(project.id, "sdkconfig.defaults", reverted)
            }
        }
    }

    private suspend fun applyFlashSizeUpdate(
        project: EspProjectEntity,
        flashSizeMb: Int,
        precomputedSdk: String?,
        newPartitionsCsv: String?
    ) {
        repo.updateProject(project.copy(flashSizeMb = flashSizeMb))
        val sdkBase = precomputedSdk ?: currentConfigDefaultsContent()
        val updatedSdk = SdkConfigParser.setFlashSizeChoice(sdkBase, flashSizeMb)
        repo.saveFileByPath(project.id, "sdkconfig.defaults", updatedSdk)
        if (newPartitionsCsv != null) {
            repo.saveFileByPath(project.id, "partitions.csv", newPartitionsCsv)
            if (flasher.state.value.importedFolderName == null) {
                flasher.applyTargetOffsets(
                    EspTarget.fromId(project.targetId),
                    PartitionTable.firstAppOffset(newPartitionsCsv)
                )
            }
        }
    }

    // --- Export Logs ---
    fun exportLogs(resolver: ContentResolver, destUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val content = usbManager.exportLogsText()
                resolver.openOutputStream(destUri)?.use { os ->
                    os.write(content.toByteArray(Charsets.UTF_8))
                } ?: error(str(R.string.msg_cannot_open))
            }.onSuccess {
                emitMessage(str(R.string.msg_log_exported))
            }.onFailure { err ->
                emitMessage(str(R.string.msg_export_failed, err.message.toString()))
            }
        }
    }

    // --- Flasher ---
    fun pickSegmentFile(
        resolver: ContentResolver,
        segmentId: String,
        uri: Uri,
        displayName: String
    ) {
        viewModelScope.launch {
            var size = 0L
            var magicOk: Boolean? = null
            runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    val header = ByteArray(16)
                    val firstRead = input.read(header)
                    if (firstRead > 0) {
                        size += firstRead
                        magicOk = header[0] == 0xE9.toByte()
                    }
                    val buf = ByteArray(8192)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) size += n
                }
            }
            val updated = flasher.state.value.segments.map { seg ->
                if (seg.id == segmentId) {
                    seg.copy(
                        fileName = displayName,
                        uri = uri,
                        sizeBytes = size,
                        hasValidEspMagic = if (segmentId == "partitions") null else magicOk
                    )
                } else seg
            }
            flasher.updateSegments(updated)
        }
    }

    fun updateSegmentOffset(segmentId: String, offsetHex: String) {
        flasher.markOffsetsManuallyEdited()
        val updated = flasher.state.value.segments.map { seg ->
            if (seg.id == segmentId) seg.copy(offsetHex = offsetHex) else seg
        }
        flasher.updateSegments(updated)
    }

    fun clearSegmentFile(segmentId: String) {
        val updated = flasher.state.value.segments.map { seg ->
            if (seg.id == segmentId) seg.copy(fileName = null, uri = null, sizeBytes = 0L, hasValidEspMagic = null) else seg
        }
        flasher.updateSegments(updated)
    }

    fun addCustomSegment() {
        val id = "custom_${System.currentTimeMillis()}"
        val updated = flasher.state.value.segments + FlashSegment(
            id = id,
            label = "Custom Data",
            offsetHex = "0x290000"
        )
        flasher.updateSegments(updated)
    }

    fun removeCustomSegment(segmentId: String) {
        flasher.updateSegments(flasher.state.value.segments.filterNot { it.id == segmentId })
    }

    fun importBuildFolder(resolver: ContentResolver, treeUri: Uri) {
        viewModelScope.launch {
            BuildFolderImporter.importBuildFolder(resolver, treeUri)
                .onSuccess { imported ->
                    runCatching {
                        resolver.takePersistableUriPermission(
                            treeUri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    container.prefs.edit().putString("last_build_folder_uri", treeUri.toString()).apply()
                    buildController.markFirmwareNotFromBuildAndRun()
                    flasher.applyImportedBuild(imported)
                    emitMessage(str(R.string.msg_segments, imported.segments.size, imported.folderName))
                }
                .onFailure { err ->
                    val msg = str(R.string.msg_folder_failed, err.message.toString())
                    flasher.reportImportError(msg)
                    emitMessage(msg)
                }
        }
    }

    fun clearImportedBuild() {
        container.prefs.edit().remove("last_build_folder_uri").apply()
        buildController.markFirmwareNotFromBuildAndRun()
        flasher.clearImportedBuildMetadata()
    }

    fun probeConnectedChip(device: AttachedUsbDevice) {
        viewModelScope.launch { flasher.probeChip(device) }
    }

    fun flashFirmware(resolver: ContentResolver, device: AttachedUsbDevice) {
        buildController.markFirmwareNotFromBuildAndRun(BacktraceStatus.MANUAL_FLASH)
        viewModelScope.launch { flasher.flashSelectedSegments(resolver, device) }
    }

    companion object {
        fun resolveProjectFileMatch(
            files: List<ProjectFileEntity>,
            relativePath: String
        ): ProjectFileEntity? {
            val normalized = relativePath.replace('\\', '/').trimStart('/')
            return files.firstOrNull { it.relativePath.replace('\\', '/').trimStart('/') == normalized }
                ?: files.firstOrNull { it.relativePath.replace('\\', '/').endsWith("/$normalized") }
                ?: files.firstOrNull { it.relativePath.endsWith(normalized) }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
