package com.yotomaker.app.network

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException

/**
 * Uploads raw audio files to pre-signed Yoto upload URLs using an unauthenticated [OkHttpClient]
 * so Bearer tokens are never leaked to object storage endpoints.
 */
class AudioBinaryUploader(
    private val plainClient: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun uploadFile(
        uploadUrl: String,
        file: File,
        contentType: String,
    ): Result<Unit> = withContext(ioDispatcher) {
        runCatching {
            val requestBody = file.asRequestBody(contentType.toMediaType())
            val request = Request.Builder()
                .url(uploadUrl)
                .put(requestBody)
                .build()

            plainClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Неуспешно качване на аудио файла (HTTP ${response.code}).")
                }
            }
        }
    }
}
