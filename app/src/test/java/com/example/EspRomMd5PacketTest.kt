package com.example

import com.example.hardware.EspRomProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EspRomMd5PacketTest {

    @Test
    fun md5PayloadEncodesAddressSizeZeroZeroLittleEndian() {
        val payload = EspRomProtocol.buildMd5Payload(address = 0x10000L, size = 150896)
        assertEquals(16, payload.size)

        val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x10000, bb.int)
        assertEquals(150896, bb.int)
        assertEquals(0, bb.int)
        assertEquals(0, bb.int)
    }

    @Test
    fun md5CommandPacketHasCorrectHeaderAndPayload() {
        val payload = EspRomProtocol.buildMd5Payload(address = 0x8000L, size = 3072)
        val packet = EspRomProtocol.buildCommandPacket(EspRomProtocol.CMD_SPI_FLASH_MD5, payload, 0)

        assertEquals(24, packet.size)
        val bb = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x00.toByte(), bb.get()) // direction = request
        assertEquals(0x13.toByte(), bb.get()) // op = SPI_FLASH_MD5
        assertEquals(16.toShort(), bb.short)   // payload length = 16
        assertEquals(0, bb.int)               // checksum = 0
        assertEquals(0x8000, bb.int)          // address
        assertEquals(3072, bb.int)            // size
        assertEquals(0, bb.int)               // reserved 0
        assertEquals(0, bb.int)               // reserved 0
    }

    @Test
    fun md5PacketSlipEncodingFramesAndEscapesSpecialBytes() {
        // Choose address 0x000000C0 and size 0x000000DB to exercise SLIP escaping
        val payload = EspRomProtocol.buildMd5Payload(address = 0xC0L, size = 0xDB)
        val packet = EspRomProtocol.buildCommandPacket(EspRomProtocol.CMD_SPI_FLASH_MD5, payload, 0)

        val encoded = EspRomProtocol.slipEncode(packet)
        assertEquals(EspRomProtocol.SLIP_END, encoded.first())
        assertEquals(EspRomProtocol.SLIP_END, encoded.last())

        // Decode SLIP back and verify exact round-trip
        val decoded = mutableListOf<Byte>()
        var esc = false
        for (i in 1 until encoded.lastIndex) {
            val b = encoded[i]
            if (esc) {
                esc = false
                decoded += when (b) {
                    EspRomProtocol.SLIP_ESC_END -> EspRomProtocol.SLIP_END
                    EspRomProtocol.SLIP_ESC_ESC -> EspRomProtocol.SLIP_ESC
                    else -> b
                }
            } else if (b == EspRomProtocol.SLIP_ESC) {
                esc = true
            } else {
                decoded += b
            }
        }
        assertArrayEquals(packet, decoded.toByteArray())
    }

    @Test
    fun parseMd5ResponseAccepts32AsciiHexWith4ByteAnd2ByteStatus() {
        val hexUpper = "900150983CD24FB0D6963F7D28E17F72"
        val hexBytes = hexUpper.toByteArray(Charsets.US_ASCII)

        // ESP32-S3 ROM: 32 ASCII hex chars + 4 status bytes
        val payloadS3 = hexBytes + byteArrayOf(0, 0, 0, 0)
        assertEquals(hexUpper.lowercase(), EspRomProtocol.parseMd5Response(payloadS3, statusBytesLength = 4))

        // Classic ESP32 ROM: 32 ASCII hex chars + 2 status bytes
        val payloadClassic = hexBytes + byteArrayOf(0, 0)
        assertEquals(hexUpper.lowercase(), EspRomProtocol.parseMd5Response(payloadClassic, statusBytesLength = 2))
    }

    @Test(expected = IOException::class)
    fun parseMd5ResponseRejectsShortPayload() {
        val shortPayload = "90015098".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0, 0)
        EspRomProtocol.parseMd5Response(shortPayload, statusBytesLength = 4)
    }

    @Test(expected = IOException::class)
    fun parseMd5ResponseRejectsNonHexCharacters() {
        val badHex = "zzzz50983cd24fb0d6963f7d28e17f72".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0, 0)
        EspRomProtocol.parseMd5Response(badHex, statusBytesLength = 4)
    }

    @Test
    fun computeLocalMd5HexMatchesRfc1321Vectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", EspRomProtocol.computeLocalMd5Hex(ByteArray(0)))
        assertEquals(
            "900150983cd24fb0d6963f7d28e17f72",
            EspRomProtocol.computeLocalMd5Hex("abc".toByteArray(Charsets.US_ASCII))
        )
        assertTrue(EspRomProtocol.computeLocalMd5Hex(byteArrayOf(0xE9.toByte(), 0x01, 0x02)).length == 32)
    }
}
