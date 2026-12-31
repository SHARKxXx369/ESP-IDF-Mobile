package com.example.domain

import com.example.data.BuildServerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Exponential-backoff retry policy for `GET /build/{id}?offset=...` polling.
 * Keeps `offset` unchanged across transient failures and only fails after
 * [MAX_CONSECUTIVE_ERRORS] consecutive errors (401/404 remain immediate).
 */
object BuildPollRetryPolicy {
    const val MAX_CONSECUTIVE_ERRORS = 5
    const val POLL_INTERVAL_MS = 400L
    const val BASE_RETRY_DELAY_MS = 800L
    const val MAX_RETRY_DELAY_MS = 6_400L

    fun backoffDelayMs(consecutiveErrors: Int): Long {
        if (consecutiveErrors <= 0) return POLL_INTERVAL_MS
        var delayMs = BASE_RETRY_DELAY_MS
        repeat((consecutiveErrors - 1).coerceAtMost(6)) {
            delayMs = (delayMs * 2L).coerceAtMost(MAX_RETRY_DELAY_MS)
        }
        return delayMs.coerceAtMost(MAX_RETRY_DELAY_MS)
    }

    fun isNonRetryable(err: Throwable): Boolean =
        err is BuildServerException && (err.isNotFound || err.isUnauthorized)

    fun shouldFail(consecutiveErrors: Int): Boolean =
        consecutiveErrors >= MAX_CONSECUTIVE_ERRORS

    sealed class PollOutcome {
        data class Completed(val status: BuildStatusResponse, val nextOffset: Long) : PollOutcome()
        data class Paused(val nextOffset: Long, val consecutiveErrors: Int) : PollOutcome()
        data class Failed(
            val error: Throwable,
            val nextOffset: Long,
            val consecutiveErrors: Int,
            val nonRetryable: Boolean
        ) : PollOutcome()
    }

    suspend fun pollWithRetry(
        initialOffset: Long,
        initialConsecutiveErrors: Int = 0,
        isPaused: () -> Boolean = { false },
        fetch: suspend (offset: Long) -> Result<BuildStatusResponse>,
        onStatus: suspend (status: BuildStatusResponse, nextOffset: Long) -> Unit = { _, _ -> },
        onTransientError: (attempt: Int, maxAttempts: Int, delayMs: Long, err: Throwable) -> Unit = { _, _, _, _ -> },
        delayFn: suspend (Long) -> Unit = { delay(it) }
    ): PollOutcome {
        var offset = initialOffset.coerceAtLeast(0L)
        var consecutiveErrors = initialConsecutiveErrors.coerceAtLeast(0)

        while (true) {
            if (isPaused()) {
                return PollOutcome.Paused(nextOffset = offset, consecutiveErrors = consecutiveErrors)
            }

            val pollRes = fetch(offset)
            val err = pollRes.exceptionOrNull()
            if (err != null) {
                if (err is CancellationException) throw err
                if (isNonRetryable(err)) {
                    return PollOutcome.Failed(
                        error = err,
                        nextOffset = offset,
                        consecutiveErrors = consecutiveErrors,
                        nonRetryable = true
                    )
                }
                consecutiveErrors += 1
                if (shouldFail(consecutiveErrors)) {
                    return PollOutcome.Failed(
                        error = err,
                        nextOffset = offset,
                        consecutiveErrors = consecutiveErrors,
                        nonRetryable = false
                    )
                }
                val retryDelayMs = backoffDelayMs(consecutiveErrors)
                onTransientError(consecutiveErrors, MAX_CONSECUTIVE_ERRORS, retryDelayMs, err)
                delayFn(retryDelayMs)
                continue
            }

            val status = pollRes.getOrThrow()
            consecutiveErrors = 0
            offset = status.nextOffset.coerceAtLeast(offset)
            onStatus(status, offset)

            if (status.logComplete) {
                return PollOutcome.Completed(status = status, nextOffset = offset)
            }
            delayFn(POLL_INTERVAL_MS)
        }
    }
}
