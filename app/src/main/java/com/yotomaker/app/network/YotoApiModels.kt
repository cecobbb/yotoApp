package com.yotomaker.app.network

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@OptIn(ExperimentalSerializationApi::class)
val yotoNetworkJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

@Serializable
data class UploadUrlEnvelope(
    val upload: UploadUrlInfo,
)

@Serializable
data class UploadUrlInfo(
    val uploadUrl: String,
    val uploadId: String,
)

@Serializable
data class TranscodedEnvelope(
    val transcode: TranscodedMediaInfo? = null,
    val data: TranscodedDataWrapper? = null,
) {
    fun resolvedTranscode(): TranscodedMediaInfo? = data?.transcode ?: transcode
}

@Serializable
data class TranscodedDataWrapper(
    val transcode: TranscodedMediaInfo? = null,
)

@Serializable
data class TranscodedDetails(
    val duration: Double? = null,
    val fileSize: Long? = null,
    val channels: String? = null,
    val format: String? = null,
)

@Serializable
data class TranscodedMediaInfo(
    val transcodedSha256: String? = null,
    val transcodedInfo: TranscodedDetails? = null,
    val duration: Double? = null,
    val fileSize: Long? = null,
    val channels: String? = null,
    val format: String? = null,
) {
    fun resolvedDurationSec(): Int? =
        (transcodedInfo?.duration ?: duration)?.roundToInt()

    fun resolvedFileSizeBytes(): Long? =
        transcodedInfo?.fileSize ?: fileSize

    fun resolvedFormat(): String? =
        transcodedInfo?.format ?: format
}

@Serializable
data class YotoContentPayload(
    val cardId: String? = null,
    val title: String,
    val content: YotoContentBody,
    val metadata: YotoContentMetadata? = null,
)

@Serializable
data class YotoContentBody(
    val chapters: List<YotoChapterDto> = emptyList(),
    val playbackType: String = "linear",
)

@Serializable
data class YotoChapterDto(
    val key: String,
    val title: String,
    val overlayLabel: String? = null,
    val tracks: List<YotoTrackDto> = emptyList(),
    val display: YotoDisplayDto? = null,
)

@Serializable
data class YotoTrackDto(
    val key: String,
    val title: String,
    val trackUrl: String,
    val type: String = "audio",
    val format: String? = null,
    val duration: Int? = null,
    val fileSize: Long? = null,
    val display: YotoDisplayDto? = null,
)

@Serializable
data class YotoDisplayDto(
    val icon16x16: String? = null,
)

@Serializable
data class YotoContentMetadata(
    val description: String? = null,
)

@Serializable
data class YotoContentResponse(
    val card: YotoContentPayload? = null,
    val cardId: String? = null,
    val title: String? = null,
    val content: YotoContentBody? = null,
    val metadata: YotoContentMetadata? = null,
) {
    fun resolvedCardId(): String? = card?.cardId ?: cardId

    fun resolvedPayload(): YotoContentPayload? {
        if (card != null) return card
        val body = content ?: return null
        return YotoContentPayload(
            cardId = cardId,
            title = title.orEmpty(),
            content = body,
            metadata = metadata,
        )
    }
}

@Serializable
data class YotoMyoListResponse(
    val cards: List<YotoCardSummaryDto> = emptyList(),
)

@Serializable
data class YotoCardSummaryDto(
    val cardId: String,
    val title: String = "",
    val content: YotoContentBody? = null,
    val metadata: YotoContentMetadata? = null,
)

@Serializable
data class YotoIconsResponse(
    val displayIcons: List<YotoIconDto> = emptyList(),
)

@Serializable
data class YotoIconDto(
    val displayIconId: String = "",
    val title: String = "",
    val url: String? = null,
    val mediaId: String? = null,
) {
    fun yotoIconRef(): String = "yoto:#${mediaId ?: displayIconId}"
}
