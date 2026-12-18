package com.yotomaker.app.network

import com.yotomaker.app.auth.AuthTokenProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

/**
 * Retrofit contract for the official Yoto Developer API (`https://api.yotoplay.com/`).
 */
interface YotoApiService {

    @GET("media/transcode/audio/uploadUrl")
    suspend fun getUploadUrl(): UploadUrlEnvelope

    @GET("media/upload/{uploadId}/transcoded")
    suspend fun getTranscoded(
        @Path("uploadId") uploadId: String,
        @Query("loudnorm") loudnorm: Boolean = false,
    ): TranscodedEnvelope

    @POST("content")
    suspend fun createOrUpdateContent(
        @Body payload: YotoContentPayload,
    ): YotoContentResponse

    @GET("content")
    suspend fun getContentList(): YotoMyoListResponse

    @GET("content/{cardId}")
    suspend fun getContentById(
        @Path("cardId") cardId: String,
    ): YotoContentResponse

    @GET("icons")
    suspend fun getIcons(): YotoIconsResponse
}

/**
 * Constructs both the authenticated [YotoApiService] client and the clean unauthenticated
 * HTTP client used for pre-signed upload URLs and RSS enclosure downloads.
 */
object YotoApiClientFactory {
    const val BASE_URL = "https://api.yotoplay.com/"

    fun createPlainHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    fun createAuthenticatedClient(tokenProvider: AuthTokenProvider): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokenProvider))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

    fun createYotoApiService(
        authenticatedClient: OkHttpClient,
        baseUrl: String = BASE_URL,
    ): YotoApiService = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(authenticatedClient)
        .addConverterFactory(yotoNetworkJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(YotoApiService::class.java)
}
