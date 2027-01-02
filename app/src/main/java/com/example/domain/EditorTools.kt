package com.example.domain

/** Text operations of the code editor: search, go to line, indentation and completion. */
object EditorTools {
    private const val INDENT = "    "
    private const val MAX_MATCHES = 2000

    data class Edit(val text: String, val cursor: Int)

    /** Replace [start, end) of the old text with [insert]. */
    data class Change(val start: Int, val end: Int, val insert: String)

    /** The single smallest replacement that turns [old] into [new], or null when they are equal. */
    fun change(old: String, new: String): Change? {
        if (old == new) return null
        val limit = minOf(old.length, new.length)
        var start = 0
        while (start < limit && old[start] == new[start]) start++
        var tail = 0
        while (tail < limit - start && old[old.length - 1 - tail] == new[new.length - 1 - tail]) tail++
        // Never cut an emoji or a CRLF in half.
        while (start > 0 && (old[start - 1].isHighSurrogate() || old[start - 1] == '\r')) start--
        while (tail > 0 && (old[old.length - tail].isLowSurrogate() ||
                (old[old.length - tail] == '\n' &&
                    (old.getOrNull(old.length - tail - 1) == '\r' || new.getOrNull(new.length - tail - 1) == '\r')))
        ) tail--
        return Change(start, old.length - tail, new.substring(start, new.length - tail))
    }

    /** Where the next letter of the word being typed, or erased, would be. */
    data class TypingPoint(val at: Int, val erasing: Boolean)

    /**
     * True when [change] goes on with the word being typed or erased at [point], so that one undo
     * takes back the word and not each letter. Typing and erasing are separate steps.
     */
    fun continuesTyping(point: TypingPoint?, change: Change, removed: String): Boolean {
        val next = typingPoint(change, removed) ?: return false
        if (point == null || point.erasing != next.erasing) return false
        return point.at == if (next.erasing) change.end else change.start
    }

    /** The point after [change], or null if it ends the group (a space, a paste, a new line). */
    fun typingPoint(change: Change, removed: String): TypingPoint? = when {
        removed.isEmpty() && change.insert.length == 1 && isWordChar(change.insert[0]) ->
            TypingPoint(change.start + 1, erasing = false)
        change.insert.isEmpty() && removed.length == 1 && isWordChar(removed[0]) ->
            TypingPoint(change.start, erasing = true)
        else -> null
    }

    fun findMatches(text: String, query: String): List<IntRange> {
        if (query.isEmpty()) return emptyList()
        val found = ArrayList<IntRange>()
        var from = 0
        while (found.size < MAX_MATCHES) {
            val at = text.indexOf(query, from, ignoreCase = true)
            if (at < 0) break
            found.add(at until at + query.length)
            from = at + query.length
        }
        return found
    }

    /** ":42" asks for line 42. */
    fun gotoLine(query: String): Int? =
        query.takeIf { it.startsWith(":") }?.drop(1)?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    fun lineStart(text: String, line: Int): Int {
        var offset = 0
        repeat(line - 1) {
            val next = text.indexOf('\n', offset)
            if (next < 0) return offset
            offset = next + 1
        }
        return offset
    }

    fun replaceRange(text: String, range: IntRange, replacement: String): Edit =
        Edit(text.replaceRange(range, replacement), range.first + replacement.length)

    fun replaceAll(text: String, query: String, replacement: String): String =
        if (query.isEmpty()) text else text.replace(query, replacement, ignoreCase = true)

    /**
     * Indentation for the single character just typed, or null to leave the text as it is.
     * [new] is [old] plus that character, with the cursor right after it.
     */
    fun autoIndent(old: String, new: String, cursor: Int): Edit? {
        if (new.length != old.length + 1 || cursor !in 1..new.length) return null
        val at = cursor - 1
        if (!new.regionMatches(0, old, 0, at) || !new.regionMatches(cursor, old, at, old.length - at)) return null
        val lineStart = new.lastIndexOf('\n', at - 1) + 1
        val before = new.substring(lineStart.coerceAtMost(at), at)
        return when (new[at]) {
            '\n' -> {
                val indent = before.takeWhile { it == ' ' || it == '\t' }
                val opens = before.trimEnd().endsWith("{")
                val inner = if (opens) indent + INDENT else indent
                val closes = opens && cursor < new.length && new[cursor] == '}'
                val inserted = if (closes) "$inner\n$indent" else inner
                if (inserted.isEmpty()) null
                else Edit(new.substring(0, cursor) + inserted + new.substring(cursor), cursor + inner.length)
            }
            '}' -> {
                if (before.isNotBlank() || !before.endsWith(INDENT)) null
                else Edit(new.removeRange(at - INDENT.length, at), cursor - INDENT.length)
            }
            else -> null
        }
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    fun wordBefore(text: String, cursor: Int): String {
        var start = cursor.coerceIn(0, text.length)
        while (start > 0 && isWordChar(text[start - 1])) start--
        return text.substring(start, cursor.coerceIn(0, text.length))
    }

    /** Names of this file first, then the ESP-IDF list. Starts at three typed characters. */
    fun completions(text: String, cursor: Int, cmake: Boolean, limit: Int = 8): List<String> {
        if (cursor < text.length && isWordChar(text[cursor])) return emptyList()
        val prefix = wordBefore(text, cursor)
        if (prefix.length < 3 || prefix.first().isDigit()) return emptyList()
        val start = cursor - prefix.length
        val local = WORD.findAll(text).filter { it.range.first != start }.map { it.value }
        return (local + (if (cmake) CMAKE else ESP_IDF).asSequence())
            .filter { it.length > prefix.length && it.startsWith(prefix, ignoreCase = true) }
            .distinct()
            .take(limit)
            .toList()
    }

    fun complete(text: String, cursor: Int, word: String): Edit {
        val start = cursor - wordBefore(text, cursor).length
        return Edit(text.substring(0, start) + word + text.substring(cursor), start + word.length)
    }

    private val WORD = Regex("[A-Za-z_][A-Za-z0-9_]{2,}")

    private val CMAKE = """
        idf_component_register SRCS INCLUDE_DIRS PRIV_INCLUDE_DIRS REQUIRES PRIV_REQUIRES EMBED_FILES
        EMBED_TXTFILES cmake_minimum_required project include idf_build_set_property
    """.trim().split(Regex("\\s+"))

    private val ESP_IDF = """
        app_main include define uint8_t uint16_t uint32_t int32_t int64_t size_t
        ESP_LOGI ESP_LOGW ESP_LOGE ESP_LOGD ESP_ERROR_CHECK ESP_OK ESP_FAIL esp_err_t esp_err_to_name
        esp_restart esp_chip_info esp_timer_get_time esp_timer_create esp_timer_start_once
        esp_timer_start_periodic esp_timer_stop
        vTaskDelay vTaskDelayUntil vTaskDelete pdMS_TO_TICKS portMAX_DELAY portTICK_PERIOD_MS
        xTaskCreate xTaskCreatePinnedToCore xTaskGetTickCount xQueueCreate xQueueSend xQueueReceive
        xQueueSendFromISR xSemaphoreCreateMutex xSemaphoreCreateBinary xSemaphoreTake xSemaphoreGive
        gpio_config gpio_config_t gpio_reset_pin gpio_set_direction gpio_set_level gpio_get_level
        gpio_set_pull_mode gpio_install_isr_service gpio_isr_handler_add GPIO_NUM_NC GPIO_MODE_OUTPUT
        GPIO_MODE_INPUT GPIO_PULLUP_ONLY
        ledc_timer_config ledc_channel_config ledc_timer_config_t ledc_channel_config_t ledc_set_duty
        ledc_update_duty
        uart_driver_install uart_param_config uart_set_pin uart_write_bytes uart_read_bytes uart_config_t
        adc_oneshot_new_unit adc_oneshot_config_channel adc_oneshot_read
        i2c_new_master_bus i2c_master_bus_add_device i2c_master_transmit i2c_master_receive
        i2c_master_transmit_receive i2c_master_bus_config_t i2c_device_config_t
        spi_bus_initialize spi_bus_add_device spi_device_transmit
        nvs_flash_init nvs_flash_erase nvs_open nvs_commit nvs_close
        esp_netif_init esp_netif_create_default_wifi_sta esp_event_loop_create_default
        esp_event_handler_instance_register esp_wifi_init esp_wifi_set_mode esp_wifi_set_config
        esp_wifi_start esp_wifi_connect WIFI_INIT_CONFIG_DEFAULT
        httpd_start httpd_register_uri_handler httpd_resp_send HTTPD_DEFAULT_CONFIG
        esp_http_client_init esp_http_client_perform esp_http_client_cleanup
        heap_caps_malloc esp_get_free_heap_size
    """.trim().split(Regex("\\s+"))
}
