package com.example.domain

enum class EspTarget(
    val id: String,
    val displayName: String,
    val arch: String,
    val coresLabel: String,
    val maxMhz: Int,
    val bootloaderOffset: Long,
    val partitionTableOffset: Long,
    val appOffset: Long,
    val wirelessSummary: String,
    val hasNativeUsb: Boolean,
    val hasBluetooth: Boolean,
    val defaultFlashMb: Int,
    val chipMagicValues: List<Long>,
    val chipId: Int,
    val romSupportsEncryptedFlash: Boolean
) {
    ESP32(
        id = "esp32",
        displayName = "ESP32",
        arch = "Xtensa LX6",
        coresLabel = "Dual-core",
        maxMhz = 240,
        bootloaderOffset = 0x1000L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "Wi-Fi 4 + BT/BLE 4.2",
        hasNativeUsb = false,
        hasBluetooth = true,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0x00F01D83L),
        chipId = 0,
        romSupportsEncryptedFlash = false
    ),
    ESP32_S2(
        id = "esp32s2",
        displayName = "ESP32-S2",
        arch = "Xtensa LX7",
        coresLabel = "Single-core",
        maxMhz = 240,
        bootloaderOffset = 0x1000L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "Wi-Fi 4",
        hasNativeUsb = true,
        hasBluetooth = false,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0x000007C6L),
        chipId = 2,
        romSupportsEncryptedFlash = true
    ),
    ESP32_S3(
        id = "esp32s3",
        displayName = "ESP32-S3",
        arch = "Xtensa LX7",
        coresLabel = "Dual-core + Vector",
        maxMhz = 240,
        bootloaderOffset = 0x0L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "Wi-Fi 4 + BLE 5.0",
        hasNativeUsb = true,
        hasBluetooth = true,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0x00000009L),
        chipId = 9,
        romSupportsEncryptedFlash = true
    ),
    ESP32_C3(
        id = "esp32c3",
        displayName = "ESP32-C3",
        arch = "RISC-V RV32IMC",
        coresLabel = "Single-core",
        maxMhz = 160,
        bootloaderOffset = 0x0L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "Wi-Fi 4 + BLE 5.0",
        hasNativeUsb = true,
        hasBluetooth = true,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0x6921506FL, 0x1B31506FL),
        chipId = 5,
        romSupportsEncryptedFlash = true
    ),
    ESP32_C6(
        id = "esp32c6",
        displayName = "ESP32-C6",
        arch = "RISC-V RV32IMAC",
        coresLabel = "HP + LP core",
        maxMhz = 160,
        bootloaderOffset = 0x0L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "Wi-Fi 6 + BLE 5.3 + 802.15.4",
        hasNativeUsb = true,
        hasBluetooth = true,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0x2CE0806FL),
        chipId = 13,
        romSupportsEncryptedFlash = true
    ),
    ESP32_H2(
        id = "esp32h2",
        displayName = "ESP32-H2",
        arch = "RISC-V RV32IMAC",
        coresLabel = "Single-core",
        maxMhz = 96,
        bootloaderOffset = 0x0L,
        partitionTableOffset = 0x8000L,
        appOffset = 0x10000L,
        wirelessSummary = "BLE 5.3 + Thread/Zigbee",
        hasNativeUsb = true,
        hasBluetooth = true,
        defaultFlashMb = 4,
        chipMagicValues = listOf(0xD7B73E80L),
        chipId = 16,
        romSupportsEncryptedFlash = true
    );

    companion object {
        fun fromIdOrNull(id: String): EspTarget? = entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

        fun fromId(id: String): EspTarget = fromIdOrNull(id) ?: ESP32_S3

        fun fromMagic(magic: Long): EspTarget? =
            entries.firstOrNull { magic in it.chipMagicValues }

        fun fromChipId(chipId: Int): EspTarget? =
            entries.firstOrNull { it.chipId == chipId }
    }
}
