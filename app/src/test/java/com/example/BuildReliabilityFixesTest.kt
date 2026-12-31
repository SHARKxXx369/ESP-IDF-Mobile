package com.example

import com.example.data.BuildServerException
import com.example.data.local.ProjectFileEntity
import com.example.domain.BacktraceStatus
import com.example.domain.BuildPollRetryPolicy
import com.example.domain.BuildProblem
import com.example.domain.BuildProgress
import com.example.domain.BuildStatusResponse
import com.example.domain.DecodeFrame
import com.example.ui.viewmodel.BuildPanelUiState
import com.example.ui.viewmodel.MainViewModel
import com.squareup.moshi.Moshi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BuildReliabilityFixesTest {

    // --- 1. GET /build/{id} polling retry with exponential backoff ---

    @Test
    fun backoffDelaysGrowExponentiallyAndCap() {
        assertEquals(800L, BuildPollRetryPolicy.backoffDelayMs(1))
        assertEquals(1600L, BuildPollRetryPolicy.backoffDelayMs(2))
        assertEquals(3200L, BuildPollRetryPolicy.backoffDelayMs(3))
        assertEquals(6400L, BuildPollRetryPolicy.backoffDelayMs(4))
        assertEquals(6400L, BuildPollRetryPolicy.backoffDelayMs(5))
        assertEquals(6400L, BuildPollRetryPolicy.backoffDelayMs(99))
    }

    @Test
    fun transientPollFailuresRetryWithBackoffAndPreserveOffset() = runTest {
        val observedOffsets = mutableListOf<Long>()
        val observedDelays = mutableListOf<Long>()
        val transientLog = mutableListOf<Pair<Int, Long>>()
        var callIndex = 0

        val outcome = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = 0L,
            fetch = { offset ->
                observedOffsets.add(offset)
                callIndex++
                when (callIndex) {
                    1 -> Result.success(
                        BuildStatusResponse(
                            status = "running",
                            log = "step1\n",
                            nextOffset = 128L,
                            logComplete = false,
                            progress = BuildProgress(1, 3)
                        )
                    )
                    // 2 consecutive transient errors at offset 128
                    2 -> Result.failure(IOException("timeout #1"))
                    3 -> Result.failure(IOException("timeout #2"))
                    // Recovers and advances offset to 256 (error counter must reset!)
                    4 -> Result.success(
                        BuildStatusResponse(
                            status = "running",
                            log = "step2\n",
                            nextOffset = 256L,
                            logComplete = false,
                            progress = BuildProgress(2, 3)
                        )
                    )
                    // 4 consecutive transient errors (still < 5) at offset 256
                    5, 6, 7, 8 -> Result.failure(IOException("glitch #$callIndex"))
                    // Succeeds on the final attempt
                    else -> Result.success(
                        BuildStatusResponse(
                            status = "success",
                            log = "done\n",
                            nextOffset = 300L,
                            logComplete = true,
                            progress = BuildProgress(3, 3)
                        )
                    )
                }
            },
            onTransientError = { attempt, _, delayMs, _ ->
                transientLog.add(attempt to delayMs)
            },
            delayFn = { ms -> observedDelays.add(ms) }
        )

        assertTrue(outcome is BuildPollRetryPolicy.PollOutcome.Completed)
        val completed = outcome as BuildPollRetryPolicy.PollOutcome.Completed
        assertEquals("success", completed.status.status)
        assertEquals(300L, completed.nextOffset)

        // Offset MUST stay 128 during first error burst and 256 during second error burst
        assertEquals(listOf(0L, 128L, 128L, 128L, 256L, 256L, 256L, 256L, 256L), observedOffsets)

        // Error counter resets after success on call 4
        assertEquals(
            listOf(1 to 800L, 2 to 1600L, 1 to 800L, 2 to 1600L, 3 to 3200L, 4 to 6400L),
            transientLog
        )
        assertEquals(
            listOf(400L, 800L, 1600L, 400L, 800L, 1600L, 3200L, 6400L),
            observedDelays
        )
    }

    @Test
    fun pollFailsAfterExactlyFiveConsecutiveErrors() = runTest {
        val observedOffsets = mutableListOf<Long>()
        val observedDelays = mutableListOf<Long>()

        val outcome = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = 512L,
            fetch = { offset ->
                observedOffsets.add(offset)
                Result.failure(IOException("network down"))
            },
            delayFn = { ms -> observedDelays.add(ms) }
        )

        assertTrue(outcome is BuildPollRetryPolicy.PollOutcome.Failed)
        val failed = outcome as BuildPollRetryPolicy.PollOutcome.Failed
        assertFalse(failed.nonRetryable)
        assertEquals(5, failed.consecutiveErrors)
        assertEquals(512L, failed.nextOffset)
        assertEquals(listOf(512L, 512L, 512L, 512L, 512L), observedOffsets)
        assertEquals(listOf(800L, 1600L, 3200L, 6400L), observedDelays)
    }

    @Test
    fun pollFailsImmediatelyOn404And401WithoutRetrying() = runTest {
        var calls404 = 0
        val out404 = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = 64L,
            fetch = {
                calls404++
                Result.failure(BuildServerException(404, "job missing"))
            },
            delayFn = {}
        )
        assertEquals(1, calls404)
        assertTrue((out404 as BuildPollRetryPolicy.PollOutcome.Failed).nonRetryable)

        var calls401 = 0
        val out401 = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = 64L,
            fetch = {
                calls401++
                Result.failure(BuildServerException(401, "unauthorized"))
            },
            delayFn = {}
        )
        assertEquals(1, calls401)
        assertTrue((out401 as BuildPollRetryPolicy.PollOutcome.Failed).nonRetryable)
    }

    @Test
    fun pollPausePreservesOffsetAndConsecutiveErrors() = runTest {
        var paused = false
        var calls = 0

        val outcome = BuildPollRetryPolicy.pollWithRetry(
            initialOffset = 42L,
            isPaused = { paused },
            fetch = {
                calls++
                paused = true
                Result.failure(IOException("transient"))
            },
            delayFn = {}
        )

        assertEquals(1, calls)
        assertTrue(outcome is BuildPollRetryPolicy.PollOutcome.Paused)
        val p = outcome as BuildPollRetryPolicy.PollOutcome.Paused
        assertEquals(42L, p.nextOffset)
        assertEquals(1, p.consecutiveErrors)
    }

    // --- 2. Backtrace ELF matching gate ---

    @Test
    fun backtraceDecodeOnlyAllowedWhenBoardHasBuildAndRunFirmware() {
        val defaultState = BuildPanelUiState()
        assertFalse(defaultState.canDecodeBacktrace)
        assertNotNull(defaultState.backtraceStatus.warningMessage())

        val buildOnlyState = BuildPanelUiState(
            lastBuiltProjectId = 1L,
            lastBuiltProjectName = "blink_s3",
            firmwareFromBuildAndRun = false,
            flashedProjectName = null,
            backtraceStatus = BacktraceStatus.BUILD_ONLY_NOT_FLASHED
        )
        assertFalse(buildOnlyState.canDecodeBacktrace)
        assertTrue(buildOnlyState.backtraceStatus.warningMessage()!!.contains("without flashing"))

        val manualFlashState = BuildPanelUiState(
            lastBuiltProjectId = 1L,
            lastBuiltProjectName = "blink_s3",
            firmwareFromBuildAndRun = false,
            flashedProjectName = null,
            backtraceStatus = BacktraceStatus.MANUAL_FLASH
        )
        assertFalse(manualFlashState.canDecodeBacktrace)
        assertTrue(manualFlashState.backtraceStatus.warningMessage()!!.contains("manually"))

        val flashedState = BuildPanelUiState(
            lastBuiltProjectId = 1L,
            lastBuiltProjectName = "blink_s3",
            flashedProjectId = 1L,
            flashedProjectName = "blink_s3",
            firmwareFromBuildAndRun = true,
            backtraceStatus = BacktraceStatus.AVAILABLE
        )
        assertTrue(flashedState.canDecodeBacktrace)
        assertNull(flashedState.backtraceStatus.warningMessage())
    }

    // --- 3. Project-scoped build problems & Moshi compatibility ---

    @Test
    fun moshiParsesServerBuildStatusWithoutIgnoredProjectFields() {
        val moshi = Moshi.Builder().build()
        val adapter = moshi.adapter(BuildStatusResponse::class.java)
        val json = """
            {
              "status": "failed",
              "cancelled": false,
              "log": "err",
              "next_offset": 3,
              "log_complete": true,
              "errors": [{"file":"main/main.c","line":19,"column":4,"severity":"error","message":"boom"}],
              "warnings": []
            }
        """.trimIndent()
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.errors.size)
        val p = parsed.errors.first()
        assertEquals("main/main.c", p.file)
        assertEquals(19, p.line)
        assertNull(p.projectId)
        assertNull(p.projectName)

        val frameAdapter = moshi.adapter(DecodeFrame::class.java)
        val frame = frameAdapter.fromJson("""{"address":"0x42001234","function":"app_main","file":"main/main.c","line":55}""")
        assertNotNull(frame)
        assertNull(frame!!.projectId)
    }

    @Test
    fun fileProblemLinesAreScopedStrictlyToOwningProject() {
        val projAId = 10L
        val projBId = 20L
        val state = BuildPanelUiState(
            problemsProjectId = projAId,
            problemsProjectName = "proj_a",
            errors = listOf(
                BuildProblem(file = "main/main.c", line = 42, severity = "error", message = "err", projectId = projAId, projectName = "proj_a")
            ),
            warnings = listOf(
                BuildProblem(file = "main/main.c", line = 12, severity = "warning", message = "warn", projectId = projAId, projectName = "proj_a")
            )
        )

        val linesForA = state.fileProblemLinesFor(projAId)
        assertEquals(mapOf(42 to true, 12 to false), linesForA["main/main.c"])

        val linesForB = state.fileProblemLinesFor(projBId)
        assertTrue("Switching to project B must NOT show project A markers", linesForB.isEmpty())

        assertTrue(state.fileProblemLinesFor(null).isEmpty())
    }

    @Test
    fun resolveProjectFileMatchPrefersExactThenDirectoryBoundarySuffix() {
        val files = listOf(
            ProjectFileEntity(id = 1, projectId = 10, relativePath = "main/other_main.c", content = "other"),
            ProjectFileEntity(id = 2, projectId = 10, relativePath = "main/main.c", content = "real")
        )
        assertEquals(2L, MainViewModel.resolveProjectFileMatch(files, "main/main.c")?.id)
        assertEquals(2L, MainViewModel.resolveProjectFileMatch(files, "main.c")?.id)
        assertNull(MainViewModel.resolveProjectFileMatch(files, "components/missing.c"))
    }
}
