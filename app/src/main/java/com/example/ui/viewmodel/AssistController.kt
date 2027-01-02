package com.example.ui.viewmodel

import android.content.Context
import com.example.data.BuildServerClient
import com.example.data.BuildServerException
import com.example.domain.Assist
import com.example.domain.CodeAssist
import com.example.domain.EditorTools
import com.example.engine.Engine
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks clangd, through the build server, as the code is typed. */
class AssistController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val client: BuildServerClient
) {
    private val _state = MutableStateFlow(CodeAssist())
    val state: StateFlow<CodeAssist> = _state.asStateFlow()

    private var job: Job? = null
    private val moshi = Moshi.Builder().build().adapter(Any::class.java)

    /** clangd is an optional download of the engine that ships in this app. */
    private fun installed(): Boolean {
        if (!Engine.bundled(appContext)) return false
        val pack = Engine.packs(appContext).firstOrNull { it.id == "clangd" } ?: return false
        return Engine.packState(appContext, pack) == Engine.PackState.INSTALLED
    }

    fun request(projectName: String, path: String, text: String, cursor: Int) {
        job?.cancel()
        if (!Assist.isSource(path)) return
        job = scope.launch {
            delay(200)
            val token = withContext(Dispatchers.IO) { if (installed()) Engine.token(appContext) else null }
                ?: return@launch
            val project = BuildServerClient.sanitizeForServer(projectName)
            val file = mapOf("path" to path, "content" to text)
            if (Assist.wantsCompletion(text, cursor)) {
                val word = EditorTools.wordBefore(text, cursor)
                val (line, character) = Assist.position(text, cursor)
                val body = moshi.toJson(file + mapOf("line" to line, "character" to character))
                client.lsp(token, project, "complete", body).onSuccess { json ->
                    _state.update {
                        it.copy(
                            path = path, wordStart = cursor - word.length, prefix = word,
                            items = Assist.parseItems(json), notice = ""
                        )
                    }
                }.onFailure { failed(it) }
            }
            // The problems wait for a pause: half a word is always an error.
            delay(900)
            client.lsp(token, project, "check", moshi.toJson(file)).onSuccess { json ->
                _state.update {
                    it.copy(diagnosticsPath = path, diagnostics = Assist.parseDiagnostics(json), notice = "")
                }
            }.onFailure { failed(it) }
        }
    }

    /** Only what the user can act on; a build in progress or a lost connection says nothing new. */
    private fun failed(error: Throwable) {
        if (error is BuildServerException && error.statusCode == 409) {
            _state.update { it.copy(notice = error.message, diagnostics = emptyList(), items = emptyList()) }
        }
    }
}
