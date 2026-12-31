package com.example

import com.example.domain.BoardProfile
import com.example.domain.EspTarget
import com.example.domain.LedType
import com.example.domain.PartitionTable
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import com.example.domain.SdkConfigParser
import com.example.hardware.EspRomProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1DomainTest {

    @Test
    fun jedecFlashIdDecoderMapsStandardSizes() {
        assertEquals(1, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1440EFL))
        assertEquals(2, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1540C8L))
        assertEquals(4, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1640EFL))
        assertEquals(8, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1740C8L))
        assertEquals(16, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1840EFL))
        assertEquals(32, EspRomProtocol.decodeFlashSizeMbFromJedecId(0x1940EFL))
        assertNull(EspRomProtocol.decodeFlashSizeMbFromJedecId(0x000000L))
        assertNull(EspRomProtocol.decodeFlashSizeMbFromJedecId(0xFFFFFFL))
        assertNull(EspRomProtocol.decodeFlashSizeMbFromJedecId(0x9940EFL))
    }

    @Test
    fun esp32S3DefaultsTo4MbAndBleHiddenOnS2() {
        assertEquals(4, EspTarget.ESP32_S3.defaultFlashMb)
        assertFalse(EspTarget.ESP32_S2.hasBluetooth)
        assertTrue(EspTarget.ESP32_S3.hasBluetooth)

        val s2Templates = ProjectTemplates.templatesFor(EspTarget.ESP32_S2)
        assertFalse(ProjectTemplateType.BLE_GATT in s2Templates)
        assertTrue(ProjectTemplateType.BLINK in s2Templates)

        val s3Templates = ProjectTemplates.templatesFor(EspTarget.ESP32_S3)
        assertTrue(ProjectTemplateType.BLE_GATT in s3Templates)
    }

    @Test
    fun blinkTemplateUsesLedStripForWs2812AndGpioForSimpleLed() {
        val superMini = BoardProfile.defaultFor(EspTarget.ESP32_S3)
        assertEquals(48, superMini.ledGpio)
        assertEquals(LedType.WS2812, superMini.ledType)
        assertEquals(4, superMini.defaultFlashMb)

        val wsFiles = ProjectTemplates.generateFiles(
            projectName = "s3_ws_blink",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLINK,
            flashSizeMb = 4,
            ledGpio = 48,
            ledType = LedType.WS2812
        )
        assertNotNull(wsFiles["main/idf_component.yml"])
        assertTrue(wsFiles["main/idf_component.yml"]!!.contains("espressif/led_strip"))
        assertTrue(wsFiles["main/main.c"]!!.contains("#include \"led_strip.h\""))
        assertTrue(wsFiles["main/main.c"]!!.contains("#define BLINK_GPIO 48"))

        val gpioFiles = ProjectTemplates.generateFiles(
            projectName = "c3_gpio_blink",
            target = EspTarget.ESP32_C3,
            template = ProjectTemplateType.BLINK,
            flashSizeMb = 4,
            ledGpio = 8,
            ledType = LedType.GPIO
        )
        assertNull(gpioFiles["main/idf_component.yml"])
        assertTrue(gpioFiles["main/main.c"]!!.contains("gpio_set_level"))
        assertTrue(gpioFiles["main/main.c"]!!.contains("#define BLINK_GPIO 8"))
    }

    @Test
    fun templateGeneratesSdkConfigDefaultsWithoutInternalKeys() {
        val files = ProjectTemplates.generateFiles(
            projectName = "test_app",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLINK,
            flashSizeMb = 4
        )
        assertNull(files["sdkconfig"])
        val defaults = files["sdkconfig.defaults"]
        assertNotNull(defaults)
        assertFalse(defaults!!.contains("CONFIG_IDF_CMAKE"))
        assertFalse(defaults.contains("CONFIG_IDF_TARGET_ARCH_"))
        assertTrue(defaults.contains("CONFIG_PARTITION_TABLE_CUSTOM=y"))
        assertTrue(defaults.contains("CONFIG_ESPTOOLPY_FLASHSIZE_4MB=y"))
        assertTrue(defaults.contains("# CONFIG_ESPTOOLPY_FLASHSIZE_8MB is not set"))
        assertTrue(defaults.contains("CONFIG_ESPTOOLPY_FLASHMODE_DIO=y"))
        assertTrue(defaults.contains("CONFIG_LOG_DEFAULT_LEVEL_INFO=y"))
        assertFalse(defaults.contains("CONFIG_ESPTOOLPY_FLASHSIZE=\"4MB\""))
        assertFalse(defaults.contains("CONFIG_ESPTOOLPY_FLASHMODE=\"dio\""))
        assertFalse(defaults.contains("CONFIG_ESPTOOLPY_FLASHFREQ"))
        assertFalse(defaults.contains("CONFIG_ESPTOOLPY_MONITOR_BAUD"))

        val mixedConfig = """
            CONFIG_IDF_TARGET="esp32s3"
            CONFIG_IDF_TARGET_ARCH_XTENSA=y
            CONFIG_IDF_CMAKE=y
            CONFIG_SOC_WIFI_SUPPORTED=y
            CONFIG_ESPTOOLPY_FLASHSIZE_4MB=y
            # CONFIG_ESPTOOLPY_FLASHSIZE_8MB is not set
            CONFIG_ESPTOOLPY_FLASHSIZE="4MB"
        """.trimIndent()
        val visibleKeys = SdkConfigParser.parse(mixedConfig).map { it.key }
        assertTrue("CONFIG_IDF_TARGET" in visibleKeys)
        assertTrue("CONFIG_ESPTOOLPY_FLASHSIZE_4MB" in visibleKeys)
        assertFalse("CONFIG_ESPTOOLPY_FLASHSIZE" in visibleKeys)
        assertFalse("CONFIG_IDF_CMAKE" in visibleKeys)
        assertFalse("CONFIG_IDF_TARGET_ARCH_XTENSA" in visibleKeys)
        assertFalse("CONFIG_SOC_WIFI_SUPPORTED" in visibleKeys)
    }

    @Test
    fun partitionDefaultsAreSingleFactoryAndRecomputeOnFlashSizeChange() {
        listOf(2, 4, 8, 16).forEach { mb ->
            val csv = PartitionTable.defaultCsv(mb)
            val entries = PartitionTable.parseCsv(csv)
            assertTrue("Expected factory partition for ${mb}MB", entries.any { it.subType == "factory" })
            assertFalse("Unexpected otadata in ${mb}MB default", entries.any { it.subType == "ota" })
            assertFalse("Unexpected ota_0 in ${mb}MB default", entries.any { it.subType == "ota_0" })
            assertTrue("Default ${mb}MB table must validate cleanly", PartitionTable.validate(entries, mb).isEmpty())
        }

        val initial4Mb = PartitionTable.parseCsv(PartitionTable.defaultCsv(4))
        val grown8Mb = PartitionTable.recomputeForFlashSize(initial4Mb, 8)
        assertTrue(PartitionTable.validate(grown8Mb, 8).isEmpty())
        assertEquals(8L * 1024L * 1024L, grown8Mb.maxOf { it.endOffset })

        val shrunk2Mb = PartitionTable.recomputeForFlashSize(grown8Mb, 2)
        assertTrue(PartitionTable.validate(shrunk2Mb, 2).isEmpty())
        assertEquals(2L * 1024L * 1024L, shrunk2Mb.maxOf { it.endOffset })
    }
}
