package com.yotomaker.app.network

import kotlinx.coroutines.delay
import java.util.concurrent.TimeoutException

/**
 * Polls Yoto's transcode status endpoint using stepped backoff until `transcodedSha256`
 * becomes available or [timeoutMs] expires.
 */
class YotoTranscodePoller(
    private val api: YotoApiService,
    private val backoffDelaysMs: List<Long> = listOf(2_000L, 3_000L, 5_000L),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun awaitTranscoded(
        uploadId: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<TranscodedMediaInfo> = runCatching {
        val startedAt = clock()
        var attempt = 0

        while (true) {
            val response = api.getTranscoded(uploadId = uploadId, loudnorm = false)
            val info = response.resolvedTranscode()
            if (info != null && !info.transcodedSha256.isNullOrBlank()) {
                return@runCatching info
            }

            val elapsed = clock() - startedAt
            if (elapsed >= timeoutMs) {
                throw TimeoutException(
                    "Изтече времето за обработка (транскодиране) на аудио файла в Yoto.",
                )
            }

            val delayMs = backoffDelaysMs.getOrElse(attempt) { backoffDelaysMs.lastOrNull() ?: 5_000L }
            val remaining = (timeoutMs - elapsed).coerceAtLeast(1L)
            sleeper(minOf(delayMs, remaining))
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 120_000L
    }
}
