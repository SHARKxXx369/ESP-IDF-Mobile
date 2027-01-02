package com.example

import com.example.domain.FlashLayout
import com.example.domain.FlashLayout.Region
import com.example.hardware.EspRomProtocol
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashSafetyTest {
    private val flash = 4L * 1024 * 1024

    @Test
    fun typicalLayoutIsAccepted() {
        val regions = listOf(Region("boot", 0x0, 22000), Region("table", 0x8000, 3072), Region("app", 0x10000, 200000))
        assertNull(FlashLayout.problem(regions, flash))
    }

    @Test
    fun overlapsAndBadOffsetsAreRejected() {
        assertNotNull(FlashLayout.problem(listOf(Region("a", 0x0, 0x9000), Region("b", 0x8000, 10)), flash))
        assertNotNull(FlashLayout.problem(listOf(Region("a", 0x10001, 10)), flash))
        assertNotNull(FlashLayout.problem(listOf(Region("a", -0x1000, 10)), null))
        assertNotNull(FlashLayout.problem(listOf(Region("a", 0x3FF000, 0x2000)), flash))
    }

    @Test
    fun truncatedRomResponseIsNotAccepted() {
        val op = 0x08.toByte()
        val ok = byteArrayOf(1, op, 4, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertTrue(EspRomProtocol.isCompleteResponse(ok, op))
        assertFalse(EspRomProtocol.isCompleteResponse(ok.copyOf(11), op))
        // Two status bytes come from a stub loader or a damaged frame, never from the ROM.
        assertFalse(EspRomProtocol.isCompleteResponse(ok.copyOf(10).also { it[2] = 2; it[3] = 0 }, op))
        assertFalse(EspRomProtocol.isCompleteResponse(ok, 0x02))
    }
}
