package com.yotomaker.app.network

import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Polls Yoto's transcode status endpoint using stepped backoff until `transcodedSha256`
 * becomes available, Yoto reports a transcode failure, or [timeoutMs] expires.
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
        onWaiting: suspend (elapsedSec: Int) -> Unit = {},
    ): Result<TranscodedMediaInfo> {
        val startedAt = clock()
        var attempt = 0
        var lastStatusNote: String? = null

        return try {
            while (true) {
                try {
                    val response = api.getTranscoded(uploadId = uploadId, loudnorm = false)
                    response.resolvedErrorMessage()?.let { apiError ->
                        return Result.failure(IOException("Yoto отхвърли файла: $apiError"))
                    }
                    val info = response.resolvedTranscode()
                    if (info != null && !info.transcodedSha256.isNullOrBlank()) {
                        return Result.success(info)
                    }
                    val statusText = (info?.status ?: response.status)?.takeIf { it.isNotBlank() }
                    lastStatusNote = statusText ?: "очакване на SHA-256"
                } catch (e: HttpException) {
                    if (e.code() in TRANSIENT_HTTP_CODES) {
                        lastStatusNote = "HTTP ${e.code()}"
                    } else {
                        throw IOException("Грешка при проверка на транскодирането (HTTP ${e.code()}).", e)
                    }
                }

                val elapsed = clock() - startedAt
                if (elapsed >= timeoutMs) {
                    val elapsedSec = (elapsed / 1000L).toInt()
                    val detail = lastStatusNote?.let { " ($it)" }.orEmpty()
                    throw TimeoutException(
                        "Изтече времето (${elapsedSec}с) за обработка на аудио файла в Yoto$detail.",
                    )
                }

                onWaiting((elapsed / 1000L).toInt())
                val delayMs = backoffDelaysMs.getOrElse(attempt) { backoffDelaysMs.lastOrNull() ?: 5_000L }
                val remaining = (timeoutMs - elapsed).coerceAtLeast(1L)
                sleeper(minOf(delayMs, remaining))
                attempt++
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 300_000L
        private val TRANSIENT_HTTP_CODES = setOf(404, 429, 502, 503, 504)
    }
}
