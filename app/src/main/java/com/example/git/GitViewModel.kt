package com.example.git

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.IdfStudioApp
import com.example.R
import com.example.data.local.EspProjectEntity
import com.example.domain.ProjectZipManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

data class GitUiState(
    val busy: Boolean = false,
    val message: String = "",
    val branch: String = "main",
    val lastCommit: String? = null,
    val changes: List<GitChange> = emptyList(),
    val url: String = "",
    val hasToken: Boolean = false,
    val name: String = "",
    val email: String = ""
)

class GitViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as IdfStudioApp).container.projectRepository
    private val settings = GitSettings(application)
    private val root = File(application.filesDir, "git")

    private val _state = MutableStateFlow(GitUiState())
    val state: StateFlow<GitUiState> = _state.asStateFlow()

    private fun str(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)

    private fun host(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    fun open(project: EspProjectEntity, beforeRead: suspend () -> Unit) {
        val url = settings.url(project.id)
        _state.value = GitUiState(
            url = url, name = settings.name, email = settings.email, hasToken = settings.hasToken(host(url))
        )
        run(project.id, beforeRead) { "" }
    }

    fun clearMessage() = _state.update { it.copy(message = "") }

    fun forgetToken(url: String) {
        settings.forgetToken(host(url))
        _state.update { it.copy(hasToken = false) }
    }

    /**
     * Runs [action] with the tree filled from the project, then refreshes what the dialog shows.
     * [action] returns the message for the user.
     */
    private fun run(projectId: Long, beforeRead: suspend () -> Unit, action: suspend (GitRepo) -> String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = "") }
        viewModelScope.launch {
            val message = try {
                beforeRead()
                withContext(Dispatchers.IO) {
                    val git = GitRepo(File(root, projectId.toString()))
                    if (!git.exists) git.init()
                    val files = repo.getFiles(projectId).associate { it.relativePath to it.content }.toMutableMap()
                    if (".gitignore" !in files) {
                        repo.saveFileByPath(projectId, ".gitignore", GitRepo.DEFAULT_GITIGNORE)
                        files[".gitignore"] = GitRepo.DEFAULT_GITIGNORE
                    }
                    git.materialize(files)
                    val text = action(git)
                    val changes = git.changes()
                    val branch = git.branch()
                    val last = git.lastCommit()
                    _state.update { it.copy(changes = changes, branch = branch, lastCommit = last) }
                    text
                }
            } catch (e: Throwable) {
                explain(e)
            }
            _state.update { it.copy(busy = false, message = message) }
        }
    }

    /** Saves the address and the token typed in the dialog, and returns what is used to connect. */
    private fun connection(projectId: Long, rawUrl: String, typedToken: String): Pair<String, String> {
        val url = GitRepo.cleanUrl(rawUrl) ?: throw GitError(GitError.Reason.BAD_URL)
        settings.setUrl(projectId, url)
        val host = host(url)
        if (typedToken.isNotBlank()) settings.saveToken(host, typedToken.trim())
        _state.update { it.copy(url = url, hasToken = settings.hasToken(host)) }
        return url to typedToken.trim().ifEmpty { settings.token(host) }
    }

    fun commit(projectId: Long, message: String, name: String, email: String, beforeRead: suspend () -> Unit) {
        if (message.isBlank() || name.isBlank() || email.isBlank()) {
            _state.update { it.copy(message = str(R.string.git_need_commit_fields)) }
            return
        }
        settings.name = name.trim()
        settings.email = email.trim()
        run(projectId, beforeRead) { git ->
            git.commit(message.trim(), name.trim(), email.trim())
            str(R.string.git_committed)
        }
    }

    fun push(projectId: Long, url: String, token: String, beforeRead: suspend () -> Unit) =
        run(projectId, beforeRead) { git ->
            val (remote, secret) = connection(projectId, url, token)
            git.push(remote, secret)
            str(R.string.git_pushed)
        }

    fun pull(projectId: Long, url: String, token: String, beforeRead: suspend () -> Unit) =
        run(projectId, beforeRead) { git ->
            val (remote, secret) = connection(projectId, url, token)
            git.pull(remote, secret)
            copyIntoProject(projectId, git.readFiles())
            str(R.string.git_pulled)
        }

    /** The tree is the truth after a pull: new and changed files go in, removed ones go out. */
    private suspend fun copyIntoProject(projectId: Long, tree: TreeFiles) {
        val current = repo.getFiles(projectId)
        val byPath = current.associateBy { it.relativePath }
        tree.files.forEach { (path, content) ->
            if (byPath[path]?.content != content) repo.saveFileByPath(projectId, path, content)
        }
        current.filter { it.relativePath !in tree.files && it.relativePath !in tree.skipped }
            .forEach { repo.deleteFile(it.id, projectId) }
    }

    fun clone(rawUrl: String, typedToken: String, onDone: (Long) -> Unit) {
        if (_state.value.busy) return
        val url = GitRepo.cleanUrl(rawUrl)
        if (url == null) {
            _state.update { it.copy(message = str(R.string.git_bad_url)) }
            return
        }
        _state.update { it.copy(busy = true, message = "") }
        viewModelScope.launch {
            val temp = File(root, "clone")
            var created: Long? = null
            val message = try {
                withContext(Dispatchers.IO) {
                    val host = host(url)
                    val token = typedToken.trim().ifEmpty { settings.token(host) }
                    val git = GitRepo(temp)
                    git.clone(url, token)
                    val tree = git.readFiles()
                    if ("CMakeLists.txt" !in tree.files) {
                        str(R.string.git_not_idf)
                    } else {
                        if (typedToken.isNotBlank()) settings.saveToken(host, typedToken.trim())
                        val id = repo.importProject(
                            ProjectZipManager.describe(GitRepo.nameFromUrl(url), tree.files, emptyList(), tree.skipped)
                        )
                        val destination = File(root, id.toString())
                        destination.deleteRecursively()
                        if (!temp.renameTo(destination)) temp.copyRecursively(destination)
                        settings.setUrl(id, url)
                        created = id
                        if (tree.skipped.isEmpty()) "" else str(R.string.git_skipped, tree.skipped.size)
                    }
                }
            } catch (e: Throwable) {
                explain(e)
            } finally {
                withContext(Dispatchers.IO) { temp.deleteRecursively() }
            }
            _state.update { it.copy(busy = false, message = message) }
            created?.let(onDone)
        }
    }

    private fun explain(error: Throwable): String {
        if (error is GitError) {
            return when (error.reason) {
                GitError.Reason.BAD_URL -> str(R.string.git_bad_url)
                GitError.Reason.NOTHING_TO_COMMIT -> str(R.string.git_nothing)
                GitError.Reason.UNCOMMITTED -> str(R.string.git_commit_first)
                GitError.Reason.DIVERGED -> str(R.string.git_diverged)
                GitError.Reason.REJECTED -> str(R.string.git_rejected, error.message.orEmpty())
                GitError.Reason.NO_COMMITS -> str(R.string.git_no_commits)
            }
        }
        val detail = generateSequence(error) { it.cause }.mapNotNull { it.message }.lastOrNull()
            ?: error.javaClass.simpleName
        return when {
            "not authorized" in detail.lowercase() || "authentication" in detail.lowercase() ->
                str(R.string.git_auth)
            else -> str(R.string.git_failed, detail.take(200))
        }
    }
}
