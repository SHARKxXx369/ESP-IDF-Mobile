package com.example.hardware

import android.content.ContentResolver
import android.net.Uri
import com.example.domain.EspTarget
import com.example.domain.FlashLayout
import com.example.domain.FlasherArgsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException

data class FlashSegment(
    val id: String,
    val label: String,
    val offsetHex: String,
    val fileName: String? = null,
    val uri: Uri? = null,
    val sizeBytes: Long = 0L,
    val hasValidEspMagic: Boolean? = null
) {
    val parsedOffset: Long?
        get() = offsetHex.trim().removePrefix("0x").removePrefix("0X").toLongOrNull(16)
}

data class FlasherUiState(
    val isBusy: Boolean = false,
    val progress: Float = 0f,
    val detectedTarget: EspTarget? = null,
    val detectedMagicHex: String? = null,
    val detectedFlashSizeMb: Int? = null,
    val detectedFlashIdHex: String? = null,
    val flashBaud: Int = 460800,
    val flashMode: String = "DIO",
    val flashFreq: String = "80m",
    val rebootAfterFlash: Boolean = true,
    val segments: List<FlashSegment> = defaultSegmentsFor(EspTarget.ESP32_S3),
    val importedFolderName: String? = null,
    val expectedChipId: String? = null,
    val flashSizeBytes: Int? = null,
    val flashSizeLabel: String? = null,
    val consoleLines: List<String> = emptyList(),
    val statusError: String? = null,
    val statusSuccess: String? = null
) {
    companion object {
        fun defaultSegmentsFor(target: EspTarget): List<FlashSegment> = listOf(
            FlashSegment(
                id = "bootloader",
                label = "Bootloader",
                offsetHex = "0x${target.bootloaderOffset.toString(16)}"
            ),
            FlashSegment(
                id = "partitions",
                label = "Partition Table",
                offsetHex = "0x${target.partitionTableOffset.toString(16)}"
            ),
            FlashSegment(
                id = "app",
                label = "Application",
                offsetHex = "0x${target.appOffset.toString(16)}"
            )
        )
    }
}

class EspFlasherEngine(
    private val usbSerialManager: UsbSerialManager,
    private val disconnectedMessage: () -> String = { "Board disconnected. Reconnect it and flash again." }
) {
    private val _state = MutableStateFlow(FlasherUiState())
    val state: StateFlow<FlasherUiState> = _state.asStateFlow()

    var onFlashSucceeded: ((rebooted: Boolean) -> Unit)? = null
    var onFlashSizeDetected: ((Int) -> Unit)? = null
    @Volatile var lastProbeAtMs: Long = 0L
        private set
    @Volatile private var offsetsManuallyEdited: Boolean = false

    fun markOffsetsManuallyEdited() {
        offsetsManuallyEdited = true
    }

    fun updateSegments(segments: List<FlashSegment>) {
        _state.value = _state.value.copy(segments = segments)
    }

    fun applyTargetOffsets(
        target: EspTarget,
        appOffsetOverride: Long? = null,
        force: Boolean = false
    ) {
        if (_state.value.importedFolderName != null) return
        if (!force && offsetsManuallyEdited) return
        if (force) offsetsManuallyEdited = false
        val effectiveAppOffset = appOffsetOverride ?: target.appOffset
        val current = _state.value.segments.map { seg ->
            when (seg.id) {
                "bootloader" -> seg.copy(offsetHex = "0x${target.bootloaderOffset.toString(16)}")
                "partitions" -> seg.copy(offsetHex = "0x${target.partitionTableOffset.toString(16)}")
                "app" -> seg.copy(offsetHex = "0x${effectiveAppOffset.toString(16)}")
                else -> seg
            }
        }
        _state.value = _state.value.copy(segments = current)
    }

    private data class ChipDetection(
        val target: EspTarget?,
        val idSummary: String
    )

    private fun detectChip(proto: EspRomProtocol): ChipDetection {
        val chipId = proto.getSecurityInfoChipId()
        if (chipId != null) {
            val target = EspTarget.fromChipId(chipId)
            val idHex = "chip_id=$chipId"
            if (target != null) {
                proto.configureForTarget(target)
                appendLog("GET_SECURITY_INFO $idHex -> ${target.displayName}")
                return ChipDetection(target, idHex)
            }
            appendLog("GET_SECURITY_INFO returned unrecognized $idHex; falling back to CHIP_DETECT_MAGIC_REG.")
        }
        val magic = proto.readRegister(EspRomProtocol.CHIP_DETECT_MAGIC_REG)
        val magicHex = "0x" + magic.toString(16).uppercase().padStart(8, '0')
        val target = EspTarget.fromMagic(magic)
        proto.configureForTarget(target)
        appendLog("CHIP_DETECT_MAGIC_REG = $magicHex -> ${target?.displayName ?: "Unknown ESP32 chip"}")
        return ChipDetection(target, magicHex)
    }

    fun setFlashOptions(baud: Int, mode: String, freq: String, reboot: Boolean) {
        _state.value = _state.value.copy(
            flashBaud = baud,
            flashMode = mode,
            flashFreq = freq,
            rebootAfterFlash = reboot
        )
    }

    fun applyImportedBuild(imported: ImportedBuildFolder) {
        offsetsManuallyEdited = false
        val cfg = imported.config
        _state.value = _state.value.copy(
            segments = imported.segments,
            importedFolderName = imported.folderName,
            expectedChipId = cfg.chip,
            flashSizeBytes = cfg.flashSizeBytes,
            flashSizeLabel = cfg.flashSizeLabel,
            flashMode = cfg.flashMode?.uppercase() ?: _state.value.flashMode,
            flashFreq = cfg.flashFreq ?: _state.value.flashFreq,
            statusError = null,
            statusSuccess = "Imported ${imported.segments.size} segment(s) from ${imported.folderName}" +
                (cfg.chip?.let { " • chip=$it" } ?: "") +
                (cfg.flashSizeLabel?.let { " • flash=$it" } ?: "")
        )
        appendLog(
            "Imported build folder '${imported.folderName}': ${imported.segments.size} file(s)" +
                (cfg.chip?.let { ", chip=$it" } ?: "") +
                (cfg.flashSizeLabel?.let { ", flash_size=$it" } ?: "")
        )
    }

    fun reportImportError(message: String) {
        appendLog("ERROR: $message")
        _state.value = _state.value.copy(statusError = message, statusSuccess = null)
    }

    fun clearImportedBuildMetadata() {
        _state.value = _state.value.copy(
            importedFolderName = null,
            expectedChipId = null,
            flashSizeBytes = null,
            flashSizeLabel = null
        )
    }

    fun clearConsole() {
        _state.value = _state.value.copy(consoleLines = emptyList(), statusError = null, statusSuccess = null)
    }

    suspend fun probeChip(
        device: AttachedUsbDevice,
        resetAfterProbe: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (!usbSerialManager.usbManager.hasPermission(device.rawDevice)) {
            usbSerialManager.requestPermission(device)
            appendLog("Requesting Android USB permission for ${device.chipLabel}...")
            return@withContext
        }
        if (!usbSerialManager.usbMutex.tryLock()) {
            val msg = "USB port is busy with another operation. Please wait."
            appendLog("ERROR: $msg")
            _state.value = _state.value.copy(statusError = msg)
            return@withContext
        }
        usbSerialManager.setExclusiveFlashActive(true)
        lastProbeAtMs = System.currentTimeMillis()
        usbSerialManager.releaseForFlashingLocked()
        _state.value = _state.value.copy(isBusy = true, progress = 0f, statusError = null, statusSuccess = null)
        appendLog("Opening ${device.chipLabel} (${device.vidPidHex}) at 115200 baud...")
        val driver = UsbSerialDriver(usbSerialManager.usbManager, device.rawDevice, device.driverType)
        try {
            driver.open(115200)
            if (driver.isEspUsbSerialJtag) {
                appendLog("Mode: Espressif native USB-Serial/JTAG (0x303A:0x1001).")
            }
            val proto = EspRomProtocol(driver, log = { appendLog(it) })
            appendLog("Sending ROM SYNC (checks manual BOOT mode first, then USBJTAG/DTR reset)...")
            if (!proto.sync()) {
                throw IllegalStateException("No ROM SYNC response. Hold BOOT, tap RESET, then retry.")
            }
            appendLog("Connected to Espressif ROM bootloader.")
            val detection = detectChip(proto)
            val target = detection.target
            val magicHex = detection.idSummary
            val label = target?.displayName ?: "Unknown ESP32 chip"

            var flashIdHex: String? = null
            var detectedFlashMb: Int? = null
            runCatching {
                proto.spiAttach()
                val flashId = proto.readSpiFlashId(target)
                flashIdHex = "0x" + flashId.toString(16).uppercase().padStart(6, '0')
                detectedFlashMb = EspRomProtocol.decodeFlashSizeMbFromJedecId(flashId)
                if (detectedFlashMb != null) {
                    appendLog("SPI Flash ID = $flashIdHex -> ${detectedFlashMb} MB")
                    onFlashSizeDetected?.invoke(detectedFlashMb!!)
                } else {
                    appendLog("SPI Flash ID = $flashIdHex (size unrecognized)")
                }
            }.onFailure { err ->
                appendLog("Flash ID detection skipped: ${err.message}")
            }

            if (resetAfterProbe) {
                runCatching {
                    proto.flashEnd(reboot = true)
                    driver.pulseReset()
                    appendLog("Probe complete; returning board to running firmware.")
                }
            }

            val flashSuffix = detectedFlashMb?.let { " • ${it} MB flash" } ?: ""
            _state.value = _state.value.copy(
                detectedTarget = target,
                detectedMagicHex = magicHex,
                detectedFlashSizeMb = detectedFlashMb ?: _state.value.detectedFlashSizeMb,
                detectedFlashIdHex = flashIdHex ?: _state.value.detectedFlashIdHex,
                statusSuccess = "Detected $label ($magicHex)$flashSuffix"
            )
        } catch (e: Exception) {
            appendLog("ERROR: ${e.message}")
            _state.value = _state.value.copy(statusError = e.message ?: "Probe failed")
        } finally {
            driver.close()
            usbSerialManager.setExclusiveFlashActive(false)
            usbSerialManager.usbMutex.unlock()
            _state.value = _state.value.copy(isBusy = false)
        }
    }

    suspend fun flashSelectedSegments(
        resolver: ContentResolver,
        device: AttachedUsbDevice,
        expectedProjectTarget: EspTarget? = null,
        onPhaseChanged: ((phase: String, segmentLabel: String?, progress: Float) -> Unit)? = null,
        isCancelRequested: () -> Boolean = { false }
    ): Boolean = withContext(Dispatchers.IO) {
        val ready = _state.value.segments.filter { it.uri != null && it.parsedOffset != null }
        if (ready.isEmpty()) {
            _state.value = _state.value.copy(statusError = "Select at least one .bin firmware file with a valid hex offset.")
            return@withContext false
        }
        if (!usbSerialManager.usbManager.hasPermission(device.rawDevice)) {
            usbSerialManager.requestPermission(device)
            appendLog("Requesting USB permission before flashing...")
            return@withContext false
        }

        if (!usbSerialManager.usbMutex.tryLock()) {
            val msg = "USB port is busy with another flash or probe operation. Please wait."
            appendLog("ERROR: $msg")
            _state.value = _state.value.copy(statusError = msg)
            return@withContext false
        }
        usbSerialManager.setExclusiveFlashActive(true)
        usbSerialManager.releaseForFlashingLocked()
        _state.value = _state.value.copy(
            isBusy = true,
            progress = 0.02f,
            statusError = null,
            statusSuccess = null
        )

        val driver = UsbSerialDriver(usbSerialManager.usbManager, device.rawDevice, device.driverType)
        try {
            val loaded = ready.map { seg ->
                val uri = seg.uri!!
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Failed to read ${seg.fileName ?: seg.label}")
                val offset = seg.parsedOffset!!
                Triple(seg, offset, bytes)
            }
            FlashLayout.problem(
                loaded.map { FlashLayout.Region(it.first.label, it.second, it.third.size.toLong()) },
                _state.value.detectedFlashSizeMb?.let { it * 1024L * 1024L }
            )?.let { error(it) }
            val totalBytes = loaded.sumOf { it.third.size.toLong() }.coerceAtLeast(1L)
            var bytesSent = 0L

            appendLog("Opening ${device.chipLabel} @ 115200 baud...")
            driver.open(115200)
            if (driver.isEspUsbSerialJtag) {
                appendLog("Mode: Espressif native USB-Serial/JTAG (0x303A:0x1001).")
            }
            val proto = EspRomProtocol(driver, log = { appendLog(it) })
            appendLog("Syncing with ESP32 ROM bootloader...")
            if (!proto.sync()) {
                throw IllegalStateException("SYNC failed. Hold BOOT, tap EN/RESET, then retry.")
            }

            onPhaseChanged?.invoke("probing", null, 0.02f)
            val detection = detectChip(proto)
            val detected = detection.target
            appendLog("Detected target: ${detected?.displayName ?: detection.idSummary}")
            _state.value = _state.value.copy(
                detectedTarget = detected,
                detectedMagicHex = detection.idSummary
            )

            if (expectedProjectTarget != null && detected != expectedProjectTarget) {
                throw IllegalStateException(
                    "Chip mismatch: project targets '${expectedProjectTarget.displayName}', " +
                        "but connected device is ${detected?.displayName ?: "unknown (${detection.idSummary})"}. Flashing blocked."
                )
            }

            val expectedChip = _state.value.expectedChipId?.trim()?.takeIf { it.isNotEmpty() }
            if (expectedChip != null && !FlasherArgsParser.matchesChip(expectedChip, detected)) {
                throw IllegalStateException(
                    "Chip mismatch: flasher_args.json expects '$expectedChip', " +
                        "but connected device is ${detected?.displayName ?: "unknown (${detection.idSummary})"}. Flashing blocked."
                )
            }
            if (expectedChip != null && detected != null) {
                appendLog("Chip verified: '$expectedChip' matches connected ${detected.displayName}.")
            }

            appendLog("Attaching SPI flash...")
            proto.spiAttach()

            var detectedFlashMb: Int? = null
            var detectedFlashIdHex: String? = null
            runCatching {
                val flashId = proto.readSpiFlashId(detected)
                detectedFlashIdHex = "0x" + flashId.toString(16).uppercase().padStart(6, '0')
                detectedFlashMb = EspRomProtocol.decodeFlashSizeMbFromJedecId(flashId)
                if (detectedFlashMb != null) {
                    appendLog("Detected SPI flash: $detectedFlashIdHex (${detectedFlashMb} MB)")
                    onFlashSizeDetected?.invoke(detectedFlashMb!!)
                } else {
                    appendLog("SPI flash ID $detectedFlashIdHex (size unrecognized)")
                }
            }.onFailure { err ->
                appendLog("Flash ID detection skipped: ${err.message}")
            }

            if (detectedFlashMb != null || detectedFlashIdHex != null) {
                _state.value = _state.value.copy(
                    detectedFlashSizeMb = detectedFlashMb ?: _state.value.detectedFlashSizeMb,
                    detectedFlashIdHex = detectedFlashIdHex ?: _state.value.detectedFlashIdHex
                )
            }

            val detectedFlashBytes = detectedFlashMb?.times(1024 * 1024)
            val configuredFlashBytes = _state.value.flashSizeBytes
            if (configuredFlashBytes != null && detectedFlashBytes != null && configuredFlashBytes > detectedFlashBytes) {
                val cfgLabel = FlasherArgsParser.formatFlashSizeLabel(configuredFlashBytes)
                throw IllegalStateException(
                    "Build targets $cfgLabel flash, but connected chip only has ${detectedFlashMb} MB. Flashing blocked."
                )
            }

            val effectiveFlashBytes = configuredFlashBytes ?: detectedFlashBytes ?: (4 * 1024 * 1024)
            val effectiveFlashLabel = FlasherArgsParser.formatFlashSizeLabel(effectiveFlashBytes)
            val flashSizeSource = when {
                configuredFlashBytes != null -> "flasher_args.json"
                detectedFlashBytes != null -> "detected SPI ID"
                else -> "default"
            }

            // Block any segment whose offset + length exceeds available flash
            loaded.forEach { (seg, offset, rawBytes) ->
                val endOffset = offset + rawBytes.size.toLong()
                if (endOffset > effectiveFlashBytes.toLong()) {
                    throw IllegalStateException(
                        "Segment '${seg.label}' (0x${offset.toString(16)} + ${rawBytes.size} B) exceeds " +
                            "$effectiveFlashLabel flash boundary. Flashing blocked."
                    )
                }
            }

            appendLog("Setting SPI flash params ($effectiveFlashLabel, $flashSizeSource)...")
            proto.spiSetParams(totalSizeBytes = effectiveFlashBytes)

            val targetBaud = _state.value.flashBaud
            if (driver.isEspUsbSerialJtag) {
                appendLog("Native USB-Serial/JTAG active (skipping UART baud switch).")
            } else if (targetBaud != 115200) {
                appendLog("Switching baud rate to $targetBaud...")
                proto.changeBaudRate(targetBaud, 115200)
            }

            val blockSize = EspRomProtocol.FLASH_WRITE_SIZE
            loaded.forEach { (seg, offset, rawBytes) ->
                if (isCancelRequested()) {
                    throw java.util.concurrent.CancellationException("Flashing cancelled by user.")
                }
                val numBlocks = (rawBytes.size + blockSize - 1) / blockSize
                appendLog("Flashing ${seg.label} (${rawBytes.size} bytes, $numBlocks blocks) @ 0x${offset.toString(16)}...")
                onPhaseChanged?.invoke("flashing", seg.label, (bytesSent.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                proto.flashBegin(rawBytes.size, numBlocks, blockSize, offset)

                for (seq in 0 until numBlocks) {
                    if (isCancelRequested()) {
                        throw java.util.concurrent.CancellationException("Flashing cancelled by user.")
                    }
                    val start = seq * blockSize
                    val end = minOf(start + blockSize, rawBytes.size)
                    val block = ByteArray(blockSize) { 0xFF.toByte() }
                    System.arraycopy(rawBytes, start, block, 0, end - start)
                    proto.flashBlock(block, seq)
                    bytesSent += (end - start)
                    val frac = (bytesSent.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                    _state.value = _state.value.copy(progress = frac)
                    onPhaseChanged?.invoke("flashing", seg.label, frac)
                }

                val expectedMd5 = EspRomProtocol.computeLocalMd5Hex(rawBytes)
                appendLog("Verifying ${seg.label} MD5 @ 0x${offset.toString(16)} (${rawBytes.size} bytes)...")
                onPhaseChanged?.invoke("verifying", seg.label, (bytesSent.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                val actualMd5 = proto.spiFlashMd5(offset, rawBytes.size)
                if (!actualMd5.equals(expectedMd5, ignoreCase = true)) {
                    throw IOException(
                        "MD5 mismatch for ${seg.label} @ 0x${offset.toString(16)}: " +
                            "expected $expectedMd5, chip returned $actualMd5"
                    )
                }
                appendLog("OK: ${seg.label} written & MD5 verified ($actualMd5).")
            }

            val reboot = _state.value.rebootAfterFlash
            proto.flashEnd(reboot = reboot)
            if (reboot) {
                driver.pulseReset()
                appendLog("Hard resetting via RTS pin...")
            }
            _state.value = _state.value.copy(
                progress = 1f,
                statusSuccess = "Flashed & MD5-verified ${loaded.size} segment(s) (${totalBytes} bytes) successfully."
            )
            appendLog("Flash complete.")
            onFlashSucceeded?.invoke(reboot)
            true
        } catch (e: java.util.concurrent.CancellationException) {
            val msg = "Flashing cancelled. The firmware may be incomplete; flash again before using the board."
            appendLog(msg)
            _state.value = _state.value.copy(statusError = msg)
            false
        } catch (e: Exception) {
            appendLog("ERROR: ${e.message}")
            // A timeout is only the symptom when the cable or board is gone.
            // Android drops the device from the list shortly after the transfer fails, so keep looking.
            var unplugged = false
            for (attempt in 0..20) {
                unplugged = !usbSerialManager.usbManager.deviceList.containsKey(device.rawDevice.deviceName)
                if (unplugged || attempt == 20) break
                kotlinx.coroutines.delay(100)
            }
            val message = if (unplugged) {
                disconnectedMessage()
            } else {
                e.message ?: "Flashing failed."
            }
            if (unplugged) appendLog(message)
            _state.value = _state.value.copy(statusError = message)
            false
        } finally {
            driver.close()
            usbSerialManager.setExclusiveFlashActive(false)
            usbSerialManager.usbMutex.unlock()
            _state.value = _state.value.copy(isBusy = false)
        }
    }

    private fun appendLog(line: String) {
        _state.value = _state.value.copy(consoleLines = (_state.value.consoleLines + line).takeLast(200))
    }
}
