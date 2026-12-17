package com.yotomaker.app.data.cloud

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

enum class TrackSourceType {
    LOCAL_FILE,
    VOICE_RECORDING,
    RSS_OFFLINE,
    RSS_STREAM,
    RADIO_STREAM,
    EXISTING_REMOTE,
}

enum class TrackUploadStatus {
    PENDING,
    DOWNLOADING,
    UPLOADING,
    TRANSCODING,
    DONE,
    FAILED,
}

@Entity(tableName = "playlist_drafts")
data class PlaylistDraftEntity(
    @PrimaryKey val id: Long = DEFAULT_DRAFT_ID,
    val title: String = "",
    val editingCardId: String? = null,
    val coverIcon16x16: String? = null,
    val publishedCardId: String? = null,
    val updatedAt: Long = 0L,
) {
    companion object {
        const val DEFAULT_DRAFT_ID = 1L
    }
}

@Entity(
    tableName = "track_drafts",
    indices = [Index(value = ["draftId", "position"])],
)
data class TrackDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID,
    val position: Int,
    val title: String,
    val icon16x16: String? = null,
    val sourceType: TrackSourceType,
    val localUriOrPath: String? = null,
    val remoteUrl: String? = null,
    val mimeType: String? = null,
    val durationSec: Int? = null,
    val fileSizeBytes: Long? = null,
    val uploadStatus: TrackUploadStatus = TrackUploadStatus.PENDING,
    val transcodedSha256: String? = null,
    val transcodedFormat: String? = null,
    val transcodedSize: Long? = null,
    val transcodedDuration: Int? = null,
    val errorMessage: String? = null,
)

@Entity(
    tableName = "podcast_feeds",
    indices = [Index(value = ["rssUrl"], unique = true)],
)
data class PodcastFeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val author: String,
    val rssUrl: String,
    val description: String,
    val isBuiltIn: Boolean,
)

class CloudTypeConverters {
    @TypeConverter
    fun fromSourceType(value: TrackSourceType): String = value.name

    @TypeConverter
    fun toSourceType(raw: String): TrackSourceType = TrackSourceType.valueOf(raw)

    @TypeConverter
    fun fromUploadStatus(value: TrackUploadStatus): String = value.name

    @TypeConverter
    fun toUploadStatus(raw: String): TrackUploadStatus = TrackUploadStatus.valueOf(raw)
}
