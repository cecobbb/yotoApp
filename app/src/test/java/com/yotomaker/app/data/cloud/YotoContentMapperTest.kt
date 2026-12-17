package com.yotomaker.app.data.cloud

import com.yotomaker.app.network.YotoChapterDto
import com.yotomaker.app.network.YotoContentBody
import com.yotomaker.app.network.YotoContentPayload
import com.yotomaker.app.network.YotoDisplayDto
import com.yotomaker.app.network.YotoTrackDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YotoContentMapperTest {

    @Test
    fun `toYotoPayload serializes N tracks as N 1-track chapters inheriting draft icon when track icon is null`() {
        val draft = PlaylistDraftEntity(
            title = "Любими приказки",
            editingCardId = "card99",
            coverIcon16x16 = "yoto:#iconCover",
        )
        val tracks = listOf(
            TrackDraftEntity(
                id = 1,
                position = 0,
                title = "Златната рибка",
                icon16x16 = null,
                sourceType = TrackSourceType.LOCAL_FILE,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "sha111",
                transcodedFormat = "mp3",
                transcodedSize = 1024L,
                transcodedDuration = 120,
            ),
            TrackDraftEntity(
                id = 2,
                position = 1,
                title = "Дядо вади ряпа",
                icon16x16 = "yoto:#iconTrack2",
                sourceType = TrackSourceType.VOICE_RECORDING,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "sha222",
                transcodedFormat = "m4a",
                transcodedSize = 2048L,
                transcodedDuration = 95,
            ),
        )

        val payload = YotoContentMapper.toYotoPayload(draft, tracks)

        assertEquals("card99", payload.cardId)
        assertEquals("Любими приказки", payload.title)
        assertEquals(2, payload.content.chapters.size)

        val ch1 = payload.content.chapters[0]
        assertEquals("01", ch1.key)
        assertEquals("yoto:#iconCover", ch1.display?.icon16x16)
        assertEquals(1, ch1.tracks.size)
        assertEquals("yoto:#sha111", ch1.tracks[0].trackUrl)
        assertEquals("yoto:#iconCover", ch1.tracks[0].display?.icon16x16)

        val ch2 = payload.content.chapters[1]
        assertEquals("02", ch2.key)
        assertEquals("yoto:#iconTrack2", ch2.display?.icon16x16)
        assertEquals("yoto:#sha222", ch2.tracks[0].trackUrl)
    }

    @Test
    fun `toYotoPayload maps EXISTING_REMOTE and RSS_OFFLINE to audio and RADIO_STREAM to stream`() {
        val draft = PlaylistDraftEntity(title = "Тест източници")
        val offlineTracks = listOf(
            TrackDraftEntity(
                position = 0,
                title = "Стар трак",
                sourceType = TrackSourceType.EXISTING_REMOTE,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "remoteSha",
                transcodedFormat = "mp3",
                transcodedSize = 5000L,
                transcodedDuration = 300,
            ),
            TrackDraftEntity(
                position = 1,
                title = "Подкаст приказка",
                sourceType = TrackSourceType.RSS_OFFLINE,
                uploadStatus = TrackUploadStatus.DONE,
                transcodedSha256 = "rssSha",
                transcodedFormat = "mp3",
                transcodedSize = 8000L,
                transcodedDuration = 420,
            ),
        )
        val offlinePayload = YotoContentMapper.toYotoPayload(draft, offlineTracks)
        assertTrue(offlinePayload.content.chapters.all { it.tracks.single().type == "audio" })
        assertEquals("yoto:#remoteSha", offlinePayload.content.chapters[0].tracks[0].trackUrl)
        assertEquals("yoto:#rssSha", offlinePayload.content.chapters[1].tracks[0].trackUrl)

        val radioPayload = YotoContentMapper.toYotoPayload(
            draft = PlaylistDraftEntity(title = "Briefley Radio"),
            tracks = listOf(
                TrackDraftEntity(
                    position = 0,
                    title = "Briefley Radio",
                    sourceType = TrackSourceType.RADIO_STREAM,
                    remoteUrl = "https://listen.radioking.com/radio/772229/stream/839543",
                    transcodedFormat = "mp3",
                ),
            ),
        )
        val radioTrack = radioPayload.content.chapters.single().tracks.single()
        assertEquals("stream", radioTrack.type)
        assertEquals("https://listen.radioking.com/radio/772229/stream/839543", radioTrack.trackUrl)
        assertNull(radioTrack.duration)
        assertNull(radioTrack.fileSize)
    }

    @Test
    fun `fromYotoContent flattens multi-track Yoto chapters into EXISTING_REMOTE tracks preserving fields and editingCardId`() {
        val remote = YotoContentPayload(
            cardId = "abc12",
            title = "Облачна приказка",
            content = YotoContentBody(
                chapters = listOf(
                    YotoChapterDto(
                        key = "01",
                        title = "Глава 1",
                        display = YotoDisplayDto(icon16x16 = "yoto:#chIcon"),
                        tracks = listOf(
                            YotoTrackDto(
                                key = "01",
                                title = "Част 1",
                                trackUrl = "yoto:#shaPart1",
                                type = "audio",
                                format = "mp3",
                                duration = 180,
                                fileSize = 2_500_000L,
                                display = null,
                            ),
                            YotoTrackDto(
                                key = "02",
                                title = "Част 2",
                                trackUrl = "yoto:#shaPart2",
                                type = "audio",
                                format = "m4a",
                                duration = 240,
                                fileSize = 3_100_000L,
                                display = YotoDisplayDto(icon16x16 = "yoto:#t2Icon"),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val (draft, tracks) = YotoContentMapper.fromYotoContent(remote, nowMs = 999L)

        assertEquals("abc12", draft.editingCardId)
        assertEquals("Облачна приказка", draft.title)
        assertEquals(2, tracks.size)

        assertEquals(TrackSourceType.EXISTING_REMOTE, tracks[0].sourceType)
        assertEquals(TrackUploadStatus.DONE, tracks[0].uploadStatus)
        assertEquals("shaPart1", tracks[0].transcodedSha256)
        assertEquals(2_500_000L, tracks[0].transcodedSize)
        assertEquals(180, tracks[0].transcodedDuration)
        assertEquals("yoto:#chIcon", tracks[0].icon16x16)

        assertEquals(1, tracks[1].position)
        assertEquals("shaPart2", tracks[1].transcodedSha256)
        assertEquals("m4a", tracks[1].transcodedFormat)
        assertEquals("yoto:#t2Icon", tracks[1].icon16x16)
    }

    @Test
    fun `BulgarianPodcastSeed contains all 9 verified Bulgarian RSS URLs`() {
        val urls = BulgarianPodcastSeed.FEEDS.map { it.rssUrl }
        assertEquals(9, BulgarianPodcastSeed.FEEDS.size)
        assertEquals(9, urls.toSet().size)
        assertTrue(BulgarianPodcastSeed.FEEDS.all { it.isBuiltIn })
        assertTrue(
            urls.containsAll(
                listOf(
                    "https://anchor.fm/s/1e33d9e8/podcast/rss",
                    "https://anchor.fm/s/22765c9c/podcast/rss",
                    "https://anchor.fm/s/10b7c91f4/podcast/rss",
                    "https://rss.buzzsprout.com/1144163.rss",
                    "https://www.buzzsprout.com/2091591.rss",
                    "https://anchor.fm/s/e2b3fc8/podcast/rss",
                    "https://anchor.fm/s/112d07998/podcast/rss",
                    "https://anchor.fm/s/fc14a828/podcast/rss",
                    "https://www.spreaker.com/show/5525333/episodes/feed",
                ),
            ),
        )
    }
}
