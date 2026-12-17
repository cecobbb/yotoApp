package com.yotomaker.app.podcasts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RssFeedParserTest {

    private val parser = RssFeedParser()

    @Test
    fun `RssFeedParser extracts episode title, enclosure url and length, and parses itunes duration formats`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>Златните приказки</title>
                <item>
                  <title>Приказка 1</title>
                  <enclosure url="https://cdn.example.com/ep1.mp3?src=rss" length="4567890" type="audio/mpeg" />
                  <itunes:duration>05:20</itunes:duration>
                  <pubDate>Mon, 01 Dec 2025 10:00:00 GMT</pubDate>
                </item>
                <item>
                  <title>Приказка 2</title>
                  <enclosure url="https://cdn.example.com/ep2.m4a" type="audio/mp4" />
                  <itunes:duration>01:05:10</itunes:duration>
                </item>
                <item>
                  <title>Приказка 3</title>
                  <enclosure url="https://cdn.example.com/ep3.mp3" type="audio/mpeg" />
                  <itunes:duration>320</itunes:duration>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val result = parser.parseWithChannel(xml.byteInputStream())

        assertTrue(result.isSuccess)
        val feed = result.getOrThrow()
        assertEquals("Златните приказки", feed.channelTitle)
        assertEquals(3, feed.episodes.size)

        assertEquals("Приказка 1", feed.episodes[0].title)
        assertEquals("https://cdn.example.com/ep1.mp3?src=rss", feed.episodes[0].audioUrl)
        assertEquals(4_567_890L, feed.episodes[0].lengthBytes)
        assertEquals(320, feed.episodes[0].durationSec)

        assertEquals(3910, feed.episodes[1].durationSec)
        assertEquals(320, feed.episodes[2].durationSec)
    }

    @Test
    fun `RssFeedParser skips items without audio enclosure and succeeds when duration and length are missing`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Смесен фийд</title>
                <item>
                  <title>Новина без аудио</title>
                  <description>Само текст</description>
                </item>
                <item>
                  <title>Видео епизод</title>
                  <enclosure url="https://cdn.example.com/video.mp4" type="video/mp4" length="99999" />
                </item>
                <item>
                  <title>Кратка приказка без метаданни</title>
                  <enclosure url="https://cdn.example.com/story.mp3" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val result = parser.parse(xml.byteInputStream())

        assertTrue(result.isSuccess)
        val episodes = result.getOrThrow()
        assertEquals(1, episodes.size)
        assertEquals("Кратка приказка без метаданни", episodes[0].title)
        assertEquals("https://cdn.example.com/story.mp3", episodes[0].audioUrl)
        assertNull(episodes[0].lengthBytes)
        assertNull(episodes[0].durationSec)
    }
}
