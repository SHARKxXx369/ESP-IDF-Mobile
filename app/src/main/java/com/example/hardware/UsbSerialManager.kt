package com.example.hardware

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class SerialLogLevel(val code: String) {
    ERROR("E"),
    WARN("W"),
    INFO("I"),
    DEBUG("D"),
    VERBOSE("V"),
    RAW("R")
}

data class SerialLogLine(
    val id: Long,
    val timestampMs: Long,
    val timeLabel: String,
    val level: SerialLogLevel,
    val tag: String,
    val text: String
)

class UsbSerialManager(private val context: Context) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.example.idfstudio.USB_PERMISSION"
        private const val MAX_LOG_LINES = 1500
        const val MAX_PARTIAL_LINE_CHARS = 4096
        private val ANSI_ESCAPE = Regex("\u001B\\[[;\\d]*m")
        private val IDF_LOG_REGEX = Regex("^([EWIDV])\\s+\\((\\d+)\\)\\s+([^:]+):\\s*(.*)$")
        private const val ESP_ROM_MARKER = "ESP-ROM:"

        /**
         * Strips stray non-printable bytes (control chars / replacement chars) that appear
         * before `ESP-ROM:` on board reset, and drops lines containing only non-printable noise.
         * Colors are removed here, on the whole line, because a USB read can end in the middle of a color code.
         */
        fun sanitizeBootLine(rawLine: String): String {
            val raw = ANSI_ESCAPE.replace(rawLine, "")
            val trimmedCr = raw.trimEnd('\r')
            if (trimmedCr.isEmpty()) return ""
            val romIdx = trimmedCr.indexOf(ESP_ROM_MARKER)
            if (romIdx > 0) {
                val prefix = trimmedCr.substring(0, romIdx)
                val hasPrintableBeforeRom = prefix.any { isPrintableSerialChar(it) && !it.isWhitespace() }
                if (!hasPrintableBeforeRom || prefix.any { isGarbageSerialChar(it) }) {
                    return trimmedCr.substring(romIdx)
                }
            }
            val cleaned = trimmedCr.filterNot { isGarbageSerialChar(it) }
            if (cleaned.none { isPrintableSerialChar(it) && !it.isWhitespace() }) {
                return ""
            }
            return cleaned
        }

        private fun isGarbageSerialChar(ch: Char): Boolean {
            val code = ch.code
            return ch == '\uFFFD' ||
                (code in 0x00..0x08) ||
                code == 0x0B ||
                code == 0x0C ||
                (code in 0x0E..0x1F) ||
                code == 0x7F
        }

        private fun isPrintableSerialChar(ch: Char): Boolean = !isGarbageSerialChar(ch)
    }

    val usbManager: UsbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val logLock = Any()

    private val _devices = MutableStateFlow<List<AttachedUsbDevice>>(emptyList())
    val devices: StateFlow<List<AttachedUsbDevice>> = _devices.asStateFlow()

    private val _connectedDevice = MutableStateFlow<AttachedUsbDevice?>(null)
    val connectedDevice: StateFlow<AttachedUsbDevice?> = _connectedDevice.asStateFlow()

    private val _baudRate = MutableStateFlow(115200)
    val baudRate: StateFlow<Int> = _baudRate.asStateFlow()

    private val _logs = MutableStateFlow<List<SerialLogLine>>(emptyList())
    val logs: StateFlow<List<SerialLogLine>> = _logs.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val usbMutex = Mutex()
    private val _isExclusiveFlashActive = MutableStateFlow(false)
    val isExclusiveFlashActive: StateFlow<Boolean> = _isExclusiveFlashActive.asStateFlow()

    var onDeviceReadyForAutoAction: ((AttachedUsbDevice) -> Unit)? = null
    var shouldReconnectAfterDetach: Boolean = false
        private set

    fun setExclusiveFlashActive(active: Boolean) {
        _isExclusiveFlashActive.value = active
    }

    private var lastPermissionRequestDevice: String? = null
    private var lastPermissionRequestAtMs: Long = 0L
    private var activeDriver: UsbSerialDriver? = null
    private var readJob: Job? = null
    private val nextLogId = AtomicLong(1L)
    private val partialLine = StringBuilder()

    private val utf8Decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var utf8PendingBytes = ByteArray(0)

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val device = extractUsbDevice(intent)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    refreshDevices()
                    if (granted && device != null) {
                        _statusMessage.value = "USB permission granted for ${device.productName ?: device.deviceName}."
                        val attached = _devices.value.firstOrNull { it.deviceName == device.deviceName }
                        if (attached != null && attached.isKnownBridge) {
                            onDeviceReadyForAutoAction?.invoke(attached)
                        }
                    } else if (device != null) {
                        _statusMessage.value = "USB permission denied."
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = extractUsbDevice(intent)
                    handleUsbAttached(device)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = extractUsbDevice(intent)
                    if (detached != null && detached.deviceName == _connectedDevice.value?.deviceName) {
                        shouldReconnectAfterDetach = true
                        disconnect("USB device disconnected. Waiting to reconnect...")
                    }
                    refreshDevices()
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        refreshDevices()
    }

    fun handleUsbAttached(device: UsbDevice? = null) {
        refreshDevices()
        val candidate = if (device != null) {
            _devices.value.firstOrNull { it.deviceName == device.deviceName }
        } else {
            _devices.value.firstOrNull { it.isKnownBridge }
        } ?: return

        if (!candidate.isKnownBridge) return

        if (!candidate.hasPermission) {
            val now = System.currentTimeMillis()
            if (lastPermissionRequestDevice != candidate.deviceName || now - lastPermissionRequestAtMs > 4_000L) {
                lastPermissionRequestDevice = candidate.deviceName
                lastPermissionRequestAtMs = now
                requestPermission(candidate)
            }
        } else {
            onDeviceReadyForAutoAction?.invoke(candidate)
        }
    }

    fun clearReconnectFlag() {
        shouldReconnectAfterDetach = false
    }

    fun refreshDevices() {
        val list = usbManager.deviceList.values.map { dev ->
            val (label, driverType) = UsbBridgeDatabase.classify(dev)
            AttachedUsbDevice(
                deviceName = dev.deviceName,
                vendorId = dev.vendorId,
                productId = dev.productId,
                chipLabel = label,
                driverType = driverType,
                hasPermission = usbManager.hasPermission(dev),
                rawDevice = dev
            )
        }.sortedByDescending { it.driverType != UsbDriverType.UNKNOWN }
        _devices.value = list
    }

    fun requestPermission(target: AttachedUsbDevice) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
            flags
        )
        usbManager.requestPermission(target.rawDevice, pi)
    }

    fun connect(
        target: AttachedUsbDevice,
        baud: Int = _baudRate.value,
        touchControlLines: Boolean = true,
        resetAfterOpen: Boolean = false
    ) {
        if (_isExclusiveFlashActive.value) {
            _statusMessage.value = "USB port is busy flashing or probing. Please wait."
            return
        }
        if (!usbManager.hasPermission(target.rawDevice)) {
            requestPermission(target)
            return
        }
        shouldReconnectAfterDetach = false
        _baudRate.value = baud
        scope.launch {
            if (!usbMutex.tryLock()) {
                _statusMessage.value = "USB port is busy. Please wait."
                return@launch
            }
            try {
                if (_isExclusiveFlashActive.value) {
                    _statusMessage.value = "USB port is busy flashing or probing. Please wait."
                    return@launch
                }
                closeDriverLocked(null)
                val driver = UsbSerialDriver(usbManager, target.rawDevice, target.driverType)
                driver.open(baud, touchControlLines = touchControlLines)
                activeDriver = driver
                _connectedDevice.value = target.copy(hasPermission = true)
                _statusMessage.value = null
                val openDetail = if (target.isNativeUsb) "native USB" else "@ $baud baud (8N1)"
                val lineNote = if (touchControlLines) "" else " (DTR/RTS unchanged)"
                appendSystemLog(SerialLogLevel.INFO, "USB", "Opened ${target.chipLabel} $openDetail$lineNote")
                startReaderLoop(driver)
                if (resetAfterOpen) driver.pulseReset()
            } catch (e: Exception) {
                _statusMessage.value = e.message ?: "Failed to open serial port."
                appendSystemLog(SerialLogLevel.ERROR, "USB", e.message ?: "Open failed")
            } finally {
                usbMutex.unlock()
            }
        }
    }

    fun changeBaudRate(newBaud: Int) {
        if (_isExclusiveFlashActive.value) return
        _baudRate.value = newBaud
        scope.launch {
            try {
                activeDriver?.setBaudRate(newBaud)
                if (activeDriver != null) {
                    appendSystemLog(SerialLogLevel.INFO, "USB", "Baud rate changed to $newBaud")
                }
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "USB", "Baud change failed: ${e.message}")
            }
        }
    }

    fun disconnect(reason: String? = "Disconnected.") {
        closeDriverLocked(reason)
    }

    private fun closeDriverLocked(reason: String?) {
        readJob?.cancel()
        readJob = null
        activeDriver?.close()
        activeDriver = null
        synchronized(logLock) {
            utf8PendingBytes = ByteArray(0)
            utf8Decoder.reset()
        }
        if (_connectedDevice.value != null) {
            _connectedDevice.value = null
            if (reason != null) {
                appendSystemLog(SerialLogLevel.WARN, "USB", reason)
            }
        }
    }

    fun send(text: String, lineEnding: String) {
        if (_isExclusiveFlashActive.value) {
            _statusMessage.value = "USB port is busy flashing or probing."
            return
        }
        val driver = activeDriver ?: run {
            _statusMessage.value = "Connect to a USB serial device first."
            return
        }
        scope.launch {
            try {
                val payload = (text + lineEnding).toByteArray(Charsets.UTF_8)
                usbMutex.withLock {
                    if (driver !== activeDriver) return@launch
                    driver.write(payload)
                }
                appendSystemLog(SerialLogLevel.RAW, "TX", text)
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "TX", e.message ?: "Write error")
            }
        }
    }

    fun pulseReset() {
        if (_isExclusiveFlashActive.value) {
            _statusMessage.value = "USB port is busy flashing or probing."
            return
        }
        val driver = activeDriver ?: return
        scope.launch {
            try {
                usbMutex.withLock {
                    if (driver !== activeDriver) return@launch
                    driver.pulseReset()
                }
                appendSystemLog(SerialLogLevel.INFO, "RTS", "Hardware EN reset pulse sent")
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "RTS", e.message ?: "Reset failed")
            }
        }
    }

    fun enterBootloader() {
        if (_isExclusiveFlashActive.value) {
            _statusMessage.value = "USB port is busy flashing or probing."
            return
        }
        val driver = activeDriver ?: return
        scope.launch {
            try {
                usbMutex.withLock {
                    if (driver !== activeDriver) return@launch
                    driver.enterBootloader()
                }
                appendSystemLog(SerialLogLevel.INFO, "BOOT", "DTR/RTS bootloader entry sequence sent")
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "BOOT", e.message ?: "Boot sequence failed")
            }
        }
    }

    fun clearLogs() {
        synchronized(logLock) {
            _logs.value = emptyList()
            partialLine.setLength(0)
            utf8PendingBytes = ByteArray(0)
            utf8Decoder.reset()
        }
    }

    fun dismissStatus() {
        _statusMessage.value = null
    }

    fun exportLogsText(): String = _logs.value.joinToString("\n") {
        "[${it.timeLabel}] ${it.level.code} ${it.tag}: ${it.text}"
    }

    /**
     * Temporarily releases monitor ownership so the ROM flasher can exclusively drive the USB port.
     * Caller must hold [usbMutex].
     */
    fun releaseForFlashingLocked() {
        if (activeDriver != null) {
            closeDriverLocked("Port released for ROM flashing.")
        }
    }

    suspend fun releaseForFlashing() {
        usbMutex.withLock {
            releaseForFlashingLocked()
        }
    }

    private fun startReaderLoop(driver: UsbSerialDriver) {
        readJob = scope.launch {
            val buf = ByteArray(1024)
            while (isActive && driver.isOpen) {
                val read = driver.read(buf, 120)
                if (read > 0) {
                    val chunk = synchronized(logLock) {
                        decodeUtf8Chunk(buf, read)
                    }
                    if (chunk.isNotEmpty()) {
                        handleIncomingChunk(chunk)
                    }
                }
            }
        }
    }

    private fun decodeUtf8Chunk(bytes: ByteArray, count: Int): String {
        val combined = if (utf8PendingBytes.isEmpty()) {
            ByteBuffer.wrap(bytes, 0, count)
        } else {
            val merged = ByteArray(utf8PendingBytes.size + count)
            System.arraycopy(utf8PendingBytes, 0, merged, 0, utf8PendingBytes.size)
            System.arraycopy(bytes, 0, merged, utf8PendingBytes.size, count)
            ByteBuffer.wrap(merged)
        }
        val charBuf = CharBuffer.allocate(combined.remaining() + 4)
        utf8Decoder.decode(combined, charBuf, false)
        utf8PendingBytes = if (combined.hasRemaining()) {
            ByteArray(combined.remaining()).also { combined.get(it) }
        } else {
            ByteArray(0)
        }
        charBuf.flip()
        return charBuf.toString()
    }

    private fun handleIncomingChunk(chunk: String) {
        synchronized(logLock) {
            val newLines = mutableListOf<SerialLogLine>()
            chunk.forEach { ch ->
                when (ch) {
                    '\n' -> {
                        val lineText = sanitizeBootLine(partialLine.toString())
                        partialLine.setLength(0)
                        if (lineText.isNotEmpty()) newLines.add(parseLineLocked(lineText))
                    }
                    '\r' -> { /* ignore bare CR before LF */ }
                    else -> {
                        partialLine.append(ch)
                        if (partialLine.length >= MAX_PARTIAL_LINE_CHARS) {
                            val lineText = sanitizeBootLine(partialLine.toString())
                            if (lineText.isNotEmpty()) newLines.add(parseLineLocked(lineText))
                            partialLine.setLength(0)
                        }
                    }
                }
            }
            if (newLines.isNotEmpty()) {
                val combined = _logs.value + newLines
                _logs.value = if (combined.size > MAX_LOG_LINES) {
                    combined.takeLast(MAX_LOG_LINES)
                } else {
                    combined
                }
            }
        }
    }

    private fun parseLineLocked(raw: String): SerialLogLine {
        val now = System.currentTimeMillis()
        val timeLabel = timeFormat.format(Date(now))
        val match = IDF_LOG_REGEX.matchEntire(raw)
        if (match != null) {
            val lvl = when (match.groupValues[1]) {
                "E" -> SerialLogLevel.ERROR
                "W" -> SerialLogLevel.WARN
                "I" -> SerialLogLevel.INFO
                "D" -> SerialLogLevel.DEBUG
                "V" -> SerialLogLevel.VERBOSE
                else -> SerialLogLevel.RAW
            }
            return SerialLogLine(
                id = nextLogId.getAndIncrement(),
                timestampMs = now,
                timeLabel = timeLabel,
                level = lvl,
                tag = match.groupValues[3].trim(),
                text = match.groupValues[4]
            )
        }
        return SerialLogLine(
            id = nextLogId.getAndIncrement(),
            timestampMs = now,
            timeLabel = timeLabel,
            level = SerialLogLevel.RAW,
            tag = "SERIAL",
            text = raw
        )
    }

    private fun appendSystemLog(level: SerialLogLevel, tag: String, text: String) {
        synchronized(logLock) {
            val now = System.currentTimeMillis()
            val line = SerialLogLine(
                id = nextLogId.getAndIncrement(),
                timestampMs = now,
                timeLabel = timeFormat.format(Date(now)),
                level = level,
                tag = tag,
                text = text
            )
            val combined = _logs.value + line
            _logs.value = if (combined.size > MAX_LOG_LINES) combined.takeLast(MAX_LOG_LINES) else combined
        }
    }

    private fun extractUsbDevice(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
}
