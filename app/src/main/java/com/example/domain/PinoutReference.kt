package com.example.domain

enum class PinCaution { SAFE, STRAPPING, USB, FLASH_RESERVED, INPUT_ONLY }

data class GpioPinSpec(
    val gpio: Int,
    val primaryRole: String,
    val peripherals: String,
    val caution: PinCaution,
    val note: String = ""
)

object PinoutReference {

    fun pinsFor(target: EspTarget): List<GpioPinSpec> = when (target) {
        EspTarget.ESP32 -> esp32Pins
        EspTarget.ESP32_S3 -> esp32S3Pins
        EspTarget.ESP32_C3 -> esp32C3Pins
        EspTarget.ESP32_C6 -> esp32C6Pins
        EspTarget.ESP32_S2 -> esp32S3Pins
        EspTarget.ESP32_H2 -> esp32C6Pins
    }

    private val esp32Pins = listOf(
        GpioPinSpec(0, "BOOT / Strapping", "ADC2_CH1, Touch1, CLK_OUT1", PinCaution.STRAPPING, "Low at reset enters ROM download mode"),
        GpioPinSpec(1, "UART0 TX", "U0TXD", PinCaution.STRAPPING, "Outputs ROM boot log at 115200"),
        GpioPinSpec(2, "Onboard LED / Strapping", "ADC2_CH2, Touch2", PinCaution.STRAPPING, "Must be floating/LOW for flashing"),
        GpioPinSpec(3, "UART0 RX", "U0RXD", PinCaution.STRAPPING, "HIGH at boot"),
        GpioPinSpec(4, "General I/O", "ADC2_CH0, Touch0", PinCaution.SAFE),
        GpioPinSpec(5, "VSPI CS / Strapping", "VSPICS0, SDIO", PinCaution.STRAPPING, "Outputs PWM signal at boot"),
        GpioPinSpec(6, "SPI Flash CLK", "Flash SCK", PinCaution.FLASH_RESERVED, "Do not use"),
        GpioPinSpec(12, "Strapping (VDD_SDIO)", "MTDI, HSPI MISO, Touch5", PinCaution.STRAPPING, "HIGH sets flash voltage to 1.8V!"),
        GpioPinSpec(15, "Strapping (Boot Log)", "MTDO, HSPI CS, Touch3", PinCaution.STRAPPING, "LOW silences ROM boot log"),
        GpioPinSpec(16, "UART2 RX", "U2RXD", PinCaution.SAFE, "Avoid on WROVER PSRAM modules"),
        GpioPinSpec(17, "UART2 TX", "U2TXD", PinCaution.SAFE, "Avoid on WROVER PSRAM modules"),
        GpioPinSpec(18, "VSPI SCK", "VSPICLK", PinCaution.SAFE),
        GpioPinSpec(19, "VSPI MISO", "VSPIQ", PinCaution.SAFE),
        GpioPinSpec(21, "I2C SDA (default)", "SDA", PinCaution.SAFE),
        GpioPinSpec(22, "I2C SCL (default)", "SCL", PinCaution.SAFE),
        GpioPinSpec(23, "VSPI MOSI", "VSPID", PinCaution.SAFE),
        GpioPinSpec(25, "DAC1 / ADC2", "DAC_1, ADC2_CH8", PinCaution.SAFE),
        GpioPinSpec(26, "DAC2 / ADC2", "DAC_2, ADC2_CH9", PinCaution.SAFE),
        GpioPinSpec(32, "ADC1 / XTAL", "ADC1_CH4, Touch9", PinCaution.SAFE),
        GpioPinSpec(33, "ADC1 / XTAL", "ADC1_CH5, Touch8", PinCaution.SAFE),
        GpioPinSpec(34, "Input Only", "ADC1_CH6", PinCaution.INPUT_ONLY, "No internal pull-up/pull-down"),
        GpioPinSpec(35, "Input Only", "ADC1_CH7", PinCaution.INPUT_ONLY, "No internal pull-up/pull-down"),
        GpioPinSpec(36, "Input Only (VP)", "SENSOR_VP, ADC1_CH0", PinCaution.INPUT_ONLY, "No internal pull-up/pull-down"),
        GpioPinSpec(39, "Input Only (VN)", "SENSOR_VN, ADC1_CH3", PinCaution.INPUT_ONLY, "No internal pull-up/pull-down")
    )

    private val esp32S3Pins = listOf(
        GpioPinSpec(0, "BOOT / Strapping", "RTC_GPIO0", PinCaution.STRAPPING, "LOW at reset enters download mode"),
        GpioPinSpec(1, "ADC1 / Touch", "ADC1_CH0, TOUCH1", PinCaution.SAFE),
        GpioPinSpec(2, "ADC1 / Touch", "ADC1_CH1, TOUCH2", PinCaution.SAFE),
        GpioPinSpec(3, "Strapping (JTAG)", "ADC1_CH2, TOUCH3", PinCaution.STRAPPING, "Controls JTAG source if eFuse unset"),
        GpioPinSpec(4, "General I/O", "ADC1_CH3, TOUCH4", PinCaution.SAFE),
        GpioPinSpec(8, "I2C SDA (common)", "ADC1_CH7, TOUCH8", PinCaution.SAFE),
        GpioPinSpec(9, "I2C SCL (common)", "ADC1_CH8, TOUCH9", PinCaution.SAFE),
        GpioPinSpec(10, "FSPI CS", "FSPICS0, ADC1_CH9", PinCaution.SAFE),
        GpioPinSpec(11, "FSPI MOSI", "FSPID, ADC2_CH0", PinCaution.SAFE),
        GpioPinSpec(12, "FSPI SCK", "FSPICLK, ADC2_CH1", PinCaution.SAFE),
        GpioPinSpec(13, "FSPI MISO", "FSPIQ, ADC2_CH2", PinCaution.SAFE),
        GpioPinSpec(19, "USB D-", "USB_D-", PinCaution.USB, "Native USB-Serial/JTAG & OTG"),
        GpioPinSpec(20, "USB D+", "USB_D+", PinCaution.USB, "Native USB-Serial/JTAG & OTG"),
        GpioPinSpec(35, "Octal Flash/PSRAM", "SPIIO6", PinCaution.FLASH_RESERVED, "Reserved on Octal PSRAM modules"),
        GpioPinSpec(43, "UART0 TX", "U0TXD", PinCaution.STRAPPING, "Default console TX"),
        GpioPinSpec(44, "UART0 RX", "U0RXD", PinCaution.STRAPPING, "Default console RX"),
        GpioPinSpec(45, "Strapping (VDD_SPI)", "RTC", PinCaution.STRAPPING, "HIGH selects 1.8V flash voltage"),
        GpioPinSpec(46, "Strapping (ROM Log)", "Input-only strap", PinCaution.STRAPPING, "LOW disables ROM boot output"),
        GpioPinSpec(48, "RGB LED (S3 SuperMini / DevKitC)", "WS2812 Data", PinCaution.SAFE, "Onboard addressable RGB LED (uses RMT/led_strip)")
    )

    private val esp32C3Pins = listOf(
        GpioPinSpec(0, "ADC1 / XTAL", "ADC1_CH0", PinCaution.SAFE),
        GpioPinSpec(1, "ADC1 / XTAL", "ADC1_CH1", PinCaution.SAFE),
        GpioPinSpec(2, "Strapping / ADC1", "ADC1_CH2, FSPIQ", PinCaution.STRAPPING, "Must be HIGH for SPI boot"),
        GpioPinSpec(3, "ADC1", "ADC1_CH3", PinCaution.SAFE),
        GpioPinSpec(4, "ADC1 / JTAG", "MTMS, FSPIHD", PinCaution.SAFE),
        GpioPinSpec(5, "ADC2 / JTAG", "MTDI, FSPIWP", PinCaution.SAFE),
        GpioPinSpec(6, "FSPI CLK", "MTCK, FSPICLK", PinCaution.SAFE),
        GpioPinSpec(7, "FSPI MOSI", "MTDO, FSPID", PinCaution.SAFE),
        GpioPinSpec(8, "Strapping / LED", "Boot mode strap", PinCaution.STRAPPING, "HIGH required during download mode"),
        GpioPinSpec(9, "BOOT / Strapping", "Button input", PinCaution.STRAPPING, "LOW at reset enters download mode"),
        GpioPinSpec(10, "FSPI CS", "FSPICS0", PinCaution.SAFE),
        GpioPinSpec(18, "USB D-", "USB_D-", PinCaution.USB, "Built-in USB Serial/JTAG"),
        GpioPinSpec(19, "USB D+", "USB_D+", PinCaution.USB, "Built-in USB Serial/JTAG"),
        GpioPinSpec(20, "UART0 RX", "U0RXD", PinCaution.STRAPPING, "Console RX"),
        GpioPinSpec(21, "UART0 TX", "U0TXD", PinCaution.STRAPPING, "Console TX")
    )

    private val esp32C6Pins = listOf(
        GpioPinSpec(0, "ADC1 / LP GPIO", "LP_GPIO0, XTAL_32K_P", PinCaution.SAFE),
        GpioPinSpec(1, "ADC1 / LP GPIO", "LP_GPIO1, XTAL_32K_N", PinCaution.SAFE),
        GpioPinSpec(2, "ADC1 / LP GPIO", "LP_GPIO2", PinCaution.SAFE),
        GpioPinSpec(4, "Strapping / JTAG", "MTMS, LP_GPIO4", PinCaution.STRAPPING, "JTAG selection strap"),
        GpioPinSpec(5, "Strapping / JTAG", "MTDI, LP_GPIO5", PinCaution.STRAPPING, "JTAG selection strap"),
        GpioPinSpec(6, "ADC1 / SPI", "MTCK, FSPICLK", PinCaution.SAFE),
        GpioPinSpec(7, "LP I2C SCL", "MTDO, LP_I2C_SCL", PinCaution.SAFE),
        GpioPinSpec(8, "Strapping / RGB LED", "Boot mode strap", PinCaution.STRAPPING, "HIGH needed for download boot"),
        GpioPinSpec(9, "BOOT / Strapping", "Download button", PinCaution.STRAPPING, "LOW enters USB/UART download mode"),
        GpioPinSpec(12, "USB D-", "USB_D-", PinCaution.USB, "Native USB Serial/JTAG"),
        GpioPinSpec(13, "USB D+", "USB_D+", PinCaution.USB, "Native USB Serial/JTAG"),
        GpioPinSpec(15, "Strapping", "Boot strap", PinCaution.STRAPPING, "Low-level ROM strap"),
        GpioPinSpec(16, "UART0 TX", "U0TXD", PinCaution.STRAPPING, "Console TX"),
        GpioPinSpec(17, "UART0 RX", "U0RXD", PinCaution.STRAPPING, "Console RX")
    )
}
