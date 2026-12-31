package com.example.ui.viewmodel

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import com.example.data.BuildServerClient
import com.example.data.BuildServerException
import com.example.data.BuildServerTokenStore
import com.example.data.ProjectRepository
import com.example.data.local.EspProjectEntity
import com.example.domain.BacktraceParser
import com.example.domain.BuildArtifactExtractor
import com.example.domain.BuildMode
import com.example.domain.BuildProblem
import com.example.domain.BuildProgress
import com.example.domain.BuildRunState
import com.example.domain.BuildSize
import com.example.domain.DecodeFrame
import com.example.domain.EspTarget
import com.example.domain.ProjectZipManager
import com.example.domain.ServerStatus
import com.example.hardware.EspFlasherEngine
import com.example.hardware.SerialLogLine
import com.example.hardware.UsbSerialManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class BuildPanelUiState(
    val runState: BuildRunState = BuildRunState.Idle,
    val serverStatus: ServerStatus = ServerStatus.Off,
    val logLines: List<String> = emptyList(),
    val errors: List<BuildProblem> = emptyList(),
    val warnings: List<BuildProblem> = emptyList(),
    val hint: String? = null,
    val size: BuildSize? = null,
    val progress: BuildProgress? = null,
    val elapsedS: Double = 0.0,
    val lastBuiltProjectName: String? = null,
    val lastBuiltTargetId: String? = null,
    val firmwareFromBuildAndRun: Boolean = false,
    val awaitingBoardToFlash: Boolean = false,
    val termuxInstalled: Boolean = false,
    val isPairing: Boolean = false,
    val pairingError: String? = null,
    val decodedBacktraces: Map<Long, List<DecodeFrame>> = emptyMap(),
    val activeTabIndex: Int = 1 // 0 = Problems, 1 = Log
) {
    val fileProblemLines: Map<String, Map<Int, Boolean>>
        get() {
            val map = linkedMapOf<String, MutableMap<Int, Boolean>>()
            errors.forEach { p ->
                val f = p.file?.replace('\\', '/')?.trimStart('/') ?: return@forEach
                val ln = p.line ?: return@forEach
                if (p.isNavigable && ln > 0) {
                    map.getOrPut(f) { mutableMapOf() }[ln] = true // true = error
                }
            }
            warnings.forEach { p ->
                val f = p.file?.replace('\\', '/')?.trimStart('/') ?: return@forEach
                val ln = p.line ?: return@forEach
                if (p.isNavigable && ln > 0) {
                    val fileMap = map.getOrPut(f) { mutableMapOf() }
                    if (ln !in fileMap) fileMap[ln] = false // false = warning
                }
            }
            return map
        }
}

class BuildServerController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val client: BuildServerClient,
    private val tokenStore: BuildServerTokenStore,
    private val repo: ProjectRepository,
    private val usbManager: UsbSerialManager,
    private val flasher: EspFlasherEngine,
    private val onNotify: (String) -> Unit,
    private val onRequestOpenBuildPanel: (tabIndex: Int) -> Unit,
    private val onSaveDraftBeforeBuild: suspend () -> Unit
) {
    private val _state = MutableStateFlow(
        BuildPanelUiState(termuxInstalled = checkTermuxInstalled())
    )
    val state: StateFlow<BuildPanelUiState> = _state.asStateFlow()

    private var activeFlowJob: Job? = null
    private var assistantHealthJob: Job? = null
    private var activeJobId: String? = null
    private var activeBuildServerProject: String? = null
    private var activeBuildTarget: EspTarget? = null
    private var activeBuildMode: BuildMode = BuildMode.BUILD_AND_RUN
    private var nextLogOffsetBytes: Long = 0L
    private var partialBuildLogLine: String = ""
    private var isAppInBackground: Boolean = false
    private var pendingResumePoll: Boolean = false
    private val cancelFlashFlag = AtomicBoolean(false)
    private val decodedAttemptedIds = mutableSetOf<Long>()
    private var cachedResolver: ContentResolver? = null

    init {
        scope.launch { refreshHealth() }
    }

    fun checkTermuxInstalled(): Boolean = try {
        appContext.packageManager.getPackageInfo("com.termux", PackageManager.PackageInfoFlags.of(0))
        true
    } catch (_: Throwable) {
        try {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun refreshTermuxInstalled() {
        _state.value = _state.value.copy(termuxInstalled = checkTermuxInstalled())
    }

    fun setAssistantVisible(visible: Boolean) {
        assistantHealthJob?.cancel()
        assistantHealthJob = null
        if (!visible) return
        refreshTermuxInstalled()
        assistantHealthJob = scope.launch {
            while (isActive) {
                val status = refreshHealth()
                // Retry every 2s while server is off or unpaired and the sheet is visible
                if (status is ServerStatus.Connected || status is ServerStatus.Building) {
                    delay(4_000L)
                } else {
                    delay(2_000L)
                }
            }
        }
    }

    fun setActiveTab(index: Int) {
        _state.value = _state.value.copy(activeTabIndex = index.coerceIn(0, 1))
    }

    fun clearBuildLogText(): String = _state.value.logLines.joinToString("\n")

    fun markFirmwareNotFromBuildAndRun() {
        _state.value = _state.value.copy(
            firmwareFromBuildAndRun = false,
            awaitingBoardToFlash = false
        )
    }

    suspend fun refreshHealth(): ServerStatus {
        val termux = checkTermuxInstalled()
        val token = tokenStore.getToken()
        val result = client.health(token)
        val status = result.fold(
            onSuccess = { h ->
                if (!h.paired || token.isNullOrBlank()) {
                    ServerStatus.Unpaired(serverVersion = h.serverVersion)
                } else if (h.busy) {
                    ServerStatus.Building(
                        idfVersion = h.idfVersion,
                        targets = h.targets.orEmpty(),
                        jobId = h.currentJob
                    )
                } else {
                    ServerStatus.Connected(
                        idfVersion = h.idfVersion,
                        targets = h.targets.orEmpty(),
                        serverVersion = h.serverVersion,
                        busy = false
                    )
                }
            },
            onFailure = { err ->
                if (err is BuildServerException && err.isUnauthorized) {
                    tokenStore.clearToken()
                    ServerStatus.Unpaired(errorMessage = "Session token rejected (401). Please pair again.")
                } else {
                    ServerStatus.Off
                }
            }
        )
        _state.value = _state.value.copy(serverStatus = status, termuxInstalled = termux)
        return status
    }

    fun pairWithCode(code: String) {
        val clean = code.trim()
        if (clean.length != 6 || !clean.all { it.isDigit() }) {
            _state.value = _state.value.copy(pairingError = "Enter the 6-digit pairing code shown by idf-server.")
            return
        }
        if (_state.value.isPairing) return
        scope.launch {
            _state.value = _state.value.copy(isPairing = true, pairingError = null)
            client.pair(clean)
                .onSuccess { res ->
                    tokenStore.saveToken(res.token)
                    _state.value = _state.value.copy(isPairing = false, pairingError = null)
                    refreshHealth()
                    onNotify("Paired with ESP-IDF build server.")
                }
                .onFailure { err ->
                    val msg = err.message ?: "Pairing failed."
                    _state.value = _state.value.copy(isPairing = false, pairingError = msg)
                }
        }
    }

    fun onAppPause() {
        isAppInBackground = true
    }

    fun onAppResume() {
        isAppInBackground = false
        if (pendingResumePoll && activeJobId != null && activeFlowJob?.isActive != true) {
            pendingResumePoll = false
            val jobId = activeJobId ?: return
            val token = tokenStore.getToken() ?: return
            val resolver = cachedResolver ?: return
            val project = activeBuildServerProject ?: return
            val target = activeBuildTarget ?: return
            val mode = activeBuildMode
            activeFlowJob = scope.launch {
                runPollingAndFinalize(resolver, token, jobId, project, target, mode)
            }
        }
    }

    fun startBuild(
        resolver: ContentResolver,
        project: EspProjectEntity,
        mode: BuildMode
    ) {
        if (_state.value.runState.isActive) {
            onNotify("A build or flash operation is already active.")
            onRequestOpenBuildPanel(_state.value.activeTabIndex)
            return
        }
        cachedResolver = resolver
        cancelFlashFlag.set(false)
        activeBuildMode = mode
        val target = EspTarget.fromId(project.targetId)
        val serverProjectName = BuildServerClient.sanitizeForServer(project.name)
        activeBuildServerProject = serverProjectName
        activeBuildTarget = target
        activeJobId = null
        nextLogOffsetBytes = 0L
        partialBuildLogLine = ""
        pendingResumePoll = false

        _state.value = _state.value.copy(
            runState = BuildRunState.Saving,
            logLines = emptyList(),
            errors = emptyList(),
            warnings = emptyList(),
            hint = null,
            size = null,
            progress = null,
            elapsedS = 0.0,
            awaitingBoardToFlash = false,
            activeTabIndex = 1
        )
        onRequestOpenBuildPanel(1)

        activeFlowJob = scope.launch {
            try {
                // 1. Save pending editor draft
                onSaveDraftBeforeBuild()

                // 2. Check /health and target support
                val token = tokenStore.getToken()
                if (token.isNullOrBlank()) {
                    refreshHealth()
                    failFlow("Build server is not paired. Enter the 6-digit code from idf-server.")
                    return@launch
                }
                val healthResult = client.health(token)
                val health = healthResult.getOrElse { err ->
                    if (err is BuildServerException && err.isUnauthorized) {
                        tokenStore.clearToken()
                        _state.value = _state.value.copy(
                            serverStatus = ServerStatus.Unpaired(errorMessage = err.message)
                        )
                        failFlow("Session expired (401). Please pair again.")
                    } else {
                        _state.value = _state.value.copy(serverStatus = ServerStatus.Off)
                        failFlow("Build server is offline. Start idf-server in Termux and retry.")
                    }
                    return@launch
                }
                if (!health.paired) {
                    _state.value = _state.value.copy(serverStatus = ServerStatus.Unpaired(health.serverVersion))
                    failFlow("Build server is not paired. Enter the 6-digit code first.")
                    return@launch
                }
                val supportedTargets = health.targets.orEmpty().map { it.lowercase() }
                if (supportedTargets.isNotEmpty() && target.id.lowercase() !in supportedTargets) {
                    failFlow("Target '${target.id}' is not supported by this server (${supportedTargets.joinToString(", ")}).")
                    return@launch
                }
                _state.value = _state.value.copy(
                    serverStatus = ServerStatus.Connected(health.idfVersion, health.targets.orEmpty(), health.serverVersion, health.busy)
                )

                // 3. Create ZIP in memory (reusing ProjectZipManager) and upload ALL files
                val projectFiles = repo.getFiles(project.id).map { it.relativePath to it.content }
                if (projectFiles.isEmpty()) {
                    failFlow("Project has no files to build.")
                    return@launch
                }
                val zipBytes = ProjectZipManager.buildZipBytes(serverProjectName, projectFiles)
                _state.value = _state.value.copy(
                    runState = BuildRunState.Uploading(serverProjectName, zipBytes.size)
                )
                appendBuildLog("[IDF Studio] Uploading ${projectFiles.size} files (${zipBytes.size} B) for $serverProjectName (${target.id})...")

                val startRes = client.startBuild(
                    token = token,
                    projectName = serverProjectName,
                    targetId = target.id,
                    zipBytes = zipBytes,
                    clean = (mode == BuildMode.CLEAN_BUILD_AND_RUN)
                ).getOrElse { err ->
                    if (err is BuildServerException && err.isUnauthorized) {
                        tokenStore.clearToken()
                        _state.value = _state.value.copy(serverStatus = ServerStatus.Unpaired(errorMessage = err.message))
                    }
                    failFlow(err.message ?: "Failed to start build.")
                    return@launch
                }

                activeJobId = startRes.jobId
                _state.value = _state.value.copy(
                    runState = BuildRunState.Building(jobId = startRes.jobId, status = "queued"),
                    serverStatus = ServerStatus.Building(health.idfVersion, health.targets.orEmpty(), startRes.jobId)
                )

                // 4. Poll every 400 ms until log_complete == true
                runPollingAndFinalize(resolver, token, startRes.jobId, serverProjectName, target, mode)
            } catch (_: CancellationException) {
                if (_state.value.runState.isActive) {
                    _state.value = _state.value.copy(runState = BuildRunState.Cancelled())
                }
            } catch (e: Exception) {
                failFlow(e.message ?: "Build failed.")
            }
        }
    }

    private suspend fun runPollingAndFinalize(
        resolver: ContentResolver,
        token: String,
        jobId: String,
        serverProjectName: String,
        target: EspTarget,
        mode: BuildMode
    ) {
        var finalStatus: com.example.domain.BuildStatusResponse? = null
        while (true) {
            if (isAppInBackground) {
                pendingResumePoll = true
                return
            }
            val pollRes = client.pollBuild(token, jobId, nextLogOffsetBytes)
            val status = pollRes.getOrElse { err ->
                if (err is BuildServerException && err.isNotFound) {
                    activeJobId = null
                    refreshHealth()
                    failFlow("Build server restarted while compiling (404). Start the build again.")
                    return
                }
                if (err is BuildServerException && err.isUnauthorized) {
                    activeJobId = null
                    tokenStore.clearToken()
                    _state.value = _state.value.copy(serverStatus = ServerStatus.Unpaired(errorMessage = err.message))
                    failFlow("Session token rejected (401). Please pair again.")
                    return
                }
                failFlow(err.message ?: "Lost connection to build server.")
                return
            }

            if (status.log.isNotEmpty()) {
                appendBuildLogChunk(status.log)
            }
            nextLogOffsetBytes = status.nextOffset

            _state.value = _state.value.copy(
                runState = BuildRunState.Building(
                    jobId = jobId,
                    status = status.status,
                    progress = status.progress,
                    elapsedS = status.elapsedS
                ),
                progress = status.progress,
                elapsedS = status.elapsedS,
                errors = status.errors,
                warnings = status.warnings,
                hint = status.hint ?: _state.value.hint,
                size = status.size ?: _state.value.size
            )

            if (status.logComplete) {
                flushPartialLogLine()
                finalStatus = status
                break
            }
            delay(400L)
        }

        activeJobId = null
        refreshHealth()

        if (finalStatus.cancelled) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Cancelled("Build cancelled."),
                elapsedS = finalStatus.elapsedS
            )
            return
        }

        if (finalStatus.status != "success") {
            val firstErr = finalStatus.errors.firstOrNull()?.message
                ?: finalStatus.hint
                ?: "Build failed (${finalStatus.status})."
            _state.value = _state.value.copy(
                runState = BuildRunState.Failed(
                    message = firstErr,
                    hint = finalStatus.hint,
                    errorCount = finalStatus.errors.size
                ),
                activeTabIndex = 0 // 5. Open Problems tab on failure
            )
            onRequestOpenBuildPanel(0)
            return
        }

        // 6. Download and extract artifacts safely (zip-slip protection)
        _state.value = _state.value.copy(runState = BuildRunState.Downloading(jobId))
        appendBuildLog("[IDF Studio] Downloading compiled artifacts...")
        val zipBytes = client.downloadArtifacts(token, jobId).getOrElse { err ->
            failFlow("Failed to download build artifacts: ${err.message}", hint = finalStatus.hint)
            return
        }

        val artifactsDir = File(appContext.filesDir, "last_build/$serverProjectName")
        val extracted = BuildArtifactExtractor.extractToDirectory(
            zipBytes = zipBytes,
            targetDir = artifactsDir,
            folderLabel = "Build: $serverProjectName"
        ).getOrElse { err ->
            failFlow("Artifact extraction rejected: ${err.message}")
            return
        }
        val importedFolder = BuildArtifactExtractor.toImportedBuildFolder(extracted).getOrElse { err ->
            failFlow("Invalid flasher_args.json in artifacts: ${err.message}")
            return
        }

        flasher.applyImportedBuild(importedFolder)
        decodedAttemptedIds.clear()
        _state.value = _state.value.copy(
            lastBuiltProjectName = serverProjectName,
            lastBuiltTargetId = target.id,
            firmwareFromBuildAndRun = true,
            size = finalStatus.size,
            elapsedS = finalStatus.elapsedS,
            decodedBacktraces = emptyMap()
        )
        appendBuildLog("[IDF Studio] Loaded ${importedFolder.segments.size} segment(s) into Flasher.")

        if (mode == BuildMode.BUILD_ONLY) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Done(
                    projectName = serverProjectName,
                    size = finalStatus.size,
                    elapsedS = finalStatus.elapsedS,
                    awaitingBoard = false,
                    flashedAndOpenedMonitor = false
                )
            )
            onNotify("Compiled $serverProjectName successfully.")
            return
        }

        // 7-9. Flash if board is connected and permitted; otherwise wait for user action (NEVER auto-flash on attach)
        val board = usbManager.devices.value.firstOrNull { it.hasPermission && it.isKnownBridge }
        if (board == null) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Done(
                    projectName = serverProjectName,
                    size = finalStatus.size,
                    elapsedS = finalStatus.elapsedS,
                    awaitingBoard = true,
                    flashedAndOpenedMonitor = false
                ),
                awaitingBoardToFlash = true
            )
            appendBuildLog("[IDF Studio] Compiled. Connect your board to flash.")
            onNotify("Compiled. Connect your board to flash.")
            return
        }

        flashBuiltFirmware(resolver, board, serverProjectName, target, finalStatus.size, finalStatus.elapsedS)
    }

    fun flashLastBuiltNow(resolver: ContentResolver) {
        val state = _state.value
        val projectName = state.lastBuiltProjectName ?: return
        val targetId = state.lastBuiltTargetId ?: return
        if (state.runState.isActive) return
        val board = usbManager.devices.value.firstOrNull { it.isKnownBridge }
        if (board == null) {
            onNotify("Connect an ESP32 board over USB-OTG first.")
            return
        }
        if (!usbManager.usbManager.hasPermission(board.rawDevice)) {
            usbManager.requestPermission(board)
            onNotify("Approve the USB permission prompt, then tap Flash now.")
            return
        }
        cancelFlashFlag.set(false)
        activeFlowJob = scope.launch {
            flashBuiltFirmware(
                resolver = resolver,
                board = board,
                projectName = projectName,
                target = EspTarget.fromId(targetId),
                size = state.size,
                elapsedS = state.elapsedS
            )
        }
    }

    private suspend fun flashBuiltFirmware(
        resolver: ContentResolver,
        board: com.example.hardware.AttachedUsbDevice,
        projectName: String,
        target: EspTarget,
        size: BuildSize?,
        elapsedS: Double
    ) {
        _state.value = _state.value.copy(
            awaitingBoardToFlash = false,
            runState = BuildRunState.Probing(board.chipLabel)
        )
        val ok = flasher.flashSelectedSegments(
            resolver = resolver,
            device = board,
            expectedProjectTarget = target,
            onPhaseChanged = { phase, segLabel, progress ->
                val next = when (phase) {
                    "probing" -> BuildRunState.Probing(board.chipLabel)
                    "verifying" -> BuildRunState.Verifying(segLabel)
                    else -> BuildRunState.Flashing(progress = progress, segmentLabel = segLabel)
                }
                _state.value = _state.value.copy(runState = next)
            },
            isCancelRequested = { cancelFlashFlag.get() }
        )

        if (cancelFlashFlag.get()) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Cancelled("Flashing cancelled by user.")
            )
            return
        }
        if (ok) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Done(
                    projectName = projectName,
                    size = size,
                    elapsedS = elapsedS,
                    awaitingBoard = false,
                    flashedAndOpenedMonitor = true
                )
            )
        } else {
            val err = flasher.state.value.statusError ?: "Flashing failed."
            _state.value = _state.value.copy(
                runState = BuildRunState.Failed(message = err)
            )
        }
    }

    fun cancelActiveFlow() {
        val current = _state.value.runState
        if (!current.isActive) return
        if (current.isFlashPhase) {
            cancelFlashFlag.set(true)
            appendBuildLog("[IDF Studio] Cancelling flash after current block...")
            return
        }
        val jobId = activeJobId
        val token = tokenStore.getToken()
        if (jobId != null && !token.isNullOrBlank()) {
            scope.launch {
                appendBuildLog("[IDF Studio] Sending cancel request...")
                client.cancelBuild(token, jobId)
                    .onFailure { err ->
                        appendBuildLog("[IDF Studio] Cancel failed: ${err.message}")
                    }
                // Keep polling loop running until log_complete == true
            }
        } else {
            activeFlowJob?.cancel()
            activeJobId = null
            _state.value = _state.value.copy(runState = BuildRunState.Cancelled())
        }
    }

    fun inspectLogLineForBacktrace(line: SerialLogLine) {
        val st = _state.value
        if (!st.firmwareFromBuildAndRun) return
        val projectName = st.lastBuiltProjectName ?: return
        val token = tokenStore.getToken() ?: return
        if (line.id in decodedAttemptedIds) return
        val pcs = BacktraceParser.extractProgramCounters(line.text)
        if (pcs.isEmpty()) return
        decodedAttemptedIds.add(line.id)
        scope.launch {
            client.decodeBacktrace(token, projectName, pcs)
                .onSuccess { res ->
                    if (res.frames.isNotEmpty()) {
                        val updated = _state.value.decodedBacktraces + (line.id to res.frames)
                        _state.value = _state.value.copy(decodedBacktraces = updated)
                    }
                }
        }
    }

    private fun failFlow(message: String, hint: String? = null) {
        appendBuildLog("[ERROR] $message")
        _state.value = _state.value.copy(
            runState = BuildRunState.Failed(
                message = message,
                hint = hint ?: _state.value.hint,
                errorCount = _state.value.errors.size
            )
        )
    }

    private fun appendBuildLog(line: String) {
        val combined = _state.value.logLines + line
        _state.value = _state.value.copy(
            logLines = if (combined.size > MAX_BUILD_LOG_LINES) combined.takeLast(MAX_BUILD_LOG_LINES) else combined
        )
    }

    private fun appendBuildLogChunk(chunk: String) {
        val merged = partialBuildLogLine + chunk.replace("\r\n", "\n").replace("\r", "\n")
        val parts = merged.split('\n')
        partialBuildLogLine = parts.last()
        val complete = parts.dropLast(1)
        if (complete.isNotEmpty()) {
            val combined = _state.value.logLines + complete
            _state.value = _state.value.copy(
                logLines = if (combined.size > MAX_BUILD_LOG_LINES) combined.takeLast(MAX_BUILD_LOG_LINES) else combined
            )
        }
    }

    private fun flushPartialLogLine() {
        if (partialBuildLogLine.isNotEmpty()) {
            appendBuildLog(partialBuildLogLine)
            partialBuildLogLine = ""
        }
    }

    companion object {
        const val MAX_BUILD_LOG_LINES = 2000
    }
}
