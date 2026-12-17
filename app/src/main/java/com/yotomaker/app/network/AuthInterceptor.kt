package com.yotomaker.app.network

import com.yotomaker.app.auth.AuthTokenProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * Thrown when the Yoto OAuth session is missing, expired, or rejected with a repeated HTTP 401.
 */
class YotoAuthExpiredException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Injects the `Authorization: Bearer` header on Yoto API calls and refreshes an expired token
 * at most once on HTTP 401 before failing with an actionable Bulgarian error.
 */
class AuthInterceptor(
    private val tokenProvider: AuthTokenProvider,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val initialToken = runBlocking { tokenProvider.getValidAccessToken() }.getOrElse { error ->
            throw YotoAuthExpiredException(
                error.message ?: "Не сте влезли в Yoto акаунта си. Отворете Настройки.",
                error,
            )
        }

        val initialResponse = chain.proceed(
            originalRequest.newBuilder()
                .header("Authorization", "Bearer $initialToken")
                .build(),
        )

        if (initialResponse.code != 401) {
            return initialResponse
        }

        initialResponse.close()

        val refreshedToken = runBlocking { tokenProvider.forceRefreshAccessToken() }.getOrElse { error ->
            throw YotoAuthExpiredException(
                error.message ?: "Сесията с Yoto изтече. Влезте отново в Настройки.",
                error,
            )
        }

        val retriedResponse = chain.proceed(
            originalRequest.newBuilder()
                .header("Authorization", "Bearer $refreshedToken")
                .build(),
        )

        if (retriedResponse.code == 401) {
            retriedResponse.close()
            tokenProvider.invalidateSession()
            throw YotoAuthExpiredException(
                "Сесията с Yoto беше отхвърлена (HTTP 401). Влезте отново от Настройки.",
            )
        }

        return retriedResponse
    }
}
