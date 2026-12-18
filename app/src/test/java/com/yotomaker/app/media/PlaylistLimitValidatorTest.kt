package com.yotomaker.app.media

import com.yotomaker.app.data.cloud.TrackDraftEntity
import com.yotomaker.app.data.cloud.TrackSourceType
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistLimitValidatorTest {

    private val validator = PlaylistLimitValidator()

    @Test
    fun `validate rejects empty title or title over 140 chars`() {
        val validTrack = TrackDraftEntity(
            position = 0,
            title = "Песничка",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "audio/mpeg",
            durationSec = 120,
            fileSizeBytes = 1024L,
        )

        assertTrue(validator.validate("   ", listOf(validTrack)).isFailure)
        assertTrue(validator.validate("а".repeat(141), listOf(validTrack)).isFailure)
        assertTrue(validator.validate("а".repeat(140), listOf(validTrack)).isSuccess)
    }

    @Test
    fun `validate rejects more than 100 tracks`() {
        val tracks = (0 until 101).map { idx ->
            TrackDraftEntity(
                position = idx,
                title = "Трак $idx",
                sourceType = TrackSourceType.LOCAL_FILE,
                mimeType = "audio/mpeg",
                durationSec = 60,
                fileSizeBytes = 10_000L,
            )
        }

        val result = validator.validate("Голям плейлист", tracks)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("100"))
    }

    @Test
    fun `validate rejects mixing RADIO_STREAM with LOCAL_FILE or RSS_OFFLINE`() {
        val radio = TrackDraftEntity(
            position = 0,
            title = "Briefley Radio",
            sourceType = TrackSourceType.RADIO_STREAM,
            remoteUrl = "https://listen.radioking.com/radio/772229/stream/839543",
        )
        val local = TrackDraftEntity(
            position = 1,
            title = "Приказка",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "audio/mpeg",
            durationSec = 100,
            fileSizeBytes = 500_000L,
        )
        val rss = TrackDraftEntity(
            position = 1,
            title = "Подкаст",
            sourceType = TrackSourceType.RSS_OFFLINE,
            mimeType = "audio/mpeg",
            remoteUrl = "https://example.com/ep1.mp3",
        )

        assertTrue(validator.validate("Смесен 1", listOf(radio, local)).isFailure)
        assertTrue(validator.validate("Смесен 2", listOf(radio, rss)).isFailure)
        assertTrue(validator.validate("Само радио", listOf(radio)).isSuccess)
    }

    @Test
    fun `validate accepts opus ogg wav flac and rejects unsupported formats like wma or m4b`() {
        val opusTrack = TrackDraftEntity(
            position = 0,
            title = "Приказка на български",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "opus",
            durationSec = 120,
            fileSizeBytes = 1_000_000L,
        )
        val oggResult = validator.validateSingleAudio("ogg", 60, 100_000L)
        val wavResult = validator.validateSingleAudio("wav", 60, 100_000L)
        val flacResult = validator.validateSingleAudio("flac", 60, 100_000L)
        val webmResult = validator.validateSingleAudio("webm", 60, 100_000L)
        val wmaResult = validator.validateSingleAudio("wma", 60, 100_000L)
        val m4bResult = validator.validateSingleAudio("m4b", 60, 100_000L)
        val mimeOpus = validator.validateSingleAudio("audio/opus", 60, 100_000L)
        val mimeWithParams = validator.validateSingleAudio("audio/mpeg; charset=utf-8", 60, 100_000L)

        assertTrue(validator.validate("OPUS", listOf(opusTrack)).isSuccess)
        assertTrue(oggResult.isSuccess)
        assertTrue(wavResult.isSuccess)
        assertTrue(flacResult.isSuccess)
        assertTrue(webmResult.isSuccess)
        assertTrue(mimeOpus.isSuccess)
        assertTrue(mimeWithParams.isSuccess)
        assertTrue(wmaResult.isFailure)
        assertTrue(m4bResult.isFailure)
        assertTrue(wmaResult.exceptionOrNull()?.message.orEmpty().contains(".opus"))
    }

    @Test
    fun `validate rejects track over 60 minutes 3600s or over 100 MB`() {
        val tooLong = TrackDraftEntity(
            position = 0,
            title = "Дълга приказка",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "audio/mp4",
            durationSec = 3601,
            fileSizeBytes = 10_000_000L,
        )
        val tooBig = TrackDraftEntity(
            position = 0,
            title = "Огромен файл",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "audio/mpeg",
            durationSec = 300,
            fileSizeBytes = 100L * 1024L * 1024L + 1L,
        )

        assertTrue(validator.validate("Дълъг", listOf(tooLong)).isFailure)
        assertTrue(validator.validate("Голям", listOf(tooBig)).isFailure)
    }

    @Test
    fun `validate rejects total size over 500 MB including EXISTING_REMOTE transcodedSize`() {
        val existingRemote = TrackDraftEntity(
            position = 0,
            title = "Вече в облака",
            sourceType = TrackSourceType.EXISTING_REMOTE,
            transcodedSha256 = "shaExisting",
            transcodedSize = 450L * 1024L * 1024L,
        )
        val newLocal = TrackDraftEntity(
            position = 1,
            title = "Нов трак",
            sourceType = TrackSourceType.LOCAL_FILE,
            mimeType = "audio/mpeg",
            durationSec = 600,
            fileSizeBytes = 60L * 1024L * 1024L,
        )

        val result = validator.validate("Над 500 MB", listOf(existingRemote, newLocal))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("500 MB"))
    }
}
