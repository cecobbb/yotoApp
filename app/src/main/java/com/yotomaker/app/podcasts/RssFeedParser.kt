package com.yotomaker.app.podcasts

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.SAXParserFactory

data class RssEpisode(
    val title: String,
    val audioUrl: String,
    val mimeType: String?,
    val lengthBytes: Long?,
    val durationSec: Int?,
    val pubDate: String?,
)

data class ParsedRssFeed(
    val channelTitle: String?,
    val episodes: List<RssEpisode>,
)

/**
 * Pure-JVM & Android compatible RSS 2.0 / iTunes feed parser built on JDK SAX so unit tests run
 * without Robolectric while safely skipping non-audio items and missing optional tags.
 */
class RssFeedParser {

    fun parse(xmlInputStream: InputStream): Result<List<RssEpisode>> =
        parseWithChannel(xmlInputStream).map { it.episodes }

    fun parseWithChannel(xmlInputStream: InputStream): Result<ParsedRssFeed> = runCatching {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }

        val handler = RssSaxHandler()
        factory.newSAXParser().parse(xmlInputStream, handler)
        ParsedRssFeed(
            channelTitle = handler.channelTitle?.trim()?.takeIf { it.isNotEmpty() },
            episodes = handler.episodes.toList(),
        )
    }

    internal fun parseItunesDuration(raw: String?): Int? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split(':')
        return when (parts.size) {
            1 -> parts[0].toIntOrNull()?.takeIf { it >= 0 }
            2 -> {
                val min = parts[0].toIntOrNull() ?: return null
                val sec = parts[1].toIntOrNull() ?: return null
                if (min < 0 || sec < 0) null else min * 60 + sec
            }
            3 -> {
                val hrs = parts[0].toIntOrNull() ?: return null
                val min = parts[1].toIntOrNull() ?: return null
                val sec = parts[2].toIntOrNull() ?: return null
                if (hrs < 0 || min < 0 || sec < 0) null else hrs * 3600 + min * 60 + sec
            }
            else -> null
        }
    }

    private inner class RssSaxHandler : DefaultHandler() {
        var channelTitle: String? = null
        val episodes = mutableListOf<RssEpisode>()

        private var inChannel = false
        private var inItem = false
        private var currentElement = StringBuilder()
        private var captureText = false

        private var itemTitle: String? = null
        private var itemEnclosureUrl: String? = null
        private var itemEnclosureMime: String? = null
        private var itemEnclosureLength: Long? = null
        private var itemDurationSec: Int? = null
        private var itemPubDate: String? = null

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?,
        ) {
            val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).lowercase(Locale.US)
            val fullTag = qName.orEmpty().lowercase(Locale.US)

            if (tag == "channel" && !inItem) {
                inChannel = true
                return
            }

            if (tag == "item") {
                inItem = true
                itemTitle = null
                itemEnclosureUrl = null
                itemEnclosureMime = null
                itemEnclosureLength = null
                itemDurationSec = null
                itemPubDate = null
                return
            }

            if (inItem) {
                if (tag == "enclosure") {
                    val url = attributes?.getValue("url")?.trim().orEmpty()
                    val type = attributes?.getValue("type")?.trim()?.takeIf { it.isNotEmpty() }
                    val length = attributes?.getValue("length")?.trim()?.toLongOrNull()?.takeIf { it > 0L }
                    if (isAudioEnclosure(url, type)) {
                        itemEnclosureUrl = url
                        itemEnclosureMime = type
                        itemEnclosureLength = length
                    }
                    captureText = false
                } else if (tag == "title" && fullTag == "title" ||
                    tag == "pubdate" ||
                    tag == "duration" ||
                    fullTag == "itunes:duration"
                ) {
                    currentElement.setLength(0)
                    captureText = true
                } else {
                    captureText = false
                }
            } else if (inChannel && tag == "title" && fullTag == "title" && channelTitle == null) {
                currentElement.setLength(0)
                captureText = true
            } else {
                captureText = false
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (captureText) {
                currentElement.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).lowercase(Locale.US)
            val fullTag = qName.orEmpty().lowercase(Locale.US)

            if (tag == "item" && inItem) {
                val url = itemEnclosureUrl
                if (!url.isNullOrBlank()) {
                    episodes += RssEpisode(
                        title = itemTitle?.trim()?.takeIf { it.isNotEmpty() } ?: "Епизод",
                        audioUrl = url,
                        mimeType = itemEnclosureMime,
                        lengthBytes = itemEnclosureLength,
                        durationSec = itemDurationSec,
                        pubDate = itemPubDate?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
                inItem = false
                captureText = false
                return
            }

            if (captureText) {
                val text = currentElement.toString().trim()
                if (inItem) {
                    when {
                        tag == "title" && fullTag == "title" && itemTitle == null -> itemTitle = text
                        tag == "pubdate" -> itemPubDate = text
                        tag == "duration" || fullTag == "itunes:duration" ->
                            itemDurationSec = parseItunesDuration(text)
                    }
                } else if (inChannel && tag == "title" && fullTag == "title" && channelTitle == null) {
                    channelTitle = text
                }
                captureText = false
            }
        }

        private fun isAudioEnclosure(url: String, mimeType: String?): Boolean {
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                return false
            }
            if (mimeType != null && mimeType.lowercase(Locale.US).startsWith("audio/")) {
                return true
            }
            val cleanPath = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            return cleanPath.endsWith(".mp3") || cleanPath.endsWith(".m4a") || cleanPath.endsWith(".aac")
        }
    }
}
