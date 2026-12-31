package com.example.domain

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import java.io.IOException

@JsonClass(generateAdapter = true)
data class FlasherArgsJson(
    @Json(name = "flash_settings") val flashSettings: FlashSettingsJson? = null,
    @Json(name = "flash_files") val flashFiles: Map<String, String>? = null,
    @Json(name = "app") val app: FlasherArgsComponentJson? = null,
    @Json(name = "extra_esptool_args") val extraEsptoolArgs: ExtraEsptoolArgsJson? = null
)

@JsonClass(generateAdapter = true)
data class FlasherArgsComponentJson(
    @Json(name = "offset") val offset: String? = null,
    @Json(name = "file") val file: String? = null
)

@JsonClass(generateAdapter = true)
data class FlashSettingsJson(
    @Json(name = "flash_mode") val flashMode: String? = null,
    @Json(name = "flash_size") val flashSize: String? = null,
    @Json(name = "flash_freq") val flashFreq: String? = null
)

@JsonClass(generateAdapter = true)
data class ExtraEsptoolArgsJson(
    @Json(name = "chip") val chip: String? = null,
    @Json(name = "after") val after: String? = null,
    @Json(name = "before") val before: String? = null
)

data class FlasherArgsFileEntry(
    val offsetHex: String,
    val offset: Long,
    val relativePath: String
)

data class FlasherArgsConfig(
    val flashFiles: List<FlasherArgsFileEntry>,
    val flashSizeBytes: Int?,
    val flashSizeLabel: String?,
    val flashMode: String?,
    val flashFreq: String?,
    val chip: String?,
    val appEntry: FlasherArgsFileEntry? = null
) {
    fun isAppEntry(entry: FlasherArgsFileEntry): Boolean {
        val app = appEntry ?: return false
        return entry.offset == app.offset && entry.relativePath == app.relativePath
    }
}

object FlasherArgsParser {

    private val moshi: Moshi = Moshi.Builder().build()
    private val adapter = moshi.adapter(FlasherArgsJson::class.java)
    private val flashSizeRegex = Regex("^(\\d+)\\s*(MB|KB)$", RegexOption.IGNORE_CASE)
    private val windowsDriveRegex = Regex("^[a-zA-Z]:")

    fun parse(jsonText: String): Result<FlasherArgsConfig> {
        if (jsonText.isBlank()) {
            return Result.failure(IllegalArgumentException("flasher_args.json is empty"))
        }
        val parsed = try {
            adapter.fromJson(jsonText)
        } catch (e: JsonDataException) {
            return Result.failure(IllegalArgumentException("Invalid flasher_args.json schema: ${e.message}", e))
        } catch (e: IOException) {
            return Result.failure(IllegalArgumentException("Malformed flasher_args.json: ${e.message}", e))
        } ?: return Result.failure(IllegalArgumentException("flasher_args.json parsed to null"))

        val rawFiles = parsed.flashFiles
        if (rawFiles.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("flasher_args.json has no flash_files entries"))
        }

        val entries = mutableListOf<FlasherArgsFileEntry>()
        for ((offsetKey, rawPath) in rawFiles) {
            val offset = parseHexOffset(offsetKey)
                ?: return Result.failure(IllegalArgumentException("Invalid hex offset in flash_files: '$offsetKey'"))
            val normalizedPath = normalizeRelativePath(rawPath)
                .getOrElse { return Result.failure(it) }
            entries += FlasherArgsFileEntry(
                offsetHex = "0x${offset.toString(16)}",
                offset = offset,
                relativePath = normalizedPath
            )
        }
        entries.sortBy { it.offset }

        val appEntry = parsed.app?.let { app ->
            val rawOffset = app.offset?.trim()?.takeIf { it.isNotEmpty() }
            val rawFile = app.file?.trim()?.takeIf { it.isNotEmpty() }
            if (rawOffset != null && rawFile != null) {
                val offset = parseHexOffset(rawOffset)
                    ?: return Result.failure(IllegalArgumentException("Invalid hex offset in app: '$rawOffset'"))
                val normalizedPath = normalizeRelativePath(rawFile)
                    .getOrElse { return Result.failure(it) }
                FlasherArgsFileEntry(
                    offsetHex = "0x${offset.toString(16)}",
                    offset = offset,
                    relativePath = normalizedPath
                )
            } else {
                null
            }
        }

        val rawSize = parsed.flashSettings?.flashSize?.trim()?.takeIf { it.isNotEmpty() }
        val sizeBytes = parseFlashSizeBytes(rawSize)
        val sizeLabel = if (sizeBytes != null) formatFlashSizeLabel(sizeBytes) else null

        val flashMode = parsed.flashSettings?.flashMode?.trim()?.takeIf { it.isNotEmpty() }
        val flashFreq = parsed.flashSettings?.flashFreq?.trim()?.takeIf { it.isNotEmpty() }
        val chip = parsed.extraEsptoolArgs?.chip?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()

        return Result.success(
            FlasherArgsConfig(
                flashFiles = entries,
                flashSizeBytes = sizeBytes,
                flashSizeLabel = sizeLabel,
                flashMode = flashMode,
                flashFreq = flashFreq,
                chip = chip,
                appEntry = appEntry
            )
        )
    }

    fun parseHexOffset(raw: String): Long? {
        val clean = raw.trim().removePrefix("0x").removePrefix("0X")
        if (clean.isEmpty()) return null
        val value = clean.toLongOrNull(16) ?: return null
        return if (value in 0L..0xFFFFFFFFL) value else null
    }

    fun normalizeRelativePath(raw: String): Result<String> {
        val replaced = raw.trim().replace('\\', '/')
        if (replaced.isEmpty()) {
            return Result.failure(IllegalArgumentException("Empty file path in flash_files"))
        }
        if (replaced.startsWith("/") || windowsDriveRegex.containsMatchIn(replaced)) {
            return Result.failure(IllegalArgumentException("Absolute path not allowed in flash_files: '$raw'"))
        }
        val segments = replaced.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Invalid file path in flash_files: '$raw'"))
        }
        if (segments.any { it == ".." }) {
            return Result.failure(IllegalArgumentException("Path traversal ('..') not allowed in flash_files: '$raw'"))
        }
        return Result.success(segments.joinToString("/"))
    }

    fun parseFlashSizeBytes(raw: String?): Int? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = flashSizeRegex.matchEntire(clean) ?: return null
        val amount = match.groupValues[1].toLongOrNull() ?: return null
        if (amount <= 0L) return null
        val bytes = when (match.groupValues[2].uppercase()) {
            "MB" -> amount * 1024L * 1024L
            "KB" -> amount * 1024L
            else -> return null
        }
        return if (bytes in 1L..Int.MAX_VALUE.toLong()) bytes.toInt() else null
    }

    fun formatFlashSizeLabel(bytes: Int): String =
        if (bytes % (1024 * 1024) == 0) "${bytes / (1024 * 1024)}MB"
        else "${bytes / 1024}KB"

    fun normalizeChipId(raw: String): String =
        raw.trim().lowercase().replace("-", "")

    fun matchesChip(expectedChip: String, detectedTarget: EspTarget?): Boolean {
        if (detectedTarget == null) return false
        return normalizeChipId(expectedChip) == normalizeChipId(detectedTarget.id)
    }
}
