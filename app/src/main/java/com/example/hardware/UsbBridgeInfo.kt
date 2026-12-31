package com.example.hardware

import android.hardware.usb.UsbDevice

enum class UsbDriverType(val displayName: String) {
    CDC_ACM("ESP Native USB / CDC-ACM"),
    CP210X("Silicon Labs CP210x"),
    CH34X("WCH CH340 / CH343 / CH9102"),
    FTDI("FTDI FT232 / FT2232"),
    PL2303("Prolific PL2303"),
    UNKNOWN("Generic USB")
}

data class UsbBridgeEntry(
    val vendorId: Int,
    val productId: Int,
    val chipName: String,
    val driverType: UsbDriverType,
    val notes: String
)

data class AttachedUsbDevice(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val chipLabel: String,
    val driverType: UsbDriverType,
    val hasPermission: Boolean,
    val rawDevice: UsbDevice
) {
    val vidPidHex: String
        get() = "%04X:%04X".format(vendorId, productId)

    val isNativeUsb: Boolean
        get() = driverType == UsbDriverType.CDC_ACM ||
            (vendorId == UsbBridgeDatabase.VID_ESPRESSIF &&
                (productId == 0x1001 || productId == 0x0002 || productId == 0x0009))
}

object UsbBridgeDatabase {
    const val VID_ESPRESSIF = 0x303A
    const val VID_SILABS = 0x10C4
    const val VID_WCH = 0x1A86
    const val VID_FTDI = 0x0403
    const val VID_PROLIFIC = 0x067B

    val knownBridges = listOf(
        UsbBridgeEntry(VID_ESPRESSIF, 0x1001, "ESP32-S3/C3/C6/H2 USB-Serial/JTAG", UsbDriverType.CDC_ACM, "Direct native USB; no external bridge needed"),
        UsbBridgeEntry(VID_ESPRESSIF, 0x0002, "ESP32-S2 USB CDC", UsbDriverType.CDC_ACM, "Native USB-OTG CDC console"),
        UsbBridgeEntry(VID_SILABS, 0xEA60, "CP2102 / CP2102N / CP2104", UsbDriverType.CP210X, "Classic DevKitC & NodeMCU bridge (up to 921600)"),
        UsbBridgeEntry(VID_SILABS, 0xEA70, "CP2105 Dual UART", UsbDriverType.CP210X, "Dual-port ESP dev boards"),
        UsbBridgeEntry(VID_WCH, 0x7523, "CH340G / CH340C / CH341", UsbDriverType.CH34X, "Common budget ESP32 boards"),
        UsbBridgeEntry(VID_WCH, 0x55D3, "CH343 / CH9102F", UsbDriverType.CH34X, "High-speed WCH bridge on newer DevKits"),
        UsbBridgeEntry(VID_WCH, 0x55D4, "CH9102X / CH343P", UsbDriverType.CH34X, "Modern high-baud UART bridge"),
        UsbBridgeEntry(VID_FTDI, 0x6001, "FT232R", UsbDriverType.FTDI, "Standard FTDI USB-UART adapter"),
        UsbBridgeEntry(VID_FTDI, 0x6010, "FT2232H (ESP-Prog)", UsbDriverType.FTDI, "Official ESP-Prog UART + JTAG"),
        UsbBridgeEntry(VID_FTDI, 0x6015, "FT231X", UsbDriverType.FTDI, "Compact FTDI bridge"),
        UsbBridgeEntry(VID_PROLIFIC, 0x2303, "PL2303", UsbDriverType.PL2303, "Legacy serial cable")
    )

    fun classify(device: UsbDevice): Pair<String, UsbDriverType> {
        val exact = knownBridges.firstOrNull {
            it.vendorId == device.vendorId && it.productId == device.productId
        }
        if (exact != null) return exact.chipName to exact.driverType

        return when (device.vendorId) {
            VID_ESPRESSIF -> "Espressif USB Device (${device.productName ?: "PID 0x%04X".format(device.productId)})" to UsbDriverType.CDC_ACM
            VID_SILABS -> "Silicon Labs CP210x" to UsbDriverType.CP210X
            VID_WCH -> "WCH CH34x / CH9102" to UsbDriverType.CH34X
            VID_FTDI -> "FTDI USB-UART" to UsbDriverType.FTDI
            VID_PROLIFIC -> "Prolific PL2303" to UsbDriverType.PL2303
            else -> {
                val hasCdc = (0 until device.interfaceCount).any {
                    device.getInterface(it).interfaceClass == android.hardware.usb.UsbConstants.USB_CLASS_CDC_DATA ||
                        device.getInterface(it).interfaceClass == android.hardware.usb.UsbConstants.USB_CLASS_COMM
                }
                if (hasCdc) {
                    (device.productName ?: "USB CDC-ACM Serial") to UsbDriverType.CDC_ACM
                } else {
                    (device.productName ?: "USB Device") to UsbDriverType.UNKNOWN
                }
            }
        }
    }

    fun isLikelyEspSerial(device: UsbDevice): Boolean {
        val (_, type) = classify(device)
        return type != UsbDriverType.UNKNOWN
    }
}
