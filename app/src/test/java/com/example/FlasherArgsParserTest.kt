package com.example

import com.example.domain.EspTarget
import com.example.domain.FlasherArgsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlasherArgsParserTest {

    @Test
    fun parseValidEsp32S3FlasherArgs() {
        val json = """
            {
                "write_flash_args": ["--flash_mode", "dio", "--flash_size", "4MB", "--flash_freq", "80m"],
                "flash_settings": {
                    "flash_mode": "dio",
                    "flash_size": "4MB",
                    "flash_freq": "80m"
                },
                "flash_files": {
                    "0x10000": "hello_world.bin",
                    "0x0": "bootloader/bootloader.bin",
                    "0x8000": "partition_table/partition-table.bin"
                },
                "bootloader": { "offset": "0x0", "file": "bootloader/bootloader.bin", "encrypted": "false" },
                "extra_esptool_args": {
                    "after": "hard_reset",
                    "before": "default_reset",
                    "stub": true,
                    "chip": "esp32s3"
                }
            }
        """.trimIndent()

        val result = FlasherArgsParser.parse(json)
        assertTrue(result.isSuccess)
        val cfg = result.getOrThrow()

        assertEquals(3, cfg.flashFiles.size)
        // Sorted ascending by offset
        assertEquals("0x0", cfg.flashFiles[0].offsetHex)
        assertEquals(0x0L, cfg.flashFiles[0].offset)
        assertEquals("bootloader/bootloader.bin", cfg.flashFiles[0].relativePath)

        assertEquals("0x8000", cfg.flashFiles[1].offsetHex)
        assertEquals(0x8000L, cfg.flashFiles[1].offset)
        assertEquals("partition_table/partition-table.bin", cfg.flashFiles[1].relativePath)

        assertEquals("0x10000", cfg.flashFiles[2].offsetHex)
        assertEquals(0x10000L, cfg.flashFiles[2].offset)
        assertEquals("hello_world.bin", cfg.flashFiles[2].relativePath)

        assertEquals(4 * 1024 * 1024, cfg.flashSizeBytes)
        assertEquals("4MB", cfg.flashSizeLabel)
        assertEquals("dio", cfg.flashMode)
        assertEquals("80m", cfg.flashFreq)
        assertEquals("esp32s3", cfg.chip)
    }

    @Test
    fun parseFlashSizes() {
        assertEquals(2 * 1024 * 1024, FlasherArgsParser.parseFlashSizeBytes("2MB"))
        assertEquals(4 * 1024 * 1024, FlasherArgsParser.parseFlashSizeBytes("4MB"))
        assertEquals(8 * 1024 * 1024, FlasherArgsParser.parseFlashSizeBytes("8mb"))
        assertEquals(16 * 1024 * 1024, FlasherArgsParser.parseFlashSizeBytes("16 MB"))
        assertEquals(512 * 1024, FlasherArgsParser.parseFlashSizeBytes("512KB"))
        assertNull(FlasherArgsParser.parseFlashSizeBytes("detect"))
        assertNull(FlasherArgsParser.parseFlashSizeBytes("keep"))
        assertNull(FlasherArgsParser.parseFlashSizeBytes("0MB"))
        assertNull(FlasherArgsParser.parseFlashSizeBytes(null))
    }

    @Test
    fun chipMatchingNormalizesHyphensAndCase() {
        assertTrue(FlasherArgsParser.matchesChip("esp32s3", EspTarget.ESP32_S3))
        assertTrue(FlasherArgsParser.matchesChip("ESP32-S3", EspTarget.ESP32_S3))
        assertFalse(FlasherArgsParser.matchesChip("esp32s3", EspTarget.ESP32))
        assertFalse(FlasherArgsParser.matchesChip("esp32c3", EspTarget.ESP32_S3))
        assertFalse(FlasherArgsParser.matchesChip("esp32s3", null))
    }

    @Test
    fun normalizesBackslashesAndLeadingDotSlash() {
        val json = """
            {
                "flash_files": {
                    "0x0": "./bootloader\\bootloader.bin"
                }
            }
        """.trimIndent()

        val cfg = FlasherArgsParser.parse(json).getOrThrow()
        assertEquals("bootloader/bootloader.bin", cfg.flashFiles[0].relativePath)
        assertNull(cfg.flashSizeBytes)
        assertNull(cfg.chip)
    }

    @Test
    fun rejectsPathTraversalAndAbsolutePaths() {
        val traversalJson = """{ "flash_files": { "0x0": "../secret.bin" } }"""
        assertTrue(FlasherArgsParser.parse(traversalJson).isFailure)

        val absJson = """{ "flash_files": { "0x0": "/etc/passwd" } }"""
        assertTrue(FlasherArgsParser.parse(absJson).isFailure)

        val winAbsJson = """{ "flash_files": { "0x0": "C:\\fw.bin" } }"""
        assertTrue(FlasherArgsParser.parse(winAbsJson).isFailure)
    }

    @Test
    fun rejectsEmptyFilesInvalidOffsetAndMalformedJson() {
        assertTrue(FlasherArgsParser.parse("").isFailure)
        assertTrue(FlasherArgsParser.parse("{ not json").isFailure)
        assertTrue(FlasherArgsParser.parse("""{ "flash_files": {} }""").isFailure)
        assertTrue(FlasherArgsParser.parse("""{ "flash_files": { "not_hex": "app.bin" } }""").isFailure)
    }

    @Test
    fun appObjectIdentifiesOtaAppAndLabelsItApplication() {
        val json = """
            {
                "flash_files": {
                    "0x0": "bootloader/bootloader.bin",
                    "0x8000": "partition_table/partition-table.bin",
                    "0x10000": "custom_data.bin",
                    "0x20000": "ota_app.bin"
                },
                "app": { "offset": "0x20000", "file": "./ota_app.bin", "encrypted": "false" }
            }
        """.trimIndent()

        val cfg = FlasherArgsParser.parse(json).getOrThrow()
        val dataEntry = cfg.flashFiles.first { it.offset == 0x10000L }
        val appEntry = cfg.flashFiles.first { it.offset == 0x20000L }

        assertFalse(cfg.isAppEntry(dataEntry))
        assertTrue(cfg.isAppEntry(appEntry))
        assertEquals("custom_args_10000", com.example.hardware.BuildFolderImporter.segmentIdFor(dataEntry, cfg))
        assertEquals("custom_data", com.example.hardware.BuildFolderImporter.segmentLabelFor(dataEntry, cfg))
        assertEquals("app", com.example.hardware.BuildFolderImporter.segmentIdFor(appEntry, cfg))
        assertEquals("Application", com.example.hardware.BuildFolderImporter.segmentLabelFor(appEntry, cfg))
    }
}
