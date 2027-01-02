package com.example.ui.viewmodel

import com.example.R
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import com.example.data.BuildServerClient
import com.example.data.BuildServerException
import com.example.data.BuildServerTokenStore
import com.example.data.ProjectRepository
import com.example.data.local.EspProjectEntity
import com.example.domain.BacktraceParser
import com.example.domain.BacktraceStatus
import com.example.domain.BuildArtifactExtractor
import com.example.domain.BuildMode
import com.example.domain.ConsoleConfig
import com.example.domain.BuildPollRetryPolicy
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
import com.example.engine.Engine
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
    val lastBuiltProjectId: Long? = null,
    val lastBuiltProjectName: String? = null,
    val lastBuiltTargetId: String? = null,
    val problemsProjectId: Long? = null,
    val problemsProjectName: String? = null,
    val flashedProjectId: Long? = null,
    val flashedProjectName: String? = null,
    val flashedTargetId: String? = null,
    val firmwareFromBuildAndRun: Boolean = false,
    val backtraceStatus: BacktraceStatus = BacktraceStatus.NO_MATCHING_FIRMWARE,
    val awaitingBoardToFlash: Boolean = false,
    val idfMotorInstalled: Boolean = false,
    val isPairing: Boolean = false,
    val pairingError: String? = null,
    val decodedBacktraces: Map<Long, List<DecodeFrame>> = emptyMap(),
    val backtraceWarnings: Map<Long, String> = emptyMap(),
    val activeTabIndex: Int = 1 // 0 = Problems, 1 = Log
) {
    val canDecodeBacktrace: Boolean
        get() = firmwareFromBuildAndRun &&
            backtraceStatus == BacktraceStatus.AVAILABLE &&
            !flashedProjectName.isNullOrBlank()

    fun fileProblemLinesFor(activeProjectId: Long?): Map<String, Map<Int, Boolean>> {
        if (activeProjectId == null) return emptyMap()
        val map = linkedMapOf<String, MutableMap<Int, Boolean>>()
        errors.forEach { p ->
            val ownerId = p.projectId ?: problemsProjectId
            if (ownerId != activeProjectId) return@forEach
            val f = p.file?.replace('\\', '/')?.trimStart('/') ?: return@forEach
            val ln = p.line ?: return@forEach
            if (p.isNavigable && ln > 0) {
                map.getOrPut(f) { mutableMapOf() }[ln] = true // true = error
            }
        }
        warnings.forEach { p ->
            val ownerId = p.projectId ?: problemsProjectId
            if (ownerId != activeProjectId) return@forEach
            val f = p.file?.replace('\\', '/')?.trimStart('/') ?: return@forEach
            val ln = p.line ?: return@forEach
            if (p.isNavigable && ln > 0) {
                val fileMap = map.getOrPut(f) { mutableMapOf() }
                if (ln !in fileMap) fileMap[ln] = false // false = warning
            }
        }
        return map
    }

    val fileProblemLines: Map<String, Map<Int, Boolean>>
        get() = fileProblemLinesFor(problemsProjectId)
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
        BuildPanelUiState(idfMotorInstalled = Engine.bundled(appContext) || checkIdfMotorInstalled())
    )
    val state: StateFlow<BuildPanelUiState> = _state.asStateFlow()

    private var activeFlowJob: Job? = null
    private var assistantHealthJob: Job? = null
    private var activeJobId: String? = null
    private var activeBuildProjectId: Long? = null
    private var activeBuildProjectDisplayName: String? = null
    private var activeBuildServerProject: String? = null
    private var activeBuildTarget: EspTarget? = null
    private var activeBuildMode: BuildMode = BuildMode.BUILD_AND_RUN
    private var nextLogOffsetBytes: Long = 0L
    private var consecutivePollErrors: Int = 0
    private var partialBuildLogLine: String = ""
    private var isAppInBackground: Boolean = false
    private var pendingResumePoll: Boolean = false
    private val cancelFlashFlag = AtomicBoolean(false)
    private val decodedAttemptedIds = mutableSetOf<Long>()
    private var cachedResolver: ContentResolver? = null

    init {
        scope.launch { refreshHealth() }
    }

    fun checkIdfMotorInstalled(): Boolean = try {
        appContext.packageManager.getPackageInfo(IDF_MOTOR_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        true
    } catch (_: Throwable) {
        try {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(IDF_MOTOR_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun refreshIdfMotorInstalled() {
        _state.value = _state.value.copy(idfMotorInstalled = Engine.bundled(appContext) || checkIdfMotorInstalled())
    }

    fun setAssistantVisible(visible: Boolean) {
        assistantHealthJob?.cancel()
        assistantHealthJob = null
        if (!visible) return
        refreshIdfMotorInstalled()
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

    fun markFirmwareNotFromBuildAndRun(reason: BacktraceStatus = BacktraceStatus.MANUAL_FLASH) {
        decodedAttemptedIds.clear()
        _state.value = _state.value.copy(
            firmwareFromBuildAndRun = false,
            flashedProjectId = null,
            flashedProjectName = null,
            flashedTargetId = null,
            backtraceStatus = reason,
            awaitingBoardToFlash = false,
            decodedBacktraces = emptyMap(),
            backtraceWarnings = emptyMap()
        )
    }

    private fun syncBundledToken() {
        if (!Engine.bundled(appContext)) return
        val token = Engine.token(appContext) ?: return
        if (token != tokenStore.getToken()) tokenStore.saveToken(token)
    }

    suspend fun refreshHealth(): ServerStatus {
        val idfMotor = Engine.bundled(appContext) || checkIdfMotorInstalled()
        syncBundledToken()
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
                    ServerStatus.Unpaired(errorMessage = if (Engine.bundled(appContext)) {
                        str(R.string.msg_port_busy)
                    } else {
                        str(R.string.msg_token_rejected)
                    })
                } else {
                    ServerStatus.Off
                }
            }
        )
        _state.value = _state.value.copy(serverStatus = status, idfMotorInstalled = idfMotor)
        return status
    }

    fun pairWithCode(code: String) {
        val clean = code.trim()
        if (clean.length != 6 || !clean.all { it.isDigit() }) {
            _state.value = _state.value.copy(pairingError = str(R.string.msg_enter_code))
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
                    onNotify(str(R.string.msg_paired))
                }
                .onFailure { err ->
                    val msg = err.message ?: str(R.string.msg_pair_failed)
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
            val projectId = activeBuildProjectId ?: return
            val projectDisplayName = activeBuildProjectDisplayName ?: return
            val project = activeBuildServerProject ?: return
            val target = activeBuildTarget ?: return
            val mode = activeBuildMode
            activeFlowJob = scope.launch {
                runPollingAndFinalize(resolver, token, jobId, projectId, projectDisplayName, project, target, mode)
            }
        }
    }

    fun startBuild(
        resolver: ContentResolver,
        project: EspProjectEntity,
        mode: BuildMode
    ) {
        if (_state.value.runState.isActive) {
            onNotify(str(R.string.msg_busy))
            onRequestOpenBuildPanel(_state.value.activeTabIndex)
            return
        }
        cachedResolver = resolver
        cancelFlashFlag.set(false)
        activeBuildMode = mode
        val target = EspTarget.fromIdOrNull(project.targetId)
        if (target == null) {
            onNotify(str(R.string.msg_unknown_chip, project.targetId))
            return
        }
        val serverProjectName = BuildServerClient.sanitizeForServer(project.name)
        activeBuildProjectId = project.id
        activeBuildProjectDisplayName = project.name
        activeBuildServerProject = serverProjectName
        activeBuildTarget = target
        activeJobId = null
        nextLogOffsetBytes = 0L
        consecutivePollErrors = 0
        partialBuildLogLine = ""
        pendingResumePoll = false

        _state.value = _state.value.copy(
            runState = BuildRunState.Saving,
            logLines = emptyList(),
            errors = emptyList(),
            warnings = emptyList(),
            problemsProjectId = project.id,
            problemsProjectName = project.name,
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
                syncBundledToken()
                val token = tokenStore.getToken()
                if (token.isNullOrBlank()) {
                    refreshHealth()
                    failFlow(str(R.string.msg_not_paired))
                    return@launch
                }
                val healthResult = client.health(token)
                val health = healthResult.getOrElse { err ->
                    if (err is BuildServerException && err.isUnauthorized) {
                        tokenStore.clearToken()
                        _state.value = _state.value.copy(
                            serverStatus = ServerStatus.Unpaired(errorMessage = err.message)
                        )
                        failFlow(str(R.string.msg_expired))
                    } else {
                        _state.value = _state.value.copy(serverStatus = ServerStatus.Off)
                        failFlow(str(R.string.msg_offline))
                    }
                    return@launch
                }
                if (!health.paired) {
                    _state.value = _state.value.copy(serverStatus = ServerStatus.Unpaired(health.serverVersion))
                    failFlow(str(R.string.msg_not_paired_short))
                    return@launch
                }
                val supportedTargets = health.targets.orEmpty().map { it.lowercase() }
                if (supportedTargets.isNotEmpty() && target.id.lowercase() !in supportedTargets) {
                    failFlow(str(R.string.msg_target, target.id, supportedTargets.joinToString(", ")))
                    return@launch
                }
                _state.value = _state.value.copy(
                    serverStatus = ServerStatus.Connected(health.idfVersion, health.targets.orEmpty(), health.serverVersion, health.busy)
                )

                enableUartConsoleIfNeeded(project.id)

                // 3. Create ZIP in memory (reusing ProjectZipManager) and upload ALL files
                val projectFiles = repo.getFiles(project.id).map { it.relativePath to it.content }
                if (projectFiles.isEmpty()) {
                    failFlow(str(R.string.msg_no_files))
                    return@launch
                }
                val zipBytes = ProjectZipManager.buildZipBytes(serverProjectName, projectFiles)
                _state.value = _state.value.copy(
                    runState = BuildRunState.Uploading(serverProjectName, zipBytes.size)
                )
                appendBuildLog("[ESP-IDF Mobile] Uploading ${projectFiles.size} files (${zipBytes.size} B) for $serverProjectName (${target.id})...")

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
                    failFlow(err.message ?: str(R.string.msg_start_failed))
                    return@launch
                }

                activeJobId = startRes.jobId
                _state.value = _state.value.copy(
                    runState = BuildRunState.Building(jobId = startRes.jobId, status = "queued"),
                    serverStatus = ServerStatus.Building(health.idfVersion, health.targets.orEmpty(), startRes.jobId)
                )

                // 4. Poll with exponential backoff until log_complete == true
                runPollingAndFinalize(
                    resolver = resolver,
                    token = token,
                    jobId = startRes.jobId,
                    projectId = project.id,
                    projectDisplayName = project.name,
                    serverProjectName = serverProjectName,
                    target = target,
                    mode = mode
                )
            } catch (_: CancellationException) {
                if (_state.value.runState.isActive) {
                    _state.value = _state.value.copy(runState = BuildRunState.Cancelled())
                }
            } catch (e: Exception) {
                failFlow(e.message ?: str(R.string.msg_build_failed))
            }
        }
    }

    /** A board on a UART bridge shows nothing if the project logs only to native USB. */
    private suspend fun enableUartConsoleIfNeeded(projectId: Long) {
        val boards = usbManager.devices.value.filter { it.isKnownBridge }
        if (boards.isEmpty() || boards.any { it.isNativeUsb }) return
        val defaults = repo.getFiles(projectId).firstOrNull { it.relativePath == "sdkconfig.defaults" } ?: return
        val updated = ConsoleConfig.enableUart(defaults.content) ?: return
        repo.saveFileByPath(projectId, "sdkconfig.defaults", updated)
        appendBuildLog(
            "[ESP-IDF Mobile] ${boards.first().chipLabel} uses UART0, but this project logged only to native USB. " +
                "sdkconfig.defaults now logs to both."
        )
    }

    private suspend fun runPollingAndFinalize(
        resolver: ContentResolver,
        token: String,
        jobId: String,
        projectId: Long,
        projectDisplayName: String,
        serverProjectName: String,
        target: EspTarget,
        mode: BuildMode
    ) {
        val outcome = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = nextLogOffsetBytes,
            initialConsecutiveErrors = consecutivePollErrors,
            isPaused = { isAppInBackground },
            fetch = { offset -> client.pollBuild(token, jobId, offset) },
            onStatus = { status, updatedOffset ->
                consecutivePollErrors = 0
                if (status.log.isNotEmpty()) {
                    appendBuildLogChunk(status.log)
                }
                nextLogOffsetBytes = updatedOffset

                val taggedErrors = status.errors.map {
                    it.copy(projectId = projectId, projectName = projectDisplayName)
                }
                val taggedWarnings = status.warnings.map {
                    it.copy(projectId = projectId, projectName = projectDisplayName)
                }

                _state.value = _state.value.copy(
                    runState = BuildRunState.Building(
                        jobId = jobId,
                        status = status.status,
                        progress = status.progress,
                        elapsedS = status.elapsedS
                    ),
                    progress = status.progress,
                    elapsedS = status.elapsedS,
                    errors = taggedErrors,
                    warnings = taggedWarnings,
                    problemsProjectId = projectId,
                    problemsProjectName = projectDisplayName,
                    hint = status.hint ?: _state.value.hint,
                    size = status.size ?: _state.value.size
                )
            },
            onTransientError = { attempt, maxAttempts, delayMs, err ->
                consecutivePollErrors = attempt
                appendBuildLog(
                    "[ESP-IDF Mobile] Poll error ($attempt/$maxAttempts): ${err.message ?: "connection issue"}. Retrying in ${delayMs}ms (offset=$nextLogOffsetBytes)..."
                )
            }
        )

        val finalStatus = when (outcome) {
            is BuildPollRetryPolicy.PollOutcome.Paused -> {
                nextLogOffsetBytes = outcome.nextOffset
                consecutivePollErrors = outcome.consecutiveErrors
                pendingResumePoll = true
                return
            }
            is BuildPollRetryPolicy.PollOutcome.Failed -> {
                nextLogOffsetBytes = outcome.nextOffset
                consecutivePollErrors = 0
                activeJobId = null
                val err = outcome.error
                when {
                    err is BuildServerException && err.isNotFound -> {
                        refreshHealth()
                        failFlow(str(R.string.msg_restarted))
                    }
                    err is BuildServerException && err.isUnauthorized -> {
                        tokenStore.clearToken()
                        _state.value = _state.value.copy(serverStatus = ServerStatus.Unpaired(errorMessage = err.message))
                        failFlow(str(R.string.msg_token_rejected))
                    }
                    else -> {
                        val reason = err.message ?: str(R.string.msg_lost)
                        failFlow(str(R.string.msg_lost_after, outcome.consecutiveErrors, reason))
                    }
                }
                return
            }
            is BuildPollRetryPolicy.PollOutcome.Completed -> {
                nextLogOffsetBytes = outcome.nextOffset
                consecutivePollErrors = 0
                flushPartialLogLine()
                outcome.status
            }
        }

        activeJobId = null
        refreshHealth()

        if (finalStatus.cancelled) {
            _state.value = _state.value.copy(
                runState = BuildRunState.Cancelled(str(R.string.msg_cancelled)),
                elapsedS = finalStatus.elapsedS
            )
            return
        }

        if (finalStatus.status != "success") {
            val taggedErrors = finalStatus.errors.map {
                it.copy(projectId = projectId, projectName = projectDisplayName)
            }
            val firstErr = taggedErrors.firstOrNull()?.message
                ?: finalStatus.hint
                ?: str(R.string.msg_build_failed_status, finalStatus.status.toString())
            _state.value = _state.value.copy(
                errors = taggedErrors,
                problemsProjectId = projectId,
                problemsProjectName = projectDisplayName,
                runState = BuildRunState.Failed(
                    message = firstErr,
                    hint = finalStatus.hint,
                    errorCount = taggedErrors.size
                ),
                activeTabIndex = 0 // Open Problems tab on failure
            )
            onRequestOpenBuildPanel(0)
            return
        }

        // Download and extract artifacts safely (zip-slip protection)
        _state.value = _state.value.copy(runState = BuildRunState.Downloading(jobId))
        appendBuildLog("[ESP-IDF Mobile] Downloading compiled artifacts...")
        val zipBytes = client.downloadArtifacts(token, jobId).getOrElse { err ->
            failFlow(str(R.string.msg_download_failed, err.message.toString()), hint = finalStatus.hint)
            return
        }

        val artifactsDir = File(appContext.filesDir, "last_build/$serverProjectName")
        val extracted = BuildArtifactExtractor.extractToDirectory(
            zipBytes = zipBytes,
            targetDir = artifactsDir,
            folderLabel = "Build: $serverProjectName"
        ).getOrElse { err ->
            failFlow(str(R.string.msg_extract_failed, err.message.toString()))
            return
        }
        val importedFolder = BuildArtifactExtractor.toImportedBuildFolder(extracted).getOrElse { err ->
            failFlow(str(R.string.msg_bad_args, err.message.toString()))
            return
        }

        flasher.applyImportedBuild(importedFolder)
        decodedAttemptedIds.clear()
        // Never mark firmwareFromBuildAndRun=true until flashBuiltFirmware() actually succeeds on the board.
        _state.value = _state.value.copy(
            lastBuiltProjectId = projectId,
            lastBuiltProjectName = serverProjectName,
            lastBuiltTargetId = target.id,
            firmwareFromBuildAndRun = false,
            flashedProjectId = null,
            flashedProjectName = null,
            flashedTargetId = null,
            backtraceStatus = BacktraceStatus.BUILD_ONLY_NOT_FLASHED,
            size = finalStatus.size,
            elapsedS = finalStatus.elapsedS,
            decodedBacktraces = emptyMap(),
            backtraceWarnings = emptyMap()
        )
        appendBuildLog("[ESP-IDF Mobile] Loaded ${importedFolder.segments.size} segment(s) into Flasher.")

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
            onNotify(str(R.string.msg_compiled_only, serverProjectName))
            return
        }

        // Flash if board is connected and permitted; otherwise wait for user action (NEVER auto-flash on attach)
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
            appendBuildLog("[ESP-IDF Mobile] Compiled. Connect your board to flash.")
            onNotify(str(R.string.msg_connect_board))
            return
        }

        flashBuiltFirmware(
            resolver = resolver,
            board = board,
            projectId = projectId,
            projectName = serverProjectName,
            target = target,
            size = finalStatus.size,
            elapsedS = finalStatus.elapsedS
        )
    }

    fun flashLastBuiltNow(resolver: ContentResolver) {
        val state = _state.value
        val projectName = state.lastBuiltProjectName ?: return
        val targetId = state.lastBuiltTargetId ?: return
        val projectId = state.lastBuiltProjectId
        if (state.runState.isActive) return
        val board = usbManager.devices.value.firstOrNull { it.isKnownBridge }
        if (board == null) {
            onNotify(str(R.string.msg_need_board))
            return
        }
        if (!usbManager.usbManager.hasPermission(board.rawDevice)) {
            usbManager.requestPermission(board)
            onNotify(str(R.string.msg_usb_permission))
            return
        }
        cancelFlashFlag.set(false)
        activeFlowJob = scope.launch {
            flashBuiltFirmware(
                resolver = resolver,
                board = board,
                projectId = projectId,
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
        projectId: Long?,
        projectName: String,
        target: EspTarget,
        size: BuildSize?,
        elapsedS: Double
    ) {
        _state.value = _state.value.copy(
            awaitingBoardToFlash = false,
            runState = BuildRunState.Probing(board.chipLabel)
        )
        appendBuildLog("[ESP-IDF Mobile] Flashing ${board.chipLabel}...")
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
            markFirmwareNotFromBuildAndRun(BacktraceStatus.BUILD_ONLY_NOT_FLASHED)
            appendBuildLog("[ESP-IDF Mobile] Flashing cancelled. The firmware may be incomplete.")
            _state.value = _state.value.copy(
                runState = BuildRunState.Cancelled(str(R.string.msg_flash_cancelled))
            )
            return
        }
        if (ok) {
            decodedAttemptedIds.clear()
            appendBuildLog("[ESP-IDF Mobile] Flash complete and verified.")
            _state.value = _state.value.copy(
                firmwareFromBuildAndRun = true,
                flashedProjectId = projectId,
                flashedProjectName = projectName,
                flashedTargetId = target.id,
                backtraceStatus = BacktraceStatus.AVAILABLE,
                decodedBacktraces = emptyMap(),
                backtraceWarnings = emptyMap(),
                runState = BuildRunState.Done(
                    projectName = projectName,
                    size = size,
                    elapsedS = elapsedS,
                    awaitingBoard = false,
                    flashedAndOpenedMonitor = true
                )
            )
        } else {
            markFirmwareNotFromBuildAndRun(BacktraceStatus.BUILD_ONLY_NOT_FLASHED)
            val err = flasher.state.value.statusError ?: str(R.string.msg_flash_failed)
            appendBuildLog("[ERROR] $err")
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
            appendBuildLog("[ESP-IDF Mobile] Cancelling flash after current block...")
            return
        }
        val jobId = activeJobId
        val token = tokenStore.getToken()
        if (jobId != null && !token.isNullOrBlank()) {
            scope.launch {
                appendBuildLog("[ESP-IDF Mobile] Sending cancel request...")
                client.cancelBuild(token, jobId)
                    .onFailure { err ->
                        appendBuildLog("[ESP-IDF Mobile] Cancel failed: ${err.message}")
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
        if (line.id in decodedAttemptedIds) return
        val pcs = BacktraceParser.extractProgramCounters(line.text)
        if (pcs.isEmpty()) return
        decodedAttemptedIds.add(line.id)

        val st = _state.value
        if (!st.canDecodeBacktrace) {
            val warning = st.backtraceStatus.warningMessage()
                ?: BacktraceStatus.NO_MATCHING_FIRMWARE.warningMessage()!!
            val updatedWarnings = st.backtraceWarnings + (line.id to warning)
            _state.value = st.copy(
                decodedBacktraces = st.decodedBacktraces - line.id,
                backtraceWarnings = updatedWarnings
            )
            return
        }

        val projectName = st.flashedProjectName ?: return
        val projectId = st.flashedProjectId
        val token = tokenStore.getToken() ?: return
        scope.launch {
            client.decodeBacktrace(token, projectName, pcs)
                .onSuccess { res ->
                    val latest = _state.value
                    // Discard stale decode if the board firmware changed while /decode was in flight.
                    if (!latest.canDecodeBacktrace || latest.flashedProjectName != projectName) {
                        val warning = latest.backtraceStatus.warningMessage()
                            ?: BacktraceStatus.NO_MATCHING_FIRMWARE.warningMessage()!!
                        _state.value = latest.copy(
                            decodedBacktraces = latest.decodedBacktraces - line.id,
                            backtraceWarnings = latest.backtraceWarnings + (line.id to warning)
                        )
                        return@onSuccess
                    }
                    if (res.frames.isNotEmpty()) {
                        val taggedFrames = res.frames.map { it.copy(projectId = projectId) }
                        _state.value = latest.copy(
                            decodedBacktraces = latest.decodedBacktraces + (line.id to taggedFrames),
                            backtraceWarnings = latest.backtraceWarnings - line.id
                        )
                    }
                }
        }
    }

    private fun str(id: Int, vararg args: Any): String =
        if (args.isEmpty()) appContext.getString(id) else appContext.getString(id, *args)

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
        const val IDF_MOTOR_PACKAGE = "mx.cesar.idfprueba"
        const val IDF_MOTOR_RELEASE_URL = "https://github.com/SHARKxXx369/Motor-IDF/releases/tag/fase1"
    }
}
