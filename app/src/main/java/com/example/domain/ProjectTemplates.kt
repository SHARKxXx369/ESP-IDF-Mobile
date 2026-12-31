package com.example.domain

enum class ProjectTemplateType(
    val title: String,
    val subtitle: String,
    val defaultName: String
) {
    BLINK(
        title = "LED Blink",
        subtitle = "WS2812 RGB (led_strip) or GPIO LED blink loop",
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

    fun templatesFor(target: EspTarget): List<ProjectTemplateType> =
        ProjectTemplateType.entries.filter { template ->
            if (template == ProjectTemplateType.BLE_GATT) target.hasBluetooth else true
        }

    fun generateFiles(
        projectName: String,
        target: EspTarget,
        template: ProjectTemplateType,
        flashSizeMb: Int = target.defaultFlashMb,
        ledGpio: Int = BoardProfile.defaultFor(target).ledGpio,
        ledType: LedType = BoardProfile.defaultFor(target).ledType
    ): Map<String, String> {
        val safeName = sanitizeProjectName(projectName)

        val rootCmake = """
            |cmake_minimum_required(VERSION 3.16)
            |
            |include(${'$'}ENV{IDF_PATH}/tools/cmake/project.cmake)
            |# Compile only the components that main declares in REQUIRES (much faster on a phone)
            |idf_build_set_property(MINIMAL_BUILD ON)
            |project($safeName)
        """.trimMargin() + "\n"

        val useLedStrip = template == ProjectTemplateType.BLINK && ledType == LedType.WS2812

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

            ProjectTemplateType.BLINK -> if (useLedStrip) {
                """
                    |idf_component_register(
                    |    SRCS "main.c"
                    |    INCLUDE_DIRS "."
                    |    REQUIRES freertos esp_system log
                    |)
                """.trimMargin() + "\n"
            } else {
                """
                    |idf_component_register(
                    |    SRCS "main.c"
                    |    INCLUDE_DIRS "."
                    |    REQUIRES esp_driver_gpio freertos esp_system log
                    |)
                """.trimMargin() + "\n"
            }

            else -> """
                |idf_component_register(
                |    SRCS "main.c"
                |    INCLUDE_DIRS "."
                |    REQUIRES freertos esp_system log
                |)
            """.trimMargin() + "\n"
        }

        val mainC = when (template) {
            ProjectTemplateType.BLINK -> if (useLedStrip) {
                blinkLedStripMainC(safeName, ledGpio)
            } else {
                blinkMainC(safeName, ledGpio)
            }
            ProjectTemplateType.WIFI_STA -> wifiMainC(safeName)
            ProjectTemplateType.BLE_GATT -> bleMainC(safeName)
            ProjectTemplateType.FREERTOS_TASKS -> rtosMainC(safeName)
            ProjectTemplateType.MINIMAL -> minimalMainC(safeName, target)
        }

        val sdkConfigDefaults = buildSdkConfigDefaults(target, template, flashSizeMb)
        val partitionsCsv = PartitionTable.defaultCsv(flashSizeMb)

        val readme = """
            |# $safeName
            |
            |Generated with IDF Studio for **${target.displayName}** (${target.arch}, ${flashSizeMb} MB flash).
            |
            |## Build & Flash
            |```bash
            |idf.py set-target ${target.id}
            |idf.py build
            |idf.py flash monitor
            |```
        """.trimMargin() + "\n"

        val files = linkedMapOf(
            "CMakeLists.txt" to rootCmake,
            "main/CMakeLists.txt" to mainCmake,
            "main/main.c" to mainC,
            "sdkconfig.defaults" to sdkConfigDefaults,
            "partitions.csv" to partitionsCsv,
            "README.md" to readme
        )
        if (useLedStrip) {
            files["main/idf_component.yml"] = """
                |dependencies:
                |  espressif/led_strip: "^3.1.1"
                |  idf: ">=5.2"
            """.trimMargin() + "\n"
        }
        return files
    }

    fun sanitizeProjectName(raw: String): String {
        val cleaned = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
        return if (cleaned.isBlank()) "idf_project" else cleaned
    }

    private fun blinkLedStripMainC(name: String, ledGpio: Int): String = """
        |#include <stdio.h>
        |#include "freertos/FreeRTOS.h"
        |#include "freertos/task.h"
        |#include "esp_log.h"
        |#include "led_strip.h"
        |
        |#define BLINK_GPIO $ledGpio
        |
        |static const char *TAG = "$name";
        |static uint8_t s_led_state = 0;
        |static led_strip_handle_t s_led_strip = NULL;
        |
        |static void configure_led(void)
        |{
        |    ESP_LOGI(TAG, "Configuring WS2812 addressable LED on GPIO %d", BLINK_GPIO);
        |    led_strip_config_t strip_config = {
        |        .strip_gpio_num = BLINK_GPIO,
        |        .max_leds = 1,
        |    };
        |    led_strip_rmt_config_t rmt_config = {
        |        .resolution_hz = 10 * 1000 * 1000, // 10 MHz
        |        .flags.with_dma = false,
        |    };
        |    ESP_ERROR_CHECK(led_strip_new_rmt_device(&strip_config, &rmt_config, &s_led_strip));
        |    led_strip_clear(s_led_strip);
        |}
        |
        |void app_main(void)
        |{
        |    configure_led();
        |    while (1) {
        |        if (s_led_state) {
        |            led_strip_set_pixel(s_led_strip, 0, 16, 40, 24);
        |            led_strip_refresh(s_led_strip);
        |            ESP_LOGI(TAG, "LED state: ON");
        |        } else {
        |            led_strip_clear(s_led_strip);
        |            ESP_LOGI(TAG, "LED state: OFF");
        |        }
        |        s_led_state = !s_led_state;
        |        vTaskDelay(pdMS_TO_TICKS(1000));
        |    }
        |}
    """.trimMargin() + "\n"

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
        |#include <string.h>
        |#include "esp_log.h"
        |#include "nvs_flash.h"
        |#include "nimble/nimble_port.h"
        |#include "nimble/nimble_port_freertos.h"
        |#include "host/ble_hs.h"
        |#include "host/ble_uuid.h"
        |#include "services/gap/ble_svc_gap.h"
        |#include "services/gatt/ble_svc_gatt.h"
        |
        |#define DEVICE_NAME "$name"
        |#define GATT_SVC_ENV_UUID       0x181A
        |#define GATT_CHR_STATUS_UUID    0x2A56
        |
        |static const char *TAG = "$name";
        |static uint8_t s_status_value = 0x01;
        |static uint8_t s_own_addr_type;
        |
        |static int gatt_status_access_cb(uint16_t conn_handle, uint16_t attr_handle,
        |                                 struct ble_gatt_access_ctxt *ctxt, void *arg)
        |{
        |    if (ctxt->op == BLE_GATT_ACCESS_OP_READ_CHR) {
        |        int rc = os_mbuf_append(ctxt->om, &s_status_value, sizeof(s_status_value));
        |        return rc == 0 ? 0 : BLE_ATT_ERR_INSUFFICIENT_RES;
        |    }
        |    return BLE_ATT_ERR_UNLIKELY;
        |}
        |
        |static const struct ble_gatt_svc_def gatt_svr_svcs[] = {
        |    {
        |        .type = BLE_GATT_SVC_TYPE_PRIMARY,
        |        .uuid = BLE_UUID16_DECLARE(GATT_SVC_ENV_UUID),
        |        .characteristics = (struct ble_gatt_chr_def[]) {
        |            {
        |                .uuid = BLE_UUID16_DECLARE(GATT_CHR_STATUS_UUID),
        |                .access_cb = gatt_status_access_cb,
        |                .flags = BLE_GATT_CHR_F_READ | BLE_GATT_CHR_F_NOTIFY,
        |            },
        |            { 0 }
        |        },
        |    },
        |    { 0 }
        |};
        |
        |static void start_advertising(void);
        |
        |static int gap_event_cb(struct ble_gap_event *event, void *arg)
        |{
        |    switch (event->type) {
        |    case BLE_GAP_EVENT_CONNECT:
        |        ESP_LOGI(TAG, "GAP connect status=%d", event->connect.status);
        |        if (event->connect.status != 0) {
        |            start_advertising();
        |        }
        |        return 0;
        |    case BLE_GAP_EVENT_DISCONNECT:
        |        ESP_LOGI(TAG, "GAP disconnect reason=%d; restarting advertising", event->disconnect.reason);
        |        start_advertising();
        |        return 0;
        |    case BLE_GAP_EVENT_ADV_COMPLETE:
        |        start_advertising();
        |        return 0;
        |    default:
        |        return 0;
        |    }
        |}
        |
        |static void start_advertising(void)
        |{
        |    struct ble_hs_adv_fields fields = {0};
        |    fields.flags = BLE_HS_ADV_F_DISC_GEN | BLE_HS_ADV_F_BREDR_UNSUP;
        |    fields.tx_pwr_lvl_is_present = 1;
        |    fields.tx_pwr_lvl = BLE_HS_ADV_TX_PWR_LVL_AUTO;
        |
        |    const char *dev_name = ble_svc_gap_device_name();
        |    fields.name = (uint8_t *)dev_name;
        |    fields.name_len = strlen(dev_name);
        |    fields.name_is_complete = 1;
        |
        |    int rc = ble_gap_adv_set_fields(&fields);
        |    if (rc != 0) {
        |        ESP_LOGE(TAG, "Failed to set adv fields (rc=%d)", rc);
        |        return;
        |    }
        |
        |    struct ble_gap_adv_params adv_params = {0};
        |    adv_params.conn_mode = BLE_GAP_CONN_MODE_UND;
        |    adv_params.disc_mode = BLE_GAP_DISC_MODE_GEN;
        |    rc = ble_gap_adv_start(s_own_addr_type, NULL, BLE_HS_FOREVER, &adv_params, gap_event_cb, NULL);
        |    if (rc != 0) {
        |        ESP_LOGE(TAG, "Failed to start advertising (rc=%d)", rc);
        |        return;
        |    }
        |    ESP_LOGI(TAG, "NimBLE advertising started as '%s'", dev_name);
        |}
        |
        |static void on_sync(void)
        |{
        |    int rc = ble_hs_id_infer_auto(0, &s_own_addr_type);
        |    if (rc != 0) {
        |        ESP_LOGE(TAG, "Failed to infer address type (rc=%d)", rc);
        |        return;
        |    }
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
        |    esp_err_t ret = nvs_flash_init();
        |    if (ret == ESP_ERR_NVS_NO_FREE_PAGES || ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        |        ESP_ERROR_CHECK(nvs_flash_erase());
        |        ret = nvs_flash_init();
        |    }
        |    ESP_ERROR_CHECK(ret);
        |
        |    ESP_ERROR_CHECK(nimble_port_init());
        |    ble_svc_gap_init();
        |    ble_svc_gatt_init();
        |    ESP_ERROR_CHECK(ble_gatts_count_cfg(gatt_svr_svcs));
        |    ESP_ERROR_CHECK(ble_gatts_add_svcs(gatt_svr_svcs));
        |    ESP_ERROR_CHECK(ble_svc_gap_device_name_set(DEVICE_NAME));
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

    private fun buildSdkConfigDefaults(
        target: EspTarget,
        template: ProjectTemplateType,
        flashSizeMb: Int
    ): String {
        val btEnabled = template == ProjectTemplateType.BLE_GATT && target.hasBluetooth
        val wifiEnabled = template == ProjectTemplateType.WIFI_STA
        val flashSizeBlock = SdkConfigParser.formatChoiceGroup(
            SdkConfigParser.flashSizeChoiceKeys,
            "CONFIG_ESPTOOLPY_FLASHSIZE_${flashSizeMb}MB"
        )
        val flashModeBlock = SdkConfigParser.formatChoiceGroup(
            SdkConfigParser.flashModeChoiceKeys,
            "CONFIG_ESPTOOLPY_FLASHMODE_DIO"
        )
        val logLevelBlock = SdkConfigParser.formatChoiceGroup(
            SdkConfigParser.logLevelChoiceKeys,
            "CONFIG_LOG_DEFAULT_LEVEL_INFO"
        )
        return """
            |#
            |# ESP-IDF sdkconfig.defaults generated by IDF Studio
            |#
            |CONFIG_IDF_TARGET="${target.id}"
            |
            |# Serial flasher config (Kconfig choice symbols)
            |$flashModeBlock
            |$flashSizeBlock
            |
            |# Partition Table (custom single-factory table)
            |CONFIG_PARTITION_TABLE_CUSTOM=y
            |CONFIG_PARTITION_TABLE_CUSTOM_FILENAME="partitions.csv"
            |CONFIG_PARTITION_TABLE_OFFSET=0x8000
            |
            |# FreeRTOS
            |CONFIG_FREERTOS_HZ=100
            |CONFIG_ESP_MAIN_TASK_STACK_SIZE=3584
            |
            |# Log output (Kconfig choice symbols)
            |$logLevelBlock
            |CONFIG_LOG_COLORS=y
            |CONFIG_LOG_TIMESTAMP_SOURCE_RTOS=y
            |${if (target.hasNativeUsb) "CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG=y" else "# CONFIG_ESP_CONSOLE_USB_SERIAL_JTAG is not set"}
            |
            |# Wi-Fi
            |${if (wifiEnabled) "CONFIG_ESP_WIFI_ENABLED=y" else "# CONFIG_ESP_WIFI_ENABLED is not set"}
            |
            |# Bluetooth / NimBLE
            |${if (btEnabled) "CONFIG_BT_ENABLED=y" else "# CONFIG_BT_ENABLED is not set"}
            |${if (btEnabled) "CONFIG_BT_NIMBLE_ENABLED=y" else "# CONFIG_BT_NIMBLE_ENABLED is not set"}
            |
            |# Watchdog
            |CONFIG_ESP_TASK_WDT_EN=y
            |CONFIG_ESP_TASK_WDT_TIMEOUT_S=5
        """.trimMargin() + "\n"
    }
}
