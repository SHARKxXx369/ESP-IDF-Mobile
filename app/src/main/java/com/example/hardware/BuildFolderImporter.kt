package com.example.hardware

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.example.domain.FlasherArgsConfig
import com.example.domain.FlasherArgsFileEntry
import com.example.domain.FlasherArgsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class ImportedBuildFolder(
    val folderName: String,
    val config: FlasherArgsConfig,
    val segments: List<FlashSegment>
)

object BuildFolderImporter {

    private const val MAX_JSON_BYTES = 1_048_576 // 1 MB safety cap
    private const val FLASHER_ARGS_FILE = "flasher_args.json"

    suspend fun importBuildFolder(
        resolver: ContentResolver,
        treeUri: Uri
    ): Result<ImportedBuildFolder> = withContext(Dispatchers.IO) {
        runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val folderName = queryDisplayName(resolver, rootDocUri) ?: "build"

            val argsDoc = findChild(resolver, treeUri, rootDocId, FLASHER_ARGS_FILE)
                ?: error("'$FLASHER_ARGS_FILE' not found in selected folder '$folderName'.")
            if (argsDoc.isDirectory) {
                error("'$FLASHER_ARGS_FILE' is a directory, not a file.")
            }

            val argsUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, argsDoc.documentId)
            val jsonText = readTextWithLimit(resolver, argsUri, MAX_JSON_BYTES)
            val config = FlasherArgsParser.parse(jsonText).getOrThrow()

            val usedIds = mutableSetOf<String>()
            val segments = config.flashFiles.map { entry ->
                val resolved = resolveRelativeFile(resolver, treeUri, rootDocId, entry.relativePath)
                    ?: error("Missing file referenced by $FLASHER_ARGS_FILE: '${entry.relativePath}'")
                if (resolved.isDirectory) {
                    error("Expected file but found directory at '${entry.relativePath}'")
                }
                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, resolved.documentId)
                val (sizeBytes, firstByte) = inspectBinary(resolver, fileUri)
                val lowerPath = entry.relativePath.lowercase()
                val isPartitionTable = lowerPath.contains("partition")
                val magicOk = if (isPartitionTable) null else (firstByte?.let { it == 0xE9.toByte() })

                val baseId = segmentIdFor(entry, config)
                val uniqueId = if (usedIds.add(baseId)) baseId else "${baseId}_${entry.offset.toString(16)}"
                usedIds.add(uniqueId)

                FlashSegment(
                    id = uniqueId,
                    label = segmentLabelFor(entry, config),
                    offsetHex = entry.offsetHex,
                    fileName = entry.relativePath,
                    uri = fileUri,
                    sizeBytes = sizeBytes,
                    hasValidEspMagic = magicOk
                )
            }

            ImportedBuildFolder(
                folderName = folderName,
                config = config,
                segments = segments
            )
        }
    }

    private data class ChildEntry(
        val documentId: String,
        val isDirectory: Boolean
    )

    private fun resolveRelativeFile(
        resolver: ContentResolver,
        treeUri: Uri,
        rootDocId: String,
        relativePath: String
    ): ChildEntry? {
        val parts = relativePath.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var currentParentId = rootDocId
        for (i in parts.indices) {
            val child = findChild(resolver, treeUri, currentParentId, parts[i]) ?: return null
            if (i < parts.lastIndex) {
                if (!child.isDirectory) return null
                currentParentId = child.documentId
            } else {
                return child
            }
        }
        return null
    }

    private fun findChild(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        targetName: String
    ): ChildEntry? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                if (name == targetName && idIdx >= 0) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    return ChildEntry(
                        documentId = docId,
                        isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    )
                }
            }
        }
        return null
    }

    private fun queryDisplayName(resolver: ContentResolver, docUri: Uri): String? {
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(docUri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }

    private fun readTextWithLimit(resolver: ContentResolver, uri: Uri, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        resolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    error("$FLASHER_ARGS_FILE exceeds maximum allowed size ($maxBytes bytes).")
                }
                out.write(buf, 0, n)
            }
        } ?: error("Cannot open $FLASHER_ARGS_FILE")
        return out.toString(Charsets.UTF_8.name())
    }

    private fun inspectBinary(resolver: ContentResolver, uri: Uri): Pair<Long, Byte?> {
        var size = 0L
        var firstByte: Byte? = null
        resolver.openInputStream(uri)?.use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                if (firstByte == null) firstByte = buf[0]
                size += n
            }
        } ?: error("Cannot read firmware file")
        return size to firstByte
    }

    fun segmentIdFor(entry: FlasherArgsFileEntry, config: FlasherArgsConfig): String {
        val lower = entry.relativePath.lowercase()
        return when {
            config.isAppEntry(entry) -> "app"
            lower.contains("bootloader") -> "bootloader"
            lower.contains("partition") -> "partitions"
            lower.contains("ota_data") -> "custom_ota_${entry.offset.toString(16)}"
            else -> "custom_args_${entry.offset.toString(16)}"
        }
    }

    fun segmentLabelFor(entry: FlasherArgsFileEntry, config: FlasherArgsConfig): String {
        val lower = entry.relativePath.lowercase()
        val baseName = entry.relativePath.substringAfterLast('/')
        return when {
            config.isAppEntry(entry) -> "Application"
            lower.contains("bootloader") -> "Bootloader"
            lower.contains("partition") -> "Partition Table"
            lower.contains("ota_data") -> "OTA Data"
            else -> baseName.substringBeforeLast('.').ifBlank { baseName }
        }
    }
}
