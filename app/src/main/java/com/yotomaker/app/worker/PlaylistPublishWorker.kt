package com.yotomaker.app.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.yotomaker.app.R
import com.yotomaker.app.YotoMakerApplication
import com.yotomaker.app.data.cloud.DraftDao
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import com.yotomaker.app.data.cloud.TrackUploadStatus
import com.yotomaker.app.data.cloud.YotoContentMapper
import com.yotomaker.app.media.AudioTranscoder
import com.yotomaker.app.media.LocalAudioInspector
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.network.AudioBinaryUploader
import com.yotomaker.app.network.YotoApiService
import com.yotomaker.app.network.YotoAuthExpiredException
import com.yotomaker.app.network.YotoTranscodePoller
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

interface PublishDraftStore {
    suspend fun getDraft(draftId: Long): PlaylistDraftEntity?
    suspend fun getTracks(draftId: Long): List<TrackDraftEntity>
    suspend fun updateTrack(track: TrackDraftEntity)
    suspend fun upsertDraft(draft: PlaylistDraftEntity)
}

class RoomPublishDraftStore(
    private val dao: DraftDao,
) : PublishDraftStore {
    override suspend fun getDraft(draftId: Long): PlaylistDraftEntity? = dao.getDraft(draftId)
    override suspend fun getTracks(draftId: Long): List<TrackDraftEntity> = dao.getTracks(draftId)
    override suspend fun updateTrack(track: TrackDraftEntity) = dao.updateTrack(track)
    override suspend fun upsertDraft(draft: PlaylistDraftEntity) = dao.upsertDraft(draft)
}

data class ResolvedAudioFile(
    val file: File,
    val contentType: String,
    val durationSec: Int? = null,
    val deleteWhenDone: Boolean = false,
)

interface AudioSourceResolver {
    suspend fun resolveLocalOrRecording(track: TrackDraftEntity): Result<ResolvedAudioFile>
    suspend fun downloadRssEpisode(track: TrackDraftEntity): Result<ResolvedAudioFile>
}

class AndroidAudioSourceResolver(
    context: Context,
    private val plainHttpClient: OkHttpClient,
    private val localAudioInspector: LocalAudioInspector,
    private val validator: PlaylistLimitValidator = PlaylistLimitValidator(),
    private val audioTranscoder: AudioTranscoder? = null,
) : AudioSourceResolver {

    private val appContext = context.applicationContext ?: context

    override suspend fun resolveLocalOrRecording(track: TrackDraftEntity): Result<ResolvedAudioFile> =
        try {
            val raw = requireNotNull(track.localUriOrPath?.takeIf { it.isNotBlank() }) {
                "Липсва локален файл за трак „${track.title}“."
            }
            val sourceFile: File
            val sourceFormat: String
            val sourceMime: String
            val sourceDuration: Int?
            val deleteSourceAfter: Boolean

            if (raw.startsWith("content://")) {
                val imported = localAudioInspector.importUri(Uri.parse(raw)).getOrThrow()
                sourceFile = imported.file
                sourceFormat = imported.metadata.format
                sourceMime = imported.metadata.mimeType
                sourceDuration = imported.metadata.durationSec
                deleteSourceAfter = true
            } else {
                val file = File(raw)
                val meta = localAudioInspector.inspectFile(file, track.title).getOrThrow()
                sourceFile = file
                sourceFormat = meta.format
                sourceMime = meta.mimeType
                sourceDuration = meta.durationSec ?: track.durationSec
                deleteSourceAfter = false
            }

            if (sourceFormat !in PlaylistLimitValidator.DIRECT_YOTO_UPLOAD_FORMATS && audioTranscoder != null) {
                val convertedFile = File(appContext.cacheDir, "conv_tmp_${track.id}.m4a")
                try {
                    val m4aFile = audioTranscoder.transcodeToM4a(sourceFile, convertedFile).getOrThrow()
                    val m4aMeta = localAudioInspector.inspectFile(m4aFile, track.title).getOrThrow()
                    Result.success(
                        ResolvedAudioFile(
                            file = m4aFile,
                            contentType = "audio/mp4",
                            durationSec = m4aMeta.durationSec ?: sourceDuration,
                            deleteWhenDone = true,
                        ),
                    )
                } catch (t: Throwable) {
                    convertedFile.delete()
                    throw t
                } finally {
                    if (deleteSourceAfter) {
                        sourceFile.delete()
                    }
                }
            } else {
                Result.success(
                    ResolvedAudioFile(
                        file = sourceFile,
                        contentType = sourceMime,
                        durationSec = sourceDuration,
                        deleteWhenDone = deleteSourceAfter,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

    override suspend fun downloadRssEpisode(track: TrackDraftEntity): Result<ResolvedAudioFile> =
        runCatching {
            val url = requireNotNull(track.remoteUrl?.takeIf { it.isNotBlank() }) {
                "Липсва RSS URL за епизод „${track.title}“."
            }
            val format = validator.normalizeSupportedFormat(track.mimeType)
                ?: validator.normalizeSupportedFormat(url)
                ?: "mp3"
            validator.validateSingleAudio(format, track.durationSec, track.fileSizeBytes).getOrThrow()

            val tempFile = File(appContext.cacheDir, "rss_tmp_${track.id}.$format")
            try {
                val request = Request.Builder().url(url).build()
                plainHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Неуспешно сваляне на подкаст епизода (HTTP ${response.code}).")
                    }
                    val body = response.body ?: throw IOException("Празен аудио отговор от подкаста.")
                    val contentLength = body.contentLength()
                    if (contentLength > PlaylistLimitValidator.MAX_TRACK_SIZE_BYTES) {
                        throw IllegalArgumentException(
                            "Подкаст епизодът „${track.title}“ надвишава лимита от 100 MB.",
                        )
                    }

                    var total = 0L
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                total += read
                                if (total > PlaylistLimitValidator.MAX_TRACK_SIZE_BYTES) {
                                    throw IllegalArgumentException(
                                        "Подкаст епизодът „${track.title}“ надвишава лимита от 100 MB.",
                                    )
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                }

                val inspectedMeta = localAudioInspector.inspectFile(tempFile, track.title).getOrThrow()

                ResolvedAudioFile(
                    file = tempFile,
                    contentType = inspectedMeta.mimeType,
                    durationSec = inspectedMeta.durationSec ?: track.durationSec,
                    deleteWhenDone = true,
                )
            } catch (t: Throwable) {
                tempFile.delete()
                throw t
            }
        }
}

sealed class PublishResult {
    data class Success(val cardId: String, val title: String) : PublishResult()
    data class Failure(val message: String, val isAuthError: Boolean = false) : PublishResult()
}

/**
 * Pure-JVM testable orchestrator for idempotent Yoto playlist publishing.
 */
class PublishPipelineExecutor(
    private val draftStore: PublishDraftStore,
    private val api: YotoApiService,
    private val audioBinaryUploader: AudioBinaryUploader,
    private val transcodePoller: YotoTranscodePoller,
    private val sourceResolver: AudioSourceResolver,
    private val validator: PlaylistLimitValidator = PlaylistLimitValidator(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    suspend fun execute(
        draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID,
        onProgress: suspend (completed: Int, total: Int, currentTitle: String) -> Unit = { _, _, _ -> },
    ): PublishResult {
        val draft = draftStore.getDraft(draftId)
            ?: return PublishResult.Failure("Няма активна чернова на плейлист.")

        val initialTracks = draftStore.getTracks(draftId)
        val validation = validator.validate(draft.title, initialTracks)
        if (validation.isFailure) {
            return PublishResult.Failure(
                validation.exceptionOrNull()?.message ?: "Плейлистът не отговаря на Yoto лимитите.",
            )
        }

        val workingTracks = initialTracks.sortedWith(compareBy({ it.position }, { it.id })).toMutableList()
        val totalCount = workingTracks.size

        for (index in workingTracks.indices) {
            var track = workingTracks[index]

            val shouldSkipUpload = when {
                track.sourceType == TrackSourceType.EXISTING_REMOTE -> true
                track.sourceType == TrackSourceType.RSS_STREAM -> true
                track.sourceType == TrackSourceType.RADIO_STREAM -> true
                track.uploadStatus == TrackUploadStatus.DONE && !track.transcodedSha256.isNullOrBlank() -> true
                else -> false
            }

            if (shouldSkipUpload) {
                onProgress(index + 1, totalCount, track.title)
                continue
            }

            var resolvedAudio: ResolvedAudioFile? = null
            try {
                if (track.sourceType == TrackSourceType.RSS_OFFLINE) {
                    track = track.copy(
                        uploadStatus = TrackUploadStatus.DOWNLOADING,
                        errorMessage = null,
                    )
                    draftStore.updateTrack(track)
                    workingTracks[index] = track
                    onProgress(index, totalCount, "Сваляне: ${track.title}")

                    resolvedAudio = sourceResolver.downloadRssEpisode(track).getOrThrow()
                } else {
                    val trackFormat = validator.normalizeSupportedFormat(
                        track.transcodedFormat ?: track.mimeType ?: track.localUriOrPath,
                    )
                    if (trackFormat != null && trackFormat !in PlaylistLimitValidator.DIRECT_YOTO_UPLOAD_FORMATS) {
                        onProgress(index, totalCount, "Конвертиране ${index + 1}/$totalCount: ${track.title}")
                    }
                    resolvedAudio = sourceResolver.resolveLocalOrRecording(track).getOrThrow()
                }

                val fileLength = resolvedAudio.file.length()
                val format = validator.normalizeSupportedFormat(resolvedAudio.contentType)
                    ?: validator.normalizeSupportedFormat(resolvedAudio.file.extension)
                    ?: "mp3"
                validator.validateSingleAudio(
                    format = format,
                    durationSec = resolvedAudio.durationSec ?: track.durationSec,
                    fileSizeBytes = fileLength,
                ).getOrThrow()

                val projectedTotalBytes = workingTracks.mapIndexed { idx, item ->
                    when {
                        idx == index -> fileLength
                        item.sourceType == TrackSourceType.RADIO_STREAM ||
                            item.sourceType == TrackSourceType.RSS_STREAM -> 0L
                        item.sourceType == TrackSourceType.EXISTING_REMOTE &&
                            item.transcodedSha256.isNullOrBlank() -> 0L
                        else -> (item.transcodedSize ?: item.fileSizeBytes ?: 0L).coerceAtLeast(0L)
                    }
                }.sum()

                if (projectedTotalBytes > PlaylistLimitValidator.MAX_TOTAL_SIZE_BYTES) {
                    throw IllegalArgumentException(
                        "Общият размер на картата надвишава лимита от 500 MB с добавянето на „${track.title}“.",
                    )
                }

                track = track.copy(
                    uploadStatus = TrackUploadStatus.UPLOADING,
                    fileSizeBytes = fileLength,
                    durationSec = resolvedAudio.durationSec ?: track.durationSec,
                    errorMessage = null,
                )
                draftStore.updateTrack(track)
                workingTracks[index] = track
                onProgress(index, totalCount, "Качване ${index + 1}/$totalCount: ${track.title}")

                val uploadEnvelope = api.getUploadUrl()
                audioBinaryUploader.uploadFile(
                    uploadUrl = uploadEnvelope.upload.uploadUrl,
                    file = resolvedAudio.file,
                    contentType = resolvedAudio.contentType,
                ).getOrThrow()

                track = track.copy(uploadStatus = TrackUploadStatus.TRANSCODING)
                draftStore.updateTrack(track)
                workingTracks[index] = track
                onProgress(index, totalCount, "Обработка ${index + 1}/$totalCount: ${track.title}")

                val transcoded = transcodePoller.awaitTranscoded(
                    uploadId = uploadEnvelope.upload.uploadId,
                    onWaiting = { elapsedSec ->
                        onProgress(index, totalCount, "Обработка ${index + 1}/$totalCount (${elapsedSec}с): ${track.title}")
                    },
                ).getOrThrow()
                val sha256 = requireNotNull(transcoded.transcodedSha256?.takeIf { it.isNotBlank() }) {
                    "Yoto не върна валиден SHA-256 след транскодиране."
                }

                track = track.copy(
                    uploadStatus = TrackUploadStatus.DONE,
                    transcodedSha256 = sha256,
                    transcodedFormat = transcoded.resolvedFormat()?.lowercase(Locale.US) ?: format,
                    transcodedSize = transcoded.resolvedFileSizeBytes() ?: fileLength,
                    transcodedDuration = transcoded.resolvedDurationSec() ?: resolvedAudio.durationSec ?: track.durationSec,
                    errorMessage = null,
                )
                draftStore.updateTrack(track)
                workingTracks[index] = track
                onProgress(index + 1, totalCount, track.title)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val message = t.message ?: "Грешка при обработка на „${track.title}“."
                val failedTrack = track.copy(
                    uploadStatus = TrackUploadStatus.FAILED,
                    errorMessage = message,
                )
                draftStore.updateTrack(failedTrack)
                return PublishResult.Failure(
                    message = message,
                    isAuthError = t is YotoAuthExpiredException,
                )
            } finally {
                if (resolvedAudio?.deleteWhenDone == true) {
                    resolvedAudio.file.delete()
                }
            }
        }

        val latestDraft = draftStore.getDraft(draftId) ?: draft
        val latestTracks = draftStore.getTracks(draftId)
        val finalValidation = validator.validate(latestDraft.title, latestTracks)
        if (finalValidation.isFailure) {
            return PublishResult.Failure(
                finalValidation.exceptionOrNull()?.message ?: "Невалиден плейлист.",
            )
        }

        return try {
            val payload = YotoContentMapper.toYotoPayload(latestDraft, latestTracks)
            val response = api.createOrUpdateContent(payload)
            val cardId = response.resolvedCardId()
                ?.takeIf { it.isNotBlank() }
                ?: latestDraft.editingCardId
                ?.takeIf { it.isNotBlank() }
                ?: return PublishResult.Failure("Yoto сървърът не върна cardId за публикувания плейлист.")

            val persistedDraft = draftStore.getDraft(draftId) ?: latestDraft
            draftStore.upsertDraft(
                persistedDraft.copy(
                    editingCardId = cardId,
                    publishedCardId = cardId,
                    updatedAt = clock(),
                ),
            )
            PublishResult.Success(cardId = cardId, title = persistedDraft.title)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            PublishResult.Failure(
                message = t.message ?: "Неуспешно записване на плейлиста в Yoto.",
                isAuthError = t is YotoAuthExpiredException,
            )
        }
    }
}

/**
 * WorkManager foreground worker uploading audio tracks and publishing the playlist to Yoto Cloud.
 */
class PlaylistPublishWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val draftId = inputData.getLong(KEY_DRAFT_ID, PlaylistDraftEntity.DEFAULT_DRAFT_ID)
        ensureNotificationChannel()

        setForeground(createForegroundInfo("Подготовка за качване в Yoto..."))

        val container = (applicationContext as YotoMakerApplication).container
        val executor = PublishPipelineExecutor(
            draftStore = RoomPublishDraftStore(container.database.draftDao()),
            api = container.yotoApiService,
            audioBinaryUploader = container.audioBinaryUploader,
            transcodePoller = container.yotoTranscodePoller,
            sourceResolver = AndroidAudioSourceResolver(
                context = applicationContext,
                plainHttpClient = container.plainHttpClient,
                localAudioInspector = container.localAudioInspector,
                validator = container.playlistLimitValidator,
                audioTranscoder = container.audioTranscoder,
            ),
            validator = container.playlistLimitValidator,
        )

        val outcome = executor.execute(draftId) { completed, total, statusText ->
            setProgress(
                workDataOf(
                    KEY_PROGRESS_COMPLETED to completed,
                    KEY_PROGRESS_TOTAL to total,
                    KEY_PROGRESS_TEXT to statusText,
                ),
            )
            setForeground(createForegroundInfo(statusText))
        }

        return when (outcome) {
            is PublishResult.Success -> Result.success(
                workDataOf(
                    KEY_PUBLISHED_CARD_ID to outcome.cardId,
                    KEY_PUBLISHED_TITLE to outcome.title,
                ),
            )
            is PublishResult.Failure -> Result.failure(
                workDataOf(
                    KEY_ERROR_MESSAGE to outcome.message,
                ),
            )
        }
    }

    private fun createForegroundInfo(text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_yoto)
            .setContentTitle("Yoto Maker")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Качване на Yoto плейлисти",
            NotificationManager.IMPORTANCE_LOW,
        )
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val KEY_DRAFT_ID = "draft_id"
        const val KEY_PROGRESS_COMPLETED = "progress_completed"
        const val KEY_PROGRESS_TOTAL = "progress_total"
        const val KEY_PROGRESS_TEXT = "progress_text"
        const val KEY_PUBLISHED_CARD_ID = "published_card_id"
        const val KEY_PUBLISHED_TITLE = "published_title"
        const val KEY_ERROR_MESSAGE = "error_message"
        private const val CHANNEL_ID = "yoto_publish_channel"
        private const val NOTIFICATION_ID = 4201
    }
}
