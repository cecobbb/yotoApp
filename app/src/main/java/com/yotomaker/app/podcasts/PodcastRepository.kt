package com.yotomaker.app.podcasts

import com.yotomaker.app.data.cloud.BulgarianPodcastSeed
import com.yotomaker.app.data.cloud.PodcastFeedDao
import com.yotomaker.app.data.cloud.PodcastFeedEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI

/**
 * Manages built-in Bulgarian kids' RSS feeds, custom RSS subscriptions, and episode fetching.
 */
class PodcastRepository(
    private val dao: PodcastFeedDao,
    private val httpClient: OkHttpClient,
    private val parser: RssFeedParser = RssFeedParser(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun observeFeeds(): Flow<List<PodcastFeedEntity>> = dao.observeAll()

    suspend fun ensureSeeded() = withContext(ioDispatcher) {
        if (dao.count() == 0) {
            dao.insertAll(BulgarianPodcastSeed.FEEDS)
        }
    }

    suspend fun fetchEpisodes(rssUrl: String): Result<List<RssEpisode>> =
        fetchParsedFeed(rssUrl).map { it.episodes }

    suspend fun addCustomFeed(title: String, rssUrl: String): Result<Long> = withContext(ioDispatcher) {
        runCatching {
            val cleanUrl = rssUrl.trim()
            val parsedUri = runCatching { URI(cleanUrl) }.getOrNull()
                ?: throw IllegalArgumentException("Невалиден RSS адрес.")
            if (!parsedUri.scheme.equals("https", ignoreCase = true) || parsedUri.host.isNullOrBlank()) {
                throw IllegalArgumentException("Въведете валиден https:// RSS адрес.")
            }

            val parsedFeed = fetchParsedFeed(cleanUrl).getOrThrow()
            val resolvedTitle = title.trim().ifEmpty {
                parsedFeed.channelTitle ?: parsedUri.host
            }

            val insertedId = dao.insert(
                PodcastFeedEntity(
                    title = resolvedTitle,
                    author = parsedUri.host,
                    rssUrl = cleanUrl,
                    description = "Потребителски RSS подкаст (${parsedFeed.episodes.size} епизода)",
                    isBuiltIn = false,
                ),
            )
            if (insertedId <= 0L) {
                throw IllegalArgumentException("Този RSS адрес вече е добавен.")
            }
            insertedId
        }
    }

    suspend fun deleteCustomFeed(id: Long) = withContext(ioDispatcher) {
        dao.deleteCustom(id)
    }

    private suspend fun fetchParsedFeed(rssUrl: String): Result<ParsedRssFeed> = withContext(ioDispatcher) {
        runCatching {
            val request = Request.Builder()
                .url(rssUrl)
                .header("Accept", "application/rss+xml, application/xml, text/xml")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Неуспешно зареждане на RSS (HTTP ${response.code}).")
                }
                val body = response.body ?: throw IOException("Празен RSS отговор.")
                body.byteStream().use { stream ->
                    parser.parseWithChannel(stream).getOrThrow()
                }
            }
        }
    }
}
