package com.example.domain

data class PartitionEntry(
    val id: String,
    val name: String,
    val type: String,
    val subType: String,
    val offset: Long,
    val size: Long,
    val flags: String = ""
) {
    val endOffset: Long get() = offset + size
}

data class PartitionValidationIssue(
    val severity: Severity,
    val message: String,
    val partitionName: String? = null
) {
    enum class Severity { ERROR, WARNING }
}

object PartitionTable {
    const val PARTITION_TABLE_END = 0x9000L
    const val DATA_ALIGN = 0x1000L   // 4 KB
    const val APP_ALIGN = 0x10000L   // 64 KB

    val validTypes = listOf("app", "data")
    val appSubTypes = listOf("factory", "ota_0", "ota_1", "ota_2", "ota_3", "test")
    val dataSubTypes = listOf("nvs", "nvs_keys", "phy", "ota", "spiffs", "littlefs", "fat", "coredump")

    fun defaultCsv(flashSizeMb: Int): String = when {
        flashSizeMb <= 2 -> """
            |# Name,   Type, SubType, Offset,  Size, Flags
            |nvs,      data, nvs,     0x9000,  0x6000,
            |phy_init, data, phy,     0xf000,  0x1000,
            |factory,  app,  factory, 0x10000, 0x180000,
            |storage,  data, spiffs,  0x190000, 0x70000,
        """.trimMargin() + "\n"

        flashSizeMb == 4 -> """
            |# Name,   Type, SubType, Offset,  Size, Flags
            |nvs,      data, nvs,     0x9000,  0x6000,
            |phy_init, data, phy,     0xf000,  0x1000,
            |factory,  app,  factory, 0x10000, 0x180000,
            |storage,  data, spiffs,  0x190000, 0x270000,
        """.trimMargin() + "\n"

        flashSizeMb == 8 -> """
            |# Name,   Type, SubType, Offset,  Size, Flags
            |nvs,      data, nvs,     0x9000,  0x6000,
            |phy_init, data, phy,     0xf000,  0x1000,
            |factory,  app,  factory, 0x10000, 0x300000,
            |storage,  data, spiffs,  0x310000, 0x4F0000,
        """.trimMargin() + "\n"

        else -> {
            val totalBytes = flashSizeMb.toLong() * 1024L * 1024L
            val factorySize = 0x400000L
            val storageOffset = 0x10000L + factorySize
            val storageSize = (totalBytes - storageOffset).coerceAtLeast(0x10000L)
            """
                |# Name,   Type, SubType, Offset,  Size, Flags
                |nvs,      data, nvs,     0x9000,  0x6000,
                |phy_init, data, phy,     0xf000,  0x1000,
                |factory,  app,  factory, 0x10000, ${formatHex(factorySize)},
                |storage,  data, spiffs,  ${formatHex(storageOffset)}, ${formatHex(storageSize)},
            """.trimMargin() + "\n"
        }
    }

    fun recomputeForFlashSize(entries: List<PartitionEntry>, flashSizeMb: Int): List<PartitionEntry> {
        val totalBytes = flashSizeMb.toLong() * 1024L * 1024L
        if (entries.isEmpty()) return parseCsv(defaultCsv(flashSizeMb))

        val sorted = entries.sortedBy { it.offset }.toMutableList()
        val lastIdx = sorted.lastIndex
        val last = sorted[lastIdx]
        val isResizableData = last.type == "data" &&
            last.subType in setOf("spiffs", "littlefs", "fat")

        if (isResizableData && last.offset + DATA_ALIGN < totalBytes) {
            val newSize = ((totalBytes - last.offset) / DATA_ALIGN) * DATA_ALIGN
            if (newSize >= 0x10000L) {
                sorted[lastIdx] = last.copy(size = newSize)
                if (validate(sorted, flashSizeMb).isEmpty()) {
                    return sorted
                }
            }
        }

        // Fall back to clean single-factory table for the new flash size when existing layout cannot fit cleanly
        return parseCsv(defaultCsv(flashSizeMb))
    }

    fun isDefaultCsv(csv: String, flashSizeMb: Int): Boolean {
        val current = parseCsv(csv).map { listOf(it.name, it.type, it.subType, it.offset.toString(), it.size.toString(), it.flags) }
        if (current.isEmpty()) return true
        val expected = parseCsv(defaultCsv(flashSizeMb)).map { listOf(it.name, it.type, it.subType, it.offset.toString(), it.size.toString(), it.flags) }
        return current == expected
    }

    fun firstAppOffset(csv: String): Long? =
        parseCsv(csv).firstOrNull { it.type == "app" }?.offset

    fun parseCsv(csv: String): List<PartitionEntry> {
        val entries = mutableListOf<PartitionEntry>()
        var cursor = PARTITION_TABLE_END
        csv.lineSequence().forEachIndexed { idx, raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEachIndexed
            val parts = line.split(",").map { it.trim() }
            if (parts.size < 5) return@forEachIndexed
            val name = parts[0]
            val type = parts[1].lowercase()
            val subType = parts[2].lowercase()
            val size = parseSizeOrOffset(parts[4]) ?: 0L
            val offset = parseSizeOrOffset(parts[3]) ?: alignUp(cursor, if (type == "app") APP_ALIGN else DATA_ALIGN)
            val flags = parts.getOrNull(5).orEmpty()
            entries.add(
                PartitionEntry(
                    id = "${idx}_${name}_${offset}",
                    name = name,
                    type = type,
                    subType = subType,
                    offset = offset,
                    size = size,
                    flags = flags
                )
            )
            cursor = offset + size
        }
        return entries
    }

    fun toCsv(entries: List<PartitionEntry>): String {
        val sb = StringBuilder()
        sb.appendLine("# Name,   Type, SubType, Offset,   Size,     Flags")
        entries.forEach { p ->
            sb.appendLine(
                "${p.name.padEnd(9)}, ${p.type.padEnd(4)}, ${p.subType.padEnd(8)}, " +
                    "${formatHex(p.offset).padEnd(9)}, ${formatHex(p.size).padEnd(9)}, ${p.flags}".trimEnd()
            )
        }
        return sb.toString()
    }

    fun autoAlign(entries: List<PartitionEntry>): List<PartitionEntry> {
        var cursor = PARTITION_TABLE_END
        return entries.map { entry ->
            val align = if (entry.type == "app") APP_ALIGN else DATA_ALIGN
            val alignedOffset = alignUp(cursor, align)
            cursor = alignedOffset + entry.size
            entry.copy(offset = alignedOffset)
        }
    }

    fun validate(entries: List<PartitionEntry>, flashSizeMb: Int): List<PartitionValidationIssue> {
        val totalBytes = flashSizeMb.toLong() * 1024L * 1024L
        val issues = mutableListOf<PartitionValidationIssue>()
        val sorted = entries.sortedBy { it.offset }

        sorted.forEachIndexed { idx, p ->
            if (p.offset < PARTITION_TABLE_END) {
                issues.add(
                    PartitionValidationIssue(
                        PartitionValidationIssue.Severity.ERROR,
                        "${p.name} overlaps bootloader/partition table (must start >= 0x9000).",
                        p.name
                    )
                )
            }
            if (p.type == "app" && p.offset % APP_ALIGN != 0L) {
                issues.add(
                    PartitionValidationIssue(
                        PartitionValidationIssue.Severity.ERROR,
                        "${p.name} (app) offset ${formatHex(p.offset)} is not 64 KB aligned.",
                        p.name
                    )
                )
            }
            if (p.type == "data" && p.offset % DATA_ALIGN != 0L) {
                issues.add(
                    PartitionValidationIssue(
                        PartitionValidationIssue.Severity.ERROR,
                        "${p.name} (data) offset ${formatHex(p.offset)} is not 4 KB aligned.",
                        p.name
                    )
                )
            }
            if (p.size <= 0L) {
                issues.add(
                    PartitionValidationIssue(
                        PartitionValidationIssue.Severity.ERROR,
                        "${p.name} size must be greater than zero.",
                        p.name
                    )
                )
            }
            if (p.endOffset > totalBytes) {
                issues.add(
                    PartitionValidationIssue(
                        PartitionValidationIssue.Severity.ERROR,
                        "${p.name} exceeds ${flashSizeMb}MB flash boundary (${formatBytes(p.endOffset - totalBytes)} over).",
                        p.name
                    )
                )
            }
            if (idx > 0) {
                val prev = sorted[idx - 1]
                if (p.offset < prev.endOffset) {
                    issues.add(
                        PartitionValidationIssue(
                            PartitionValidationIssue.Severity.ERROR,
                            "${p.name} overlaps ${prev.name} by ${formatBytes(prev.endOffset - p.offset)}.",
                            p.name
                        )
                    )
                }
            }
        }
        return issues
    }

    fun parseSizeOrOffset(raw: String): Long? {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) return null
        return when {
            clean.startsWith("0x") -> clean.substring(2).toLongOrNull(16)
            clean.endsWith("k") -> clean.dropLast(1).toLongOrNull()?.times(1024L)
            clean.endsWith("m") -> clean.dropLast(1).toLongOrNull()?.times(1024L * 1024L)
            else -> clean.toLongOrNull()
        }
    }

    fun alignUp(value: Long, alignment: Long): Long {
        if (alignment <= 0L) return value
        val rem = value % alignment
        return if (rem == 0L) value else value + (alignment - rem)
    }

    fun formatHex(value: Long): String = "0x" + value.toString(16).uppercase()

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}
