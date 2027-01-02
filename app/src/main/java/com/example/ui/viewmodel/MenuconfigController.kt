package com.example.ui.viewmodel

import android.content.Context
import com.example.R
import com.example.data.BuildServerClient
import com.example.data.BuildServerException
import com.example.data.BuildServerTokenStore
import com.example.data.ProjectRepository
import com.example.data.local.EspProjectEntity
import com.example.domain.EspTarget
import com.example.domain.MenuNode
import com.example.domain.MenuValues
import com.example.domain.Menuconfig
import com.example.domain.ProjectZipManager
import com.example.engine.Engine
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class MenuPhase { CLOSED, LOADING, READY, SAVING, FAILED }

data class MenuconfigState(
    val phase: MenuPhase = MenuPhase.CLOSED,
    val projectName: String = "",
    val menus: List<MenuNode> = emptyList(),
    val values: MenuValues = MenuValues(),
    /** Ids of the menus entered, outermost first. */
    val path: List<String> = emptyList(),
    val dirty: Boolean = false,
    val message: String = ""
)

/** The full menuconfig: ESP-IDF's own kconfserver, driven through the build server. */
class MenuconfigController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val client: BuildServerClient,
    private val tokenStore: BuildServerTokenStore,
    private val repo: ProjectRepository,
    private val beforeOpen: suspend () -> Unit,
    private val onNotify: (String) -> Unit
) {
    private val _state = MutableStateFlow(MenuconfigState())
    val state: StateFlow<MenuconfigState> = _state.asStateFlow()

    private var loading: Job? = null
    private var project: EspProjectEntity? = null
    private var serverName = ""
    private var jobId: String? = null
    /** Changes are applied one at a time, in the order they were made. */
    private val changes = Mutex()
    private val moshi = Moshi.Builder().build().adapter(Any::class.java)

    private fun str(id: Int) = appContext.getString(id)

    private fun token(): String? {
        if (Engine.bundled(appContext)) Engine.token(appContext)?.let { return it }
        return tokenStore.getToken()
    }

    fun open(target: EspProjectEntity) {
        if (_state.value.phase != MenuPhase.CLOSED) return
        project = target
        serverName = BuildServerClient.sanitizeForServer(target.name)
        _state.value = MenuconfigState(MenuPhase.LOADING, target.name, message = str(R.string.menuconfig_configuring))
        loading = scope.launch {
            try {
                load(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e.message ?: str(R.string.msg_build_failed))
            }
        }
    }

    private suspend fun load(target: EspProjectEntity) {
        beforeOpen()
        val token = token() ?: return fail(str(R.string.msg_not_paired))
        val chip = EspTarget.fromIdOrNull(target.targetId)
            ?: return fail(appContext.getString(R.string.msg_unknown_chip, target.targetId))
        val files = repo.getFiles(target.id).map { it.relativePath to it.content }
        if (files.isEmpty()) return fail(str(R.string.msg_no_files))
        val id = client.startBuild(
            token, serverName, chip.id, ProjectZipManager.buildZipBytes(serverName, files), configureOnly = true
        ).getOrElse { return fail(readable(it)) }.jobId
        jobId = id
        var offset = 0L
        val log = StringBuilder()
        while (true) {
            val status = client.pollBuild(token, id, offset).getOrElse { return fail(readable(it)) }
            offset = status.nextOffset
            log.append(status.log)
            if (status.logComplete) {
                jobId = null
                if (status.status != "success") {
                    val first = status.errors.firstOrNull()?.message.orEmpty()
                    return fail(listOf(first, status.hint.orEmpty(), log.takeLast(1500).toString())
                        .filter { it.isNotBlank() }.joinToString("\n\n"))
                }
                break
            }
            delay(700)
        }
        val json = client.config(token, serverName, "open").getOrElse { return fail(readable(it)) }
        _state.update {
            it.copy(
                phase = MenuPhase.READY,
                menus = Menuconfig.parseMenus(json),
                values = Menuconfig.parseValues(json),
                message = ""
            )
        }
    }

    private fun readable(error: Throwable): String =
        if (error is BuildServerException) error.message else str(R.string.msg_offline)

    private fun fail(message: String) {
        jobId = null
        _state.update { it.copy(phase = MenuPhase.FAILED, message = message) }
    }

    fun enter(node: MenuNode) = _state.update { it.copy(path = it.path + node.id) }

    /** False when already at the top. */
    fun up(): Boolean {
        if (_state.value.path.isEmpty()) return false
        _state.update { it.copy(path = it.path.dropLast(1)) }
        return true
    }

    fun set(name: String, value: Any) {
        scope.launch {
            changes.withLock {
                if (_state.value.phase != MenuPhase.READY) return@withLock
                val token = token() ?: return@withLock fail(str(R.string.msg_not_paired))
                client.config(token, serverName, "set", moshi.toJson(mapOf("set" to mapOf(name to value))))
                    .onSuccess { json ->
                        val values = Menuconfig.parseValues(json)
                        _state.update {
                            it.copy(values = values, dirty = true, message = values.errors.joinToString("\n"))
                        }
                    }
                    .onFailure { fail(readable(it)) }
            }
        }
    }

    fun save() {
        val target = project ?: return
        if (_state.value.phase != MenuPhase.READY) return
        scope.launch {
            changes.withLock {
                if (_state.value.phase != MenuPhase.READY) return@withLock
                _state.update { it.copy(phase = MenuPhase.SAVING, message = "") }
                val token = token() ?: return@withLock fail(str(R.string.msg_not_paired))
                val json = client.config(token, serverName, "save").getOrElse { return@withLock fail(readable(it)) }
                val saved = moshi.fromJson(json) as? Map<*, *>
                val defaults = saved?.get("sdkconfig_defaults") as? String
                    ?: return@withLock fail(str(R.string.msg_build_failed))
                repo.saveFileByPath(target.id, "sdkconfig.defaults", defaults)
                // A project that ships its own sdkconfig is built from it, so it changes too.
                val full = saved["sdkconfig"] as? String
                if (full != null && repo.getFiles(target.id).any { it.relativePath == "sdkconfig" }) {
                    repo.saveFileByPath(target.id, "sdkconfig", full)
                }
                val flash = (_state.value.values.values["ESPTOOLPY_FLASHSIZE"] as? String)
                    ?.removeSuffix("MB")?.toIntOrNull()
                if (flash != null && flash != target.flashSizeMb) {
                    repo.updateProject(target.copy(flashSizeMb = flash))
                }
                _state.value = MenuconfigState()
                onNotify(str(R.string.menuconfig_saved))
            }
        }
    }

    fun close() {
        loading?.cancel()
        loading = null
        val running = jobId
        jobId = null
        _state.value = MenuconfigState()
        val token = token() ?: return
        scope.launch {
            if (running != null) client.cancelBuild(token, running)
            client.config(token, serverName, "close")
        }
    }
}
