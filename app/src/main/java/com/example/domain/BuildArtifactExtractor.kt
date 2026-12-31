package com.example.domain

import android.net.Uri
import com.example.hardware.BuildFolderImporter
import com.example.hardware.FlashSegment
import com.example.hardware.ImportedBuildFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

object BuildArtifactExtractor {

    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L
    private const val MAX_ENTRY_COUNT = 256
    private const val FLASHER_ARGS_FILE = "flasher_args.json"

    /**
     * Safely extracts a build artifacts ZIP into [targetDir] (defending against zip-slip and zip bombs)
     * and parses `flasher_args.json` using the exact same [FlasherArgsParser] used by folder import.
     */
    fun extractToDirectory(
        zipBytes: ByteArray,
        targetDir: File,
        folderLabel: String
    ): Result<ExtractedArtifacts> = runCatching {
        if (targetDir.exists()) {
            targetDir.deleteRecursively()
        }
        if (!targetDir.mkdirs()) {
            error("Unable to create artifacts directory '${targetDir.name}'.")
        }
        val baseCanonical = targetDir.canonicalFile
        val basePrefix = baseCanonical.path + File.separator

        var entryCount = 0
        var totalBytes = 0L
        val extractedFiles = linkedMapOf<String, File>()

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ENTRY_COUNT) {
                    error("Artifacts ZIP exceeds maximum allowed entry count ($MAX_ENTRY_COUNT).")
                }

                val normalized = FlasherArgsParser.normalizeRelativePath(entry.name)
                    .getOrElse {
                        throw SecurityException("Unsafe path in artifacts ZIP: '${entry.name}'")
                    }

                val outFile = File(baseCanonical, normalized).canonicalFile
                if (!outFile.path.startsWith(basePrefix)) {
                    throw SecurityException("Zip-slip blocked for entry: '${entry.name}'")
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                error("Artifacts ZIP exceeds uncompressed size limit.")
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                    extractedFiles[normalized] = outFile
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val argsFile = extractedFiles[FLASHER_ARGS_FILE]
            ?: error("'$FLASHER_ARGS_FILE' not found in build artifacts ZIP.")
        val jsonText = argsFile.readText(Charsets.UTF_8)
        val config = FlasherArgsParser.parse(jsonText).getOrThrow()

        ExtractedArtifacts(
            folderName = folderLabel,
            rootDir = baseCanonical,
            config = config,
            filesByRelativePath = extractedFiles
        )
    }

    /**
     * Converts [ExtractedArtifacts] into an [ImportedBuildFolder] with `file://` URIs ready for [com.example.hardware.EspFlasherEngine].
     */
    fun toImportedBuildFolder(extracted: ExtractedArtifacts): Result<ImportedBuildFolder> = runCatching {
        val usedIds = mutableSetOf<String>()
        val segments = extracted.config.flashFiles.map { entry ->
            val file = extracted.filesByRelativePath[entry.relativePath]
                ?: error("Missing artifact binary referenced by $FLASHER_ARGS_FILE: '${entry.relativePath}'")
            val sizeBytes = file.length()
            val firstByte = if (sizeBytes > 0L) {
                file.inputStream().use { input ->
                    val b = input.read()
                    if (b >= 0) b.toByte() else null
                }
            } else null

            val lowerPath = entry.relativePath.lowercase()
            val isPartitionTable = lowerPath.contains("partition")
            val magicOk = if (isPartitionTable) null else (firstByte?.let { it == 0xE9.toByte() })

            val baseId = BuildFolderImporter.segmentIdFor(entry, extracted.config)
            val uniqueId = if (usedIds.add(baseId)) baseId else "${baseId}_${entry.offset.toString(16)}"
            usedIds.add(uniqueId)

            FlashSegment(
                id = uniqueId,
                label = BuildFolderImporter.segmentLabelFor(entry, extracted.config),
                offsetHex = entry.offsetHex,
                fileName = entry.relativePath,
                uri = Uri.fromFile(file),
                sizeBytes = sizeBytes,
                hasValidEspMagic = magicOk
            )
        }

        ImportedBuildFolder(
            folderName = extracted.folderName,
            config = extracted.config,
            segments = segments
        )
    }
}

data class ExtractedArtifacts(
    val folderName: String,
    val rootDir: File,
    val config: FlasherArgsConfig,
    val filesByRelativePath: Map<String, File>
)
