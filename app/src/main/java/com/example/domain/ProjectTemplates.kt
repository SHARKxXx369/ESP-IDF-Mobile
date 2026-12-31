package com.example.domain

enum class ProjectTemplateType(
    val title: String,
    val subtitle: String,
    val defaultName: String
) {
    BLINK(
        title = "GPIO Blink",
        subtitle = "FreeRTOS LED blink loop using driver/gpio.h",
        defaultName = "esp_blink"
    ),
    WIFI_STA(
        title = "Wi-Fi Station",
        subtitle = "esp_wifi + esp_event STA connect with NVS flash",
        defaultName = "wifi_station"
    ),
    BLE_GATT(
        title = "BLE GATT Server",
        subtitle = "NimBLE peripheral advertising & characteristic",
        defaultName = "ble_sensor_node"
    ),
    FREERTOS_TASKS(
        title = "FreeRTOS Queue",
        subtitle = "Producer-consumer tasks with xQueueSend/Receive",
        defaultName = "rtos_pipeline"
    ),
    MINIMAL(
        title = "Minimal Component",
        subtitle = "Clean app_main skeleton with custom partition table",
        defaultName = "idf_app"
    )
}

object ProjectTemplates {

    fun generateFiles(
        projectName: String,
        target: EspTarget,
        template: ProjectTemplateType
    ): Map<String, String> {
        val safeName = sanitizeProjectName(projectName)
        val ledGpio = when (target) {
            EspTarget.ESP32_S3 -> 48
            EspTarget.ESP32_C3 -> 8
            EspTarget.ESP32_C6 -> 8
            EspTarget.ESP32_H2 -> 8
            EspTarget.ESP32_S2 -> 18
            EspTarget.ESP32 -> 2
        }

        val rootCmake = """
            |cmake_minimum_required(VERSION 3.16)
            |
            |include(${'$'}ENV{IDF_PATH}/tools/cmake/project.cmake)
            |project($safeName)
        """.trimMargin() + "\n"

        val mainCmake = when (template) {
            ProjectTemplateType.WIFI_STA -> """
                |idf_component_register(
                |    SRCS "main.c"
                |    INCLUDE_DIRS "."
                |    REQUIRES esp_wifi esp_event esp_netif nvs_flash log
                |)
            """.trimMargin() + "\n"

            ProjectTemplateType.BLE_GATT -> """
                |idf_component_register(
                |    SRCS "main.c"
                |    INCLUDE_DIRS "."
                |    REQUIRES bt nvs_flash log
                |)
            """.trimMargin() + "\n"

            else -> """
                |idf_component_register(
                |    SRCS "main.c"
                |    INCLUDE_DIRS "."
                |    REQUIRES driver freertos esp_system log
                |)
            """.trimMargin() + "\n"
        }

        val mainC = when (template) {
            ProjectTemplateType.BLINK -> blinkMainC(safeName, ledGpio)
            ProjectTemplateType.WIFI_STA -> wifiMainC(safeName)
            ProjectTemplateType.BLE_GATT -> bleMainC(safeName)
            ProjectTemplateType.FREERTOS_TASKS -> rtosMainC(safeName)
            ProjectTemplateType.MINIMAL -> minimalMainC(safeName, target)
        }

        val sdkConfig = buildSdkConfig(target, template)
        val partitionsCsv = PartitionTable.defaultCsv(target.defaultFlashMb)

        val readme = """
            |# $safeName
            |
            |Generated with IDF Studio for **${target.displayName}** (${target.arch}).
            |
            |## Build & Flash
            |```bash
            |idf.py set-target ${target.id}
            |idf.py build
            |idf.py -p /dev/ttyUSB0 flash monitor
            |```
        """.trimMargin() + "\n"

        return linkedMapOf(
            "CMakeLists.txt" to rootCmake,
            "main/CMakeLists.txt" to mainCmake,
            "main/main.c" to mainC,
            "sdkconfig" to sdkConfig,
            "partitions.csv" to partitionsCsv,
            "README.md" to readme
        )
    }

    fun sanitizeProjectName(raw: String): String {
        val cleaned = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
        return if (cleaned.isBlank()) "idf_project" else cleaned
    }

    private fun blinkMainC(name: String, ledGpio: Int): String = """
        |#include <stdio.h>
        |#include "freertos/FreeRTOS.h"
        |#include "freertos/task.h"
        |#include "driver/gpio.h"
        |#include "esp_log.h"
        |
        |#define BLINK_GPIO $ledGpio
        |
        |static const char *TAG = "$name";
        |static uint8_t s_led_state = 0;
        |
        |static void configure_led(void)
        |{
        |    ESP_LOGI(TAG, "Configuring GPIO %d as output", BLINK_GPIO);
        |    gpio_reset_pin(BLINK_GPIO);
        |    gpio_set_direction(BLINK_GPIO, GPIO_MODE_OUTPUT);
        |}
        |
        |void app_main(void)
        |{
        |    configure_led();
        |    while (1) {
        |        ESP_LOGI(TAG, "LED state: %s", s_led_state ? "ON" : "OFF");
        |        gpio_set_level(BLINK_GPIO, s_led_state);
        |        s_led_state = !s_led_state;
        |        vTaskDelay(pdMS_TO_TICKS(1000));
        |    }
        |}
    """.trimMargin() + "\n"

    private fun wifiMainC(name: String): String = """
        |#include <string.h>
        |#include "freertos/FreeRTOS.h"
        |#include "freertos/event_groups.h"
        |#include "esp_wifi.h"
        |#include "esp_event.h"
        |#include "esp_log.h"
        |#include "nvs_flash.h"
        |
        |#define WIFI_SSID      "YOUR_SSID"
        |#define WIFI_PASSWORD  "YOUR_PASSWORD"
        |#define MAX_RETRY      5
        |
        |static const char *TAG = "$name";
        |static int s_retry_num = 0;
        |
        |static void wifi_event_handler(void *arg, esp_event_base_t base,
        |                               int32_t event_id, void *event_data)
        |{
        |    if (base == WIFI_EVENT && event_id == WIFI_EVENT_STA_START) {
        |        esp_wifi_connect();
        |    } else if (base == WIFI_EVENT && event_id == WIFI_EVENT_STA_DISCONNECTED) {
        |        if (s_retry_num < MAX_RETRY) {
        |            esp_wifi_connect();
        |            s_retry_num++;
        |            ESP_LOGW(TAG, "Retrying AP connection (%d/%d)", s_retry_num, MAX_RETRY);
        |        } else {
        |            ESP_LOGE(TAG, "Failed to connect to SSID %s", WIFI_SSID);
        |        }
        |    } else if (base == IP_EVENT && event_id == IP_EVENT_STA_GOT_IP) {
        |        ip_event_got_ip_t *event = (ip_event_got_ip_t *)event_data;
        |        ESP_LOGI(TAG, "Connected! IP: " IPSTR, IP2STR(&event->ip_info.ip));
        |        s_retry_num = 0;
        |    }
        |}
        |
        |void app_main(void)
        |{
        |    esp_err_t ret = nvs_flash_init();
        |    if (ret == ESP_ERR_NVS_NO_FREE_PAGES || ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        |        ESP_ERROR_CHECK(nvs_flash_erase());
        |        ret = nvs_flash_init();
        |    }
        |    ESP_ERROR_CHECK(ret);
        |
        |    ESP_ERROR_CHECK(esp_netif_init());
        |    ESP_ERROR_CHECK(esp_event_loop_create_default());
        |    esp_netif_create_default_wifi_sta();
        |
        |    wifi_init_config_t cfg = WIFI_INIT_CONFIG_DEFAULT();
        |    ESP_ERROR_CHECK(esp_wifi_init(&cfg));
        |    ESP_ERROR_CHECK(esp_event_handler_register(WIFI_EVENT, ESP_EVENT_ANY_ID, &wifi_event_handler, NULL));
        |    ESP_ERROR_CHECK(esp_event_handler_register(IP_EVENT, IP_EVENT_STA_GOT_IP, &wifi_event_handler, NULL));
        |
        |    wifi_config_t wifi_cfg = {
        |        .sta = {
        |            .ssid = WIFI_SSID,
        |            .password = WIFI_PASSWORD,
        |        },
        |    };
        |    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
        |    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &wifi_cfg));
        |    ESP_ERROR_CHECK(esp_wifi_start());
        |}
    """.trimMargin() + "\n"

    private fun bleMainC(name: String): String = """
        |#include "esp_log.h"
        |#include "nvs_flash.h"
        |#include "nimble/nimble_port.h"
        |#include "nimble/nimble_port_freertos.h"
        |#include "host/ble_hs.h"
        |#include "services/gap/ble_svc_gap.h"
        |
        |static const char *TAG = "$name";
        |
        |static void start_advertising(void)
        |{
        |    struct ble_gap_adv_params adv_params = {0};
        |    adv_params.conn_mode = BLE_GAP_CONN_MODE_UND;
        |    adv_params.disc_mode = BLE_GAP_DISC_MODE_GEN;
        |    ble_gap_adv_start(BLE_OWN_ADDR_PUBLIC, NULL, BLE_HS_FOREVER, &adv_params, NULL, NULL);
        |    ESP_LOGI(TAG, "NimBLE advertising started");
        |}
        |
        |static void on_sync(void)
        |{
        |    start_advertising();
        |}
        |
        |static void host_task(void *param)
        |{
        |    nimble_port_run();
        |    nimble_port_freertos_deinit();
        |}
        |
        |void app_main(void)
        |{
        |    ESP_ERROR_CHECK(nvs_flash_init());
        |    ESP_ERROR_CHECK(nimble_port_init());
        |    ble_svc_gap_device_name_set("$name");
        |    ble_hs_cfg.sync_cb = on_sync;
        |    nimble_port_freertos_init(host_task);
        |}
    """.trimMargin() + "\n"

    private fun rtosMainC(name: String): String = """
        |#include "freertos/FreeRTOS.h"
        |#include "freertos/task.h"
        |#include "freertos/queue.h"
        |#include "esp_log.h"
        |
        |static const char *TAG = "$name";
        |static QueueHandle_t s_queue = NULL;
        |
        |typedef struct {
        |    uint32_t sample_id;
        |    int32_t value_mv;
        |} sensor_msg_t;
        |
        |static void producer_task(void *arg)
        |{
        |    uint32_t count = 0;
        |    while (1) {
        |        sensor_msg_t msg = { .sample_id = ++count, .value_mv = 1650 + (count % 40) };
        |        if (xQueueSend(s_queue, &msg, pdMS_TO_TICKS(100)) != pdPASS) {
        |            ESP_LOGW(TAG, "Queue full, dropped #%lu", (unsigned long)msg.sample_id);
        |        }
        |        vTaskDelay(pdMS_TO_TICKS(500));
        |    }
        |}
        |
        |static void consumer_task(void *arg)
        |{
        |    sensor_msg_t rx;
        |    while (1) {
        |        if (xQueueReceive(s_queue, &rx, portMAX_DELAY) == pdPASS) {
        |            ESP_LOGI(TAG, "Sample #%lu -> %ld mV", (unsigned long)rx.sample_id, (long)rx.value_mv);
        |        }
        |    }
        |}
        |
        |void app_main(void)
        |{
        |    s_queue = xQueueCreate(8, sizeof(sensor_msg_t));
        |    configASSERT(s_queue != NULL);
        |    xTaskCreate(producer_task, "producer", 3072, NULL, 5, NULL);
        |    xTaskCreate(consumer_task, "consumer", 3072, NULL, 4, NULL);
        |}
    """.trimMargin() + "\n"

    private fun minimalMainC(name: String, target: EspTarget): String = """
        |#include <stdio.h>
        |#include "esp_chip_info.h"
        |#include "esp_log.h"
        |#include "esp_system.h"
        |
        |static const char *TAG = "$name";
        |
        |void app_main(void)
        |{
        |    esp_chip_info_t info;
        |    esp_chip_info(&info);
        |    ESP_LOGI(TAG, "Target: ${target.displayName} | Cores: %d | Rev: %d",
        |             info.cores, info.revision);
        |    ESP_LOGI(TAG, "Free heap: %lu bytes", (unsigned long)esp_get_free_heap_size());
        |}
    """.trimMargin() + "\n"

    private fun buildSdkConfig(target: EspTarget, template: ProjectTemplateType): String {
        val btEnabled = template == ProjectTemplateType.BLE_GATT
        val wifiEnabled = template == ProjectTemplateType.WIFI_STA
        val flashSizeKey = "${target.defaultFlashMb}MB"
        return """
            |#
            |# ESP-IDF sdkconfig generated by IDF Studio
            |#
            |CONFIG_IDF_TARGET="${target.id}"
            |CONFIG_IDF_TARGET_ARCH_XTENSA=${if (target.arch.startsWith("Xtensa")) "y" else "n"}
            |CONFIG_IDF_CMAKE=y
            |
            |# Serial flasher config
            |CONFIG_ESPTOOLPY_FLASHMODE="dio"
            |CONFIG_ESPTOOLPY_FLASHFREQ="80m"
            |CONFIG_ESPTOOLPY_FLASHSIZE="$flashSizeKey"
            |CONFIG_ESPTOOLPY_MONITOR_BAUD=115200
            |
            |# Partition Table
            |CONFIG_PARTITION_TABLE_CUSTOM=y
            |CONFIG_PARTITION_TABLE_CUSTOM_FILENAME="partitions.csv"
            |CONFIG_PARTITION_TABLE_OFFSET=0x8000
            |
            |# FreeRTOS
            |CONFIG_FREERTOS_HZ=100
            |CONFIG_FREERTOS_USE_TRACE_FACILITY=y
            |CONFIG_ESP_MAIN_TASK_STACK_SIZE=3584
            |
            |# Log output
            |CONFIG_LOG_DEFAULT_LEVEL=3
            |CONFIG_LOG_COLORS=y
            |CONFIG_LOG_TIMESTAMP_SOURCE_RTOS=y
            |${if (target.hasNativeUsb) "CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG=y" else "# CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG is not set"}
            |
            |# Wi-Fi
            |${if (wifiEnabled) "CONFIG_ESP_WIFI_ENABLED=y" else "# CONFIG_ESP_WIFI_ENABLED is not set"}
            |CONFIG_ESP_WIFI_STATIC_RX_BUFFER_NUM=10
            |CONFIG_ESP_WIFI_DYNAMIC_TX_BUFFER_NUM=32
            |${if (wifiEnabled) "CONFIG_ESP_WIFI_AMPDU_TX_ENABLED=y" else "# CONFIG_ESP_WIFI_AMPDU_TX_ENABLED is not set"}
            |
            |# Bluetooth / NimBLE
            |${if (btEnabled) "CONFIG_BT_ENABLED=y" else "# CONFIG_BT_ENABLED is not set"}
            |${if (btEnabled) "CONFIG_BT_NIMBLE_ENABLED=y" else "# CONFIG_BT_NIMBLE_ENABLED is not set"}
            |# CONFIG_BT_BLUEDROID_ENABLED is not set
            |
            |# Power Management
            |# CONFIG_PM_ENABLE is not set
            |CONFIG_ESP_TASK_WDT_EN=y
            |CONFIG_ESP_TASK_WDT_TIMEOUT_S=5
        """.trimMargin() + "\n"
    }
}
