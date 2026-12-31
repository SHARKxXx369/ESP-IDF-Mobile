package com.example.domain

data class CodeSnippet(
    val label: String,
    val code: String
)

object EspSnippets {
    val cSnippets = listOf(
        CodeSnippet("ESP_LOGI", "ESP_LOGI(TAG, \"Value: %d\", 0);"),
        CodeSnippet("ESP_ERROR_CHECK", "ESP_ERROR_CHECK(err);"),
        CodeSnippet("xTaskCreate", "xTaskCreate(worker_task, \"worker\", 4096, NULL, 5, NULL);"),
        CodeSnippet("vTaskDelay", "vTaskDelay(pdMS_TO_TICKS(1000));"),
        CodeSnippet(
            "gpio_config",
            """gpio_config_t io_conf = {
    .pin_bit_mask = (1ULL << GPIO_NUM_4),
    .mode = GPIO_MODE_OUTPUT,
    .pull_up_en = GPIO_PULLUP_DISABLE,
    .pull_down_en = GPIO_PULLDOWN_DISABLE,
    .intr_type = GPIO_INTR_DISABLE
};
gpio_config(&io_conf);"""
        ),
        CodeSnippet(
            "nvs_init",
            """esp_err_t ret = nvs_flash_init();
if (ret == ESP_ERR_NVS_NO_FREE_PAGES || ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
    ESP_ERROR_CHECK(nvs_flash_erase());
    ret = nvs_flash_init();
}
ESP_ERROR_CHECK(ret);"""
        ),
        CodeSnippet("heap_info", "ESP_LOGI(TAG, \"Free heap: %lu B\", (unsigned long)esp_get_free_heap_size());")
    )

    val cmakeSnippets = listOf(
        CodeSnippet("REQUIRES", "REQUIRES driver freertos log nvs_flash"),
        CodeSnippet("PRIV_REQUIRES", "PRIV_REQUIRES esp_timer esp_http_client"),
        CodeSnippet("idf_component", "idf_component_register(\n    SRCS \"main.c\"\n    INCLUDE_DIRS \".\"\n)")
    )
}
