package com.example.git

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.Config
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.storage.file.FileBasedConfig
import org.eclipse.jgit.storage.file.WindowCacheConfig
import org.eclipse.jgit.transport.CredentialItem
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.util.FS
import org.eclipse.jgit.util.SystemReader
import java.io.File
import java.nio.file.Files

/** What came out of the working tree: the text files, and the names that could not be read as text. */
data class TreeFiles(val files: Map<String, String>, val skipped: List<String>)

data class GitChange(val path: String, val kind: Kind) {
    enum class Kind { NEW, MODIFIED, DELETED }
}

class GitError(val reason: Reason, detail: String = "") : Exception(detail.ifEmpty { reason.name }) {
    enum class Reason { BAD_URL, NOTHING_TO_COMMIT, UNCOMMITTED, DIVERGED, REJECTED, NO_COMMITS }
}

/**
 * The Git working tree of one project. The app keeps the files in its database; this folder is
 * filled from it before each operation and read back after a clone or a pull.
 *
 * Building a project runs its code with the same user as the app, so nothing found in `.git` is
 * trusted: the configuration is written again and hooks are removed before every operation, and the
 * remote address and the token are always given by the caller.
 */
class GitRepo(val dir: File) {

    val exists: Boolean get() = File(dir, ".git/HEAD").isFile

    private val manifest get() = File(dir, ".git/idfm-files")

    fun init() {
        prepareLibrary()
        dir.mkdirs()
        Git.init().setDirectory(dir).setInitialBranch("main").call().close()
    }

    private fun <T> open(block: (Git) -> T): T {
        prepareLibrary()
        sanitize()
        return Git.open(dir).use(block)
    }

    private fun sanitize() {
        File(dir, ".git/hooks").deleteRecursively()
        File(dir, ".git/config").writeText(
            "[core]\n\trepositoryformatversion = 0\n\tfilemode = false\n\tbare = false\n" +
                "\tlogallrefupdates = true\n\tsymlinks = false\n"
        )
    }

    /** Makes the tree match [files]. Files the app never held (binaries) are left as they are. */
    fun materialize(files: Map<String, String>) {
        val root = dir.canonicalFile
        val before = if (manifest.isFile) manifest.readLines() else emptyList()
        (before - files.keys).forEach { path -> inside(root, path)?.delete() }
        files.forEach { (path, content) ->
            val target = inside(root, path) ?: return@forEach
            target.parentFile?.mkdirs()
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (!target.isFile || !target.readBytes().contentEquals(bytes)) target.writeBytes(bytes)
        }
        manifest.writeText(files.keys.joinToString("\n"))
    }

    /** The file for [path], or null if it would fall outside the tree or go through a link. */
    private fun inside(root: File, path: String): File? {
        val parts = path.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." || it.equals(".git", ignoreCase = true) }) return null
        var at = root
        for (part in parts) {
            at = File(at, part)
            if (Files.isSymbolicLink(at.toPath())) return null
        }
        return at
    }

    /** Reads the text files of the tree and remembers them as held by the app. */
    fun readFiles(): TreeFiles {
        val files = sortedMapOf<String, String>()
        val skipped = mutableListOf<String>()
        var total = 0L
        fun walk(folder: File, prefix: String) {
            folder.listFiles().orEmpty().sortedBy { it.name }.forEach { file ->
                val path = prefix + file.name
                when {
                    Files.isSymbolicLink(file.toPath()) -> skipped += path
                    file.isDirectory -> if (file.name.lowercase() !in ignoredFolders) walk(file, "$path/")
                    file.length() > MAX_FILE || total + file.length() > MAX_TOTAL || files.size >= MAX_FILES ->
                        skipped += path
                    else -> {
                        val bytes = file.readBytes()
                        val text = String(bytes, Charsets.UTF_8)
                        // Only text that survives the round trip: anything else would be changed on save.
                        if (bytes.any { it == 0.toByte() } || !text.toByteArray(Charsets.UTF_8).contentEquals(bytes)) {
                            skipped += path
                        } else {
                            files[path] = text
                            total += bytes.size
                        }
                    }
                }
            }
        }
        walk(dir, "")
        manifest.writeText(files.keys.joinToString("\n"))
        return TreeFiles(files, skipped)
    }

    fun changes(): List<GitChange> = open { git ->
        val status = git.status().call()
        val new = status.untracked + status.added
        val deleted = status.missing + status.removed
        val modified = status.modified + status.changed - new - deleted
        (new.map { GitChange(it, GitChange.Kind.NEW) } +
            modified.map { GitChange(it, GitChange.Kind.MODIFIED) } +
            deleted.map { GitChange(it, GitChange.Kind.DELETED) })
            .sortedBy { it.path }
    }

    fun branch(): String = open { it.repository.branch ?: "main" }

    fun lastCommit(): String? = open { git ->
        if (git.repository.resolve(Constants.HEAD) == null) null
        else git.log().setMaxCount(1).call().first().let { "${it.name.take(7)} ${it.shortMessage}" }
    }

    fun commit(message: String, name: String, email: String) {
        if (changes().isEmpty()) throw GitError(GitError.Reason.NOTHING_TO_COMMIT)
        open { git ->
            git.add().addFilepattern(".").call()
            git.add().setUpdate(true).addFilepattern(".").call()
            git.commit().setMessage(message).setAuthor(name, email).setCommitter(name, email)
                .setNoVerify(true).setSign(false).call()
        }
    }

    fun push(url: String, token: String) = open { git ->
        if (git.repository.resolve(Constants.HEAD) == null) throw GitError(GitError.Reason.NO_COMMITS)
        val ref = "refs/heads/${git.repository.branch}"
        val results = git.push().setRemote(url).setRefSpecs(RefSpec("$ref:$ref"))
            .setCredentialsProvider(credentials(url, token)).setTimeout(TIMEOUT_S).call()
        val failed = results.flatMap { it.remoteUpdates }.firstOrNull {
            it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE
        }
        if (failed != null) throw GitError(GitError.Reason.REJECTED, failed.message ?: failed.status.name)
    }

    /** Brings the remote commits only when they follow the local ones; it never merges by itself. */
    fun pull(url: String, token: String) {
        if (changes().isNotEmpty()) throw GitError(GitError.Reason.UNCOMMITTED)
        open { git ->
            val branch = git.repository.branch
            val tracking = "refs/remotes/origin/$branch"
            git.fetch().setRemote(url).setRefSpecs(RefSpec("+refs/heads/$branch:$tracking"))
                .setCredentialsProvider(credentials(url, token)).setTimeout(TIMEOUT_S).call()
            val remote = git.repository.resolve(tracking) ?: return@open
            if (git.repository.resolve(Constants.HEAD) == null) {
                git.reset().setMode(ResetCommand.ResetType.HARD).setRef(remote.name).call()
            } else {
                val result = git.merge().include(remote).setFastForward(MergeCommand.FastForwardMode.FF_ONLY).call()
                if (!result.mergeStatus.isSuccessful) throw GitError(GitError.Reason.DIVERGED)
            }
        }
    }

    fun clone(url: String, token: String) {
        prepareLibrary()
        dir.deleteRecursively()
        Git.cloneRepository().setURI(url).setDirectory(dir)
            .setCredentialsProvider(credentials(url, token)).setTimeout(TIMEOUT_S).call().close()
        sanitize()
    }

    companion object {
        private val ignoredFolders = setOf(".git", "build", "managed_components")
        private const val MAX_FILE = 1L * 1024 * 1024
        private const val MAX_TOTAL = 10L * 1024 * 1024
        private const val MAX_FILES = 2000
        private const val TIMEOUT_S = 60

        const val DEFAULT_GITIGNORE = "build/\nmanaged_components/\nsdkconfig\nsdkconfig.old\n"

        /** Only HTTPS, without a user or a password inside the address. */
        fun cleanUrl(raw: String): String? {
            val url = raw.trim()
            val valid = Regex("""https://[A-Za-z0-9.\-]+(:\d{1,5})?/[A-Za-z0-9._~\-/]+""")
            return url.takeIf { valid.matches(it) }
        }

        fun nameFromUrl(url: String): String = url.trimEnd('/').substringAfterLast('/').removeSuffix(".git")

        /** The token is only given to the host the user typed, also after a redirect. */
        private fun credentials(url: String, token: String): CredentialsProvider? {
            if (token.isBlank()) return null
            val host = URIish(url).host ?: return null
            return object : CredentialsProvider() {
                override fun isInteractive() = false
                override fun supports(vararg items: CredentialItem) =
                    items.all { it is CredentialItem.Username || it is CredentialItem.Password }

                override fun get(uri: URIish, vararg items: CredentialItem): Boolean {
                    if (!host.equals(uri.host, ignoreCase = true)) return false
                    items.forEach {
                        if (it is CredentialItem.Username) it.value = "x-access-token"
                        if (it is CredentialItem.Password) it.value = token.toCharArray()
                    }
                    return true
                }
            }
        }

        private var prepared = false

        /** Android has no JMX, and no user or system Git configuration must apply. */
        @Synchronized
        private fun prepareLibrary() {
            if (prepared) return
            SystemReader.setInstance(IsolatedSystemReader(SystemReader.getInstance()))
            WindowCacheConfig().also { it.setExposeStatsViaJmx(false) }.install()
            prepared = true
        }
    }
}

private class IsolatedSystemReader(private val base: SystemReader) : SystemReader() {
    private class Empty(parent: Config?, fs: FS) : FileBasedConfig(parent, File("/dev/null"), fs) {
        override fun load() = Unit
        override fun isOutdated() = false
        override fun save() = Unit
    }

    override fun getHostname(): String = "android"
    override fun getenv(variable: String): String? = if (variable.startsWith("GIT_")) null else base.getenv(variable)
    override fun getProperty(key: String): String? = base.getProperty(key)
    override fun openUserConfig(parent: Config?, fs: FS): FileBasedConfig = Empty(parent, fs)
    override fun openSystemConfig(parent: Config?, fs: FS): FileBasedConfig = Empty(parent, fs)
    override fun openJGitConfig(parent: Config?, fs: FS): FileBasedConfig = Empty(parent, fs)
    override fun getCurrentTime(): Long = base.currentTime
    override fun getTimezone(whenMillis: Long): Int = base.getTimezone(whenMillis)
}
