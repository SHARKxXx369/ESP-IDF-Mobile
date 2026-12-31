package com.example.domain

enum class LedType(val label: String) {
    WS2812("WS2812 / RGB (led_strip)"),
    GPIO("Simple GPIO LED")
}

data class BoardProfile(
    val id: String,
    val name: String,
    val target: EspTarget,
    val ledGpio: Int,
    val ledType: LedType,
    val defaultFlashMb: Int,
    val notes: String
) {
    companion object {
        val presets: List<BoardProfile> = listOf(
            BoardProfile(
                id = "s3_supermini",
                name = "ESP32-S3 SuperMini",
                target = EspTarget.ESP32_S3,
                ledGpio = 48,
                ledType = LedType.WS2812,
                defaultFlashMb = 4,
                notes = "Native USB-Serial/JTAG, onboard WS2812 RGB on GPIO48, 4 MB flash"
            ),
            BoardProfile(
                id = "s3_devkitc",
                name = "ESP32-S3 DevKitC-1",
                target = EspTarget.ESP32_S3,
                ledGpio = 48,
                ledType = LedType.WS2812,
                defaultFlashMb = 8,
                notes = "v1.0 uses GPIO48, v1.1 uses GPIO38 (verify silkscreen)"
            ),
            BoardProfile(
                id = "s3_generic",
                name = "ESP32-S3 Generic",
                target = EspTarget.ESP32_S3,
                ledGpio = 2,
                ledType = LedType.GPIO,
                defaultFlashMb = 4,
                notes = "Generic ESP32-S3 board with editable LED pin & type"
            ),
            BoardProfile(
                id = "esp32_devkit",
                name = "ESP32 DevKit",
                target = EspTarget.ESP32,
                ledGpio = 2,
                ledType = LedType.GPIO,
                defaultFlashMb = 4,
                notes = "Classic UART bridge, blue LED on GPIO2"
            ),
            BoardProfile(
                id = "c3_supermini",
                name = "ESP32-C3 SuperMini",
                target = EspTarget.ESP32_C3,
                ledGpio = 8,
                ledType = LedType.GPIO,
                defaultFlashMb = 4,
                notes = "Native USB-Serial/JTAG, active-low LED on GPIO8"
            ),
            BoardProfile(
                id = "c6_devkitc",
                name = "ESP32-C6 DevKitC",
                target = EspTarget.ESP32_C6,
                ledGpio = 8,
                ledType = LedType.WS2812,
                defaultFlashMb = 4,
                notes = "Native USB-Serial/JTAG, WS2812 RGB on GPIO8"
            ),
            BoardProfile(
                id = "s2_generic",
                name = "ESP32-S2 Generic",
                target = EspTarget.ESP32_S2,
                ledGpio = 18,
                ledType = LedType.WS2812,
                defaultFlashMb = 4,
                notes = "Native USB CDC, Wi-Fi only (no Bluetooth)"
            ),
            BoardProfile(
                id = "h2_devkitm",
                name = "ESP32-H2 DevKitM",
                target = EspTarget.ESP32_H2,
                ledGpio = 8,
                ledType = LedType.WS2812,
                defaultFlashMb = 4,
                notes = "BLE 5.3 + Thread/Zigbee, WS2812 RGB on GPIO8"
            )
        )

        fun profilesFor(target: EspTarget): List<BoardProfile> =
            presets.filter { it.target == target }

        fun defaultFor(target: EspTarget): BoardProfile =
            profilesFor(target).firstOrNull() ?: presets.first()
    }
}
