package com.example.domain

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportedZipProject(
    val name: String,
    val target: EspTarget,
    val flashSizeMb: Int,
    val files: Map<String, String>,
    val skippedFiles: List<String> = emptyList(),
    /** Files that are part of the project but could not be imported (binary, unknown type or size limit). */
    val unsupportedFiles: List<String> = emptyList(),
    /** The project did not say which chip it is for, so ESP32-S3 was chosen. */
    val targetAssumed: Boolean = false
)

object ProjectZipManager {

    private val excludedDirectories = setOf("build", "managed_components")

    fun isExcludedDirectoryPath(path: String): Boolean {
        val segments = path.replace('\\', '/').trim('/').split('/')
        return segments.dropLast(1).any { it.lowercase() in excludedDirectories } ||
            (segments.size == 1 && segments.first().lowercase() in excludedDirectories)
    }

    fun buildZipBytes(
        projectName: String,
        files: List<Pair<String, String>>
    ): ByteArray {
        val rootFolder = ProjectTemplates.sanitizeProjectName(projectName)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            files.forEach { (relativePath, content) ->
                val normalized = relativePath.trimStart('/').replace('\\', '/')
                val entry = ZipEntry("$rootFolder/$normalized")
                zos.putNextEntry(entry)
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    suspend fun exportProjectToZip(
        resolver: ContentResolver,
        destUri: Uri,
        projectName: String,
        files: List<Pair<String, String>>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val zipBytes = buildZipBytes(projectName, files)
            resolver.openOutputStream(destUri)?.use { os ->
                os.write(zipBytes)
            } ?: error("Unable to open destination file stream")
            files.size
        }
    }

    /**
     * Rejects names that two readers could resolve differently: repeated entries, names that only
     * differ in case or Unicode form, and a file that is also a folder.
     */
    fun checkEntryNames(names: Collection<String>) {
        val files = HashSet<String>()
        val folders = HashSet<String>()
        for (name in names) {
            val parts = name.replace('\\', '/').split('/')
            require(parts.none { it.isEmpty() || it == "." || it == ".." } && '\u0000' !in name) {
                "Unsafe path in ZIP: $name"
            }
            val key = parts.map { Normalizer.normalize(it, Normalizer.Form.NFC).lowercase() }
            require(files.add(key.joinToString("/"))) { "Repeated or colliding name in ZIP: $name" }
            for (i in 1 until key.size) folders.add(key.subList(0, i).joinToString("/"))
        }
        val clash = files.firstOrNull { it in folders }
        require(clash == null) { "ZIP uses the same name for a file and a folder: $clash" }
    }

    /** A text extension is not enough. A few stray Latin-1 accents are still accepted. */
    private fun looksBinary(bytes: ByteArray, text: String): Boolean =
        bytes.any { it == 0.toByte() } || text.count { it == '\uFFFD' } > text.length / 20

    suspend fun importProjectFromZip(
        resolver: ContentResolver,
        sourceUri: Uri,
        fallbackName: String = "imported_idf"
    ): Result<ImportedZipProject> = withContext(Dispatchers.IO) {
        runCatching {
            val rawEntries = linkedMapOf<String, String>()
            val skippedFiles = mutableListOf<String>()
            val unsupportedFiles = mutableListOf<String>()
            val seenNames = mutableListOf<String>()
            resolver.openInputStream(sourceUri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    var totalBytes = 0L
                    val maxTotalBytes = 10L * 1024L * 1024L
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        if (!entry.isDirectory) {
                            seenNames.add(name)
                            if (isExcludedDirectoryPath(name)) {
                                skippedFiles.add(name)
                            } else if (name.contains("..") || name.startsWith("/") ||
                                !isSupportedTextFile(name)
                            ) {
                                unsupportedFiles.add(name)
                            } else {
                                val buffer = ByteArrayOutputStream()
                                val chunk = ByteArray(4096)
                                var fits = true
                                var read: Int
                                while (zis.read(chunk).also { read = it } != -1) {
                                    if (totalBytes + buffer.size() + read > maxTotalBytes) {
                                        fits = false
                                        break
                                    }
                                    buffer.write(chunk, 0, read)
                                }
                                // A file that does not fit is dropped alone: it does not use up the quota.
                                val bytes = buffer.toByteArray()
                                val text = String(bytes, Charsets.UTF_8)
                                if (fits && !looksBinary(bytes, text)) {
                                    totalBytes += bytes.size
                                    rawEntries[name] = text
                                } else {
                                    unsupportedFiles.add(name)
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: error("Unable to open ZIP archive")
            checkEntryNames(seenNames)

            if (rawEntries.isEmpty()) {
                error("ZIP archive contains no readable ESP-IDF source or config files.")
            }

            // Strip common top-level directory prefix if present
            val firstSegments = rawEntries.keys.mapNotNull {
                if (it.contains('/')) it.substringBefore('/') else null
            }.distinct()
            val stripPrefix = if (firstSegments.size == 1 &&
                rawEntries.keys.all { it.startsWith("${firstSegments.first()}/") }
            ) {
                "${firstSegments.first()}/"
            } else {
                ""
            }

            val normalizedFiles = linkedMapOf<String, String>()
            rawEntries.forEach { (k, v) ->
                val clean = k.removePrefix(stripPrefix).trimStart('/')
                if (clean.isNotEmpty()) normalizedFiles[clean] = v
            }

            describe(
                name = stripPrefix.removeSuffix("/").ifBlank { fallbackName },
                files = normalizedFiles,
                skipped = skippedFiles.map { it.removePrefix(stripPrefix).trimStart('/') },
                unsupported = unsupportedFiles.map { it.removePrefix(stripPrefix).trimStart('/') }
            )
        }
    }

    /** Chip and flash size of a project that comes from outside, as its own files declare them. */
    fun describe(
        name: String,
        files: Map<String, String>,
        skipped: List<String>,
        unsupported: List<String>
    ): ImportedZipProject {
        val sdkConfig = files["sdkconfig.defaults"] ?: files["sdkconfig"].orEmpty()
        val targetId = SdkConfigParser.readString(sdkConfig, "CONFIG_IDF_TARGET")
        // Never build for another chip than the one the project asks for.
        val target = if (targetId == null) EspTarget.ESP32_S3 else requireNotNull(EspTarget.fromIdOrNull(targetId)) {
            "Chip not supported by this app: $targetId"
        }
        return ImportedZipProject(
            name = ProjectTemplates.sanitizeProjectName(name),
            target = target,
            flashSizeMb = SdkConfigParser.readFlashSizeMb(sdkConfig) ?: target.defaultFlashMb,
            files = files,
            skippedFiles = skipped,
            unsupportedFiles = unsupported,
            targetAssumed = targetId == null
        )
    }

    private fun isSupportedTextFile(path: String): Boolean {
        val lower = path.lowercase()
        val allowedExt = listOf(
            ".c", ".h", ".cpp", ".hpp", ".cc", ".cmake", ".txt", ".csv",
            ".md", ".json", ".yml", ".yaml", ".conf", ".projbuild", ".defaults",
            ".s", ".ld", ".lf", ".inc", ".ini", ".toml", ".py",
            ".pem", ".crt", ".key", ".html", ".css", ".js", ".svg"
        )
        val fileName = lower.substringAfterLast('/')
        return fileName == "sdkconfig" ||
            fileName == "kconfig" ||
            fileName.startsWith("sdkconfig.") ||
            allowedExt.any { lower.endsWith(it) }
    }
}
