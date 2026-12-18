package com.yotomaker.app.worker

import com.yotomaker.app.auth.AuthTokenProvider
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import com.yotomaker.app.data.cloud.TrackUploadStatus
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.network.AudioBinaryUploader
import com.yotomaker.app.network.TranscodedDetails
import com.yotomaker.app.network.TranscodedEnvelope
import com.yotomaker.app.network.TranscodedMediaInfo
import com.yotomaker.app.network.UploadUrlEnvelope
import com.yotomaker.app.network.UploadUrlInfo
import com.yotomaker.app.network.YotoApiClientFactory
import com.yotomaker.app.network.YotoApiService
import com.yotomaker.app.network.YotoContentPayload
import com.yotomaker.app.network.YotoContentResponse
import com.yotomaker.app.network.YotoIconsResponse
import com.yotomaker.app.network.YotoMyoListResponse
import com.yotomaker.app.network.YotoTranscodePoller
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class PlaylistPublishWorkerTest {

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

    private class FakeDraftStore(
        var draft: PlaylistDraftEntity,
        tracks: List<TrackDraftEntity>,
    ) : PublishDraftStore {
        private val tracksById = tracks.associateBy { it.id }.toMutableMap()

        override suspend fun getDraft(draftId: Long): PlaylistDraftEntity? = draft
        override suspend fun getTracks(draftId: Long): List<TrackDraftEntity> =
            tracksById.values.sortedBy { it.position }

        override suspend fun updateTrack(track: TrackDraftEntity) {
            tracksById[track.id] = track
        }

        override suspend fun upsertDraft(draft: PlaylistDraftEntity) {
            this.draft = draft
        }
    }

    private class FakeYotoApi(
        private val uploadServerUrl: String,
        private val returnedCardId: String = "new99",
    ) : YotoApiService {
        var getUploadUrlCalls = 0
        var lastPostedPayload: YotoContentPayload? = null

        override suspend fun getUploadUrl(): UploadUrlEnvelope {
            getUploadUrlCalls++
            return UploadUrlEnvelope(
                UploadUrlInfo(
                    uploadUrl = uploadServerUrl,
                    uploadId = "up-$getUploadUrlCalls",
                ),
            )
        }

        override suspend fun getTranscoded(uploadId: String, loudnorm: Boolean): TranscodedEnvelope =
            TranscodedEnvelope(
                transcode = TranscodedMediaInfo(
                    transcodedSha256 = "sha-$uploadId",
                    transcodedInfo = TranscodedDetails(
                        duration = 65.0,
                        fileSize = 2048L,
                        format = "mp3",
                    ),
                ),
            )

        override suspend fun createOrUpdateContent(payload: YotoContentPayload): YotoContentResponse {
            lastPostedPayload = payload
            val id = payload.cardId ?: returnedCardId
            return YotoContentResponse(cardId = id)
        }

        override suspend fun getContentList(): YotoMyoListResponse = YotoMyoListResponse()
        override suspend fun getContentById(cardId: String): YotoContentResponse = YotoContentResponse()
        override suspend fun getIcons(): YotoIconsResponse = YotoIconsResponse()
    }

    private class FakeSourceResolver(
        private val localFileProvider: (TrackDraftEntity) -> ResolvedAudioFile = {
            val file = File.createTempFile("local_", ".mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            ResolvedAudioFile(file = file, contentType = "audio/mpeg", durationSec = 30, deleteWhenDone = true)
        },
        private val rssDownloader: (TrackDraftEntity) -> Result<ResolvedAudioFile> = { Result.failure(UnsupportedOperationException()) },
    ) : AudioSourceResolver {
        override suspend fun resolveLocalOrRecording(track: TrackDraftEntity): Result<ResolvedAudioFile> =
            Result.success(localFileProvider(track))

        override suspend fun downloadRssEpisode(track: TrackDraftEntity): Result<ResolvedAudioFile> =
            rssDownloader(track)
    }

    @Test
    fun `execute skips upload for already-DONE tracks with transcodedSha256 and for EXISTING_REMOTE tracks`() = runTest {
        val draft = PlaylistDraftEntity(title = "Идемпотентен тест", editingCardId = "card1")
        val tracks = listOf(
            TrackDraftEntity(
                id = 1,
                position = 0,
                title = "Стар облачен трак",
                sourceType = TrackSourceType.EXISTING_REMOTE,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "shaOld",
                transcodedFormat = "mp3",
                transcodedSize = 1000L,
            ),
            TrackDraftEntity(
                id = 2,
                position = 1,
                title = "Вече качен локален",
                sourceType = TrackSourceType.LOCAL_FILE,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "shaAlreadyDone",
                transcodedFormat = "mp3",
                transcodedSize = 1200L,
            ),
        )
        val store = FakeDraftStore(draft, tracks)
        val api = FakeYotoApi(server.url("/up").toString())

        val executor = PublishPipelineExecutor(
            draftStore = store,
            api = api,
            audioBinaryUploader = AudioBinaryUploader(OkHttpClient()),
            transcodePoller = YotoTranscodePoller(api, backoffDelaysMs = listOf(1L), sleeper = {}),
            sourceResolver = FakeSourceResolver(),
        )

        val result = executor.execute()

        assertTrue(result is PublishResult.Success)
        assertEquals(0, api.getUploadUrlCalls)
        assertEquals(0, server.requestCount)
        assertEquals("card1", api.lastPostedPayload?.cardId)
        assertEquals(2, api.lastPostedPayload?.content?.chapters?.size)
    }

    @Test
    fun `execute downloads RSS_OFFLINE episode to temp file, uploads, polls transcode, updates Room and deletes temp file`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val rssTemp = File.createTempFile("rss_tmp_ok_", ".mp3").apply {
            writeBytes(ByteArray(128) { 7 })
        }
        val draft = PlaylistDraftEntity(title = "Подкаст приказки")
        val track = TrackDraftEntity(
            id = 10,
            position = 0,
            title = "Златната ябълка",
            sourceType = TrackSourceType.RSS_OFFLINE,
            remoteUrl = "https://anchor.fm/s/test/ep1.mp3",
            mimeType = "audio/mpeg",
        )
        val store = FakeDraftStore(draft, listOf(track))
        val api = FakeYotoApi(server.url("/signed").toString(), returnedCardId = "myo77")

        val executor = PublishPipelineExecutor(
            draftStore = store,
            api = api,
            audioBinaryUploader = AudioBinaryUploader(OkHttpClient()),
            transcodePoller = YotoTranscodePoller(api, backoffDelaysMs = listOf(1L), sleeper = {}),
            sourceResolver = FakeSourceResolver(
                rssDownloader = {
                    Result.success(
                        ResolvedAudioFile(
                            file = rssTemp,
                            contentType = "audio/mpeg",
                            durationSec = 180,
                            deleteWhenDone = true,
                        ),
                    )
                },
            ),
        )

        val result = executor.execute()

        assertTrue(result is PublishResult.Success)
        assertEquals("myo77", (result as PublishResult.Success).cardId)
        assertEquals("myo77", store.draft.publishedCardId)
        assertEquals(1, api.getUploadUrlCalls)
        val updated = store.getTracks(1L).single()
        assertEquals(TrackUploadStatus.DONE, updated.uploadStatus)
        assertEquals("sha-up-1", updated.transcodedSha256)
        assertFalse(rssTemp.exists())
    }

    @Test
    fun `execute fails cleanly without wiping completed tracks if RSS_OFFLINE download exceeds 100 MB and deletes temp file`() = runTest {
        val oversizedTemp = File.createTempFile("rss_tmp_big_", ".mp3")
        // Create sparse temp file reporting > 100 MB safely without using 100 MB RAM
        java.io.RandomAccessFile(oversizedTemp, "rw").use { raf ->
            raf.setLength(PlaylistLimitValidator.MAX_TRACK_SIZE_BYTES + 1024L)
        }

        val draft = PlaylistDraftEntity(title = "Голям подкаст")
        val doneTrack = TrackDraftEntity(
            id = 1,
            position = 0,
            title = "Завършен трак",
            sourceType = TrackSourceType.LOCAL_FILE,
            uploadStatus = TrackUploadStatus.DONE,
            transcodedSha256 = "shaKeepMe",
            transcodedFormat = "mp3",
            transcodedSize = 5_000L,
        )
        val hugeRssTrack = TrackDraftEntity(
            id = 2,
            position = 1,
            title = "Огромен епизод",
            sourceType = TrackSourceType.RSS_OFFLINE,
            remoteUrl = "https://anchor.fm/s/test/huge.mp3",
            mimeType = "audio/mpeg",
        )
        val store = FakeDraftStore(draft, listOf(doneTrack, hugeRssTrack))
        val api = FakeYotoApi(server.url("/signed").toString())

        val executor = PublishPipelineExecutor(
            draftStore = store,
            api = api,
            audioBinaryUploader = AudioBinaryUploader(OkHttpClient()),
            transcodePoller = YotoTranscodePoller(api, backoffDelaysMs = listOf(1L), sleeper = {}),
            sourceResolver = FakeSourceResolver(
                rssDownloader = {
                    Result.success(
                        ResolvedAudioFile(
                            file = oversizedTemp,
                            contentType = "audio/mpeg",
                            durationSec = 1000,
                            deleteWhenDone = true,
                        ),
                    )
                },
            ),
        )

        val result = executor.execute()

        assertTrue(result is PublishResult.Failure)
        assertTrue((result as PublishResult.Failure).message.contains("100 MB"))
        assertEquals(0, api.getUploadUrlCalls)
        assertFalse(oversizedTemp.exists())

        val tracksAfter = store.getTracks(1L)
        assertEquals(TrackUploadStatus.DONE, tracksAfter[0].uploadStatus)
        assertEquals("shaKeepMe", tracksAfter[0].transcodedSha256)
        assertEquals(TrackUploadStatus.FAILED, tracksAfter[1].uploadStatus)
        assertNotNull(tracksAfter[1].errorMessage)
    }

    @Test
    fun `execute sends POST content with editingCardId when updating existing playlist and stores returned cardId`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val localTemp = File.createTempFile("voice_", ".m4a").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        val draft = PlaylistDraftEntity(
            title = "Обновен плейлист",
            editingCardId = "edit42",
        )
        val tracks = listOf(
            TrackDraftEntity(
                id = 1,
                position = 0,
                title = "Нов гласов запис",
                sourceType = TrackSourceType.VOICE_RECORDING,
                localUriOrPath = localTemp.absolutePath,
                mimeType = "audio/mp4",
            ),
        )
        val store = FakeDraftStore(draft, tracks)
        val api = FakeYotoApi(server.url("/signed").toString())

        val executor = PublishPipelineExecutor(
            draftStore = store,
            api = api,
            audioBinaryUploader = AudioBinaryUploader(OkHttpClient()),
            transcodePoller = YotoTranscodePoller(api, backoffDelaysMs = listOf(1L), sleeper = {}),
            sourceResolver = FakeSourceResolver(
                localFileProvider = {
                    ResolvedAudioFile(
                        file = localTemp,
                        contentType = "audio/mp4",
                        durationSec = 45,
                        deleteWhenDone = true,
                    )
                },
            ),
        )

        val result = executor.execute()

        assertTrue(result is PublishResult.Success)
        assertEquals("edit42", api.lastPostedPayload?.cardId)
        assertEquals("edit42", store.draft.publishedCardId)
    }

    @Test
    fun `execute uploads converted m4a with audio mp4 content type for opus track and cleans temp file`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val convertedTemp = File.createTempFile("conv_tmp_", ".m4a").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }

        val draft = PlaylistDraftEntity(title = "Opus приказка")
        val tracks = listOf(
            TrackDraftEntity(
                id = 9,
                position = 0,
                title = "Горска приказка",
                sourceType = TrackSourceType.LOCAL_FILE,
                localUriOrPath = "/tmp/fake.opus",
                mimeType = "audio/opus",
            ),
        )
        val store = FakeDraftStore(draft, tracks)
        val api = FakeYotoApi(server.url("/signed").toString(), returnedCardId = "opus9")

        val progressMessages = mutableListOf<String>()
        val executor = PublishPipelineExecutor(
            draftStore = store,
            api = api,
            audioBinaryUploader = AudioBinaryUploader(OkHttpClient()),
            transcodePoller = YotoTranscodePoller(api, backoffDelaysMs = listOf(1L), sleeper = {}),
            sourceResolver = FakeSourceResolver(
                localFileProvider = {
                    ResolvedAudioFile(
                        file = convertedTemp,
                        contentType = "audio/mp4",
                        durationSec = 120,
                        deleteWhenDone = true,
                    )
                },
            ),
        )

        val result = executor.execute { _, _, msg -> progressMessages += msg }

        assertTrue(result is PublishResult.Success)
        assertTrue(progressMessages.any { it.contains("Конвертиране") })
        val putRequest = server.takeRequest()
        assertTrue(putRequest.getHeader("Content-Type").orEmpty().startsWith("audio/mp4"))
        assertFalse(convertedTemp.exists())
    }
}
