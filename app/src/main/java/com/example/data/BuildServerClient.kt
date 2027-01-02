package com.example.data

import com.example.domain.BuildStartResponse
import com.example.domain.BuildStatusResponse
import com.example.domain.DecodeRequest
import com.example.domain.DecodeResponse
import com.example.domain.ErrorBody
import com.example.domain.HealthResponse
import com.example.domain.PairRequest
import com.example.domain.PairResponse
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder

class BuildServerException(
    val statusCode: Int,
    override val message: String
) : IOException(message) {
    val isUnauthorized: Boolean get() = statusCode == 401
    val isForbidden: Boolean get() = statusCode == 403
    val isNotFound: Boolean get() = statusCode == 404
    val isGone: Boolean get() = statusCode == 410
}

class BuildServerClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val connectTimeoutMs: Int = 2_500,
    private val readTimeoutMs: Int = 15_000,
    private val uploadTimeoutMs: Int = 60_000
) {
    private val moshi: Moshi = Moshi.Builder().build()
    private val healthAdapter = moshi.adapter(HealthResponse::class.java)
    private val pairReqAdapter = moshi.adapter(PairRequest::class.java)
    private val pairResAdapter = moshi.adapter(PairResponse::class.java)
    private val buildStartAdapter = moshi.adapter(BuildStartResponse::class.java)
    private val buildStatusAdapter = moshi.adapter(BuildStatusResponse::class.java)
    private val decodeReqAdapter = moshi.adapter(DecodeRequest::class.java)
    private val decodeResAdapter = moshi.adapter(DecodeResponse::class.java)
    private val errorAdapter = moshi.adapter(ErrorBody::class.java)

    suspend fun health(token: String? = null): Result<HealthResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openConnection(path = "/health", method = "GET", token = token, timeoutMs = 4_000)
            try {
                val body = readResponseOrThrow(conn)
                healthAdapter.fromJson(body) ?: throw BuildServerException(conn.responseCode, "Invalid /health response")
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun pair(code: String): Result<PairResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = pairReqAdapter.toJson(PairRequest(code = code.trim())).toByteArray(Charsets.UTF_8)
            val conn = openConnection(
                path = "/pair",
                method = "POST",
                token = null,
                contentType = "application/json; charset=utf-8",
                bodyBytes = payload
            )
            try {
                val body = readResponseOrThrow(conn)
                pairResAdapter.fromJson(body) ?: throw BuildServerException(conn.responseCode, "Invalid /pair response")
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun startBuild(
        token: String,
        projectName: String,
        targetId: String,
        zipBytes: ByteArray,
        clean: Boolean = false,
        configureOnly: Boolean = false
    ): Result<BuildStartResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidProjectName(projectName)) {
                "Invalid project name '$projectName'. Must match ${PROJECT_NAME_REGEX.pattern}."
            }
            val encProject = URLEncoder.encode(projectName, Charsets.UTF_8.name())
            val encTarget = URLEncoder.encode(targetId.lowercase(), Charsets.UTF_8.name())
            val cleanQuery = if (clean) "&clean=1" else ""
            val modeQuery = if (configureOnly) "&mode=config" else ""
            val path = "/build?project=$encProject&target=$encTarget$cleanQuery$modeQuery"
            val conn = openConnection(
                path = path,
                method = "POST",
                token = token,
                contentType = "application/zip",
                bodyBytes = zipBytes,
                timeoutMs = uploadTimeoutMs
            )
            try {
                val body = readResponseOrThrow(conn)
                buildStartAdapter.fromJson(body) ?: throw BuildServerException(conn.responseCode, "Invalid /build response")
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun pollBuild(
        token: String,
        jobId: String,
        offsetBytes: Long
    ): Result<BuildStatusResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val safeJobId = URLEncoder.encode(jobId, Charsets.UTF_8.name())
            val safeOffset = offsetBytes.coerceAtLeast(0L)
            val conn = openConnection(
                path = "/build/$safeJobId?offset=$safeOffset",
                method = "GET",
                token = token
            )
            try {
                val body = readResponseOrThrow(conn)
                buildStatusAdapter.fromJson(body)
                    ?: throw BuildServerException(conn.responseCode, "Invalid /build status response")
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadArtifacts(
        token: String,
        jobId: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val safeJobId = URLEncoder.encode(jobId, Charsets.UTF_8.name())
            val conn = openConnection(
                path = "/build/$safeJobId/artifacts",
                method = "GET",
                token = token,
                timeoutMs = uploadTimeoutMs
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errText = readStreamLimited(conn.errorStream, MAX_ERROR_BYTES)
                        .toString(Charsets.UTF_8)
                    throw buildHttpException(code, errText)
                }
                readStreamLimited(conn.inputStream, MAX_ARTIFACTS_ZIP_BYTES)
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun cancelBuild(
        token: String,
        jobId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeJobId = URLEncoder.encode(jobId, Charsets.UTF_8.name())
            val conn = openConnection(
                path = "/build/$safeJobId/cancel",
                method = "POST",
                token = token,
                contentType = "application/json; charset=utf-8",
                bodyBytes = "{}".toByteArray(Charsets.UTF_8)
            )
            try {
                readResponseOrThrow(conn)
                Unit
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun decodeBacktrace(
        token: String,
        projectName: String,
        addresses: List<String>
    ): Result<DecodeResponse> = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidProjectName(projectName)) {
                "Invalid project name '$projectName'."
            }
            val payload = decodeReqAdapter.toJson(
                DecodeRequest(project = projectName, addresses = addresses)
            ).toByteArray(Charsets.UTF_8)
            val conn = openConnection(
                path = "/decode",
                method = "POST",
                token = token,
                contentType = "application/json; charset=utf-8",
                bodyBytes = payload
            )
            try {
                val body = readResponseOrThrow(conn)
                decodeResAdapter.fromJson(body) ?: DecodeResponse()
            } finally {
                conn.disconnect()
            }
        }
    }

    /** menuconfig over a configured project: open, set, save or close. Returns the JSON answer. */
    suspend fun config(
        token: String,
        projectName: String,
        action: String,
        body: String = "{}"
    ): Result<String> = projectPost("config", token, projectName, action, body)

    /** clangd over a configured project: complete or check. Returns the JSON answer. */
    suspend fun lsp(token: String, projectName: String, action: String, body: String): Result<String> =
        projectPost("lsp", token, projectName, action, body)

    private suspend fun projectPost(
        service: String,
        token: String,
        projectName: String,
        action: String,
        body: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(isValidProjectName(projectName)) { "Invalid project name '$projectName'." }
            val conn = openConnection(
                path = "/$service/$projectName/$action",
                method = "POST",
                token = token,
                contentType = "application/json; charset=utf-8",
                bodyBytes = body.toByteArray(Charsets.UTF_8),
                timeoutMs = CONFIG_TIMEOUT_MS
            )
            try {
                readResponseOrThrow(conn)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun openConnection(
        path: String,
        method: String,
        token: String?,
        contentType: String? = null,
        bodyBytes: ByteArray? = null,
        timeoutMs: Int = readTimeoutMs
    ): HttpURLConnection {
        val url = URL(baseUrl.trimEnd('/') + path)
        val conn = (url.openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = timeoutMs
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json, application/zip")
            // Explicitly never set Origin header
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (bodyBytes != null) {
                doOutput = true
                if (contentType != null) {
                    setRequestProperty("Content-Type", contentType)
                }
                setRequestProperty("Content-Length", bodyBytes.size.toString())
                setFixedLengthStreamingMode(bodyBytes.size)
            }
        }
        if (bodyBytes != null) {
            conn.outputStream.use { os ->
                os.write(bodyBytes)
                os.flush()
            }
        }
        return conn
    }

    private fun readResponseOrThrow(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = readStreamLimited(stream, MAX_JSON_RESPONSE_BYTES).toString(Charsets.UTF_8)
        if (code !in 200..299) {
            throw buildHttpException(code, text)
        }
        return text
    }

    private fun buildHttpException(code: Int, rawBody: String): BuildServerException {
        val serverMsg = runCatching {
            if (rawBody.isNotBlank()) errorAdapter.fromJson(rawBody)?.error else null
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val msg = serverMsg ?: when (code) {
            401 -> "Invalid or expired pairing token (401)."
            403 -> "Incorrect pairing code (403)."
            404 -> "Build job not found — server may have restarted (404)."
            410 -> "Pairing code expired (410)."
            else -> "Build server HTTP error $code"
        }
        return BuildServerException(code, msg)
    }

    private fun readStreamLimited(stream: java.io.InputStream?, maxBytes: Int): ByteArray {
        if (stream == null) return ByteArray(0)
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw BuildServerException(413, "Server response exceeded safety limit ($maxBytes bytes).")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:8765"
        val PROJECT_NAME_REGEX = Regex("^[A-Za-z0-9_][A-Za-z0-9_-]{0,63}$")
        private const val MAX_JSON_RESPONSE_BYTES = 4 * 1024 * 1024
        private const val MAX_ERROR_BYTES = 256 * 1024
        private const val CONFIG_TIMEOUT_MS = 180_000
        private const val MAX_ARTIFACTS_ZIP_BYTES = 32 * 1024 * 1024

        fun isValidProjectName(name: String): Boolean = PROJECT_NAME_REGEX.matches(name)

        /**
         * Ensures a project name satisfies the server's `[A-Za-z0-9_][A-Za-z0-9_-]{0,63}` rule.
         */
        fun sanitizeForServer(raw: String): String {
            val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
            val prefixed = when {
                cleaned.isEmpty() -> "idf_project"
                cleaned.first() == '-' -> "_$cleaned"
                else -> cleaned
            }
            return prefixed.take(64)
        }
    }
}
