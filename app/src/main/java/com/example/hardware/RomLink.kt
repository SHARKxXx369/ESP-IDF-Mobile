package com.example.hardware

/** What the ROM protocol needs from a serial port. Tests replace the USB driver with a virtual chip (QEMU). */
interface RomLink {
    fun read(buffer: ByteArray, timeoutMs: Int): Int
    fun write(data: ByteArray, timeoutMs: Int = 1000): Int
    fun setBaudRate(baudRate: Int)
    fun enterBootloader()
}
