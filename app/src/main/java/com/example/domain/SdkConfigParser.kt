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

    private val enumOptions = mapOf(
        "CONFIG_IDF_TARGET" to EspTarget.entries.map { it.id },
        "CONFIG_ESPTOOLPY_FLASHMODE" to listOf("dio", "qio", "dout", "qout"),
        "CONFIG_ESPTOOLPY_FLASHFREQ" to listOf("80m", "40m", "26m", "20m"),
        "CONFIG_ESPTOOLPY_FLASHSIZE" to listOf("2MB", "4MB", "8MB", "16MB", "32MB"),
        "CONFIG_ESPTOOLPY_MONITOR_BAUD" to listOf("9600", "57600", "115200", "230400", "460800", "921600"),
        "CONFIG_LOG_DEFAULT_LEVEL" to listOf("0", "1", "2", "3", "4", "5")
    )

    fun isInternalKey(key: String): Boolean =
        key == "CONFIG_IDF_CMAKE" ||
            key.startsWith("CONFIG_IDF_TARGET_ARCH_") ||
            key == "CONFIG_IDF_INIT_VERSION" ||
            key.startsWith("CONFIG_IDF_TOOLCHAIN") ||
            key.startsWith("CONFIG_SOC_")

    fun parse(content: String, includeInternal: Boolean = false): List<SdkConfigEntry> {
        val entries = mutableListOf<SdkConfigEntry>()
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            if (line.startsWith("# CONFIG_") && line.endsWith(" is not set")) {
                val key = line.removePrefix("# ").removeSuffix(" is not set").trim()
                if (!includeInternal && isInternalKey(key)) return@forEach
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
                if (!includeInternal && isInternalKey(key)) return@forEach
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
