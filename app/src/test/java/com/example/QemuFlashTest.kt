package com.example

import com.example.domain.EspTarget
import com.example.hardware.EspRomProtocol
import com.example.hardware.RomLink
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Flashes a virtual chip with the same ROM protocol the app uses over USB.
 * CI starts QEMU in download mode and sets QEMU_PORT, QEMU_TARGET and QEMU_BUILD_DIR; otherwise it is skipped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QemuFlashTest {

    private class SocketLink(port: Int) : RomLink, AutoCloseable {
        private val socket = Socket("127.0.0.1", port).apply { tcpNoDelay = true }
        override fun read(buffer: ByteArray, timeoutMs: Int): Int {
            socket.soTimeout = timeoutMs.coerceAtLeast(1)
            return try { socket.getInputStream().read(buffer) } catch (_: SocketTimeoutException) { 0 }
        }
        override fun write(data: ByteArray, timeoutMs: Int): Int {
            socket.getOutputStream().apply { write(data); flush() }
            return data.size
        }
        override fun setBaudRate(baudRate: Int) = Unit
        override fun enterBootloader() = Unit // QEMU already started in download mode.
        override fun close() = socket.close()
    }

    @Test
    fun flashesVirtualChip() {
        val port = System.getenv("QEMU_PORT")?.toIntOrNull()
        assumeTrue("QEMU_PORT not set", port != null)
        val expected = EspTarget.entries.first { it.id == System.getenv("QEMU_TARGET") }
        val build = File(System.getenv("QEMU_BUILD_DIR")!!)
        val flashFiles = JSONObject(File(build, "flasher_args.json").readText()).getJSONObject("flash_files")
        val offsets = flashFiles.keys().asSequence().map { java.lang.Long.decode(it) to File(build, flashFiles.getString(it)) }
            .sortedBy { it.first }.toList()
        assertEquals(
            "offsets the app shows for ${expected.id}",
            listOf(expected.bootloaderOffset, expected.partitionTableOffset, expected.appOffset).sorted(),
            offsets.map { it.first }
        )

        SocketLink(port!!).use { link ->
            val proto = EspRomProtocol(link) { println("[rom] $it") }
            assertTrue("no SYNC", proto.sync())
            val detected = proto.getSecurityInfoChipId()?.let(EspTarget::fromChipId)
                ?: EspTarget.fromMagic(proto.readRegister(EspRomProtocol.CHIP_DETECT_MAGIC_REG))
            assertEquals(expected, detected)
            proto.configureForTarget(detected)
            proto.spiAttach()
            val id = proto.readSpiFlashId(detected)
            println("[qemu] flash id 0x${id.toString(16)} = ${EspRomProtocol.decodeFlashSizeMbFromJedecId(id)} MB")
            assertEquals("flash size", 4, EspRomProtocol.decodeFlashSizeMbFromJedecId(id))
            proto.spiSetParams(4 * 1024 * 1024)
            val block = EspRomProtocol.FLASH_WRITE_SIZE
            offsets.forEach { (offset, file) ->
                val bytes = file.readBytes()
                val blocks = (bytes.size + block - 1) / block
                proto.flashBegin(bytes.size, blocks, block, offset)
                for (seq in 0 until blocks) {
                    val chunk = ByteArray(block) { 0xFF.toByte() }
                    val from = seq * block
                    bytes.copyInto(chunk, 0, from, minOf(from + block, bytes.size))
                    proto.flashBlock(chunk, seq)
                }
                assertEquals(file.name, EspRomProtocol.computeLocalMd5Hex(bytes), proto.spiFlashMd5(offset, bytes.size))
                println("[qemu] ${file.name} @ 0x${offset.toString(16)} OK (${bytes.size} B)")
            }
        }
    }
}
