package com.yotomaker.app.radio

import java.net.URI
import java.util.Locale

/**
 * Validates direct radio stream URLs before creating a Yoto live stream card.
 * Rejects playlist wrapper files (`.m3u`, `.pls`), web pages (`.html`), and unencrypted
 * `http://` streams unless [allowExperimentalHttp] is explicitly enabled in Settings.
 */
class RadioStreamValidator {

    fun validateCustomStreamUrl(
        url: String,
        allowExperimentalHttp: Boolean,
    ): Result<String> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Въведете URL адрес на радио поток."))
        }

        val parsed = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Невалиден URL адрес на поток."))

        val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
        val host = parsed.host.orEmpty()
        if (host.isBlank()) {
            return Result.failure(IllegalArgumentException("URL адресът трябва да съдържа валиден домейн."))
        }

        when (scheme) {
            "https" -> Unit
            "http" -> {
                if (!allowExperimentalHttp) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Нешифрованите http:// потоци изискват включена експериментална отметка в Настройки.",
                        ),
                    )
                }
            }
            else -> {
                return Result.failure(
                    IllegalArgumentException("Потокът трябва да започва с https://."),
                )
            }
        }

        val pathLower = parsed.path.orEmpty().lowercase(Locale.US)
        if (REJECTED_EXTENSIONS.any { pathLower.endsWith(it) }) {
            return Result.failure(
                IllegalArgumentException(
                    "Yoto изисква директен MP3/AAC поток, не плейлист или уеб страница (.m3u/.pls/.html).",
                ),
            )
        }

        return Result.success(trimmed)
    }

    fun inferFormat(url: String): String {
        val path = runCatching { URI(url.trim()).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        return when {
            path.endsWith(".aac") -> "aac"
            else -> "mp3"
        }
    }

    companion object {
        private val REJECTED_EXTENSIONS = listOf(".m3u", ".m3u8", ".pls", ".html", ".htm")
    }
}
