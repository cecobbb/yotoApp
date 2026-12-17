package com.yotomaker.app.ui.create

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.yotomaker.app.AppContainer
import com.yotomaker.app.data.cloud.DraftDao
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import com.yotomaker.app.data.cloud.PodcastFeedEntity
import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import com.yotomaker.app.data.cloud.TrackUploadStatus
import com.yotomaker.app.data.cloud.YotoContentMapper
import com.yotomaker.app.media.ImportedLocalAudio
import com.yotomaker.app.media.LocalAudioInspector
import com.yotomaker.app.media.LocalAudioMetadata
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.network.YotoAuthExpiredException
import com.yotomaker.app.network.YotoApiService
import com.yotomaker.app.network.YotoCardSummaryDto
import com.yotomaker.app.network.YotoContentPayload
import com.yotomaker.app.network.YotoIconDto
import com.yotomaker.app.podcasts.RssEpisode
import com.yotomaker.app.radio.RadioStreamValidator
import com.yotomaker.app.worker.PlaylistPublishEnqueuer
import com.yotomaker.app.worker.PlaylistPublishWorker
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Persistence contract for the active playlist draft editor so [CreatePlaylistViewModel]
 * can be unit-tested on pure JVM.
 */
interface CreateDraftRepository {
    fun observeDraft(): Flow<PlaylistDraftEntity?>
    fun observeTracks(): Flow<List<TrackDraftEntity>>
    suspend fun getOrCreateDraft(): PlaylistDraftEntity
    suspend fun getTracks(): List<TrackDraftEntity>
    suspend fun upsertDraft(draft: PlaylistDraftEntity)
    suspend fun insertTrack(track: TrackDraftEntity): Long
    suspend fun updateTrack(track: TrackDraftEntity)
    suspend fun deleteTrack(trackId: Long)
    suspend fun updateTrackPositions(tracks: List<TrackDraftEntity>)
    suspend fun replaceDraftAndTracks(draft: PlaylistDraftEntity, tracks: List<TrackDraftEntity>)
}

class RoomCreateDraftRepository(
    private val dao: DraftDao,
) : CreateDraftRepository {
    override fun observeDraft(): Flow<PlaylistDraftEntity?> = dao.observeDraft()
    override fun observeTracks(): Flow<List<TrackDraftEntity>> = dao.observeTracks()

    override suspend fun getOrCreateDraft(): PlaylistDraftEntity {
        val existing = dao.getDraft()
        if (existing != null) return existing
        val created = PlaylistDraftEntity(id = PlaylistDraftEntity.DEFAULT_DRAFT_ID)
        dao.upsertDraft(created)
        return created
    }

    override suspend fun getTracks(): List<TrackDraftEntity> = dao.getTracks()
    override suspend fun upsertDraft(draft: PlaylistDraftEntity) = dao.upsertDraft(draft)
    override suspend fun insertTrack(track: TrackDraftEntity): Long = dao.insertTrack(track)
    override suspend fun updateTrack(track: TrackDraftEntity) = dao.updateTrack(track)
    override suspend fun deleteTrack(trackId: Long) = dao.deleteTrack(trackId)
    override suspend fun updateTrackPositions(tracks: List<TrackDraftEntity>) = dao.updateTrackPositions(tracks)
    override suspend fun replaceDraftAndTracks(draft: PlaylistDraftEntity, tracks: List<TrackDraftEntity>) =
        dao.replaceDraftAndTracks(draft, tracks)
}

/**
 * Pure-JVM testable abstraction over Android URI / File audio metadata inspection.
 */
interface LocalAudioHandler {
    fun importUri(uriString: String): Result<ImportedLocalAudio>
    fun inspectFile(file: File, customTitle: String? = null): Result<LocalAudioMetadata>
}

class AndroidLocalAudioHandler(
    private val inspector: LocalAudioInspector,
) : LocalAudioHandler {
    override fun importUri(uriString: String): Result<ImportedLocalAudio> =
        inspector.importUri(Uri.parse(uriString))

    override fun inspectFile(file: File, customTitle: String?): Result<LocalAudioMetadata> =
        inspector.inspectFile(file, customTitle)
}

data class CreateUiState(
    val draft: PlaylistDraftEntity = PlaylistDraftEntity(),
    val tracks: List<TrackDraftEntity> = emptyList(),
    val isSignedIn: Boolean = false,
    val clientId: String = "",
    val experimentalHttpRadio: Boolean = false,
    val isPublishing: Boolean = false,
    val publishProgressText: String? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val myPlaylists: List<YotoCardSummaryDto> = emptyList(),
    val isLoadingMyPlaylists: Boolean = false,
    val myPlaylistsError: String? = null,
    val podcastFeeds: List<PodcastFeedEntity> = emptyList(),
    val selectedPodcastFeed: PodcastFeedEntity? = null,
    val podcastEpisodes: List<RssEpisode> = emptyList(),
    val isLoadingEpisodes: Boolean = false,
    val episodesError: String? = null,
    val availableIcons: List<YotoIconDto> = emptyList(),
    val isLoadingIcons: Boolean = false,
) {
    val totalOfflineBytes: Long
        get() = tracks.sumOf { track ->
            val isStream = track.sourceType == TrackSourceType.RADIO_STREAM ||
                track.sourceType == TrackSourceType.RSS_STREAM ||
                (track.sourceType == TrackSourceType.EXISTING_REMOTE && track.transcodedSha256.isNullOrBlank())
            if (isStream) 0L else (track.transcodedSize ?: track.fileSizeBytes ?: 0L).coerceAtLeast(0L)
        }

    val isRadioCard: Boolean
        get() = tracks.any { it.sourceType == TrackSourceType.RADIO_STREAM }
}

/**
 * State coordinator for Phase 2 playlist authoring, cloud playlist editing, audio sources,
 * background publishing, and handoff into the Phase 1 NFC Clone Wizard.
 */
class CreatePlaylistViewModel(
    private val draftRepository: CreateDraftRepository,
    private val apiService: YotoApiService,
    private val localAudioHandler: LocalAudioHandler,
    private val limitValidator: PlaylistLimitValidator,
    private val radioValidator: RadioStreamValidator,
    private val publishEnqueuer: PlaylistPublishEnqueuer,
    private val isSignedInFlow: StateFlow<Boolean>,
    private val clientIdFlow: StateFlow<String>,
    private val experimentalHttpRadioFlow: StateFlow<Boolean>,
    private val podcastFeedsFlow: Flow<List<PodcastFeedEntity>>,
    private val ensurePodcastsSeeded: suspend () -> Unit,
    private val fetchPodcastEpisodes: suspend (String) -> Result<List<RssEpisode>>,
    private val addCustomPodcastFeed: suspend (String, String) -> Result<Long>,
    private val deleteCustomPodcastFeed: suspend (Long) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CreateUiState(
            isSignedIn = isSignedInFlow.value,
            clientId = clientIdFlow.value,
            experimentalHttpRadio = experimentalHttpRadioFlow.value,
        ),
    )
    val uiState: StateFlow<CreateUiState> = _uiState.asStateFlow()

    private val draftWriteMutex = Mutex()

    @Volatile
    private var pendingTitleWrites: Int = 0

    @Volatile
    private var activePublishWorkId: UUID? = null
    private val handledTerminalWorkIds = mutableSetOf<UUID>()

    init {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                ensurePodcastsSeeded()
                draftRepository.getOrCreateDraft()
            }
        }
        viewModelScope.launch {
            draftRepository.observeDraft().collect { draft ->
                if (draft != null) {
                    _uiState.update { current ->
                        val resolvedDraft = if (pendingTitleWrites > 0) {
                            draft.copy(title = current.draft.title)
                        } else {
                            draft
                        }
                        current.copy(draft = resolvedDraft)
                    }
                }
            }
        }
        viewModelScope.launch {
            draftRepository.observeTracks().collect { tracks ->
                _uiState.update { it.copy(tracks = tracks) }
            }
        }
        viewModelScope.launch {
            podcastFeedsFlow.collect { feeds ->
                _uiState.update { it.copy(podcastFeeds = feeds) }
            }
        }
        viewModelScope.launch {
            isSignedInFlow.collect { signedIn ->
                _uiState.update { it.copy(isSignedIn = signedIn) }
            }
        }
        viewModelScope.launch {
            clientIdFlow.collect { clientId ->
                _uiState.update { it.copy(clientId = clientId) }
            }
        }
        viewModelScope.launch {
            experimentalHttpRadioFlow.collect { enabled ->
                _uiState.update { it.copy(experimentalHttpRadio = enabled) }
            }
        }
        viewModelScope.launch {
            publishEnqueuer.observePublishWork().collect { workInfo ->
                handleWorkInfo(workInfo)
            }
        }
    }

    private fun handleWorkInfo(workInfo: WorkInfo?) {
        if (workInfo == null) return
        when (workInfo.state) {
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.RUNNING,
            WorkInfo.State.BLOCKED, -> {
                activePublishWorkId = workInfo.id
                val text = workInfo.progress.getString(PlaylistPublishWorker.KEY_PROGRESS_TEXT)
                    ?: "Качване в Yoto..."
                _uiState.update {
                    it.copy(
                        isPublishing = true,
                        publishProgressText = text,
                        errorMessage = null,
                    )
                }
            }
            WorkInfo.State.SUCCEEDED -> {
                if (workInfo.id != activePublishWorkId || !handledTerminalWorkIds.add(workInfo.id)) {
                    return
                }
                _uiState.update {
                    it.copy(
                        isPublishing = false,
                        publishProgressText = null,
                        statusMessage = "Плейлистът е публикуван в Yoto.",
                    )
                }
            }
            WorkInfo.State.FAILED -> {
                val hasFailedTrackAfterRestart = activePublishWorkId == null &&
                    _uiState.value.tracks.any { it.uploadStatus == TrackUploadStatus.FAILED }
                val shouldHandle = (workInfo.id == activePublishWorkId || hasFailedTrackAfterRestart) &&
                    handledTerminalWorkIds.add(workInfo.id)
                if (!shouldHandle) {
                    return
                }
                val error = workInfo.outputData.getString(PlaylistPublishWorker.KEY_ERROR_MESSAGE)
                    ?: "Неуспешно публикуване в Yoto."
                _uiState.update {
                    it.copy(
                        isPublishing = false,
                        publishProgressText = null,
                        errorMessage = error,
                    )
                }
            }
            WorkInfo.State.CANCELLED -> {
                if (workInfo.id != activePublishWorkId || !handledTerminalWorkIds.add(workInfo.id)) {
                    return
                }
                _uiState.update {
                    it.copy(
                        isPublishing = false,
                        publishProgressText = null,
                    )
                }
            }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    fun updateTitle(title: String) {
        if (_uiState.value.isPublishing) return
        val clipped = title.take(PlaylistLimitValidator.MAX_TITLE_LENGTH)
        val now = clock()
        pendingTitleWrites++
        _uiState.update {
            it.copy(
                draft = it.draft.copy(title = clipped, publishedCardId = null, updatedAt = now),
            )
        }
        viewModelScope.launch {
            try {
                draftWriteMutex.withLock {
                    val latestTitle = _uiState.value.draft.title
                    withContext(ioDispatcher) {
                        val base = draftRepository.getOrCreateDraft()
                        draftRepository.upsertDraft(
                            base.copy(title = latestTitle, publishedCardId = null, updatedAt = clock()),
                        )
                    }
                }
            } finally {
                pendingTitleWrites = (pendingTitleWrites - 1).coerceAtLeast(0)
            }
        }
    }

    fun selectCoverIcon(icon16x16: String?) {
        if (_uiState.value.isPublishing) return
        viewModelScope.launch {
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    val base = draftRepository.getOrCreateDraft()
                    val updated = base.copy(
                        coverIcon16x16 = icon16x16,
                        publishedCardId = null,
                        updatedAt = clock(),
                    )
                    draftRepository.upsertDraft(updated)
                }
            }
        }
    }

    fun selectTrackIcon(trackId: Long, icon16x16: String?) {
        if (_uiState.value.isPublishing) return
        val target = _uiState.value.tracks.firstOrNull { it.id == trackId } ?: return
        viewModelScope.launch {
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    draftRepository.updateTrack(target.copy(icon16x16 = icon16x16))
                    clearPublishedCardIdLocked()
                }
            }
        }
    }

    fun loadMyPlaylists() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoadingMyPlaylists = true, myPlaylistsError = null)
            }
            val result = withContext(ioDispatcher) {
                runCatching { apiService.getContentList().cards }
            }
            result.fold(
                onSuccess = { cards ->
                    _uiState.update {
                        it.copy(isLoadingMyPlaylists = false, myPlaylists = cards)
                    }
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    _uiState.update {
                        it.copy(
                            isLoadingMyPlaylists = false,
                            myPlaylistsError = error.message ?: "Грешка при зареждане на Yoto плейлистите.",
                        )
                    }
                },
            )
        }
    }

    fun loadExistingPlaylist(cardId: String) {
        if (_uiState.value.isPublishing) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoadingMyPlaylists = true, myPlaylistsError = null, errorMessage = null)
            }
            val payloadResult = withContext(ioDispatcher) {
                runCatching {
                    val detail = try {
                        apiService.getContentById(cardId).resolvedPayload()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (auth: YotoAuthExpiredException) {
                        throw auth
                    } catch (_: Throwable) {
                        null
                    }
                    if (detail != null) {
                        detail.copy(cardId = detail.cardId ?: cardId)
                    } else {
                        val fallback = _uiState.value.myPlaylists.firstOrNull { it.cardId == cardId }
                            ?: error("Плейлистът $cardId не може да бъде зареден.")
                        YotoContentPayload(
                            cardId = fallback.cardId,
                            title = fallback.title,
                            content = fallback.content ?: error("Плейлистът няма данни за тракове."),
                            metadata = fallback.metadata,
                        )
                    }
                }
            }

            payloadResult.fold(
                onSuccess = { payload ->
                    val (draft, tracks) = YotoContentMapper.fromYotoContent(payload, nowMs = clock())
                    draftWriteMutex.withLock {
                        withContext(ioDispatcher) {
                            draftRepository.replaceDraftAndTracks(draft, tracks)
                        }
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingMyPlaylists = false,
                            statusMessage = "Зареден плейлист „${draft.title}“ за редакция.",
                        )
                    }
                },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    val msg = error.message ?: "Неуспешно отваряне на плейлиста."
                    _uiState.update {
                        it.copy(
                            isLoadingMyPlaylists = false,
                            myPlaylistsError = msg,
                            errorMessage = msg,
                        )
                    }
                },
            )
        }
    }

    fun startNewPlaylist() {
        viewModelScope.launch {
            val emptyDraft = PlaylistDraftEntity(
                id = PlaylistDraftEntity.DEFAULT_DRAFT_ID,
                title = "",
                editingCardId = null,
                coverIcon16x16 = null,
                publishedCardId = null,
                updatedAt = clock(),
            )
            withContext(ioDispatcher) {
                draftRepository.replaceDraftAndTracks(emptyDraft, emptyList())
            }
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    statusMessage = "Започнат е нов празен плейлист.",
                )
            }
        }
    }

    fun addLocalFiles(uris: List<Uri>) {
        addLocalFileUris(uris.map { it.toString() })
    }

    fun addLocalFileUris(uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        if (_uiState.value.isPublishing) {
            _uiState.update { it.copy(errorMessage = "Изчакайте текущото качване да приключи.") }
            return
        }
        viewModelScope.launch {
            val errors = mutableListOf<String>()
            var addedCount = 0

            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    val existingTracks = draftRepository.getTracks()
                    if (existingTracks.any { it.sourceType == TrackSourceType.RADIO_STREAM }) {
                        errors += "Радио картата не може да се смесва с аудио файлове. Натиснете [+Нов]."
                        return@withContext
                    }
                    val baseDraft = draftRepository.getOrCreateDraft()
                    var nextPos = (existingTracks.maxOfOrNull { it.position } ?: -1) + 1
                    var suggestedTitle = baseDraft.title

                    for (uriString in uriStrings) {
                        val importedResult = localAudioHandler.importUri(uriString)
                        importedResult.fold(
                            onSuccess = { imported ->
                                val track = TrackDraftEntity(
                                    draftId = baseDraft.id,
                                    position = nextPos++,
                                    title = imported.metadata.title,
                                    sourceType = TrackSourceType.LOCAL_FILE,
                                    localUriOrPath = imported.file.absolutePath,
                                    mimeType = imported.metadata.mimeType,
                                    durationSec = imported.metadata.durationSec,
                                    fileSizeBytes = imported.metadata.fileSizeBytes,
                                )
                                draftRepository.insertTrack(track)
                                if (suggestedTitle.isBlank()) {
                                    suggestedTitle = imported.metadata.title.take(PlaylistLimitValidator.MAX_TITLE_LENGTH)
                                }
                                addedCount++
                            },
                            onFailure = { error ->
                                errors += (error.message ?: "Неподдържан файл.")
                            },
                        )
                    }

                    if (addedCount > 0 && (baseDraft.title.isBlank() || baseDraft.publishedCardId != null)) {
                        draftRepository.upsertDraft(
                            baseDraft.copy(
                                title = baseDraft.title.ifBlank { suggestedTitle },
                                publishedCardId = null,
                                updatedAt = clock(),
                            ),
                        )
                    }
                }
            }

            _uiState.update {
                it.copy(
                    errorMessage = errors.firstOrNull(),
                    statusMessage = if (addedCount > 0) "Добавени тракове: $addedCount." else null,
                )
            }
        }
    }

    fun addRecordedFile(file: File, title: String) {
        if (_uiState.value.isPublishing) {
            _uiState.update { it.copy(errorMessage = "Изчакайте текущото качване да приключи.") }
            return
        }
        viewModelScope.launch {
            val metaResult = withContext(ioDispatcher) {
                localAudioHandler.inspectFile(file, title)
            }
            metaResult.fold(
                onSuccess = { meta ->
                    var radioConflict = false
                    draftWriteMutex.withLock {
                        withContext(ioDispatcher) {
                            val existingTracks = draftRepository.getTracks()
                            if (existingTracks.any { it.sourceType == TrackSourceType.RADIO_STREAM }) {
                                radioConflict = true
                                return@withContext
                            }
                            val draft = draftRepository.getOrCreateDraft()
                            val nextPos = (existingTracks.maxOfOrNull { it.position } ?: -1) + 1
                            draftRepository.insertTrack(
                                TrackDraftEntity(
                                    draftId = draft.id,
                                    position = nextPos,
                                    title = meta.title,
                                    sourceType = TrackSourceType.VOICE_RECORDING,
                                    localUriOrPath = file.absolutePath,
                                    mimeType = meta.mimeType,
                                    durationSec = meta.durationSec,
                                    fileSizeBytes = meta.fileSizeBytes,
                                ),
                            )
                            if (draft.title.isBlank() || draft.publishedCardId != null) {
                                draftRepository.upsertDraft(
                                    draft.copy(
                                        title = draft.title.ifBlank { meta.title },
                                        publishedCardId = null,
                                        updatedAt = clock(),
                                    ),
                                )
                            }
                        }
                    }
                    _uiState.update {
                        if (radioConflict) {
                            it.copy(errorMessage = "Радио картата не може да се смесва с гласов запис. Натиснете [+Нов].")
                        } else {
                            it.copy(errorMessage = null, statusMessage = "Добавен запис „${meta.title}“.")
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Невалиден аудио запис.")
                    }
                },
            )
        }
    }

    fun selectPodcastFeed(feed: PodcastFeedEntity) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedPodcastFeed = feed,
                    isLoadingEpisodes = true,
                    episodesError = null,
                    podcastEpisodes = emptyList(),
                )
            }
            val result = withContext(ioDispatcher) { fetchPodcastEpisodes(feed.rssUrl) }
            result.fold(
                onSuccess = { episodes ->
                    _uiState.update {
                        it.copy(isLoadingEpisodes = false, podcastEpisodes = episodes)
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isLoadingEpisodes = false,
                            episodesError = err.message ?: "Неуспешно зареждане на епизодите.",
                        )
                    }
                },
            )
        }
    }

    fun clearSelectedPodcastFeed() {
        _uiState.update {
            it.copy(selectedPodcastFeed = null, podcastEpisodes = emptyList(), episodesError = null)
        }
    }

    fun addCustomPodcast(title: String, rssUrl: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(episodesError = null) }
            val result = withContext(ioDispatcher) { addCustomPodcastFeed(title, rssUrl) }
            result.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(episodesError = err.message ?: "Неуспешно добавяне на RSS адрес.")
                }
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "RSS подкастът е добавен.") }
            }
        }
    }

    fun deleteCustomPodcast(id: Long) {
        viewModelScope.launch {
            withContext(ioDispatcher) { deleteCustomPodcastFeed(id) }
        }
    }

    fun addPodcastEpisode(episode: RssEpisode, offline: Boolean) {
        if (_uiState.value.isPublishing) {
            _uiState.update { it.copy(errorMessage = "Изчакайте текущото качване да приключи.") }
            return
        }
        viewModelScope.launch {
            if (offline) {
                val durationOk = (episode.durationSec ?: 0) <= PlaylistLimitValidator.MAX_TRACK_DURATION_SEC
                val sizeOk = (episode.lengthBytes ?: 0L) <= PlaylistLimitValidator.MAX_TRACK_SIZE_BYTES
                if (!durationOk) {
                    _uiState.update {
                        it.copy(errorMessage = "Епизодът надвишава 60 мин. — опитайте като онлайн стрийм.")
                    }
                    return@launch
                }
                if (!sizeOk) {
                    _uiState.update {
                        it.copy(errorMessage = "Епизодът надвишава 100 MB за офлайн Yoto карта.")
                    }
                    return@launch
                }
            }

            var radioConflict = false
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    val existingTracks = draftRepository.getTracks()
                    if (existingTracks.any { it.sourceType == TrackSourceType.RADIO_STREAM }) {
                        radioConflict = true
                        return@withContext
                    }
                    val draft = draftRepository.getOrCreateDraft()
                    val nextPos = (existingTracks.maxOfOrNull { it.position } ?: -1) + 1
                    draftRepository.insertTrack(
                        TrackDraftEntity(
                            draftId = draft.id,
                            position = nextPos,
                            title = episode.title,
                            sourceType = if (offline) TrackSourceType.RSS_OFFLINE else TrackSourceType.RSS_STREAM,
                            remoteUrl = episode.audioUrl,
                            mimeType = episode.mimeType ?: "audio/mpeg",
                            durationSec = episode.durationSec,
                            fileSizeBytes = episode.lengthBytes,
                        ),
                    )
                    if (draft.title.isBlank() || draft.publishedCardId != null) {
                        draftRepository.upsertDraft(
                            draft.copy(
                                title = draft.title.ifBlank { episode.title.take(PlaylistLimitValidator.MAX_TITLE_LENGTH) },
                                publishedCardId = null,
                                updatedAt = clock(),
                            ),
                        )
                    }
                }
            }
            _uiState.update {
                if (radioConflict) {
                    it.copy(errorMessage = "Радио картата не може да се смесва с подкаст епизоди. Натиснете [+Нов].")
                } else {
                    it.copy(errorMessage = null, statusMessage = "Добавен епизод „${episode.title}“.")
                }
            }
        }
    }

    fun addRadioStream(
        title: String,
        url: String,
        format: String,
    ) {
        if (_uiState.value.isPublishing) {
            _uiState.update { it.copy(errorMessage = "Изчакайте текущото качване да приключи.") }
            return
        }
        viewModelScope.launch {
            val urlCheck = radioValidator.validateCustomStreamUrl(
                url = url,
                allowExperimentalHttp = _uiState.value.experimentalHttpRadio,
            )
            urlCheck.fold(
                onSuccess = { validUrl ->
                    val resolvedTitle = title.trim().ifEmpty { "Детско радио" }
                        .take(PlaylistLimitValidator.MAX_TITLE_LENGTH)
                    var nonRadioConflict = false
                    draftWriteMutex.withLock {
                        withContext(ioDispatcher) {
                            val existingTracks = draftRepository.getTracks()
                            if (existingTracks.any { it.sourceType != TrackSourceType.RADIO_STREAM }) {
                                nonRadioConflict = true
                                return@withContext
                            }
                            val draft = draftRepository.getOrCreateDraft()
                            val updatedDraft = draft.copy(
                                title = draft.title.ifBlank { resolvedTitle },
                                publishedCardId = null,
                                updatedAt = clock(),
                            )
                            val radioTrack = TrackDraftEntity(
                                draftId = draft.id,
                                position = 0,
                                title = resolvedTitle,
                                sourceType = TrackSourceType.RADIO_STREAM,
                                remoteUrl = validUrl,
                                mimeType = format,
                                transcodedFormat = format,
                            )
                            draftRepository.replaceDraftAndTracks(updatedDraft, listOf(radioTrack))
                        }
                    }
                    _uiState.update {
                        if (nonRadioConflict) {
                            it.copy(
                                errorMessage = "Радио картата е самостоятелна — натиснете [+Нов] или изтрийте офлайн траковете преди да добавите радио.",
                            )
                        } else {
                            it.copy(errorMessage = null, statusMessage = "Избрано радио: $resolvedTitle.")
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Невалиден радио поток.")
                    }
                },
            )
        }
    }

    fun moveTrackUp(trackId: Long) {
        val current = _uiState.value.tracks.sortedBy { it.position }.toMutableList()
        val index = current.indexOfFirst { it.id == trackId }
        if (index <= 0) return
        val item = current.removeAt(index)
        current.add(index - 1, item)
        persistReordered(current)
    }

    fun moveTrackDown(trackId: Long) {
        val current = _uiState.value.tracks.sortedBy { it.position }.toMutableList()
        val index = current.indexOfFirst { it.id == trackId }
        if (index < 0 || index >= current.lastIndex) return
        val item = current.removeAt(index)
        current.add(index + 1, item)
        persistReordered(current)
    }

    private fun persistReordered(reordered: List<TrackDraftEntity>) {
        if (_uiState.value.isPublishing) return
        viewModelScope.launch {
            val normalized = reordered.mapIndexed { index, track -> track.copy(position = index) }
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    draftRepository.updateTrackPositions(normalized)
                    clearPublishedCardIdLocked()
                }
            }
        }
    }

    fun removeTrack(trackId: Long) {
        if (_uiState.value.isPublishing) return
        viewModelScope.launch {
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    draftRepository.deleteTrack(trackId)
                    clearPublishedCardIdLocked()
                }
            }
        }
    }

    private suspend fun clearPublishedCardIdLocked() {
        val current = draftRepository.getOrCreateDraft()
        if (current.publishedCardId != null) {
            draftRepository.upsertDraft(
                current.copy(publishedCardId = null, updatedAt = clock()),
            )
        }
    }

    fun loadIcons() {
        if (!_uiState.value.isSignedIn) {
            _uiState.update { it.copy(availableIcons = FALLBACK_ICONS) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIcons = true) }
            val result = withContext(ioDispatcher) {
                runCatching { apiService.getIcons().displayIcons }
            }
            result.fold(
                onSuccess = { icons ->
                    _uiState.update {
                        it.copy(
                            isLoadingIcons = false,
                            availableIcons = icons.ifEmpty { FALLBACK_ICONS },
                        )
                    }
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isLoadingIcons = false,
                            availableIcons = FALLBACK_ICONS,
                        )
                    }
                },
            )
        }
    }

    fun publishPlaylist() {
        val current = _uiState.value
        if (!current.isSignedIn) {
            _uiState.update {
                it.copy(errorMessage = "Моля, влезте в Yoto акаунта си от Настройки преди публикуване.")
            }
            return
        }
        val check = limitValidator.validate(current.draft.title, current.tracks)
        if (check.isFailure) {
            _uiState.update {
                it.copy(errorMessage = check.exceptionOrNull()?.message ?: "Невалиден плейлист.")
            }
            return
        }

        _uiState.update {
            it.copy(
                isPublishing = true,
                publishProgressText = "Стартиране на фоново качване...",
                errorMessage = null,
                statusMessage = null,
            )
        }
        viewModelScope.launch {
            draftWriteMutex.withLock {
                withContext(ioDispatcher) {
                    clearPublishedCardIdLocked()
                }
            }
            activePublishWorkId = publishEnqueuer.enqueuePublish(current.draft.id)
        }
    }

    fun onCloneToBlankCardClick(onNavigateToClone: (title: String, cardId: String) -> Unit) {
        val current = _uiState.value
        val cardId = current.draft.publishedCardId ?: current.draft.editingCardId ?: return
        val title = current.draft.title.trim().ifEmpty { "Yoto плейлист ($cardId)" }
        onNavigateToClone(title, cardId)
    }

    companion object {
        val FALLBACK_ICONS: List<YotoIconDto> = listOf(
            YotoIconDto(displayIconId = "music", title = "Нота / Песен", mediaId = "default"),
            YotoIconDto(displayIconId = "book", title = "Книжка / Приказка", mediaId = "book"),
            YotoIconDto(displayIconId = "moon", title = "Лека нощ", mediaId = "moon"),
            YotoIconDto(displayIconId = "star", title = "Звездичка", mediaId = "star"),
            YotoIconDto(displayIconId = "radio", title = "Радио", mediaId = "radio"),
        )

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CreatePlaylistViewModel(
                        draftRepository = RoomCreateDraftRepository(container.database.draftDao()),
                        apiService = container.yotoApiService,
                        localAudioHandler = AndroidLocalAudioHandler(container.localAudioInspector),
                        limitValidator = container.playlistLimitValidator,
                        radioValidator = container.radioStreamValidator,
                        publishEnqueuer = container.playlistPublishCoordinator,
                        isSignedInFlow = container.yotoAuthManager.isSignedIn,
                        clientIdFlow = container.appSettingsStore.clientId,
                        experimentalHttpRadioFlow = container.appSettingsStore.experimentalHttpRadioEnabled,
                        podcastFeedsFlow = container.podcastRepository.observeFeeds(),
                        ensurePodcastsSeeded = { container.podcastRepository.ensureSeeded() },
                        fetchPodcastEpisodes = { url -> container.podcastRepository.fetchEpisodes(url) },
                        addCustomPodcastFeed = { t, u -> container.podcastRepository.addCustomFeed(t, u) },
                        deleteCustomPodcastFeed = { id -> container.podcastRepository.deleteCustomFeed(id) },
                    ) as T
                }
            }
    }
}
