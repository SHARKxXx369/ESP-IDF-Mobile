package com.example.domain

import java.net.HttpURLConnection
import java.net.URL

/** Asks the release page whether a newer APK exists. Nothing about the device is sent. */
object UpdateCheck {
    private const val RELEASE = "https://github.com/SHARKxXx369/Motor-IDF/releases/download/fase1"
    const val APK_URL = "$RELEASE/esp-idf-mobile.apk"
    private const val VERSION_URL = "$RELEASE/version.json"

    data class Version(val code: Int, val name: String)

    fun parse(json: String): Version? {
        val code = Regex(""""versionCode"\s*:\s*(\d{1,9})""").find(json)?.groupValues?.get(1)?.toIntOrNull()
        val name = Regex(""""versionName"\s*:\s*"([0-9A-Za-z.\-]{1,20})"""").find(json)?.groupValues?.get(1)
        return if (code == null || name == null) null else Version(code, name)
    }

    /** Blocking. Null when the answer cannot be read. */
    fun latest(): Version? = runCatching {
        val connection = URL(VERSION_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 6000
        connection.readTimeout = 6000
        try {
            if (connection.responseCode != 200) return null
            connection.inputStream.use { input ->
                val buffer = ByteArray(2048)
                var size = 0
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                parse(String(buffer, 0, size))
            }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
