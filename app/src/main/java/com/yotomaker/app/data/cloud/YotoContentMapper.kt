package com.yotomaker.app.data.cloud

import com.yotomaker.app.network.YotoChapterDto
import com.yotomaker.app.network.YotoContentBody
import com.yotomaker.app.network.YotoContentPayload
import com.yotomaker.app.network.YotoDisplayDto
import com.yotomaker.app.network.YotoTrackDto
import java.util.Locale

/**
 * Bidirectional mapper between Room's flat [PlaylistDraftEntity] / [TrackDraftEntity] editor model
 * and Yoto's chapter-based [YotoContentPayload], normalizing all tracks into 1-track chapters.
 */
object YotoContentMapper {

    fun toYotoPayload(
        draft: PlaylistDraftEntity,
        tracks: List<TrackDraftEntity>,
    ): YotoContentPayload {
        val sortedTracks = tracks.sortedWith(compareBy({ it.position }, { it.id }))
        val chapters = sortedTracks.mapIndexed { index, track ->
            val chapterKey = "%02d".format(Locale.US, index + 1)
            val resolvedIcon = track.icon16x16?.takeIf { it.isNotBlank() }
                ?: draft.coverIcon16x16?.takeIf { it.isNotBlank() }
            val displayDto = resolvedIcon?.let { YotoDisplayDto(icon16x16 = it) }

            val isStream = track.sourceType == TrackSourceType.RADIO_STREAM ||
                track.sourceType == TrackSourceType.RSS_STREAM ||
                (track.sourceType == TrackSourceType.EXISTING_REMOTE &&
                    track.transcodedSha256.isNullOrBlank() &&
                    !track.remoteUrl.isNullOrBlank())

            val trackDto = if (isStream) {
                val streamUrl = requireNotNull(track.remoteUrl?.takeIf { it.isNotBlank() }) {
                    "Липсва URL адрес за поток на трак „${track.title}“."
                }
                YotoTrackDto(
                    key = "01",
                    title = track.title,
                    trackUrl = streamUrl,
                    type = "stream",
                    format = track.transcodedFormat ?: inferFormat(track.mimeType, streamUrl) ?: "mp3",
                    duration = null,
                    fileSize = null,
                    display = displayDto,
                )
            } else {
                val sha256 = requireNotNull(track.transcodedSha256?.takeIf { it.isNotBlank() }) {
                    "Трак „${track.title}“ все още не е транскодиран в Yoto."
                }
                YotoTrackDto(
                    key = "01",
                    title = track.title,
                    trackUrl = "yoto:#$sha256",
                    type = "audio",
                    format = track.transcodedFormat ?: inferFormat(track.mimeType, track.localUriOrPath) ?: "mp3",
                    duration = track.transcodedDuration ?: track.durationSec,
                    fileSize = track.transcodedSize ?: track.fileSizeBytes,
                    display = displayDto,
                )
            }

            YotoChapterDto(
                key = chapterKey,
                title = track.title,
                overlayLabel = "${index + 1}",
                tracks = listOf(trackDto),
                display = displayDto,
            )
        }

        return YotoContentPayload(
            cardId = draft.editingCardId?.takeIf { it.isNotBlank() },
            title = draft.title.trim(),
            content = YotoContentBody(
                chapters = chapters,
                playbackType = "linear",
            ),
        )
    }

    fun fromYotoContent(
        remote: YotoContentPayload,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<PlaylistDraftEntity, List<TrackDraftEntity>> {
        val flattened = mutableListOf<TrackDraftEntity>()
        var position = 0

        for (chapter in remote.content.chapters) {
            for (track in chapter.tracks) {
                val sha256 = track.trackUrl
                    .takeIf { it.startsWith(YOTO_REF_PREFIX) }
                    ?.removePrefix(YOTO_REF_PREFIX)
                    ?.takeIf { it.isNotBlank() }
                val remoteStreamUrl = if (sha256 == null) track.trackUrl.takeIf { it.isNotBlank() } else null
                val resolvedIcon = track.display?.icon16x16?.takeIf { it.isNotBlank() }
                    ?: chapter.display?.icon16x16?.takeIf { it.isNotBlank() }

                flattened += TrackDraftEntity(
                    draftId = PlaylistDraftEntity.DEFAULT_DRAFT_ID,
                    position = position++,
                    title = track.title.ifBlank { chapter.title.ifBlank { "Трак $position" } },
                    icon16x16 = resolvedIcon,
                    sourceType = TrackSourceType.EXISTING_REMOTE,
                    localUriOrPath = null,
                    remoteUrl = remoteStreamUrl,
                    mimeType = track.format,
                    durationSec = track.duration,
                    fileSizeBytes = track.fileSize,
                    uploadStatus = TrackUploadStatus.DONE,
                    transcodedSha256 = sha256,
                    transcodedFormat = track.format,
                    transcodedSize = track.fileSize,
                    transcodedDuration = track.duration,
                    errorMessage = null,
                )
            }
        }

        val coverIcon = flattened.firstOrNull { !it.icon16x16.isNullOrBlank() }?.icon16x16
            ?: remote.content.chapters.firstOrNull()?.display?.icon16x16

        val draft = PlaylistDraftEntity(
            id = PlaylistDraftEntity.DEFAULT_DRAFT_ID,
            title = remote.title,
            editingCardId = remote.cardId,
            coverIcon16x16 = coverIcon,
            publishedCardId = null,
            updatedAt = nowMs,
        )
        return draft to flattened
    }

    private fun inferFormat(mimeType: String?, pathOrUrl: String?): String? {
        val mime = mimeType.orEmpty().lowercase(Locale.US)
        when {
            mime == "mp3" || mime.contains("mpeg") -> return "mp3"
            mime == "m4a" || mime.contains("mp4") -> return "m4a"
            mime == "aac" || mime.contains("aac") -> return "aac"
            mime == "opus" || mime.contains("opus") -> return "opus"
            mime == "ogg" || mime.contains("ogg") -> return "ogg"
            mime == "wav" || mime.contains("wav") -> return "wav"
            mime == "flac" || mime.contains("flac") -> return "flac"
        }
        val cleanPath = pathOrUrl.orEmpty().substringBefore('?').lowercase(Locale.US)
        return when {
            cleanPath.endsWith(".mp3") -> "mp3"
            cleanPath.endsWith(".m4a") -> "m4a"
            cleanPath.endsWith(".aac") -> "aac"
            cleanPath.endsWith(".opus") -> "opus"
            cleanPath.endsWith(".ogg") || cleanPath.endsWith(".oga") -> "ogg"
            cleanPath.endsWith(".wav") -> "wav"
            cleanPath.endsWith(".flac") -> "flac"
            else -> null
        }
    }

    private const val YOTO_REF_PREFIX = "yoto:#"
}
