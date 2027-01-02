package com.example

import com.example.domain.EspTarget
import com.example.domain.ProjectZipManager
import com.example.engine.Engine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HardeningTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun rejected(vararg names: String) =
        runCatching { ProjectZipManager.checkEntryNames(names.toList()) }.isFailure

    @Test
    fun zipNamesThatCouldBeReadTwoWaysAreRejected() {
        assertFalse(rejected("p/CMakeLists.txt", "p/main/main.c"))
        assertTrue(rejected("a.c", "a.c"))
        assertTrue(rejected("README.md", "readme.md"))
        assertTrue(rejected("caf\u00e9.c", "cafe\u0301.c"))
        assertTrue(rejected("main", "main/main.c"))
        assertTrue(rejected("../a.c"))
        assertTrue(rejected("/a.c"))
        assertTrue(rejected("a/./b.c"))
    }

    @Test
    fun unknownChipIsNotTurnedIntoAnS3() {
        assertNull(EspTarget.fromIdOrNull("esp32c5"))
        assertEquals(EspTarget.ESP32_C6, EspTarget.fromIdOrNull("ESP32C6"))
    }

    @Test
    fun resumeOnlyWhenTheServerContinuesWhereWeStopped() {
        assertTrue(Engine.validResume("bytes 100-999/1000", 100, 1000))
        assertFalse(Engine.validResume("bytes 0-999/1000", 100, 1000))
        assertFalse(Engine.validResume("bytes 100-999/2000", 100, 1000))
        assertFalse(Engine.validResume(null, 100, 1000))
    }

    @Test
    fun packFilesAreMovedIntoTheEnvironment() {
        val staging = temp.newFolder("staging")
        val rootfs = temp.newFolder("rootfs")
        File(rootfs, "tools/gcc/s3").mkdirs()
        File(rootfs, "tools/gcc/s3/lib.a").writeText("s3")
        File(staging, "tools/gcc/esp32").mkdirs()
        File(staging, "tools/gcc/esp32/lib.a").writeText("esp32")
        File(staging, "tools/riscv").mkdirs()
        File(staging, "tools/riscv/gcc").writeText("new")
        Engine.mergeTree(staging, rootfs)
        assertEquals("s3", File(rootfs, "tools/gcc/s3/lib.a").readText())
        assertEquals("esp32", File(rootfs, "tools/gcc/esp32/lib.a").readText())
        assertEquals("new", File(rootfs, "tools/riscv/gcc").readText())
    }
}
