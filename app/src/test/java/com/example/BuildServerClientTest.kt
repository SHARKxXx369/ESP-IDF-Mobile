package com.example

import com.example.data.BuildServerClient
import com.example.data.BuildServerException
import com.example.domain.BacktraceParser
import com.example.domain.BuildArtifactExtractor
import com.example.domain.ProjectZipManager
import com.example.hardware.UsbSerialManager
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BuildServerClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var client: BuildServerClient
    private val validToken = "tok_test_secret_123"

    private val seenOriginHeader = AtomicBoolean(false)
    private val sawChunkedEncoding = AtomicBoolean(false)
    private val lastContentLength = AtomicInteger(-1)
    private val cancelCalled = AtomicBoolean(false)

    @Before
    fun setUp() {
        seenOriginHeader.set(false)
        sawChunkedEncoding.set(false)
        lastContentLength.set(-1)
        cancelCalled.set(false)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/health") { ex ->
            recordHeaders(ex)
            val auth = ex.requestHeaders.getFirst("Authorization")
            when {
                auth.isNullOrBlank() -> sendJson(
                    ex, 200,
                    """{"service":"idf-build-server","server_version":"1.0","paired":false}"""
                )
                auth == "Bearer $validToken" -> sendJson(
                    ex, 200,
                    """{"service":"idf-build-server","server_version":"1.0","paired":true,"idf_version":"6.1.1","targets":["esp32s3"],"busy":false,"current_job":null,"jobs":4}"""
                )
                else -> sendJson(ex, 401, """{"error":"Token invalido o ausente"}""")
            }
        }
        server.createContext("/pair") { ex ->
            recordHeaders(ex)
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            when {
                body.contains("\"123456\"") -> sendJson(ex, 200, """{"token":"$validToken"}""")
                body.contains("\"000000\"") -> sendJson(ex, 403, """{"error":"Codigo incorrecto. Intentos restantes: 4"}""")
                body.contains("\"999999\"") -> sendJson(ex, 410, """{"error":"Codigo vencido."}""")
                else -> sendJson(ex, 400, """{"error":"Solicitud invalida"}""")
            }
        }
        server.createContext("/build") { ex ->
            recordHeaders(ex)
            val path = ex.requestURI.path
            val query = ex.requestURI.rawQuery.orEmpty()
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer $validToken") {
                sendJson(ex, 401, """{"error":"Token invalido o ausente"}""")
                return@createContext
            }

            if (ex.requestMethod == "POST" && path == "/build") {
                val zipLen = ex.requestBody.readBytes().size
                assertTrue("ZIP payload should not be empty", zipLen > 0)
                val jobId = when {
                    query.contains("project=fail_proj") -> "job_fail"
                    query.contains("project=cancel_proj") -> "job_cancel"
                    query.contains("project=restart_proj") -> "job_missing"
                    else -> "job_ok"
                }
                sendJson(ex, 202, """{"job_id":"$jobId"}""")
                return@createContext
            }

            if (path == "/build/job_missing") {
                sendJson(ex, 404, """{"error":"Trabajo no encontrado"}""")
                return@createContext
            }

            if (path == "/build/job_ok" && ex.requestMethod == "GET") {
                val offset = Regex("offset=(\\d+)").find(query)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val fullLogBytes = "Compilando acción ñandú 🚀\n[2/2] Linking blink.elf\n".toByteArray(Charsets.UTF_8)
                val splitAt = "Compilando acción ñandú 🚀\n".toByteArray(Charsets.UTF_8).size
                if (offset == 0) {
                    val chunk = fullLogBytes.copyOfRange(0, splitAt).toString(Charsets.UTF_8)
                    sendJson(
                        ex, 200,
                        """{"status":"running","cancelled":false,"log":${quoteJson(chunk)},"next_offset":$splitAt,"log_complete":false,"progress":{"done":1,"total":2},"errors":[],"warnings":[],"size":null,"hint":null,"elapsed_s":1.2}"""
                    )
                } else {
                    val chunk = fullLogBytes.copyOfRange(offset, fullLogBytes.size).toString(Charsets.UTF_8)
                    sendJson(
                        ex, 200,
                        """{"status":"success","cancelled":false,"log":${quoteJson(chunk)},"next_offset":${fullLogBytes.size},"log_complete":true,"progress":{"done":2,"total":2},"errors":[],"warnings":[{"file":"main/main.c","line":12,"column":5,"severity":"warning","message":"unused variable 'x'"}],"size":{"app_bytes":250000,"partition_bytes":1048576},"hint":null,"elapsed_s":3.4}"""
                    )
                }
                return@createContext
            }

            if (path == "/build/job_fail" && ex.requestMethod == "GET") {
                sendJson(
                    ex, 200,
                    """{"status":"failed","cancelled":false,"log":"main/main.c:42:9: error: expected ';' before '}'\n","next_offset":45,"log_complete":true,"progress":{"done":1,"total":2},"errors":[{"file":"main/main.c","line":42,"column":9,"severity":"error","message":"expected ';' before '}'"}],"warnings":[],"size":null,"hint":"Revisa la linea 42 en main/main.c","elapsed_s":2.1}"""
                )
                return@createContext
            }

            if (path == "/build/job_cancel/cancel" && ex.requestMethod == "POST") {
                cancelCalled.set(true)
                sendJson(ex, 200, """{"status":"running","cancelled":true}""")
                return@createContext
            }

            if (path == "/build/job_cancel" && ex.requestMethod == "GET") {
                sendJson(
                    ex, 200,
                    """{"status":"failed","cancelled":true,"log":"Compilacion cancelada.\n","next_offset":23,"log_complete":true,"progress":null,"errors":[],"warnings":[],"size":null,"hint":null,"elapsed_s":1.5}"""
                )
                return@createContext
            }

            if (path == "/build/job_ok/artifacts" && ex.requestMethod == "GET") {
                val zip = buildArtifactsZip(
                    mapOf(
                        "flasher_args.json" to """
                            {
                              "flash_settings": {"flash_mode": "dio", "flash_size": "4MB", "flash_freq": "80m"},
                              "extra_esptool_args": {"chip": "esp32s3"},
                              "app": {"offset": "0x20000", "file": "app.bin"},
                              "flash_files": {
                                "0x0": "bootloader/bootloader.bin",
                                "0x8000": "partition_table/partition-table.bin",
                                "0x20000": "app.bin"
                              }
                            }
                        """.trimIndent().toByteArray(Charsets.UTF_8),
                        "bootloader/bootloader.bin" to byteArrayOf(0xE9.toByte(), 0x01, 0x02),
                        "partition_table/partition-table.bin" to byteArrayOf(0xAA.toByte(), 0x50),
                        "app.bin" to byteArrayOf(0xE9.toByte(), 0x03, 0x04)
                    )
                )
                ex.responseHeaders.set("Content-Type", "application/zip")
                ex.sendResponseHeaders(200, zip.size.toLong())
                ex.responseBody.use { it.write(zip) }
                return@createContext
            }

            sendJson(ex, 404, """{"error":"Ruta no encontrada"}""")
        }
        server.createContext("/decode") { ex ->
            recordHeaders(ex)
            val auth = ex.requestHeaders.getFirst("Authorization")
            if (auth != "Bearer $validToken") {
                sendJson(ex, 401, """{"error":"Token invalido o ausente"}""")
                return@createContext
            }
            sendJson(
                ex, 200,
                """{"frames":[{"address":"0x42001234","function":"app_main","file":"main/main.c","line":55}]}"""
            )
        }
        server.start()
        val port = server.address.port
        client = BuildServerClient(baseUrl = "http://127.0.0.1:$port")
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun recordHeaders(ex: HttpExchange) {
        if (ex.requestHeaders.containsKey("Origin")) seenOriginHeader.set(true)
        val te = ex.requestHeaders.getFirst("Transfer-Encoding")
        if (te != null && te.contains("chunked", ignoreCase = true)) sawChunkedEncoding.set(true)
        ex.requestHeaders.getFirst("Content-Length")?.toIntOrNull()?.let { lastContentLength.set(it) }
    }

    private fun sendJson(ex: HttpExchange, code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        ex.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun quoteJson(text: String): String = buildString {
        append('"')
        text.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
        append('"')
    }

    private fun buildArtifactsZip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun pairSuccessWrongCodeAndExpired() = runTest {
        val ok = client.pair("123456").getOrThrow()
        assertEquals(validToken, ok.token)
        assertFalse("Must never send Origin header", seenOriginHeader.get())
        assertFalse("Must never use chunked encoding", sawChunkedEncoding.get())
        assertTrue("Must send explicit Content-Length", lastContentLength.get() > 0)

        val wrong = client.pair("000000").exceptionOrNull() as BuildServerException
        assertEquals(403, wrong.statusCode)
        assertTrue(wrong.message.contains("incorrecto"))

        val expired = client.pair("999999").exceptionOrNull() as BuildServerException
        assertEquals(410, expired.statusCode)
        assertTrue(expired.message.contains("vencido"))
    }

    @Test
    fun healthUnpairedPairedAndInvalidToken401() = runTest {
        val unpaired = client.health(token = null).getOrThrow()
        assertFalse(unpaired.paired)
        assertEquals("idf-build-server", unpaired.service)

        val paired = client.health(token = validToken).getOrThrow()
        assertTrue(paired.paired)
        assertEquals("6.1.1", paired.idfVersion)
        assertEquals(listOf("esp32s3"), paired.targets)

        val unauthorized = client.health(token = "wrong_tok").exceptionOrNull() as BuildServerException
        assertEquals(401, unauthorized.statusCode)
        assertTrue(unauthorized.isUnauthorized)
    }

    @Test
    fun buildMultiChunkUtf8LogUsingByteOffsetSucceeds() = runTest {
        val zip = ProjectZipManager.buildZipBytes(
            "blink_s3",
            listOf("CMakeLists.txt" to "cmake_minimum_required(VERSION 3.16)", "main/main.c" to "void app_main(void){}")
        )
        val started = client.startBuild(validToken, "blink_s3", "esp32s3", zip, clean = true).getOrThrow()
        assertEquals("job_ok", started.jobId)
        assertFalse(sawChunkedEncoding.get())
        assertTrue(lastContentLength.get() == zip.size)

        val chunk1 = client.pollBuild(validToken, started.jobId, 0L).getOrThrow()
        assertFalse(chunk1.logComplete)
        assertTrue(chunk1.log.contains("acción ñandú 🚀"))
        val expectedByteLen = "Compilando acción ñandú 🚀\n".toByteArray(Charsets.UTF_8).size.toLong()
        assertEquals(expectedByteLen, chunk1.nextOffset)
        assertTrue("Byte offset must exceed UTF-16 char length for multi-byte UTF-8", chunk1.nextOffset > chunk1.log.length)

        val chunk2 = client.pollBuild(validToken, started.jobId, chunk1.nextOffset).getOrThrow()
        assertTrue(chunk2.logComplete)
        assertEquals("success", chunk2.status)
        assertTrue(chunk2.log.contains("Linking blink.elf"))
        assertEquals(1, chunk2.warnings.size)
        assertEquals(250000L, chunk2.size?.appBytes)
        assertEquals(1048576L, chunk2.size?.partitionBytes)
        assertEquals(23, chunk2.size?.usedPercent)
    }

    @Test
    fun buildFailureReturnsErrorsAndHint() = runTest {
        val zip = ProjectZipManager.buildZipBytes("fail_proj", listOf("CMakeLists.txt" to "project(x)"))
        val started = client.startBuild(validToken, "fail_proj", "esp32s3", zip).getOrThrow()
        val status = client.pollBuild(validToken, started.jobId, 0L).getOrThrow()
        assertEquals("failed", status.status)
        assertTrue(status.logComplete)
        assertEquals(1, status.errors.size)
        assertEquals("main/main.c", status.errors.first().file)
        assertEquals(42, status.errors.first().line)
        assertEquals(9, status.errors.first().column)
        assertNotNull(status.hint)
    }

    @Test
    fun cancelBuildAndServerRestart404() = runTest {
        val zipCancel = ProjectZipManager.buildZipBytes("cancel_proj", listOf("CMakeLists.txt" to "project(x)"))
        val cancelJob = client.startBuild(validToken, "cancel_proj", "esp32s3", zipCancel).getOrThrow()
        client.cancelBuild(validToken, cancelJob.jobId).getOrThrow()
        assertTrue(cancelCalled.get())
        val finalCancel = client.pollBuild(validToken, cancelJob.jobId, 0L).getOrThrow()
        assertTrue(finalCancel.cancelled)
        assertTrue(finalCancel.logComplete)

        val missing = client.pollBuild(validToken, "job_missing", 0L).exceptionOrNull() as BuildServerException
        assertEquals(404, missing.statusCode)
        assertTrue(missing.isNotFound)
    }

    @Test
    fun decodeBacktraceAndParser() = runTest {
        val pcs = BacktraceParser.extractProgramCounters("Backtrace: 0x42001234:0x3fc9abcd 0x42005678:0x3fc9abef")
        assertEquals(listOf("0x42001234", "0x42005678"), pcs)

        val decoded = client.decodeBacktrace(validToken, "blink_s3", pcs).getOrThrow()
        assertEquals(1, decoded.frames.size)
        assertEquals("app_main", decoded.frames.first().function)
        assertEquals("main/main.c", decoded.frames.first().file)
        assertEquals(55, decoded.frames.first().line)
        assertTrue(decoded.frames.first().isNavigable)
    }

    @Test
    fun artifactExtractorRejectsZipSlipAndParsesValidZip() = runTest {
        val evilZip = buildArtifactsZip(mapOf("../evil.bin" to byteArrayOf(1, 2, 3)))
        val evilDir = tempFolder.newFolder("evil_out")
        val evilRes = BuildArtifactExtractor.extractToDirectory(evilZip, evilDir, "evil")
        assertTrue("Zip-slip entry must be rejected", evilRes.isFailure)

        val validZip = client.downloadArtifacts(validToken, "job_ok").getOrThrow()
        val okDir = tempFolder.newFolder("ok_out")
        val extracted = BuildArtifactExtractor.extractToDirectory(validZip, okDir, "Build: ok").getOrThrow()
        assertEquals("esp32s3", extracted.config.chip)
        assertEquals(4 * 1024 * 1024, extracted.config.flashSizeBytes)
        assertEquals(0x20000L, extracted.config.appEntry?.offset)
        assertEquals("app.bin", extracted.config.appEntry?.relativePath)
        assertNotNull(extracted.filesByRelativePath["bootloader/bootloader.bin"])
    }

    @Test
    fun monitorSanitizeBootLineStripsGarbageBeforeEspRom() {
        val dirty = "\u0000\uFFFD\u0007\u001BESP-ROM:esp32s3-20210327\r"
        assertEquals("ESP-ROM:esp32s3-20210327", UsbSerialManager.sanitizeBootLine(dirty))
        assertEquals("", UsbSerialManager.sanitizeBootLine("\u0000\uFFFD\u0001\r"))
        assertEquals("I (123) main: Hello world!", UsbSerialManager.sanitizeBootLine("I (123) main: Hello world!\r"))
        assertEquals(
            "I (1286) esp32s3_blink: LED state: ON",
            UsbSerialManager.sanitizeBootLine("\u001B[0;32mI (1286) esp32s3_blink: LED state: ON\u001B[0m\r")
        )
    }
}
