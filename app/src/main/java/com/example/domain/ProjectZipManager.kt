package com.example.domain

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ImportedZipProject(
    val name: String,
    val target: EspTarget,
    val flashSizeMb: Int,
    val files: Map<String, String>
)

object ProjectZipManager {

    suspend fun exportProjectToZip(
        resolver: ContentResolver,
        destUri: Uri,
        projectName: String,
        files: List<Pair<String, String>>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val rootFolder = ProjectTemplates.sanitizeProjectName(projectName)
            resolver.openOutputStream(destUri)?.use { os ->
                ZipOutputStream(os).use { zos ->
                    files.forEach { (relativePath, content) ->
                        val normalized = relativePath.trimStart('/').replace('\\', '/')
                        val entry = ZipEntry("$rootFolder/$normalized")
                        zos.putNextEntry(entry)
                        zos.write(content.toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }
            } ?: error("Unable to open destination file stream")
            files.size
        }
    }

    suspend fun importProjectFromZip(
        resolver: ContentResolver,
        sourceUri: Uri,
        fallbackName: String = "imported_idf"
    ): Result<ImportedZipProject> = withContext(Dispatchers.IO) {
        runCatching {
            val rawEntries = linkedMapOf<String, String>()
            resolver.openInputStream(sourceUri)?.use { input ->
                ZipInputStream(input).use { zis ->
                    var entry = zis.nextEntry
                    var totalBytes = 0L
                    val maxTotalBytes = 10L * 1024L * 1024L
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        val isSafe = !entry.isDirectory &&
                            !name.contains("..") &&
                            !name.startsWith("/") &&
                            isSupportedTextFile(name)
                        if (isSafe && totalBytes < maxTotalBytes) {
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(4096)
                            var read: Int
                            while (zis.read(chunk).also { read = it } != -1) {
                                totalBytes += read
                                if (totalBytes > maxTotalBytes) break
                                buffer.write(chunk, 0, read)
                            }
                            rawEntries[name] = buffer.toString(Charsets.UTF_8.name())
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: error("Unable to open ZIP archive")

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

            val projectName = stripPrefix.removeSuffix("/").ifBlank { fallbackName }
            val sdkConfig = normalizedFiles["sdkconfig.defaults"]
                ?: normalizedFiles["sdkconfig"].orEmpty()
            val targetId = SdkConfigParser.readString(sdkConfig, "CONFIG_IDF_TARGET") ?: "esp32s3"
            val target = EspTarget.fromId(targetId)
            val flashStr = SdkConfigParser.readString(sdkConfig, "CONFIG_ESPTOOLPY_FLASHSIZE") ?: ""
            val flashMb = flashStr.removeSuffix("MB").toIntOrNull() ?: target.defaultFlashMb

            ImportedZipProject(
                name = ProjectTemplates.sanitizeProjectName(projectName),
                target = target,
                flashSizeMb = flashMb,
                files = normalizedFiles
            )
        }
    }

    private fun isSupportedTextFile(path: String): Boolean {
        val lower = path.lowercase()
        val allowedExt = listOf(
            ".c", ".h", ".cpp", ".hpp", ".cc", ".cmake", ".txt", ".csv",
            ".md", ".json", ".yml", ".yaml", ".conf", ".projbuild", ".defaults"
        )
        val fileName = lower.substringAfterLast('/')
        return fileName == "sdkconfig" ||
            fileName == "kconfig" ||
            fileName.startsWith("sdkconfig.") ||
            allowedExt.any { lower.endsWith(it) }
    }
}
