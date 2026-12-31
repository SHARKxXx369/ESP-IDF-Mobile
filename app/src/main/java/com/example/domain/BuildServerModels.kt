package com.example.domain

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class HealthResponse(
    @Json(name = "service") val service: String? = null,
    @Json(name = "server_version") val serverVersion: String? = null,
    @Json(name = "paired") val paired: Boolean = false,
    @Json(name = "idf_version") val idfVersion: String? = null,
    @Json(name = "targets") val targets: List<String>? = null,
    @Json(name = "busy") val busy: Boolean = false,
    @Json(name = "current_job") val currentJob: String? = null,
    @Json(name = "jobs") val jobs: Int? = null
)

@JsonClass(generateAdapter = true)
data class PairRequest(
    @Json(name = "code") val code: String
)

@JsonClass(generateAdapter = true)
data class PairResponse(
    @Json(name = "token") val token: String
)

@JsonClass(generateAdapter = true)
data class BuildStartResponse(
    @Json(name = "job_id") val jobId: String
)

@JsonClass(generateAdapter = true)
data class BuildProgress(
    @Json(name = "done") val done: Int = 0,
    @Json(name = "total") val total: Int = 0
) {
    val fraction: Float
        get() = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

@JsonClass(generateAdapter = true)
data class BuildProblem(
    @Json(name = "file") val file: String? = null,
    @Json(name = "line") val line: Int? = null,
    @Json(name = "column") val column: Int? = null,
    @Json(name = "severity") val severity: String = "error",
    @Json(name = "message") val message: String = "",
    @Json(ignore = true) val projectId: Long? = null,
    @Json(ignore = true) val projectName: String? = null
) {
    /** Only paths relative to the project root are navigable in the app editor. */
    val isNavigable: Boolean
        get() {
            val f = file?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            val norm = f.replace('\\', '/')
            return !norm.startsWith("/") &&
                !norm.startsWith("..") &&
                !Regex("^[A-Za-z]:").containsMatchIn(norm) &&
                norm.split('/').none { it == ".." }
        }
}

@JsonClass(generateAdapter = true)
data class BuildSize(
    @Json(name = "app_bytes") val appBytes: Long = 0L,
    @Json(name = "partition_bytes") val partitionBytes: Long = 0L
) {
    val usedFraction: Float
        get() = if (partitionBytes > 0L) {
            (appBytes.toFloat() / partitionBytes.toFloat()).coerceIn(0f, 1.5f)
        } else 0f

    val usedPercent: Int
        get() = if (partitionBytes > 0L) {
            ((appBytes.toDouble() / partitionBytes.toDouble()) * 100.0).toInt()
        } else 0
}

@JsonClass(generateAdapter = true)
data class BuildStatusResponse(
    @Json(name = "status") val status: String = "queued",
    @Json(name = "cancelled") val cancelled: Boolean = false,
    @Json(name = "log") val log: String = "",
    @Json(name = "next_offset") val nextOffset: Long = 0L,
    @Json(name = "log_complete") val logComplete: Boolean = false,
    @Json(name = "progress") val progress: BuildProgress? = null,
    @Json(name = "errors") val errors: List<BuildProblem> = emptyList(),
    @Json(name = "warnings") val warnings: List<BuildProblem> = emptyList(),
    @Json(name = "size") val size: BuildSize? = null,
    @Json(name = "hint") val hint: String? = null,
    @Json(name = "elapsed_s") val elapsedS: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class DecodeRequest(
    @Json(name = "project") val project: String,
    @Json(name = "addresses") val addresses: List<String>
)

@JsonClass(generateAdapter = true)
data class DecodeFrame(
    @Json(name = "address") val address: String = "",
    @Json(name = "function") val function: String = "",
    @Json(name = "file") val file: String? = null,
    @Json(name = "line") val line: Int? = null,
    @Json(ignore = true) val projectId: Long? = null
) {
    val isNavigable: Boolean
        get() {
            val f = file?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            val norm = f.replace('\\', '/')
            return !norm.startsWith("/") &&
                !norm.startsWith("..") &&
                !Regex("^[A-Za-z]:").containsMatchIn(norm) &&
                norm.split('/').none { it == ".." }
        }
}

@JsonClass(generateAdapter = true)
data class DecodeResponse(
    @Json(name = "frames") val frames: List<DecodeFrame> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ErrorBody(
    @Json(name = "error") val error: String? = null
)

sealed class ServerStatus {
    data object Off : ServerStatus()
    data class Unpaired(
        val serverVersion: String? = null,
        val errorMessage: String? = null
    ) : ServerStatus()
    data class Connected(
        val idfVersion: String?,
        val targets: List<String>,
        val serverVersion: String? = null,
        val busy: Boolean = false
    ) : ServerStatus()
    data class Building(
        val idfVersion: String?,
        val targets: List<String>,
        val jobId: String? = null
    ) : ServerStatus()
}

enum class BuildMode {
    BUILD_AND_RUN,
    BUILD_ONLY,
    CLEAN_BUILD_AND_RUN
}

enum class BacktraceStatus {
    AVAILABLE,
    BUILD_ONLY_NOT_FLASHED,
    MANUAL_FLASH,
    NO_MATCHING_FIRMWARE;

    fun warningMessage(): String? = when (this) {
        AVAILABLE -> null
        BUILD_ONLY_NOT_FLASHED ->
            "Backtrace not decoded: last build was compiled without flashing, so the server ELF may not match the board."
        MANUAL_FLASH ->
            "Backtrace not decoded: firmware was flashed manually (.bin/folder), so no matching server ELF is available."
        NO_MATCHING_FIRMWARE ->
            "Backtrace not decoded: no server-built ELF matches the firmware currently on the board."
    }
}

sealed class BuildRunState {
    data object Idle : BuildRunState()
    data object Saving : BuildRunState()
    data class Uploading(val projectName: String, val zipBytes: Int) : BuildRunState()
    data class Building(
        val jobId: String,
        val status: String = "queued",
        val progress: BuildProgress? = null,
        val elapsedS: Double = 0.0
    ) : BuildRunState()
    data class Downloading(val jobId: String) : BuildRunState()
    data class Probing(val deviceLabel: String) : BuildRunState()
    data class Flashing(val progress: Float = 0f, val segmentLabel: String? = null) : BuildRunState()
    data class Verifying(val segmentLabel: String? = null) : BuildRunState()
    data class Done(
        val projectName: String,
        val size: BuildSize? = null,
        val elapsedS: Double = 0.0,
        val awaitingBoard: Boolean = false,
        val flashedAndOpenedMonitor: Boolean = false
    ) : BuildRunState()
    data class Failed(
        val message: String,
        val hint: String? = null,
        val errorCount: Int = 0
    ) : BuildRunState()
    data class Cancelled(val message: String = "Build cancelled.") : BuildRunState()

    val isActive: Boolean
        get() = this is Saving ||
            this is Uploading ||
            this is Building ||
            this is Downloading ||
            this is Probing ||
            this is Flashing ||
            this is Verifying

    val isFlashPhase: Boolean
        get() = this is Probing || this is Flashing || this is Verifying
}
