package com.yotomaker.app.ui.create

import androidx.work.WorkInfo
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import com.yotomaker.app.data.cloud.PodcastFeedEntity
import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import com.yotomaker.app.data.cloud.TrackUploadStatus
import com.yotomaker.app.media.ImportedLocalAudio
import com.yotomaker.app.media.LocalAudioMetadata
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.network.TranscodedEnvelope
import com.yotomaker.app.network.UploadUrlEnvelope
import com.yotomaker.app.network.YotoApiService
import com.yotomaker.app.network.YotoChapterDto
import com.yotomaker.app.network.YotoContentBody
import com.yotomaker.app.network.YotoContentPayload
import com.yotomaker.app.network.YotoContentResponse
import com.yotomaker.app.network.YotoDisplayDto
import com.yotomaker.app.network.YotoIconsResponse
import com.yotomaker.app.network.YotoMyoListResponse
import com.yotomaker.app.network.YotoTrackDto
import com.yotomaker.app.radio.RadioStreamValidator
import com.yotomaker.app.worker.PlaylistPublishEnqueuer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class CreatePlaylistViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeDraftRepository : CreateDraftRepository {
        private val draftState = MutableStateFlow<PlaylistDraftEntity?>(PlaylistDraftEntity())
        private val tracksState = MutableStateFlow<List<TrackDraftEntity>>(emptyList())
        private var nextTrackId = 1L

        override fun observeDraft(): Flow<PlaylistDraftEntity?> = draftState.asStateFlow()
        override fun observeTracks(): Flow<List<TrackDraftEntity>> = tracksState.asStateFlow()

        override suspend fun getOrCreateDraft(): PlaylistDraftEntity =
            draftState.value ?: PlaylistDraftEntity().also { draftState.value = it }

        override suspend fun getTracks(): List<TrackDraftEntity> = tracksState.value

        override suspend fun upsertDraft(draft: PlaylistDraftEntity) {
            draftState.value = draft
        }

        override suspend fun insertTrack(track: TrackDraftEntity): Long {
            val id = if (track.id == 0L) nextTrackId++ else track.id
            tracksState.value = tracksState.value + track.copy(id = id)
            return id
        }

        override suspend fun updateTrack(track: TrackDraftEntity) {
            tracksState.value = tracksState.value.map { if (it.id == track.id) track else it }
        }

        override suspend fun deleteTrack(trackId: Long) {
            tracksState.value = tracksState.value.filterNot { it.id == trackId }
        }

        override suspend fun updateTrackPositions(tracks: List<TrackDraftEntity>) {
            tracksState.value = tracks
        }

        override suspend fun replaceDraftAndTracks(draft: PlaylistDraftEntity, tracks: List<TrackDraftEntity>) {
            draftState.value = draft
            tracksState.value = tracks.mapIndexed { index, t ->
                t.copy(id = if (t.id == 0L) nextTrackId++ else t.id, position = index)
            }
        }
    }

    private class FakeApiService : YotoApiService {
        var detailPayload: YotoContentPayload? = null

        override suspend fun getUploadUrl(): UploadUrlEnvelope =
            error("Not needed")

        override suspend fun getTranscoded(uploadId: String, loudnorm: Boolean): TranscodedEnvelope =
            error("Not needed")

        override suspend fun createOrUpdateContent(payload: YotoContentPayload): YotoContentResponse =
            YotoContentResponse(cardId = "created1")

        override suspend fun getContentList(): YotoMyoListResponse = YotoMyoListResponse()

        override suspend fun getContentById(cardId: String): YotoContentResponse =
            YotoContentResponse(card = detailPayload)

        override suspend fun getIcons(): YotoIconsResponse = YotoIconsResponse()
    }

    private class FakePublishEnqueuer : PlaylistPublishEnqueuer {
        private val workFlow = MutableStateFlow<WorkInfo?>(null)
        override fun enqueuePublish(draftId: Long): UUID = UUID.randomUUID()
        override fun observePublishWork(): Flow<WorkInfo?> = workFlow.asStateFlow()
    }

    private class FakeLocalAudioHandler(
        private val resultsByIndex: ArrayDeque<Result<ImportedLocalAudio>> = ArrayDeque(),
    ) : LocalAudioHandler {
        override fun importUri(uriString: String): Result<ImportedLocalAudio> =
            resultsByIndex.removeFirstOrNull()
                ?: Result.failure(IllegalArgumentException("Липсва тест вход"))

        override fun inspectFile(file: File, customTitle: String?): Result<LocalAudioMetadata> =
            Result.success(
                LocalAudioMetadata(
                    title = customTitle ?: "Запис",
                    format = "m4a",
                    mimeType = "audio/mp4",
                    durationSec = 20,
                    fileSizeBytes = 10_000L,
                ),
            )
    }

    private fun buildViewModel(
        draftRepo: FakeDraftRepository = FakeDraftRepository(),
        api: FakeApiService = FakeApiService(),
        localHandler: FakeLocalAudioHandler = FakeLocalAudioHandler(),
    ): CreatePlaylistViewModel = CreatePlaylistViewModel(
        draftRepository = draftRepo,
        apiService = api,
        localAudioHandler = localHandler,
        limitValidator = PlaylistLimitValidator(),
        radioValidator = RadioStreamValidator(),
        publishEnqueuer = FakePublishEnqueuer(),
        isSignedInFlow = MutableStateFlow(true),
        clientIdFlow = MutableStateFlow("client-123"),
        experimentalHttpRadioFlow = MutableStateFlow(false),
        podcastFeedsFlow = MutableStateFlow(emptyList<PodcastFeedEntity>()),
        ensurePodcastsSeeded = {},
        fetchPodcastEpisodes = { Result.success(emptyList()) },
        addCustomPodcastFeed = { _, _ -> Result.success(1L) },
        deleteCustomPodcastFeed = {},
        ioDispatcher = testDispatcher,
        clock = { 1000L },
    )

    @Test
    fun `loadExistingPlaylist populates editingCardId and EXISTING_REMOTE tracks from GET content`() = runTest {
        val api = FakeApiService().apply {
            detailPayload = YotoContentPayload(
                cardId = "myo55",
                title = "Вечерни приказки",
                content = YotoContentBody(
                    chapters = listOf(
                        YotoChapterDto(
                            key = "01",
                            title = "Глава 1",
                            display = YotoDisplayDto(icon16x16 = "yoto:#moon"),
                            tracks = listOf(
                                YotoTrackDto(
                                    key = "01",
                                    title = "Сънчо",
                                    trackUrl = "yoto:#shaSuncho",
                                    type = "audio",
                                    format = "mp3",
                                    duration = 150,
                                    fileSize = 1_500_000L,
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
        val vm = buildViewModel(api = api)
        advanceUntilIdle()

        vm.loadExistingPlaylist("myo55")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("myo55", state.draft.editingCardId)
        assertEquals("Вечерни приказки", state.draft.title)
        assertEquals(1, state.tracks.size)
        assertEquals(TrackSourceType.EXISTING_REMOTE, state.tracks[0].sourceType)
        assertEquals(TrackUploadStatus.DONE, state.tracks[0].uploadStatus)
        assertEquals("shaSuncho", state.tracks[0].transcodedSha256)
    }

    @Test
    fun `startNewPlaylist clears editingCardId and all tracks so subsequent publish creates new card`() = runTest {
        val repo = FakeDraftRepository()
        repo.replaceDraftAndTracks(
            PlaylistDraftEntity(title = "Стар", editingCardId = "old1", publishedCardId = "old1"),
            listOf(
                TrackDraftEntity(
                    position = 0,
                    title = "Трак",
                    sourceType = TrackSourceType.EXISTING_REMOTE,
                    uploadStatus = TrackUploadStatus.DONE,
                    transcodedSha256 = "sha1",
                ),
            ),
        )
        val vm = buildViewModel(draftRepo = repo)
        advanceUntilIdle()

        vm.startNewPlaylist()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.draft.editingCardId)
        assertNull(state.draft.publishedCardId)
        assertEquals("", state.draft.title)
        assertTrue(state.tracks.isEmpty())
    }

    @Test
    fun `addLocalFiles appends validated tracks and surfaces error message for unsupported format`() = runTest {
        val tmpMp3 = File.createTempFile("song_", ".mp3").apply { deleteOnExit() }
        val localHandler = FakeLocalAudioHandler(
            ArrayDeque(
                listOf(
                    Result.success(
                        ImportedLocalAudio(
                            file = tmpMp3,
                            metadata = LocalAudioMetadata(
                                title = "Зайченцето бяло",
                                format = "mp3",
                                mimeType = "audio/mpeg",
                                durationSec = 90,
                                fileSizeBytes = 900_000L,
                            ),
                        ),
                    ),
                    Result.failure(IllegalArgumentException("Форматът „flac“ не се поддържа директно.")),
                ),
            ),
        )
        val vm = buildViewModel(localHandler = localHandler)
        advanceUntilIdle()

        vm.addLocalFileUris(listOf("content://test/1", "content://test/2"))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(1, state.tracks.size)
        assertEquals("Зайченцето бяло", state.tracks[0].title)
        assertEquals(TrackSourceType.LOCAL_FILE, state.tracks[0].sourceType)
        assertTrue(state.errorMessage.orEmpty().contains("flac"))
    }

    @Test
    fun `onCloneToBlankCardClick invokes navigation callback with title and publishedCardId`() = runTest {
        val repo = FakeDraftRepository()
        repo.replaceDraftAndTracks(
            PlaylistDraftEntity(
                title = "Български песнички",
                publishedCardId = "card77",
            ),
            emptyList(),
        )
        val vm = buildViewModel(draftRepo = repo)
        advanceUntilIdle()

        var capturedTitle: String? = null
        var capturedCardId: String? = null
        vm.onCloneToBlankCardClick { title, cardId ->
            capturedTitle = title
            capturedCardId = cardId
        }

        assertEquals("Български песнички", capturedTitle)
        assertEquals("card77", capturedCardId)
    }
}
