package com.example.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.EspProjectEntity
import com.example.data.local.ProjectFileEntity
import com.example.domain.EspTarget
import com.example.domain.PartitionEntry
import com.example.domain.PartitionTable
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectZipManager
import com.example.domain.SdkConfigParser
import com.example.domain.SdkConfigValue
import com.example.hardware.AttachedUsbDevice
import com.example.hardware.BuildFolderImporter
import com.example.hardware.FlashSegment
import com.example.hardware.FlasherUiState
import com.example.hardware.SerialLogLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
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
    val isPreviewMode: Boolean = true,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList()
) {
    val isDirty: Boolean get() = draftContent != savedContent
}

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val repo = container.projectRepository
    val usbManager = container.usbSerialManager
    val flasher = container.flasherEngine

    private val _darkTheme = MutableStateFlow(container.prefs.getBoolean("dark_theme", true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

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
        viewModelScope.launch {
            repo.ensureInitialStarterProject()
        }
        // Automatically select the first file when project files change
        viewModelScope.launch {
            activeProjectFiles.collect { files ->
                if (files.isEmpty()) {
                    _editorState.value = EditorState()
                    return@collect
                }
                val current = _editorState.value
                val match = files.firstOrNull { it.id == current.selectedFileId }
                if (match == null) {
                    val preferred = files.firstOrNull { it.relativePath == "main/main.c" } ?: files.first()
                    _editorState.value = EditorState(
                        selectedFileId = preferred.id,
                        selectedFilePath = preferred.relativePath,
                        draftContent = preferred.content,
                        savedContent = preferred.content
                    )
                } else if (!current.isDirty && match.content != current.savedContent) {
                    _editorState.value = current.copy(
                        draftContent = match.content,
                        savedContent = match.content
                    )
                }
            }
        }
    }

    fun toggleTheme() {
        val next = !_darkTheme.value
        _darkTheme.value = next
        container.prefs.edit().putBoolean("dark_theme", next).apply()
    }

    fun emitMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun clearMessage() {
        _snackbarMessage.value = null
    }

    fun selectProject(project: EspProjectEntity) {
        _activeProjectId.value = project.id
        flasher.applyTargetOffsets(EspTarget.fromId(project.targetId))
    }

    fun createProject(name: String, target: EspTarget, template: ProjectTemplateType) {
        viewModelScope.launch {
            val id = repo.createProject(name, target, template)
            _activeProjectId.value = id
            flasher.applyTargetOffsets(target)
            emitMessage("Created ${name.trim().ifBlank { template.defaultName }} for ${target.displayName}")
        }
    }

    fun deleteProject(project: EspProjectEntity) {
        viewModelScope.launch {
            repo.deleteProject(project.id)
            if (_activeProjectId.value == project.id) _activeProjectId.value = null
            emitMessage("Deleted ${project.name}")
        }
    }

    fun exportProjectZip(resolver: ContentResolver, project: EspProjectEntity, destUri: Uri) {
        viewModelScope.launch {
            val files = repo.getFiles(project.id).map { it.relativePath to it.content }
            val result = ProjectZipManager.exportProjectToZip(resolver, destUri, project.name, files)
            result.onSuccess { count ->
                emitMessage("Exported $count files to ZIP archive")
            }.onFailure { err ->
                emitMessage("ZIP export failed: ${err.message}")
            }
        }
    }

    fun importProjectZip(resolver: ContentResolver, sourceUri: Uri) {
        viewModelScope.launch {
            val result = ProjectZipManager.importProjectFromZip(resolver, sourceUri)
            result.onSuccess { imported ->
                val id = repo.importProject(imported)
                _activeProjectId.value = id
                emitMessage("Imported ${imported.name} (${imported.files.size} files)")
            }.onFailure { err ->
                emitMessage("Import failed: ${err.message}")
            }
        }
    }

    // --- Code Editor ---
    fun openFile(file: ProjectFileEntity) {
        _editorState.value = EditorState(
            selectedFileId = file.id,
            selectedFilePath = file.relativePath,
            draftContent = file.content,
            savedContent = file.content,
            isPreviewMode = _editorState.value.isPreviewMode
        )
    }

    fun updateDraft(newText: String) {
        val cur = _editorState.value
        if (newText == cur.draftContent) return
        val newUndo = (cur.undoStack + cur.draftContent).takeLast(30)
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
        val previous = cur.undoStack.last()
        _editorState.value = cur.copy(
            draftContent = previous,
            undoStack = cur.undoStack.dropLast(1),
            redoStack = (cur.redoStack + cur.draftContent).takeLast(30)
        )
    }

    fun redo() {
        val cur = _editorState.value
        if (cur.redoStack.isEmpty()) return
        val next = cur.redoStack.last()
        _editorState.value = cur.copy(
            draftContent = next,
            undoStack = (cur.undoStack + cur.draftContent).takeLast(30),
            redoStack = cur.redoStack.dropLast(1)
        )
    }

    fun togglePreviewMode() {
        _editorState.value = _editorState.value.copy(isPreviewMode = !_editorState.value.isPreviewMode)
    }

    fun saveActiveFile() {
        val cur = _editorState.value
        val file = activeProjectFiles.value.firstOrNull { it.id == cur.selectedFileId } ?: return
        viewModelScope.launch {
            repo.saveFile(file, cur.draftContent)
            _editorState.value = cur.copy(savedContent = cur.draftContent)
            emitMessage("Saved ${file.relativePath}")
        }
    }

    fun addNewFile(relativePath: String) {
        val project = activeProject.value ?: return
        val clean = relativePath.trim().trimStart('/').replace('\\', '/')
        if (clean.isEmpty()) return
        val starter = when {
            clean.endsWith(".h") -> "#pragma once\n\n// Header generated by IDF Studio\n"
            clean.endsWith(".c") -> "#include \"esp_log.h\"\n\nstatic const char *TAG = \"module\";\n"
            clean.endsWith(".txt") -> "# CMakeLists.txt\n"
            else -> ""
        }
        viewModelScope.launch {
            repo.saveFileByPath(project.id, clean, starter)
            emitMessage("Added $clean")
        }
    }

    fun deleteActiveFile() {
        val cur = _editorState.value
        val file = activeProjectFiles.value.firstOrNull { it.id == cur.selectedFileId } ?: return
        viewModelScope.launch {
            repo.deleteFile(file.id, file.projectId)
            emitMessage("Removed ${file.relativePath}")
        }
    }

    // --- sdkconfig ---
    fun updateSdkConfigEntry(key: String, value: SdkConfigValue) {
        val project = activeProject.value ?: return
        val currentSdk = activeProjectFiles.value.firstOrNull { it.relativePath == "sdkconfig" }?.content.orEmpty()
        val updated = SdkConfigParser.updateEntry(currentSdk, key, value)
        viewModelScope.launch {
            repo.saveFileByPath(project.id, "sdkconfig", updated)
            if (key == "CONFIG_IDF_TARGET" && value is SdkConfigValue.StringVal) {
                repo.updateProject(project.copy(targetId = value.value))
                flasher.applyTargetOffsets(EspTarget.fromId(value.value))
            } else if (key == "CONFIG_ESPTOOLPY_FLASHSIZE" && value is SdkConfigValue.StringVal) {
                val mb = value.value.removeSuffix("MB").toIntOrNull()
                if (mb != null) repo.updateProject(project.copy(flashSizeMb = mb))
            } else if (key == "CONFIG_ESPTOOLPY_MONITOR_BAUD" && value is SdkConfigValue.IntVal) {
                repo.updateProject(project.copy(baudRate = value.value.toInt()))
                usbManager.changeBaudRate(value.value.toInt())
            }
        }
    }

    // --- partitions.csv ---
    fun savePartitions(entries: List<PartitionEntry>) {
        val project = activeProject.value ?: return
        val csv = PartitionTable.toCsv(entries)
        viewModelScope.launch {
            repo.saveFileByPath(project.id, "partitions.csv", csv)
        }
    }

    fun setProjectFlashSize(flashSizeMb: Int) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            repo.updateProject(project.copy(flashSizeMb = flashSizeMb))
            val currentSdk = activeProjectFiles.value.firstOrNull { it.relativePath == "sdkconfig" }?.content.orEmpty()
            val updatedSdk = SdkConfigParser.updateEntry(
                currentSdk,
                "CONFIG_ESPTOOLPY_FLASHSIZE",
                SdkConfigValue.StringVal("${flashSizeMb}MB")
            )
            repo.saveFileByPath(project.id, "sdkconfig", updatedSdk)
        }
    }

    // --- Export Logs ---
    fun exportLogs(resolver: ContentResolver, destUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val content = usbManager.exportLogsText()
                resolver.openOutputStream(destUri)?.use { os ->
                    os.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open destination file")
            }.onSuccess {
                emitMessage("Serial log exported")
            }.onFailure { err ->
                emitMessage("Export failed: ${err.message}")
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
                    flasher.applyImportedBuild(imported)
                    emitMessage("Imported ${imported.segments.size} segment(s) from ${imported.folderName}")
                }
                .onFailure { err ->
                    val msg = "Import build folder failed: ${err.message}"
                    flasher.reportImportError(msg)
                    emitMessage(msg)
                }
        }
    }

    fun clearImportedBuild() {
        flasher.clearImportedBuildMetadata()
    }

    fun probeConnectedChip(device: AttachedUsbDevice) {
        viewModelScope.launch { flasher.probeChip(device) }
    }

    fun flashFirmware(resolver: ContentResolver, device: AttachedUsbDevice) {
        viewModelScope.launch { flasher.flashSelectedSegments(resolver, device) }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
