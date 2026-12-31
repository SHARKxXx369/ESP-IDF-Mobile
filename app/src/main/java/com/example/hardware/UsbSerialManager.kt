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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
        private val ANSI_ESCAPE = Regex("\u001B\\[[;\\d]*m")
        private val IDF_LOG_REGEX = Regex("^([EWIDV])\\s+\\((\\d+)\\)\\s+([^:]+):\\s*(.*)$")
    }

    val usbManager: UsbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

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

    private var activeDriver: UsbSerialDriver? = null
    private var readJob: Job? = null
    private var nextLogId = 1L
    private val partialLine = StringBuilder()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    refreshDevices()
                    if (granted && device != null) {
                        _statusMessage.value = "USB permission granted for ${device.productName ?: device.deviceName}."
                    } else if (device != null) {
                        _statusMessage.value = "USB permission denied."
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (detached != null && detached.deviceName == _connectedDevice.value?.deviceName) {
                        disconnect("USB device disconnected.")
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
        val pi = PendingIntent.getBroadcast(context, 0, Intent(ACTION_USB_PERMISSION).setPackage(context.packageName), flags)
        usbManager.requestPermission(target.rawDevice, pi)
    }

    fun connect(target: AttachedUsbDevice, baud: Int = _baudRate.value) {
        if (!usbManager.hasPermission(target.rawDevice)) {
            requestPermission(target)
            return
        }
        disconnect(null)
        _baudRate.value = baud
        scope.launch {
            try {
                val driver = UsbSerialDriver(usbManager, target.rawDevice, target.driverType)
                driver.open(baud)
                activeDriver = driver
                _connectedDevice.value = target.copy(hasPermission = true)
                _statusMessage.value = null
                appendSystemLog(SerialLogLevel.INFO, "USB", "Opened ${target.chipLabel} @ $baud baud (8N1)")
                startReaderLoop(driver)
            } catch (e: Exception) {
                _statusMessage.value = e.message ?: "Failed to open serial port."
                appendSystemLog(SerialLogLevel.ERROR, "USB", e.message ?: "Open failed")
            }
        }
    }

    fun changeBaudRate(newBaud: Int) {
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
        readJob?.cancel()
        readJob = null
        activeDriver?.close()
        activeDriver = null
        if (_connectedDevice.value != null) {
            _connectedDevice.value = null
            if (reason != null) {
                appendSystemLog(SerialLogLevel.WARN, "USB", reason)
            }
        }
    }

    fun send(text: String, lineEnding: String) {
        val driver = activeDriver ?: run {
            _statusMessage.value = "Connect to a USB serial device first."
            return
        }
        scope.launch {
            try {
                val payload = (text + lineEnding).toByteArray(Charsets.UTF_8)
                driver.write(payload)
                appendSystemLog(SerialLogLevel.RAW, "TX", text)
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "TX", e.message ?: "Write error")
            }
        }
    }

    fun pulseReset() {
        val driver = activeDriver ?: return
        scope.launch {
            try {
                driver.pulseReset()
                appendSystemLog(SerialLogLevel.INFO, "RTS", "Hardware EN reset pulse sent")
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "RTS", e.message ?: "Reset failed")
            }
        }
    }

    fun enterBootloader() {
        val driver = activeDriver ?: return
        scope.launch {
            try {
                driver.enterBootloader()
                appendSystemLog(SerialLogLevel.INFO, "BOOT", "DTR/RTS bootloader entry sequence sent")
            } catch (e: Exception) {
                appendSystemLog(SerialLogLevel.ERROR, "BOOT", e.message ?: "Boot sequence failed")
            }
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
        partialLine.setLength(0)
    }

    fun dismissStatus() {
        _statusMessage.value = null
    }

    fun exportLogsText(): String = _logs.value.joinToString("\n") {
        "[${it.timeLabel}] ${it.level.code} ${it.tag}: ${it.text}"
    }

    /**
     * Temporarily releases monitor ownership so the ROM flasher can exclusively drive the USB port.
     */
    fun releaseForFlashing() {
        if (activeDriver != null) {
            disconnect("Port released for ROM flashing.")
        }
    }

    private fun startReaderLoop(driver: UsbSerialDriver) {
        readJob = scope.launch {
            val buf = ByteArray(1024)
            while (isActive && driver.isOpen) {
                val read = driver.read(buf, 120)
                if (read > 0) {
                    val chunk = String(buf, 0, read, Charsets.UTF_8)
                    handleIncomingChunk(chunk)
                }
            }
        }
    }

    private fun handleIncomingChunk(chunk: String) {
        val cleaned = ANSI_ESCAPE.replace(chunk, "")
        val newLines = mutableListOf<SerialLogLine>()
        cleaned.forEach { ch ->
            when (ch) {
                '\n' -> {
                    val lineText = partialLine.toString().trimEnd('\r')
                    partialLine.setLength(0)
                    if (lineText.isNotEmpty()) newLines.add(parseLine(lineText))
                }
                '\r' -> { /* ignore bare CR before LF */ }
                else -> partialLine.append(ch)
            }
        }
        if (newLines.isNotEmpty()) {
            val combined = (_logs.value + newLines)
            _logs.value = if (combined.size > MAX_LOG_LINES) {
                combined.takeLast(MAX_LOG_LINES)
            } else {
                combined
            }
        }
    }

    private fun parseLine(raw: String): SerialLogLine {
        val now = System.currentTimeMillis()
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
                id = nextLogId++,
                timestampMs = now,
                timeLabel = timeFormat.format(Date(now)),
                level = lvl,
                tag = match.groupValues[3].trim(),
                text = match.groupValues[4]
            )
        }
        return SerialLogLine(
            id = nextLogId++,
            timestampMs = now,
            timeLabel = timeFormat.format(Date(now)),
            level = SerialLogLevel.RAW,
            tag = "UART",
            text = raw
        )
    }

    private fun appendSystemLog(level: SerialLogLevel, tag: String, text: String) {
        val now = System.currentTimeMillis()
        val line = SerialLogLine(
            id = nextLogId++,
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
