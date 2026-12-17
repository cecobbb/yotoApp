package com.yotomaker.app.data.cloud

/**
 * Curated offline catalog of 9 verified Bulgarian children's RSS podcast feeds.
 */
object BulgarianPodcastSeed {
    val FEEDS: List<PodcastFeedEntity> = listOf(
        PodcastFeedEntity(
            title = "Приказки за лека нощ",
            author = "Яна Иванова",
            rssUrl = "https://anchor.fm/s/1e33d9e8/podcast/rss",
            description = "Български народни приказки, Елин Пелин (за приспиване)",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Златните приказки",
            author = "Диляна Атанасова",
            rssUrl = "https://anchor.fm/s/22765c9c/podcast/rss",
            description = "Над 190 епизода: приказки, стихчета, гатанки, песни",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Приказки за малки и пораснали деца – аудиокниги",
            author = "Николета Сивова",
            rssUrl = "https://anchor.fm/s/10b7c91f4/podcast/rss",
            description = "Български народни приказки и детски книжки",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Лисиците четат",
            author = "Fox Book Café & Ели Мантовска",
            rssUrl = "https://rss.buzzsprout.com/1144163.rss",
            description = "Приказки и римувани стихчета (2–7 г.)",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Приказки за лека нощ с Теди и Вани",
            author = "Вергиния Андонова",
            rssUrl = "https://www.buzzsprout.com/2091591.rss",
            description = "Приказки, коледни стихотворения и песни",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Приказки по Телефона",
            author = "Съвременни БГ автори",
            rssUrl = "https://anchor.fm/s/e2b3fc8/podcast/rss",
            description = "Безплатни авторски приказки, четени от авторите",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Приказки от кухненския шкаф",
            author = "Krina Bulgaria / Теа Минкова",
            rssUrl = "https://anchor.fm/s/112d07998/podcast/rss",
            description = "Авторски детски истории",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Работилница за приказки",
            author = "Дара Симеонова (логопед)",
            rssUrl = "https://anchor.fm/s/fc14a828/podcast/rss",
            description = "Приказки и образователни истории за развитие на речта",
            isBuiltIn = true,
        ),
        PodcastFeedEntity(
            title = "Приказки по смартфона за родители",
            author = "Димитър Ганчев",
            rssUrl = "https://www.spreaker.com/show/5525333/episodes/feed",
            description = "Кратки поучителни истории",
            isBuiltIn = true,
        ),
    )
}
