package com.example.hardware

import com.example.domain.EspTarget
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real Espressif SLIP-framed ROM Bootloader protocol implementation (subset of esptool.py).
 */
class EspRomProtocol(
    private val driver: RomLink,
    private val log: (String) -> Unit = {}
) {

    companion object {
        const val SLIP_END: Byte = 0xC0.toByte()
        const val SLIP_ESC: Byte = 0xDB.toByte()
        const val SLIP_ESC_END: Byte = 0xDC.toByte()
        const val SLIP_ESC_ESC: Byte = 0xDD.toByte()

        const val CMD_FLASH_BEGIN: Byte = 0x02
        const val CMD_FLASH_DATA: Byte = 0x03
        const val CMD_FLASH_END: Byte = 0x04
        const val CMD_SYNC: Byte = 0x08
        const val CMD_WRITE_REG: Byte = 0x09
        const val CMD_READ_REG: Byte = 0x0A
        const val CMD_SPI_SET_PARAMS: Byte = 0x0B
        const val CMD_SPI_ATTACH: Byte = 0x0D
        const val CMD_CHANGE_BAUDRATE: Byte = 0x0F
        const val CMD_SPI_FLASH_MD5: Byte = 0x13
        const val CMD_GET_SECURITY_INFO: Byte = 0x14

        const val CHIP_DETECT_MAGIC_REG = 0x40001000L
        const val FLASH_WRITE_SIZE = 0x400 // 1024-byte ROM block size
        const val ERASE_TIMEOUT_PER_MB_MS = 30_000.0
        const val DEFAULT_FLASH_BEGIN_TIMEOUT_MS = 5_000
        const val MD5_TIMEOUT_PER_MB_MS = 10_000.0
        const val DEFAULT_MD5_TIMEOUT_MS = 5_000
        private val MD5_HEX_REGEX = Regex("^[0-9a-f]{32}$")

        fun buildMd5Payload(address: Long, size: Int): ByteArray =
            ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(address.toInt())
                .putInt(size)
                .putInt(0)
                .putInt(0)
                .array()

        fun buildCommandPacket(op: Byte, data: ByteArray, checksum: Int): ByteArray =
            ByteBuffer.allocate(8 + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .put(0x00) // Direction: request
                .put(op)
                .putShort(data.size.toShort())
                .putInt(checksum)
                .put(data)
                .array()

        fun isCompleteResponse(bytes: ByteArray, expectedOp: Byte): Boolean {
            if (bytes.size < 10 || bytes[0] != 0x01.toByte() || bytes[1] != expectedOp) return false
            val length = (bytes[2].toInt() and 0xFF) or ((bytes[3].toInt() and 0xFF) shl 8)
            // The ROM always ends with 4 status bytes; anything shorter is a damaged frame.
            return length >= 4 && bytes.size >= 8 + length
        }

        fun parseMd5Response(payload: ByteArray, statusBytesLength: Int): String {
            val dataLen = payload.size - statusBytesLength
            if (dataLen < 32) {
                throw IOException(
                    "SPI_FLASH_MD5 returned ${payload.size} bytes (expected 32 ASCII hex chars + $statusBytesLength status bytes)"
                )
            }
            val md5Hex = String(payload.copyOfRange(0, 32), Charsets.US_ASCII).lowercase()
            if (!MD5_HEX_REGEX.matches(md5Hex)) {
                throw IOException("SPI_FLASH_MD5 returned invalid MD5 hex: '$md5Hex'")
            }
            return md5Hex
        }

        fun computeLocalMd5Hex(data: ByteArray): String {
            val digest = java.security.MessageDigest.getInstance("MD5").digest(data)
            val chars = CharArray(digest.size * 2)
            val hex = "0123456789abcdef"
            for (i in digest.indices) {
                val v = digest[i].toInt() and 0xFF
                chars[i * 2] = hex[v ushr 4]
                chars[i * 2 + 1] = hex[v and 0x0F]
            }
            return String(chars)
        }

        fun decodeFlashSizeMbFromJedecId(flashId: Long): Int? {
            if (flashId == 0L || flashId == 0xFFFFFFL) return null
            val sizeCode = ((flashId shr 16) and 0xFF).toInt()
            return when (sizeCode) {
                0x14 -> 1
                0x15 -> 2
                0x16 -> 4
                0x17 -> 8
                0x18 -> 16
                0x19 -> 32
                0x1A -> 64
                0x1B -> 128
                else -> null
            }
        }

        /**
         * Parses chip_id from esptool GET_SECURITY_INFO (0x14) response payload.
         * Format (20 data bytes on S3/C3/C6/H2/C2/P4, before status bytes):
         *   flags (4B) | flash_crypt_cnt (1B) | key_purposes (7B) | chip_id (uint32 LE @ 12) | eco_version (4B)
         * ESP32-S2 returns 12 bytes without chip_id, so returns null and falls back to magic reg.
         */
        fun parseSecurityInfoChipId(payload: ByteArray, statusBytesLength: Int = 4): Int? {
            val dataLen = payload.size - statusBytesLength
            if (dataLen < 16) return null
            val bb = ByteBuffer.wrap(payload, 0, dataLen).order(ByteOrder.LITTLE_ENDIAN)
            return bb.getInt(12)
        }

        fun slipEncode(packet: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(packet.size + 16)
            out.write(SLIP_END.toInt())
            for (b in packet) {
                when (b) {
                    SLIP_END -> {
                        out.write(SLIP_ESC.toInt())
                        out.write(SLIP_ESC_END.toInt())
                    }
                    SLIP_ESC -> {
                        out.write(SLIP_ESC.toInt())
                        out.write(SLIP_ESC_ESC.toInt())
                    }
                    else -> out.write(b.toInt())
                }
            }
            out.write(SLIP_END.toInt())
            return out.toByteArray()
        }

        private val SYNC_PAYLOAD: ByteArray = ByteArray(36).also { buf ->
            buf[0] = 0x07
            buf[1] = 0x07
            buf[2] = 0x12
            buf[3] = 0x20
            for (i in 4 until 36) buf[i] = 0x55
        }
    }

    private var currentTarget: EspTarget? = null
    // Every ESP32-family ROM (the classic ESP32 too) ends with 4 status bytes; the last 2 are reserved and may
    // hold leftovers of the previous reply. Only the stub loader and ESP8266, not used here, send 2.
    private val statusBytesLength: Int = 4

    fun configureForTarget(target: EspTarget?) {
        currentTarget = target
    }

    data class CommandResponse(
        val value: Long,
        val payload: ByteArray,
        val statusByte: Int,
        val errorByte: Int,
        val rawBytes: ByteArray
    )

    fun sync(maxAttempts: Int = 10): Boolean {
        repeat(maxAttempts) { attempt ->
            try {
                // Attempt 0 tries SYNC directly in case the user already entered BOOT mode manually.
                if (attempt == 1 || (attempt > 1 && attempt % 4 == 0)) {
                    driver.enterBootloader()
                }
                drainInput(60)
                sendCommand(CMD_SYNC, SYNC_PAYLOAD, 0)
                val resp = readResponse(CMD_SYNC, timeoutMs = 450)
                if (resp != null && resp.statusByte == 0) {
                    drainInput(100)
                    return true
                }
            } catch (_: Exception) {
                // Retry next sync pulse
            }
        }
        return false
    }

    fun readRegister(address: Long): Long {
        val data = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(address.toInt())
            .array()
        sendCommand(CMD_READ_REG, data, 0)
        val resp = readResponse(CMD_READ_REG, 1000)
            ?: throw IOException("Timed out waiting for READ_REG response at 0x${address.toString(16)}")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("READ_REG raw resp: $raw")
            throw IOException("READ_REG error byte=0x${resp.errorByte.toString(16)} (raw=$raw)")
        }
        return resp.value
    }

    /**
     * Queries ROM GET_SECURITY_INFO (0x14) and returns the chip_id if supported (S3/C3/C6/H2),
     * or null when unsupported (e.g., ESP32 classic / ESP32-S2) so caller can fall back to CHIP_DETECT_MAGIC_REG.
     */
    fun getSecurityInfoChipId(): Int? {
        return try {
            sendCommand(CMD_GET_SECURITY_INFO, ByteArray(0), 0)
            val resp = readResponse(CMD_GET_SECURITY_INFO, 800) ?: return null
            if (resp.statusByte != 0) return null
            parseSecurityInfoChipId(resp.payload, statusBytesLength)
        } catch (_: Exception) {
            null
        }
    }

    fun writeRegister(address: Long, value: Long, mask: Long = 0xFFFFFFFFL, delayUs: Int = 0) {
        val data = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(address.toInt())
            .putInt(value.toInt())
            .putInt(mask.toInt())
            .putInt(delayUs)
            .array()
        sendCommand(CMD_WRITE_REG, data, 0)
        val resp = readResponse(CMD_WRITE_REG, 1000)
            ?: throw IOException("Timed out waiting for WRITE_REG response at 0x${address.toString(16)}")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            throw IOException("WRITE_REG error at 0x${address.toString(16)} (error=0x${resp.errorByte.toString(16)}, raw=$raw)")
        }
    }

    /**
     * Reads the 24-bit JEDEC SPI flash ID (command 0x9F RDID) using ROM READ_REG/WRITE_REG.
     * Matches esptool.py's run_spiflash_command(0x9F, read_bits=24).
     */
    fun readSpiFlashId(target: EspTarget?): Long {
        val base = when (target) {
            EspTarget.ESP32 -> 0x3FF42000L
            EspTarget.ESP32_S2 -> 0x3F402000L
            EspTarget.ESP32_S3, EspTarget.ESP32_C3 -> 0x60002000L
            EspTarget.ESP32_C6, EspTarget.ESP32_H2 -> 0x60003000L
            null -> 0x60002000L
        }
        val isClassic = target == EspTarget.ESP32
        val spiCmdReg = base + 0x00L
        val spiUsrReg = base + if (isClassic) 0x1CL else 0x18L
        val spiUsr2Reg = base + if (isClassic) 0x24L else 0x20L
        val spiMosiDlenReg = base + if (isClassic) 0x28L else 0x24L
        val spiMisoDlenReg = base + if (isClassic) 0x2CL else 0x28L
        val spiW0Reg = base + if (isClassic) 0x80L else 0x58L

        val spiCmdUsr = 1L shl 18
        val spiUsrMiso = 1L shl 28
        val spiUsrCommand = 1L shl 31
        val rdidCmd = 0x9FL

        val oldUsr = readRegister(spiUsrReg)
        val oldUsr2 = readRegister(spiUsr2Reg)
        try {
            // Ensure SPI1 is idle before starting transaction
            waitSpiIdle(spiCmdReg, spiCmdUsr)

            writeRegister(spiUsrReg, spiUsrMiso or spiUsrCommand)
            writeRegister(spiUsr2Reg, (7L shl 28) or rdidCmd)
            writeRegister(spiMosiDlenReg, 0L)
            writeRegister(spiMisoDlenReg, 23L) // 24 bits - 1
            writeRegister(spiW0Reg, 0L)
            writeRegister(spiCmdReg, spiCmdUsr)

            waitSpiIdle(spiCmdReg, spiCmdUsr)
            return readRegister(spiW0Reg) and 0xFFFFFFL
        } finally {
            runCatching {
                writeRegister(spiUsrReg, oldUsr)
                writeRegister(spiUsr2Reg, oldUsr2)
            }
        }
    }

    private fun waitSpiIdle(spiCmdReg: Long, spiCmdUsr: Long, timeoutMs: Long = 1000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if ((readRegister(spiCmdReg) and spiCmdUsr) == 0L) return
            Thread.sleep(5)
        }
        throw IOException("Timed out waiting for SPI flash controller idle")
    }

    fun spiAttach() {
        val data = ByteArray(8) // Default SPI flash pins (all zeroes)
        log("SPI_ATTACH params: 0, 0 (8 bytes)")
        // Without this answer the flash pins may not be configured, so silence is an error, not a success.
        var resp: CommandResponse? = null
        for (attempt in 1..2) {
            sendCommand(CMD_SPI_ATTACH, data, 0)
            resp = readResponse(CMD_SPI_ATTACH, 1500)
            if (resp != null) break
        }
        if (resp == null) throw IOException("SPI_ATTACH: no response from the chip")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("SPI_ATTACH raw resp: $raw")
            throw IOException("SPI_ATTACH failed (error=0x${resp.errorByte.toString(16)}, raw=$raw)")
        }
    }

    fun spiSetParams(
        totalSizeBytes: Int = 4 * 1024 * 1024,
        blockSize: Int = 64 * 1024,
        sectorSize: Int = 4 * 1024,
        pageSize: Int = 256,
        statusMask: Int = 0xFFFF
    ) {
        val flashId = 0
        val data = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(flashId)
            .putInt(totalSizeBytes)
            .putInt(blockSize)
            .putInt(sectorSize)
            .putInt(pageSize)
            .putInt(statusMask)
            .array()
        log(
            "SPI_SET_PARAMS: id=$flashId, total=0x${totalSizeBytes.toString(16)}, " +
                "block=0x${blockSize.toString(16)}, sector=0x${sectorSize.toString(16)}, " +
                "page=0x${pageSize.toString(16)}, mask=0x${statusMask.toString(16)}"
        )
        sendCommand(CMD_SPI_SET_PARAMS, data, 0)
        val resp = readResponse(CMD_SPI_SET_PARAMS, 2000)
            ?: throw IOException("Timed out waiting for SPI_SET_PARAMS response")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("SPI_SET_PARAMS raw resp: $raw")
            throw IOException("SPI_SET_PARAMS failed (error=0x${resp.errorByte.toString(16)}, raw=$raw)")
        }
    }

    fun changeBaudRate(newBaud: Int, oldBaud: Int = 115200) {
        val data = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(newBaud)
            .putInt(oldBaud)
            .array()
        sendCommand(CMD_CHANGE_BAUDRATE, data, 0)
        Thread.sleep(60)
        driver.setBaudRate(newBaud)
        Thread.sleep(60)
        drainInput(80)
    }

    fun flashBegin(
        totalSize: Int,
        numBlocks: Int,
        blockSize: Int,
        offset: Long,
        encrypted: Int = 0
    ) {
        val eraseSize = ((totalSize + 4095) / 4096) * 4096
        // esptool ROM protocol: ESP32 classic expects 4 words (16 B);
        // ESP32-S2/S3/C3/C6/H2 ROM (without stub) require 5 words (20 B) including encrypted=0.
        val includeEncryptedWord = currentTarget?.romSupportsEncryptedFlash ?: true
        val payloadSize = if (includeEncryptedWord) 20 else 16
        val bb = ByteBuffer.allocate(payloadSize).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(eraseSize)
            .putInt(numBlocks)
            .putInt(blockSize)
            .putInt(offset.toInt())
        if (includeEncryptedWord) {
            bb.putInt(encrypted)
        }
        val data = bb.array()

        val timeoutMs = maxOf(
            DEFAULT_FLASH_BEGIN_TIMEOUT_MS,
            ((eraseSize / 1_000_000.0) * ERASE_TIMEOUT_PER_MB_MS).toInt()
        )
        log(
            "FLASH_BEGIN (${if (includeEncryptedWord) "5 words" else "4 words"}, ${payloadSize}B, " +
                "timeout=${timeoutMs}ms): erase=0x${eraseSize.toString(16)}, blocks=$numBlocks, " +
                "blockSize=0x${blockSize.toString(16)}, offset=0x${offset.toString(16)}" +
                if (includeEncryptedWord) ", encrypted=$encrypted" else ""
        )
        sendCommand(CMD_FLASH_BEGIN, data, 0)
        val resp = readResponse(CMD_FLASH_BEGIN, timeoutMs)
            ?: throw IOException("Timed out waiting for FLASH_BEGIN at 0x${offset.toString(16)} (${timeoutMs}ms)")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("FLASH_BEGIN raw resp: status=0x${resp.statusByte.toString(16)}, err=0x${resp.errorByte.toString(16)}, frame=$raw")
            throw IOException("FLASH_BEGIN failed (error=0x${resp.errorByte.toString(16)}, raw=$raw)")
        }
    }

    fun flashBlock(block: ByteArray, seq: Int) {
        val checksum = computeChecksum(block)
        val payload = ByteBuffer.allocate(16 + block.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(block.size)
            .putInt(seq)
            .putInt(0)
            .putInt(0)
            .put(block)
            .array()
        sendCommand(CMD_FLASH_DATA, payload, checksum)
        val resp = readResponse(CMD_FLASH_DATA, 5000)
            ?: throw IOException("Timed out waiting for FLASH_DATA ack (block #$seq)")
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("FLASH_DATA #$seq raw resp: $raw")
            throw IOException("FLASH_DATA error on block #$seq (error=0x${resp.errorByte.toString(16)}, raw=$raw)")
        }
    }

    fun flashEnd(reboot: Boolean) {
        val data = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(if (reboot) 0 else 1)
            .array()
        sendCommand(CMD_FLASH_END, data, 0)
        // Data is already MD5-verified here and a rebooting chip may not answer, so only report.
        val resp = readResponse(CMD_FLASH_END, 2000)
        if (resp != null && resp.statusByte != 0) log("FLASH_END returned error 0x${resp.errorByte.toString(16)}")
    }

    fun spiFlashMd5(address: Long, size: Int): String {
        val data = buildMd5Payload(address, size)
        val timeoutMs = maxOf(
            DEFAULT_MD5_TIMEOUT_MS,
            ((size / 1_000_000.0) * MD5_TIMEOUT_PER_MB_MS).toInt()
        )
        sendCommand(CMD_SPI_FLASH_MD5, data, 0)
        val resp = readResponse(CMD_SPI_FLASH_MD5, timeoutMs)
            ?: throw IOException(
                "Timed out waiting for SPI_FLASH_MD5 at 0x${address.toString(16)} (size=$size, timeout=${timeoutMs}ms)"
            )
        if (resp.statusByte != 0) {
            val raw = resp.rawBytes.toHexString()
            log("SPI_FLASH_MD5 raw resp: status=0x${resp.statusByte.toString(16)}, err=0x${resp.errorByte.toString(16)}, frame=$raw")
            throw IOException(
                "SPI_FLASH_MD5 failed at 0x${address.toString(16)} (error=0x${resp.errorByte.toString(16)}, raw=$raw)"
            )
        }
        return try {
            parseMd5Response(resp.payload, statusBytesLength)
        } catch (e: IOException) {
            val raw = resp.rawBytes.toHexString()
            log("SPI_FLASH_MD5 invalid response (raw=$raw): ${e.message}")
            throw IOException("${e.message} (raw=$raw)", e)
        }
    }

    fun computeChecksum(data: ByteArray): Int {
        var acc = 0xEF
        for (b in data) acc = acc xor (b.toInt() and 0xFF)
        return acc and 0xFF
    }

    private fun sendCommand(op: Byte, data: ByteArray, checksum: Int) {
        val packet = buildCommandPacket(op, data, checksum)
        driver.write(slipEncode(packet), timeoutMs = 4000)
    }

    private fun readResponse(expectedOp: Byte, timeoutMs: Int): CommandResponse? {
        val deadline = System.currentTimeMillis() + timeoutMs
        val rawBuffer = ByteArray(512)
        val frame = ByteArrayOutputStream()
        var inFrame = false
        var escaping = false

        while (System.currentTimeMillis() < deadline) {
            val n = driver.read(rawBuffer, 80)
            if (n <= 0) continue
            for (i in 0 until n) {
                val b = rawBuffer[i]
                if (!inFrame) {
                    if (b == SLIP_END) {
                        inFrame = true
                        frame.reset()
                    }
                    continue
                }
                if (escaping) {
                    escaping = false
                    when (b) {
                        SLIP_ESC_END -> frame.write(SLIP_END.toInt())
                        SLIP_ESC_ESC -> frame.write(SLIP_ESC.toInt())
                        else -> frame.write(b.toInt())
                    }
                } else when (b) {
                    SLIP_ESC -> escaping = true
                    SLIP_END -> {
                        val bytes = frame.toByteArray()
                        frame.reset()
                        // A truncated frame must never count as a successful response.
                        if (isCompleteResponse(bytes, expectedOp)) {
                            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                            val payloadLen = bb.getShort(2).toInt() and 0xFFFF
                            val value = bb.getInt(4).toLong() and 0xFFFFFFFFL
                            val payload = bytes.copyOfRange(8, 8 + payloadLen)
                            val (status, err) = (payload[payload.size - 4].toInt() and 0xFF) to
                                (payload[payload.size - 3].toInt() and 0xFF)
                            return CommandResponse(value, payload, status, err, bytes)
                        }
                    }
                    else -> frame.write(b.toInt())
                }
            }
        }
        return null
    }

    private fun drainInput(durationMs: Int) {
        val end = System.currentTimeMillis() + durationMs
        val buf = ByteArray(256)
        while (System.currentTimeMillis() < end) {
            val n = driver.read(buf, 20)
            if (n <= 0) break
        }
    }

    fun slipEncode(packet: ByteArray): ByteArray = Companion.slipEncode(packet)

    private fun ByteArray.toHexString(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
