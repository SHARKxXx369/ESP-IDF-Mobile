package com.example.hardware

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.Closeable
import java.io.IOException

/**
 * Pure-Kotlin Android USB-OTG serial driver covering CDC-ACM (Espressif native USB),
 * Silicon Labs CP210x, WCH CH340/CH343/CH9102, and FTDI USB-to-UART bridges.
 */
class UsbSerialDriver(
    private val usbManager: UsbManager,
    val device: UsbDevice,
    val driverType: UsbDriverType
) : Closeable, RomLink {

    private var connection: UsbDeviceConnection? = null
    private var controlInterface: UsbInterface? = null
    private var dataInterface: UsbInterface? = null
    private var readEndpoint: UsbEndpoint? = null
    private var writeEndpoint: UsbEndpoint? = null
    private var dtr = false
    private var rts = false

    companion object {
        private val FTDI_FRAC_CODE = intArrayOf(0, 3, 2, 4, 1, 5, 6, 7)

        /**
         * Strips the 2 modem status bytes prepended by FTDI chips at every USB packet boundary.
         * Returns the number of payload bytes written back into [data].
         */
        fun stripFtdiStatusBytes(data: ByteArray, length: Int, maxPacketSize: Int = 64): Int {
            val pktSize = if (maxPacketSize > 2) maxPacketSize else 64
            val clampedLen = length.coerceIn(0, data.size)
            var srcOffset = 0
            var dstOffset = 0
            while (srcOffset < clampedLen) {
                val pktLen = minOf(pktSize, clampedLen - srcOffset)
                if (pktLen > 2) {
                    val payloadLen = pktLen - 2
                    System.arraycopy(data, srcOffset + 2, data, dstOffset, payloadLen)
                    dstOffset += payloadLen
                }
                srcOffset += pktLen
            }
            return dstOffset
        }

        /**
         * Computes FTDI fractional baud rate divisor (wValue, wIndex) per AN232B-05 / ftdi_sio.
         * Uses 3 MHz base clock with 8x fractional oversampling (24 MHz effective).
         */
        fun ftdiBaudDivisor(baudRate: Int): Pair<Int, Int> {
            val safeBaud = baudRate.coerceAtLeast(1)
            if (safeBaud >= 3_000_000) return 0 to 0
            val divisorEighths = ((24_000_000L + safeBaud / 2) / safeBaud).toInt()
            val intPart = divisorEighths ushr 3
            val fracPart = divisorEighths and 0x07
            if (intPart == 0) return 0 to 0
            val encoded = (intPart and 0x3FFF) or ((FTDI_FRAC_CODE[fracPart] and 0x07) shl 14)
            val wValue = encoded and 0xFFFF
            val wIndex = (encoded ushr 16) and 0x01
            return wValue to wIndex
        }
    }

    val isOpen: Boolean get() = connection != null

    val isEspUsbSerialJtag: Boolean
        get() = device.vendorId == UsbBridgeDatabase.VID_ESPRESSIF && device.productId == 0x1001

    fun open(baudRate: Int, touchControlLines: Boolean = true) {
        val conn = usbManager.openDevice(device)
            ?: throw IOException("Failed to open USB device (permission denied or disconnected).")
        connection = conn

        try {
            findAndClaimInterfaces(conn)
            initBridge(conn, baudRate)
            setBaudRate(baudRate)
            if (touchControlLines) {
                setControlLines(dtr = false, rts = false)
            }
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    private fun findAndClaimInterfaces(conn: UsbDeviceConnection) {
        // Locate control interface (COMM for CDC) and bulk data interface.
        // On ESP32-S3 USB-Serial/JTAG (0x303A:0x1001), Interface 0 is COMM, Interface 1 is CDC_DATA,
        // and Interface 2 is Vendor-Specific JTAG. Strictly prefer CDC_DATA over Vendor-Specific.
        var foundData: UsbInterface? = null
        var fallbackData: UsbInterface? = null
        var foundIn: UsbEndpoint? = null
        var foundOut: UsbEndpoint? = null
        var fallbackIn: UsbEndpoint? = null
        var fallbackOut: UsbEndpoint? = null
        var foundCtrl: UsbInterface? = null

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            var inEp: UsbEndpoint? = null
            var outEp: UsbEndpoint? = null
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                    if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep else outEp = ep
                }
            }
            if (intf.interfaceClass == UsbConstants.USB_CLASS_COMM && foundCtrl == null) {
                foundCtrl = intf
            }
            if (inEp != null && outEp != null) {
                if (intf.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA && foundData == null) {
                    foundData = intf
                    foundIn = inEp
                    foundOut = outEp
                } else if (fallbackData == null) {
                    fallbackData = intf
                    fallbackIn = inEp
                    fallbackOut = outEp
                }
            }
        }

        val chosenData = foundData ?: fallbackData
        readEndpoint = if (foundData != null) foundIn else fallbackIn
        writeEndpoint = if (foundData != null) foundOut else fallbackOut

        if (chosenData == null || readEndpoint == null || writeEndpoint == null) {
            throw IOException("No bulk IN/OUT serial endpoints found on ${device.deviceName}.")
        }

        if (foundCtrl != null && foundCtrl != chosenData) {
            conn.claimInterface(foundCtrl, true)
            controlInterface = foundCtrl
        }
        if (!conn.claimInterface(chosenData, true)) {
            throw IOException("Could not claim USB data interface.")
        }
        dataInterface = chosenData
    }

    private fun initBridge(conn: UsbDeviceConnection, baudRate: Int) {
        when (driverType) {
            UsbDriverType.CP210X -> {
                // IFC_ENABLE
                conn.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 1000)
                // SET_LINE_CTL: 8N1
                conn.controlTransfer(0x41, 0x03, 0x0800, 0, null, 0, 1000)
            }
            UsbDriverType.CH34X -> {
                // WCH CH34x init sequence
                conn.controlTransfer(0x40, 0xA1, 0x0000, 0, null, 0, 1000)
                setCh34xBaud(conn, baudRate)
                conn.controlTransfer(0x40, 0x9A, 0x2518, 0x0050, null, 0, 1000) // 8N1
            }
            UsbDriverType.FTDI -> {
                // SIO_RESET_REQUEST
                conn.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 1000)
                // 8N1: SIO_SET_DATA_REQUEST
                conn.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 1000)
            }
            UsbDriverType.CDC_ACM, UsbDriverType.PL2303, UsbDriverType.UNKNOWN -> {
                // Line coding configured in setBaudRate
            }
        }
    }

    override fun setBaudRate(baudRate: Int) {
        val conn = connection ?: return
        when (driverType) {
            UsbDriverType.CDC_ACM, UsbDriverType.UNKNOWN -> {
                val lineCoding = byteArrayOf(
                    (baudRate and 0xFF).toByte(),
                    ((baudRate shr 8) and 0xFF).toByte(),
                    ((baudRate shr 16) and 0xFF).toByte(),
                    ((baudRate shr 24) and 0xFF).toByte(),
                    0x00, // 1 stop bit
                    0x00, // no parity
                    0x08  // 8 data bits
                )
                val ctrlIdx = controlInterface?.id ?: 0
                conn.controlTransfer(0x21, 0x20, 0, ctrlIdx, lineCoding, lineCoding.size, 1000)
            }
            UsbDriverType.CP210X -> {
                val data = byteArrayOf(
                    (baudRate and 0xFF).toByte(),
                    ((baudRate shr 8) and 0xFF).toByte(),
                    ((baudRate shr 16) and 0xFF).toByte(),
                    ((baudRate shr 24) and 0xFF).toByte()
                )
                conn.controlTransfer(0x41, 0x1E, 0, 0, data, data.size, 1000)
            }
            UsbDriverType.CH34X -> setCh34xBaud(conn, baudRate)
            UsbDriverType.FTDI -> {
                val (wValue, wIndex) = ftdiBaudDivisor(baudRate)
                conn.controlTransfer(0x40, 0x03, wValue, wIndex, null, 0, 1000)
            }
            UsbDriverType.PL2303 -> {
                val data = byteArrayOf(
                    (baudRate and 0xFF).toByte(),
                    ((baudRate shr 8) and 0xFF).toByte(),
                    ((baudRate shr 16) and 0xFF).toByte(),
                    ((baudRate shr 24) and 0xFF).toByte(),
                    0x00, 0x00, 0x08
                )
                conn.controlTransfer(0x21, 0x20, 0, 0, data, data.size, 1000)
            }
        }
    }

    private fun setCh34xBaud(conn: UsbDeviceConnection, baudRate: Int) {
        val (factor, divisor) = when (baudRate) {
            9600 -> 0xB282 to 0x0000
            19200 -> 0xD982 to 0x0000
            38400 -> 0x6483 to 0x0000
            57600 -> 0x9883 to 0x0000
            115200 -> 0xCC83 to 0x0000
            230400 -> 0xE683 to 0x0000
            460800 -> 0xF383 to 0x0000
            921600 -> 0xF387 to 0x0000
            else -> 0xCC83 to 0x0000
        }
        conn.controlTransfer(0x40, 0x9A, 0x1312, factor, null, 0, 1000)
        conn.controlTransfer(0x40, 0x9A, 0x0F2C, divisor, null, 0, 1000)
    }

    fun setControlLines(dtr: Boolean, rts: Boolean) {
        this.dtr = dtr
        this.rts = rts
        val conn = connection ?: return
        when (driverType) {
            UsbDriverType.CDC_ACM, UsbDriverType.UNKNOWN -> {
                val value = (if (dtr) 0x01 else 0) or (if (rts) 0x02 else 0)
                val ctrlIdx = controlInterface?.id ?: 0
                conn.controlTransfer(0x21, 0x22, value, ctrlIdx, null, 0, 500)
            }
            UsbDriverType.PL2303 -> {
                // Prolific PL2303 SET_CONTROL_LINE_STATE always expects wIndex = 0
                val value = (if (dtr) 0x01 else 0) or (if (rts) 0x02 else 0)
                conn.controlTransfer(0x21, 0x22, value, 0, null, 0, 500)
            }
            UsbDriverType.CP210X -> {
                // High byte masks DTR (0x01) and RTS (0x02); low byte sets levels
                val value = 0x0300 or (if (dtr) 0x01 else 0) or (if (rts) 0x02 else 0)
                conn.controlTransfer(0x41, 0x07, value, 0, null, 0, 500)
            }
            UsbDriverType.CH34X -> {
                val control = (if (dtr) 0x20 else 0) or (if (rts) 0x40 else 0)
                conn.controlTransfer(0x40, 0xA4, control.inv() and 0xFFFF, 0, null, 0, 500)
            }
            UsbDriverType.FTDI -> {
                val value = 0x0300 or (if (dtr) 0x01 else 0) or (if (rts) 0x02 else 0)
                conn.controlTransfer(0x40, 0x01, value, 0, null, 0, 500)
            }
        }
    }

    override fun read(buffer: ByteArray, timeoutMs: Int): Int {
        val conn = connection ?: return -1
        val ep = readEndpoint ?: return -1
        val n = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
        if (n <= 0) return 0
        // FTDI prepends 2 modem status bytes to every USB packet boundary
        return if (driverType == UsbDriverType.FTDI) {
            stripFtdiStatusBytes(buffer, n, ep.maxPacketSize.coerceAtLeast(64))
        } else {
            n
        }
    }

    override fun write(data: ByteArray, timeoutMs: Int): Int {
        val conn = connection ?: throw IOException("Serial port not open.")
        val ep = writeEndpoint ?: throw IOException("No write endpoint.")
        var offset = 0
        var zeroRetries = 0
        while (offset < data.size) {
            val chunkSize = minOf(ep.maxPacketSize.coerceAtLeast(64), data.size - offset)
            val chunk = data.copyOfRange(offset, offset + chunkSize)
            val written = conn.bulkTransfer(ep, chunk, chunk.size, timeoutMs)
            if (written < 0) throw IOException("USB bulk write failed ($written).")
            if (written == 0) {
                zeroRetries++
                if (zeroRetries > 5) throw IOException("USB bulk write timed out (0 bytes sent).")
                Thread.sleep(10)
                continue
            }
            zeroRetries = 0
            offset += written
        }
        return offset
    }

    fun pulseReset() {
        setControlLines(dtr = false, rts = false)
        Thread.sleep(40)
        setControlLines(dtr = false, rts = true)
        Thread.sleep(120)
        setControlLines(dtr = false, rts = false)
    }

    override fun enterBootloader() {
        if (isEspUsbSerialJtag) {
            // Espressif USBJTAGSerialReset sequence (ESP32-S3 / C3 / C6 / H2 native USB-Serial/JTAG)
            setControlLines(dtr = false, rts = false) // Idle
            Thread.sleep(100)
            setControlLines(dtr = true, rts = false)  // Latch IO0 LOW
            Thread.sleep(100)
            setControlLines(dtr = false, rts = true)  // Assert chip reset while IO0 latched
            Thread.sleep(100)
            setControlLines(dtr = false, rts = false) // Release reset -> ROM download mode
            Thread.sleep(120)
        } else {
            // Classic transistor auto-reset DTR/RTS sequence (CP210x, CH34x, FTDI)
            setControlLines(dtr = false, rts = true)
            Thread.sleep(100)
            setControlLines(dtr = true, rts = false)
            Thread.sleep(100)
            setControlLines(dtr = false, rts = false)
            Thread.sleep(80)
        }
    }

    override fun close() {
        val conn = connection
        connection = null
        try {
            if (driverType == UsbDriverType.CP210X) {
                conn?.controlTransfer(0x41, 0x00, 0x0000, 0, null, 0, 200)
            }
            dataInterface?.let { conn?.releaseInterface(it) }
            controlInterface?.let { conn?.releaseInterface(it) }
        } catch (_: Throwable) {
        } finally {
            conn?.close()
            dataInterface = null
            controlInterface = null
            readEndpoint = null
            writeEndpoint = null
        }
    }
}
