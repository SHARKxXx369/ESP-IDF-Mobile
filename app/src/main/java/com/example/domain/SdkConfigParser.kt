package com.example.domain

enum class SdkConfigCategory(val label: String) {
    TARGET("Target"),
    FLASHER("Flasher"),
    PARTITION("Partitions"),
    FREERTOS("FreeRTOS"),
    WIFI("Wi-Fi"),
    BLUETOOTH("Bluetooth"),
    LOGGING("Logging"),
    SYSTEM("System")
}

sealed interface SdkConfigValue {
    data class BoolVal(val enabled: Boolean) : SdkConfigValue
    data class StringVal(val value: String) : SdkConfigValue
    data class IntVal(val value: Long, val isHex: Boolean = false) : SdkConfigValue
}

data class SdkConfigEntry(
    val key: String,
    val label: String,
    val category: SdkConfigCategory,
    val value: SdkConfigValue,
    val options: List<String> = emptyList()
)

object SdkConfigParser {

    val flashSizeMbOptions = listOf(1, 2, 4, 8, 16, 32)
    val flashSizeChoiceKeys = flashSizeMbOptions.map { "CONFIG_ESPTOOLPY_FLASHSIZE_${it}MB" }

    val flashModeOptions = listOf("QIO", "QOUT", "DIO", "DOUT")
    val flashModeChoiceKeys = flashModeOptions.map { "CONFIG_ESPTOOLPY_FLASHMODE_$it" }

    val logLevelOptions = listOf("NONE", "ERROR", "WARN", "INFO", "DEBUG", "VERBOSE")
    val logLevelChoiceKeys = logLevelOptions.map { "CONFIG_LOG_DEFAULT_LEVEL_$it" }

    private val choiceGroups = listOf(
        flashSizeChoiceKeys,
        flashModeChoiceKeys,
        logLevelChoiceKeys
    )

    private val deprecatedDerivedKeys = setOf(
        "CONFIG_ESPTOOLPY_FLASHSIZE",
        "CONFIG_ESPTOOLPY_FLASHMODE",
        "CONFIG_ESPTOOLPY_FLASHFREQ",
        "CONFIG_ESPTOOLPY_MONITOR_BAUD",
        "CONFIG_LOG_DEFAULT_LEVEL"
    )

    private val enumOptions = mapOf(
        "CONFIG_IDF_TARGET" to EspTarget.entries.map { it.id }
    )

    fun isInternalKey(key: String): Boolean =
        key == "CONFIG_IDF_CMAKE" ||
            key.startsWith("CONFIG_IDF_TARGET_ARCH_") ||
            key == "CONFIG_IDF_INIT_VERSION" ||
            key.startsWith("CONFIG_IDF_TOOLCHAIN") ||
            key.startsWith("CONFIG_SOC_")

    fun isDerivedOrRemovedKey(key: String): Boolean = key in deprecatedDerivedKeys

    fun choiceGroupFor(key: String): List<String>? =
        choiceGroups.firstOrNull { key in it }

    fun formatChoiceGroup(keys: List<String>, selectedKey: String): String =
        keys.joinToString("\n") { key ->
            if (key == selectedKey) "$key=y" else "# $key is not set"
        }

    fun parse(content: String, includeInternal: Boolean = false): List<SdkConfigEntry> {
        val entries = mutableListOf<SdkConfigEntry>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("# CONFIG_") && line.endsWith(" is not set")) {
                val key = line.removePrefix("# ").removeSuffix(" is not set").trim()
                if (!includeInternal && (isInternalKey(key) || isDerivedOrRemovedKey(key))) return@forEach
                entries.add(
                    SdkConfigEntry(
                        key = key,
                        label = humanizeKey(key),
                        category = categorize(key),
                        value = SdkConfigValue.BoolVal(false)
                    )
                )
                return@forEach
            }

            if (line.startsWith("CONFIG_") && line.contains("=")) {
                val key = line.substringBefore("=").trim()
                if (!includeInternal && (isInternalKey(key) || isDerivedOrRemovedKey(key))) return@forEach
                val rawVal = line.substringAfter("=").trim()
                val parsedValue = when {
                    rawVal == "y" -> SdkConfigValue.BoolVal(true)
                    rawVal == "n" -> SdkConfigValue.BoolVal(false)
                    rawVal.startsWith("\"") && rawVal.endsWith("\"") && rawVal.length >= 2 ->
                        SdkConfigValue.StringVal(rawVal.substring(1, rawVal.length - 1))
                    rawVal.startsWith("0x", ignoreCase = true) ->
                        rawVal.substring(2).toLongOrNull(16)?.let {
                            SdkConfigValue.IntVal(it, isHex = true)
                        } ?: SdkConfigValue.StringVal(rawVal)
                    rawVal.toLongOrNull() != null ->
                        SdkConfigValue.IntVal(rawVal.toLong(), isHex = false)
                    else -> SdkConfigValue.StringVal(rawVal)
                }
                entries.add(
                    SdkConfigEntry(
                        key = key,
                        label = humanizeKey(key),
                        category = categorize(key),
                        value = parsedValue,
                        options = enumOptions[key].orEmpty()
                    )
                )
            }
        }
        return entries
    }

    fun updateEntry(content: String, key: String, newValue: SdkConfigValue): String {
        val group = choiceGroupFor(key)
        if (group != null && newValue is SdkConfigValue.BoolVal && newValue.enabled) {
            return setChoice(content, group, key)
        }
        return setSingleEntry(content, key, newValue)
    }

    fun setFlashSizeChoice(content: String, flashSizeMb: Int): String =
        setChoice(content, flashSizeChoiceKeys, "CONFIG_ESPTOOLPY_FLASHSIZE_${flashSizeMb}MB")

    fun setFlashModeChoice(content: String, mode: String): String =
        setChoice(content, flashModeChoiceKeys, "CONFIG_ESPTOOLPY_FLASHMODE_${mode.uppercase()}")

    fun setLogLevelChoice(content: String, level: String): String =
        setChoice(content, logLevelChoiceKeys, "CONFIG_LOG_DEFAULT_LEVEL_${level.uppercase()}")

    fun setChoice(content: String, groupKeys: List<String>, selectedKey: String): String {
        var updated = content
        // Remove deprecated derived string key matching this choice group
        val legacyKey = when (groupKeys) {
            flashSizeChoiceKeys -> "CONFIG_ESPTOOLPY_FLASHSIZE"
            flashModeChoiceKeys -> "CONFIG_ESPTOOLPY_FLASHMODE"
            logLevelChoiceKeys -> "CONFIG_LOG_DEFAULT_LEVEL"
            else -> null
        }
        if (legacyKey != null) {
            updated = removeKey(updated, legacyKey)
        }
        groupKeys.forEach { key ->
            updated = setSingleEntry(updated, key, SdkConfigValue.BoolVal(key == selectedKey))
        }
        return updated
    }

    private fun setSingleEntry(content: String, key: String, newValue: SdkConfigValue): String {
        val formattedLine = formatEntry(key, newValue)
        var replaced = false
        val lines = content.lines().map { rawLine ->
            val trimmed = rawLine.trim()
            val matchesActive = trimmed.startsWith("$key=")
            val matchesUnset = trimmed == "# $key is not set"
            if (matchesActive || matchesUnset) {
                replaced = true
                formattedLine
            } else {
                rawLine
            }
        }
        return if (replaced) {
            lines.joinToString("\n")
        } else {
            val suffix = if (content.endsWith("\n") || content.isEmpty()) "" else "\n"
            "$content$suffix$formattedLine\n"
        }
    }

    fun removeKey(content: String, key: String): String =
        content.lines()
            .filterNot { rawLine ->
                val trimmed = rawLine.trim()
                trimmed.startsWith("$key=") || trimmed == "# $key is not set"
            }
            .joinToString("\n")

    fun formatEntry(key: String, value: SdkConfigValue): String = when (value) {
        is SdkConfigValue.BoolVal -> if (value.enabled) "$key=y" else "# $key is not set"
        is SdkConfigValue.StringVal -> "$key=\"${value.value}\""
        is SdkConfigValue.IntVal -> if (value.isHex) "$key=0x${value.value.toString(16)}" else "$key=${value.value}"
    }

    fun readString(content: String, key: String): String? =
        parse(content, includeInternal = true).firstOrNull { it.key == key }?.let {
            when (val v = it.value) {
                is SdkConfigValue.StringVal -> v.value
                is SdkConfigValue.IntVal -> if (v.isHex) "0x${v.value.toString(16)}" else v.value.toString()
                is SdkConfigValue.BoolVal -> if (v.enabled) "y" else "n"
            }
        }

    fun readFlashSizeMb(content: String): Int? {
        val entries = parse(content, includeInternal = true)
        for (mb in flashSizeMbOptions) {
            val key = "CONFIG_ESPTOOLPY_FLASHSIZE_${mb}MB"
            val entry = entries.firstOrNull { it.key == key }
            if (entry?.value is SdkConfigValue.BoolVal && entry.value.enabled) {
                return mb
            }
        }
        // Fallback for legacy derived string format
        val legacy = readString(content, "CONFIG_ESPTOOLPY_FLASHSIZE") ?: return null
        return legacy.removeSuffix("MB").removeSuffix("mb").toIntOrNull()
    }

    fun readFlashMode(content: String): String? {
        val entries = parse(content, includeInternal = true)
        for (mode in flashModeOptions) {
            val key = "CONFIG_ESPTOOLPY_FLASHMODE_$mode"
            val entry = entries.firstOrNull { it.key == key }
            if (entry?.value is SdkConfigValue.BoolVal && entry.value.enabled) {
                return mode
            }
        }
        return readString(content, "CONFIG_ESPTOOLPY_FLASHMODE")?.uppercase()
    }

    fun readLogLevel(content: String): String? {
        val entries = parse(content, includeInternal = true)
        for (level in logLevelOptions) {
            val key = "CONFIG_LOG_DEFAULT_LEVEL_$level"
            val entry = entries.firstOrNull { it.key == key }
            if (entry?.value is SdkConfigValue.BoolVal && entry.value.enabled) {
                return level
            }
        }
        val legacyInt = readString(content, "CONFIG_LOG_DEFAULT_LEVEL")?.toIntOrNull() ?: return null
        return logLevelOptions.getOrNull(legacyInt)
    }

    /**
     * Returns true if [content] contains any deprecated derived string keys (FLASHSIZE, FLASHMODE,
     * FLASHFREQ, MONITOR_BAUD, LOG_DEFAULT_LEVEL) or internal build-system keys that need migration.
     */
    fun needsLegacyMigration(content: String): Boolean {
        return content.lineSequence().any { rawLine ->
            val trimmed = rawLine.trim()
            val key = when {
                trimmed.startsWith("# CONFIG_") && trimmed.endsWith(" is not set") ->
                    trimmed.removePrefix("# ").removeSuffix(" is not set").trim()
                trimmed.startsWith("CONFIG_") && trimmed.contains("=") ->
                    trimmed.substringBefore("=").trim()
                else -> return@any false
            }
            isDerivedOrRemovedKey(key) || isInternalKey(key)
        }
    }

    /**
     * Migrates legacy `sdkconfig` content to clean ESP-IDF 6.1 `sdkconfig.defaults` format:
     * - converts derived strings (FLASHSIZE, FLASHMODE, LOG_DEFAULT_LEVEL) to Kconfig choice bools
     * - removes FLASHFREQ, MONITOR_BAUD, and internal build-system keys
     */
    fun migrateLegacySdkConfig(legacyContent: String): String {
        val flashSizeMb = readFlashSizeMb(legacyContent)
        val flashMode = readFlashMode(legacyContent)
        val logLevel = readLogLevel(legacyContent)

        val keptLines = mutableListOf<String>()
        legacyContent.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                keptLines.add("")
                return@forEach
            }
            if (trimmed.startsWith("# CONFIG_") && trimmed.endsWith(" is not set")) {
                val key = trimmed.removePrefix("# ").removeSuffix(" is not set").trim()
                if (!isInternalKey(key) && !isDerivedOrRemovedKey(key)) {
                    keptLines.add(rawLine)
                }
                return@forEach
            }
            if (trimmed.startsWith("CONFIG_") && trimmed.contains("=")) {
                val key = trimmed.substringBefore("=").trim()
                if (!isInternalKey(key) && !isDerivedOrRemovedKey(key)) {
                    keptLines.add(rawLine)
                }
                return@forEach
            }
            keptLines.add(rawLine)
        }

        var result = keptLines.joinToString("\n").trimEnd() + "\n"
        if (flashMode != null && flashMode in flashModeOptions) {
            result = setFlashModeChoice(result, flashMode)
        }
        if (flashSizeMb != null && flashSizeMb in flashSizeMbOptions) {
            result = setFlashSizeChoice(result, flashSizeMb)
        }
        if (logLevel != null && logLevel in logLevelOptions) {
            result = setLogLevelChoice(result, logLevel)
        }
        return result.trimEnd() + "\n"
    }

    private fun categorize(key: String): SdkConfigCategory = when {
        key.startsWith("CONFIG_IDF_TARGET") -> SdkConfigCategory.TARGET
        key.startsWith("CONFIG_ESPTOOLPY") -> SdkConfigCategory.FLASHER
        key.startsWith("CONFIG_PARTITION_TABLE") -> SdkConfigCategory.PARTITION
        key.startsWith("CONFIG_FREERTOS") || key.contains("MAIN_TASK_STACK") -> SdkConfigCategory.FREERTOS
        key.startsWith("CONFIG_ESP_WIFI") -> SdkConfigCategory.WIFI
        key.startsWith("CONFIG_BT_") -> SdkConfigCategory.BLUETOOTH
        key.startsWith("CONFIG_LOG_") -> SdkConfigCategory.LOGGING
        else -> SdkConfigCategory.SYSTEM
    }

    private fun humanizeKey(key: String): String =
        key.removePrefix("CONFIG_")
            .removePrefix("ESPTOOLPY_")
            .removePrefix("PARTITION_TABLE_")
            .removePrefix("ESP_")
            .lowercase()
            .split("_")
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
}
