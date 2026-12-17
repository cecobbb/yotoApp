package com.yotomaker.app.data.cloud

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftDao {
    @Query("SELECT * FROM playlist_drafts WHERE id = :draftId LIMIT 1")
    fun observeDraft(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID): Flow<PlaylistDraftEntity?>

    @Query("SELECT * FROM playlist_drafts WHERE id = :draftId LIMIT 1")
    suspend fun getDraft(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID): PlaylistDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: PlaylistDraftEntity)

    @Query("SELECT * FROM track_drafts WHERE draftId = :draftId ORDER BY position ASC, id ASC")
    fun observeTracks(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID): Flow<List<TrackDraftEntity>>

    @Query("SELECT * FROM track_drafts WHERE draftId = :draftId ORDER BY position ASC, id ASC")
    suspend fun getTracks(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID): List<TrackDraftEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrack(track: TrackDraftEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<TrackDraftEntity>)

    @Update
    suspend fun updateTrack(track: TrackDraftEntity)

    @Update
    suspend fun updateTracks(tracks: List<TrackDraftEntity>)

    @Query("DELETE FROM track_drafts WHERE id = :trackId")
    suspend fun deleteTrack(trackId: Long)

    @Query("DELETE FROM track_drafts WHERE draftId = :draftId")
    suspend fun deleteTracksForDraft(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID)

    @Transaction
    suspend fun replaceDraftAndTracks(draft: PlaylistDraftEntity, tracks: List<TrackDraftEntity>) {
        upsertDraft(draft)
        deleteTracksForDraft(draft.id)
        if (tracks.isNotEmpty()) {
            insertTracks(tracks.mapIndexed { index, track -> track.copy(draftId = draft.id, position = index) })
        }
    }

    @Transaction
    suspend fun updateTrackPositions(tracks: List<TrackDraftEntity>) {
        if (tracks.isNotEmpty()) {
            updateTracks(tracks)
        }
    }
}
