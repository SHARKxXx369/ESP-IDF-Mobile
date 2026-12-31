package com.example

import com.example.domain.EspTarget
import com.example.domain.LedType
import com.example.domain.PartitionTable
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import com.example.domain.ProjectZipManager
import com.example.domain.SdkConfigParser
import com.example.domain.SdkConfigValue
import com.example.hardware.EspRomProtocol
import com.example.hardware.UsbBridgeDatabase
import com.example.hardware.UsbDriverType
import com.example.hardware.UsbSerialDriver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PrePhase2FixesTest {

    // --- Item #1 & #14: USB classification ---
    @Test
    fun ch343AndCh9102UseCdcAcmAndUnknownCdcDevicesAreIgnored() {
        val (_, ch343Type) = UsbBridgeDatabase.classifyByVidPid(UsbBridgeDatabase.VID_WCH, 0x55D3)
        val (_, ch9102Type) = UsbBridgeDatabase.classifyByVidPid(UsbBridgeDatabase.VID_WCH, 0x55D4)
        val (_, ch340Type) = UsbBridgeDatabase.classifyByVidPid(UsbBridgeDatabase.VID_WCH, 0x7523)
        assertEquals(UsbDriverType.CDC_ACM, ch343Type)
        assertEquals(UsbDriverType.CDC_ACM, ch9102Type)
        assertEquals(UsbDriverType.CH34X, ch340Type)

        // Pixhawk / generic unknown CDC devices must NOT be classified as ESP bridges
        val (_, pixhawk1) = UsbBridgeDatabase.classifyByVidPid(0x26AC, 0x0011, "PX4 FMU v5")
        val (_, pixhawk2) = UsbBridgeDatabase.classifyByVidPid(0x1209, 0x5740, "ArduPilot")
        assertEquals(UsbDriverType.UNKNOWN, pixhawk1)
        assertEquals(UsbDriverType.UNKNOWN, pixhawk2)
        assertFalse(UsbBridgeDatabase.isKnownBridge(0x26AC, 0x0011))
        assertTrue(UsbBridgeDatabase.isKnownBridge(UsbBridgeDatabase.VID_ESPRESSIF, 0x1001))
    }

    // --- Item #3 & #4: ESP-IDF 6.1 component & CMake requirements ---
    @Test
    fun templatesUseEspIdf61LedStripAndRemoveLegacyDriverComponent() {
        val wsFiles = ProjectTemplates.generateFiles(
            projectName = "ws_test",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLINK,
            flashSizeMb = 4,
            ledGpio = 48,
            ledType = LedType.WS2812
        )
        val yml = wsFiles["main/idf_component.yml"]!!
        assertTrue(yml.contains("espressif/led_strip: \"^3.1.1\""))
        assertTrue(yml.contains("idf: \">=5.2\""))

        val gpioFiles = ProjectTemplates.generateFiles(
            projectName = "gpio_test",
            target = EspTarget.ESP32_C3,
            template = ProjectTemplateType.BLINK,
            flashSizeMb = 4,
            ledGpio = 8,
            ledType = LedType.GPIO
        )
        val gpioCmake = gpioFiles["main/CMakeLists.txt"]!!
        assertTrue(gpioCmake.contains("esp_driver_gpio"))
        assertFalse(Regex("\\bdriver\\b").containsMatchIn(gpioCmake))

        // No template should require the legacy umbrella "driver" component
        ProjectTemplateType.entries.forEach { tpl ->
            val files = ProjectTemplates.generateFiles(
                projectName = "tpl_${tpl.name.lowercase()}",
                target = EspTarget.ESP32_S3,
                template = tpl,
                flashSizeMb = 4,
                ledType = if (tpl == ProjectTemplateType.BLINK) LedType.GPIO else LedType.WS2812
            )
            val cmake = files["main/CMakeLists.txt"]!!
            assertFalse("Template $tpl must not require legacy 'driver'", Regex("\\bdriver\\b").containsMatchIn(cmake))
        }
    }

    // --- Item #5 & #6: Kconfig choice bools and legacy migration ---
    @Test
    fun sdkConfigChoiceUpdatesAndLegacyMigrationWork() {
        val legacy = """
            CONFIG_IDF_TARGET="esp32s3"
            CONFIG_IDF_CMAKE=y
            CONFIG_IDF_TARGET_ARCH_XTENSA=y
            CONFIG_ESPTOOLPY_FLASHMODE="qio"
            CONFIG_ESPTOOLPY_FLASHFREQ="80m"
            CONFIG_ESPTOOLPY_FLASHSIZE="8MB"
            CONFIG_ESPTOOLPY_MONITOR_BAUD=115200
            CONFIG_LOG_DEFAULT_LEVEL=4
            CONFIG_FREERTOS_HZ=1000
        """.trimIndent()

        val migrated = SdkConfigParser.migrateLegacySdkConfig(legacy)
        assertEquals(8, SdkConfigParser.readFlashSizeMb(migrated))
        assertEquals("QIO", SdkConfigParser.readFlashMode(migrated))
        assertEquals("DEBUG", SdkConfigParser.readLogLevel(migrated))
        assertTrue(migrated.contains("CONFIG_ESPTOOLPY_FLASHSIZE_8MB=y"))
        assertTrue(migrated.contains("# CONFIG_ESPTOOLPY_FLASHSIZE_4MB is not set"))
        assertTrue(migrated.contains("CONFIG_ESPTOOLPY_FLASHMODE_QIO=y"))
        assertTrue(migrated.contains("CONFIG_LOG_DEFAULT_LEVEL_DEBUG=y"))
        assertTrue(migrated.contains("CONFIG_FREERTOS_HZ=1000"))
        assertFalse(migrated.contains("CONFIG_IDF_CMAKE"))
        assertFalse(migrated.contains("CONFIG_IDF_TARGET_ARCH_XTENSA"))
        assertFalse(migrated.contains("CONFIG_ESPTOOLPY_FLASHFREQ"))
        assertFalse(migrated.contains("CONFIG_ESPTOOLPY_MONITOR_BAUD"))
        assertFalse(migrated.contains("CONFIG_ESPTOOLPY_FLASHSIZE=\"8MB\""))

        // Switching choice bool via updateEntry clears sibling choices
        val switched = SdkConfigParser.updateEntry(
            migrated,
            "CONFIG_ESPTOOLPY_FLASHSIZE_4MB",
            SdkConfigValue.BoolVal(true)
        )
        assertEquals(4, SdkConfigParser.readFlashSizeMb(switched))
        assertTrue(switched.contains("CONFIG_ESPTOOLPY_FLASHSIZE_4MB=y"))
        assertTrue(switched.contains("# CONFIG_ESPTOOLPY_FLASHSIZE_8MB is not set"))
    }

    // --- Item #7 & #15: Partition table custom check & first app offset ---
    @Test
    fun partitionTableDetectsCustomCsvAndExtractsFirstAppOffset() {
        val default4Mb = PartitionTable.defaultCsv(4)
        assertTrue(PartitionTable.isDefaultCsv(default4Mb, 4))
        assertFalse(PartitionTable.isDefaultCsv(default4Mb, 8))
        assertEquals(0x10000L, PartitionTable.firstAppOffset(default4Mb))

        val customCsv = """
            # Name,   Type, SubType, Offset,  Size, Flags
            nvs,      data, nvs,     0x9000,  0x6000,
            otadata,  data, ota,     0xf000,  0x2000,
            ota_0,    app,  ota_0,   0x20000, 0x180000,
        """.trimIndent()
        assertFalse(PartitionTable.isDefaultCsv(customCsv, 4))
        assertEquals(0x20000L, PartitionTable.firstAppOffset(customCsv))
    }

    // --- Item #8: BLE template has real GATT service & advertising fields ---
    @Test
    fun bleTemplateContainsRealGattServiceAndAdvertisingFields() {
        val files = ProjectTemplates.generateFiles(
            projectName = "ble_test",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLE_GATT,
            flashSizeMb = 4
        )
        val mainC = files["main/main.c"]!!
        assertTrue(mainC.contains("ble_svc_gap_init()"))
        assertTrue(mainC.contains("ble_svc_gatt_init()"))
        assertTrue(mainC.contains("ble_gatts_count_cfg("))
        assertTrue(mainC.contains("ble_gatts_add_svcs("))
        assertTrue(mainC.contains("struct ble_hs_adv_fields"))
        assertTrue(mainC.contains("ble_gap_adv_set_fields("))
    }

    // --- Item #12: GET_SECURITY_INFO chip detection ---
    @Test
    fun securityInfoParserDecodesChipIdAndMapsTargets() {
        assertEquals(EspTarget.ESP32, EspTarget.fromChipId(0))
        assertEquals(EspTarget.ESP32_S2, EspTarget.fromChipId(2))
        assertEquals(EspTarget.ESP32_C3, EspTarget.fromChipId(5))
        assertEquals(EspTarget.ESP32_S3, EspTarget.fromChipId(9))
        assertEquals(EspTarget.ESP32_C6, EspTarget.fromChipId(13))
        assertEquals(EspTarget.ESP32_H2, EspTarget.fromChipId(16))
        assertNull(EspTarget.fromChipId(999))

        // 20 data bytes + 4 status bytes for ESP32-S3 (chip_id=9 at offset 12)
        val s3Payload = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0)            // flags (0..3)
            .put(0)               // flash_crypt_cnt (4)
            .put(ByteArray(7))    // key_purposes (5..11)
            .putInt(9)            // chip_id (12..15)
            .putInt(2)            // eco_version (16..19)
            .put(ByteArray(4))    // status bytes (20..23)
            .array()
        assertEquals(9, EspRomProtocol.parseSecurityInfoChipId(s3Payload, statusBytesLength = 4))

        // ESP32-S2 returns only 12 data bytes + 4 status bytes -> must return null to fall back
        val s2Payload = ByteArray(16)
        assertNull(EspRomProtocol.parseSecurityInfoChipId(s2Payload, statusBytesLength = 4))
    }

    // --- Item #13: FTDI packet status byte stripping & fractional baud divisor ---
    @Test
    fun ftdiStatusStrippingHandlesMultipleUsbPackets() {
        // Two 64-byte packets + one partial 10-byte packet = 138 bytes raw
        val raw = ByteArray(138)
        // Packet 0: status 0x01 0x60 + 62 bytes of 'A'
        raw[0] = 0x01; raw[1] = 0x60
        for (i in 2 until 64) raw[i] = 'A'.code.toByte()
        // Packet 1: status 0x01 0x60 + 62 bytes of 'B'
        raw[64] = 0x01; raw[65] = 0x60
        for (i in 66 until 128) raw[i] = 'B'.code.toByte()
        // Packet 2: status 0x01 0x60 + 8 bytes of 'C'
        raw[128] = 0x01; raw[129] = 0x60
        for (i in 130 until 138) raw[i] = 'C'.code.toByte()

        val cleanedLen = UsbSerialDriver.stripFtdiStatusBytes(raw, raw.size, maxPacketSize = 64)
        assertEquals(62 + 62 + 8, cleanedLen)
        val expected = ("A".repeat(62) + "B".repeat(62) + "C".repeat(8)).toByteArray(Charsets.US_ASCII)
        assertArrayEquals(expected, raw.copyOfRange(0, cleanedLen))
    }

    @Test
    fun ftdiBaudDivisorComputesFractionalSubDivisors() {
        // 115200 -> 26.0 -> wValue=0x001A, wIndex=0
        assertEquals(0x001A to 0, UsbSerialDriver.ftdiBaudDivisor(115200))
        // 460800 -> 6.5 (frac=4/8 -> code 1) -> 6 | (1 << 14) = 0x4006, wIndex=0
        assertEquals(0x4006 to 0, UsbSerialDriver.ftdiBaudDivisor(460800))
        // 921600 -> 3.25 (frac=2/8 -> code 2) -> 3 | (2 << 14) = 0x8003, wIndex=0
        assertEquals(0x8003 to 0, UsbSerialDriver.ftdiBaudDivisor(921600))
        // 57600 -> 52.125 (frac=1/8 -> code 3) -> 52 | (3 << 14) = 0xC034, wIndex=0
        assertEquals(0xC034 to 0, UsbSerialDriver.ftdiBaudDivisor(57600))
        // 3000000 -> 0, 0
        assertEquals(0 to 0, UsbSerialDriver.ftdiBaudDivisor(3_000_000))
    }

    // --- Item #17: ZIP import excludes build/ and managed_components/ ---
    @Test
    fun zipImportSkipsBuildAndManagedComponentsDirectories() {
        assertTrue(ProjectZipManager.isExcludedDirectoryPath("build/bootloader/bootloader.bin"))
        assertTrue(ProjectZipManager.isExcludedDirectoryPath("my_app/build/flasher_args.json"))
        assertTrue(ProjectZipManager.isExcludedDirectoryPath("managed_components/espressif__led_strip/src/led_strip.c"))
        assertTrue(ProjectZipManager.isExcludedDirectoryPath("my_app/managed_components/espressif__led_strip/idf_component.yml"))
        assertFalse(ProjectZipManager.isExcludedDirectoryPath("my_app/main/main.c"))
        assertFalse(ProjectZipManager.isExcludedDirectoryPath("my_app/sdkconfig.defaults"))
        assertFalse(ProjectZipManager.isExcludedDirectoryPath("my_app/main/build_info.h"))
        assertNotNull(ProjectZipManager)
    }

    // --- Fixes #2 & #3: needsLegacyMigration, sdkconfig.defaults conversion, rename to sdkconfig.old, ZIP import migration ---
    @Test
    fun legacyMigrationConvertsDefaultsAndRenamesSdkConfigToOld() = kotlinx.coroutines.test.runTest {
        val legacyDefaults = """
            CONFIG_IDF_TARGET="esp32s3"
            CONFIG_ESPTOOLPY_FLASHSIZE="4MB"
        """.trimIndent()
        assertTrue(SdkConfigParser.needsLegacyMigration(legacyDefaults))

        val cleanDefaults = SdkConfigParser.migrateLegacySdkConfig(legacyDefaults)
        assertFalse(SdkConfigParser.needsLegacyMigration(cleanDefaults))

        val dao = InMemoryEspIdfDao()
        val repo = com.example.data.ProjectRepository(dao)

        // Case A: project with only legacy sdkconfig.defaults (no sdkconfig)
        val projAId = dao.createProjectWithFiles(
            com.example.data.local.EspProjectEntity(
                name = "defaults_only",
                targetId = "esp32s3",
                templateName = "Blink",
                description = "",
                flashSizeMb = 2
            ),
            mapOf("sdkconfig.defaults" to legacyDefaults)
        )

        val migratedCount = repo.migrateLegacySdkConfigIfNeeded()
        assertEquals(1, migratedCount)
        val projAFiles = dao.getFilesForProject(projAId).associateBy { it.relativePath }
        val updatedA = projAFiles["sdkconfig.defaults"]!!.content
        assertTrue(updatedA.contains("CONFIG_ESPTOOLPY_FLASHSIZE_4MB=y"))
        assertFalse(updatedA.contains("CONFIG_ESPTOOLPY_FLASHSIZE=\"4MB\""))
        assertEquals(4, dao.getAllProjects().first { it.id == projAId }.flashSizeMb)

        // Case B: imported ZIP containing BOTH sdkconfig and sdkconfig.defaults
        val importedMenuconfig = "CONFIG_CUSTOM_MENU_OPTION=y\nCONFIG_IDF_CMAKE=y\n"
        val imported = com.example.domain.ImportedZipProject(
            name = "zip_both",
            target = EspTarget.ESP32_S3,
            flashSizeMb = 4,
            files = mapOf(
                "sdkconfig" to importedMenuconfig,
                "sdkconfig.defaults" to legacyDefaults
            )
        )
        val projBId = repo.importProject(imported)
        val projBFiles = dao.getFilesForProject(projBId).associateBy { it.relativePath }
        assertNull(projBFiles["sdkconfig"])
        assertEquals(importedMenuconfig, projBFiles["sdkconfig.old"]?.content)
        val updatedBDefaults = projBFiles["sdkconfig.defaults"]!!.content
        assertTrue(updatedBDefaults.contains("CONFIG_ESPTOOLPY_FLASHSIZE_4MB=y"))
        assertFalse(updatedBDefaults.contains("CONFIG_ESPTOOLPY_FLASHSIZE=\"4MB\""))
    }

    private class InMemoryEspIdfDao : com.example.data.local.EspIdfDao {
        private var nextProjId = 1L
        private var nextFileId = 1L
        private val projects = mutableListOf<com.example.data.local.EspProjectEntity>()
        private val files = mutableListOf<com.example.data.local.ProjectFileEntity>()

        override fun observeProjects() = kotlinx.coroutines.flow.flowOf(projects.toList())
        override fun observeProject(projectId: Long) = kotlinx.coroutines.flow.flowOf(projects.firstOrNull { it.id == projectId })
        override suspend fun getAllProjects(): List<com.example.data.local.EspProjectEntity> = projects.toList()
        override suspend fun getProjectCount(): Int = projects.size
        override suspend fun insertProject(project: com.example.data.local.EspProjectEntity): Long {
            val id = if (project.id == 0L) nextProjId++ else project.id
            projects.removeAll { it.id == id }
            projects.add(project.copy(id = id))
            return id
        }
        override suspend fun updateProject(project: com.example.data.local.EspProjectEntity) {
            projects.removeAll { it.id == project.id }
            projects.add(project)
        }
        override suspend fun touchProject(projectId: Long, timestamp: Long) {
            val idx = projects.indexOfFirst { it.id == projectId }
            if (idx >= 0) projects[idx] = projects[idx].copy(updatedAt = timestamp)
        }
        override suspend fun deleteProjectById(projectId: Long) {
            projects.removeAll { it.id == projectId }
            files.removeAll { it.projectId == projectId }
        }
        override fun observeFilesForProject(projectId: Long) = kotlinx.coroutines.flow.flowOf(files.filter { it.projectId == projectId })
        override fun observeAllFiles() = kotlinx.coroutines.flow.flowOf(files.toList())
        override suspend fun getFilesForProject(projectId: Long) = files.filter { it.projectId == projectId }
        override suspend fun getFileByPath(projectId: Long, path: String) =
            files.firstOrNull { it.projectId == projectId && it.relativePath == path }
        override suspend fun upsertFile(file: com.example.data.local.ProjectFileEntity): Long {
            val id = if (file.id == 0L) nextFileId++ else file.id
            files.removeAll { it.id == id || (it.projectId == file.projectId && it.relativePath == file.relativePath) }
            files.add(file.copy(id = id))
            return id
        }
        override suspend fun insertFiles(files: List<com.example.data.local.ProjectFileEntity>) {
            files.forEach { upsertFile(it) }
        }
        override suspend fun deleteFileById(fileId: Long) {
            files.removeAll { it.id == fileId }
        }
    }
}
