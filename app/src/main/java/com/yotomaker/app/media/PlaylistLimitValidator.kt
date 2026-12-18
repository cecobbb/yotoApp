package com.yotomaker.app.media

import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import java.util.Locale

/**
 * Enforces Yoto MYO playlist limits (title <= 140 chars, <= 100 tracks, <= 60 min & <= 100 MB per
 * uploaded track, <= 500 MB total including EXISTING_REMOTE, .mp3/.m4a/.aac only, and no mixing
 * of live radio streams with offline tracks).
 */
class PlaylistLimitValidator {

    fun normalizeSupportedFormat(formatOrMimeOrPath: String?): String? {
        val raw = formatOrMimeOrPath
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw == "mp3" || raw == "audio/mpeg" || raw == "audio/mp3" -> "mp3"
            raw == "m4a" || raw == "mp4" || raw == "audio/mp4" || raw == "audio/x-m4a" || raw == "audio/m4a" -> "m4a"
            raw == "aac" || raw == "audio/aac" || raw == "audio/aacp" -> "aac"
            raw == "opus" || raw == "audio/opus" -> "opus"
            raw == "ogg" || raw == "oga" || raw == "audio/ogg" || raw == "application/ogg" -> "ogg"
            raw == "wav" || raw == "audio/wav" || raw == "audio/x-wav" || raw == "audio/vnd.wave" -> "wav"
            raw == "flac" || raw == "audio/flac" || raw == "audio/x-flac" -> "flac"
            raw == "webm" || raw == "audio/webm" -> "webm"
            raw.startsWith("audio/") -> raw.removePrefix("audio/")
            else -> {
                val pathOnly = raw.substringBefore('?')
                if ('.' in pathOnly) pathOnly.substringAfterLast('.') else raw
            }
        }
    }

    fun validateSingleAudio(
        format: String,
        durationSec: Int?,
        fileSizeBytes: Long?,
    ): Result<Unit> {
        val normalized = normalizeSupportedFormat(format)
        if (normalized !in SUPPORTED_FORMATS) {
            return Result.failure(
                IllegalArgumentException(
                    "Форматът „${format.ifBlank { "неизвестен" }}“ не се поддържа директно. " +
                        "Приемаме .mp3, .m4a, .aac, .opus, .ogg, .wav, .flac и .webm.",
                ),
            )
        }
        if (durationSec != null && durationSec > MAX_TRACK_DURATION_SEC) {
            return Result.failure(
                IllegalArgumentException(
                    "Тракът надвишава максимума от 60 минути (3600 сек.) за един Yoto трак.",
                ),
            )
        }
        if (fileSizeBytes != null && fileSizeBytes > MAX_TRACK_SIZE_BYTES) {
            return Result.failure(
                IllegalArgumentException(
                    "Файлът надвишава максимума от 100 MB за един трак в Yoto MYO.",
                ),
            )
        }
        return Result.success(Unit)
    }

    fun validate(
        title: String,
        tracks: List<TrackDraftEntity>,
    ): Result<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Въведете заглавие на плейлиста."),
            )
        }
        if (cleanTitle.length > MAX_TITLE_LENGTH) {
            return Result.failure(
                IllegalArgumentException(
                    "Заглавието не може да надвишава $MAX_TITLE_LENGTH символа.",
                ),
            )
        }
        if (tracks.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Добавете поне един трак или радио поток."),
            )
        }
        if (tracks.size > MAX_TRACKS) {
            return Result.failure(
                IllegalArgumentException(
                    "Една Yoto карта поддържа максимум $MAX_TRACKS трака.",
                ),
            )
        }

        val hasRadio = tracks.any { it.sourceType == TrackSourceType.RADIO_STREAM }
        if (hasRadio && tracks.size > 1) {
            return Result.failure(
                IllegalArgumentException(
                    "Радио потокът (RADIO_STREAM) не може да се смесва с други тракове в един плейлист — създайте отделна Радио карта.",
                ),
            )
        }

        var totalOfflineBytes = 0L
        for (track in tracks) {
            when (track.sourceType) {
                TrackSourceType.LOCAL_FILE,
                TrackSourceType.VOICE_RECORDING,
                TrackSourceType.RSS_OFFLINE, -> {
                    val formatCandidate = track.transcodedFormat
                        ?: track.mimeType
                        ?: track.localUriOrPath
                        ?: track.remoteUrl
                    if (track.sourceType != TrackSourceType.RSS_OFFLINE || formatCandidate != null) {
                        val singleCheck = validateSingleAudio(
                            format = formatCandidate.orEmpty(),
                            durationSec = track.transcodedDuration ?: track.durationSec,
                            fileSizeBytes = track.transcodedSize ?: track.fileSizeBytes,
                        )
                        if (singleCheck.isFailure) {
                            return singleCheck
                        }
                    } else {
                        if ((track.durationSec ?: 0) > MAX_TRACK_DURATION_SEC) {
                            return Result.failure(
                                IllegalArgumentException("Подкаст епизодът „${track.title}“ надвишава 60 минути."),
                            )
                        }
                        if ((track.fileSizeBytes ?: 0L) > MAX_TRACK_SIZE_BYTES) {
                            return Result.failure(
                                IllegalArgumentException("Подкаст епизодът „${track.title}“ надвишава 100 MB."),
                            )
                        }
                    }
                    totalOfflineBytes += (track.transcodedSize ?: track.fileSizeBytes ?: 0L).coerceAtLeast(0L)
                }

                TrackSourceType.EXISTING_REMOTE -> {
                    val isRemoteStream = track.transcodedSha256.isNullOrBlank() && !track.remoteUrl.isNullOrBlank()
                    if (!isRemoteStream) {
                        totalOfflineBytes += (track.transcodedSize ?: track.fileSizeBytes ?: 0L).coerceAtLeast(0L)
                    }
                }

                TrackSourceType.RSS_STREAM,
                TrackSourceType.RADIO_STREAM, -> {
                    if (track.remoteUrl.isNullOrBlank()) {
                        return Result.failure(
                            IllegalArgumentException("Липсва URL адрес за поток на „${track.title}“."),
                        )
                    }
                }
            }
        }

        if (totalOfflineBytes > MAX_TOTAL_SIZE_BYTES) {
            return Result.failure(
                IllegalArgumentException(
                    "Общият размер на траковете надвишава лимита от 500 MB за една Yoto карта.",
                ),
            )
        }

        return Result.success(Unit)
    }

    companion object {
        const val MAX_TITLE_LENGTH = 140
        const val MAX_TRACKS = 100
        const val MAX_TRACK_DURATION_SEC = 3600
        const val MAX_TRACK_SIZE_BYTES = 100L * 1024L * 1024L
        const val MAX_TOTAL_SIZE_BYTES = 500L * 1024L * 1024L
        val DIRECT_YOTO_UPLOAD_FORMATS = setOf("mp3", "m4a", "aac")
        val SUPPORTED_FORMATS = setOf("mp3", "m4a", "aac", "opus", "ogg", "wav", "flac", "webm")
    }
}
