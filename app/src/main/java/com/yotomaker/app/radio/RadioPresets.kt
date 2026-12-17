package com.yotomaker.app.radio

data class RadioPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val format: String,
    val isExperimentalHttp: Boolean,
)

/**
 * Curated Bulgarian online children's radio presets for `type = "stream"` Yoto cards.
 */
object RadioPresets {
    val ALL: List<RadioPreset> = listOf(
        RadioPreset(
            id = "briefley",
            title = "Briefley Radio",
            subtitle = "Съвместим HTTPS (MP3) — детски аудиоприказки, песнички и истории",
            streamUrl = "https://listen.radioking.com/radio/772229/stream/839543",
            format = "mp3",
            isExperimentalHttp = false,
        ),
        RadioPreset(
            id = "detskoto_bnr",
            title = "Детското.БНР",
            subtitle = "Експериментален HTTP (AAC) — може да не работи на всички Yoto плеъри",
            streamUrl = "http://stream.bnr.bg:8013/detskoto-bnr.aac",
            format = "aac",
            isExperimentalHttp = true,
        ),
    )
}
