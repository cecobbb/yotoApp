package com.yotomaker.app.network

import com.yotomaker.app.auth.AuthTokenProvider
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class YotoApiClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private class FakeTokenProvider(
        private val initialToken: String = "token-initial",
        private val refreshedToken: String? = "token-refreshed",
    ) : AuthTokenProvider {
        var refreshCalls = 0

        override suspend fun getValidAccessToken(): Result<String> =
            Result.success(initialToken)

        override suspend fun forceRefreshAccessToken(): Result<String> {
            refreshCalls++
            return if (refreshedToken != null) {
                Result.success(refreshedToken)
            } else {
                Result.failure(IllegalStateException("Refresh rejected"))
            }
        }
    }

    @Test
    fun `AudioBinaryUploader sends PUT without Authorization Bearer header`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val tmpFile = File.createTempFile("yoto-upload-test", ".mp3").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
            deleteOnExit()
        }

        val uploader = AudioBinaryUploader(OkHttpClient())
        val result = uploader.uploadFile(
            uploadUrl = server.url("/signed-put").toString(),
            file = tmpFile,
            contentType = "audio/mpeg",
        )

        assertTrue(result.isSuccess)
        val recorded = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", recorded.method)
        assertNull(recorded.getHeader("Authorization"))
        assertTrue(recorded.getHeader("Content-Type").orEmpty().startsWith("audio/mpeg"))
    }

    @Test
    fun `AuthInterceptor refreshes token once on 401 and retries request`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"upload":{"uploadUrl":"https://s3.example/up","uploadId":"u-1"}}"""),
        )
        val tokenProvider = FakeTokenProvider()
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(tokenProvider),
            baseUrl = server.url("/").toString(),
        )

        val response = api.getUploadUrl()

        assertEquals("u-1", response.upload.uploadId)
        assertEquals(1, tokenProvider.refreshCalls)
        val req1 = server.takeRequest(2, TimeUnit.SECONDS)!!
        val req2 = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("Bearer token-initial", req1.getHeader("Authorization"))
        assertEquals("Bearer token-refreshed", req2.getHeader("Authorization"))
    }

    @Test
    fun `AuthInterceptor stops without looping when retry also returns 401`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))
        val tokenProvider = FakeTokenProvider()
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(tokenProvider),
            baseUrl = server.url("/").toString(),
        )

        val failure = runCatching { api.getUploadUrl() }.exceptionOrNull()

        assertTrue(failure is YotoAuthExpiredException)
        assertTrue(failure?.message.orEmpty().contains("Yoto"))
        assertEquals(1, tokenProvider.refreshCalls)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `YotoTranscodePoller polls until transcodedSha256 is non-null`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":{"transcode":{"transcodedSha256":null}}}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"data":{"transcode":{"transcodedSha256":"abc123sha","transcodedInfo":{"duration":42.2,"fileSize":512000,"format":"mp3"}}}}"""),
        )
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(FakeTokenProvider()),
            baseUrl = server.url("/").toString(),
        )

        var now = 0L
        val poller = YotoTranscodePoller(
            api = api,
            backoffDelaysMs = listOf(10L, 20L),
            clock = { now },
            sleeper = { now += it },
        )

        val result = poller.awaitTranscoded("up-42", timeoutMs = 1_000L)

        assertTrue(result.isSuccess)
        val info = result.getOrThrow()
        assertEquals("abc123sha", info.transcodedSha256)
        assertEquals(42, info.resolvedDurationSec())
        assertEquals(512000L, info.resolvedFileSizeBytes())
        assertEquals("mp3", info.resolvedFormat())
    }

    @Test
    fun `YotoTranscodePoller fails with timeout message after timeoutMs`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"transcode":{"transcodedSha256":null}}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"transcode":{"transcodedSha256":null}}"""),
        )
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(FakeTokenProvider()),
            baseUrl = server.url("/").toString(),
        )

        var now = 0L
        val poller = YotoTranscodePoller(
            api = api,
            backoffDelaysMs = listOf(600L),
            clock = { now },
            sleeper = { now += it },
        )

        val result = poller.awaitTranscoded("up-slow", timeoutMs = 500L)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("времето"))
    }

    @Test
    fun `YotoTranscodePoller parses integer channels and retries transient 404`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"transcode":{"transcodedSha256":"shaIntChannels","transcodedInfo":{"duration":1800.0,"fileSize":123456,"channels":2,"format":"opus"}}}"""),
        )
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(FakeTokenProvider()),
            baseUrl = server.url("/").toString(),
        )

        var now = 0L
        val poller = YotoTranscodePoller(
            api = api,
            backoffDelaysMs = listOf(10L),
            clock = { now },
            sleeper = { now += it },
        )

        val result = poller.awaitTranscoded("up-int", timeoutMs = 1_000L)

        assertTrue(result.isSuccess)
        val info = result.getOrThrow()
        assertEquals("shaIntChannels", info.transcodedSha256)
        assertEquals("opus", info.resolvedFormat())
        assertEquals("2", info.transcodedInfo?.channels?.content)
    }

    @Test
    fun `YotoTranscodePoller fails immediately when Yoto reports failed status or error`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"transcode":{"status":"failed","error":"Unsupported codec"}}"""),
        )
        val api = YotoApiClientFactory.createYotoApiService(
            authenticatedClient = YotoApiClientFactory.createAuthenticatedClient(FakeTokenProvider()),
            baseUrl = server.url("/").toString(),
        )

        val poller = YotoTranscodePoller(
            api = api,
            backoffDelaysMs = listOf(10L),
            clock = { 0L },
            sleeper = {},
        )

        val result = poller.awaitTranscoded("up-err", timeoutMs = 10_000L)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Unsupported codec"))
        assertEquals(1, server.requestCount)
    }
}
