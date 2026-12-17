package com.yotomaker.app.data.vault

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedCardDao {
    @Query(
        "SELECT * FROM saved_cards " +
            "WHERE title LIKE '%' || :query || '%' OR cardId LIKE '%' || :query || '%' " +
            "ORDER BY createdAt DESC",
    )
    fun observeCards(query: String): Flow<List<SavedCardEntity>>

    @Upsert
    suspend fun upsert(card: SavedCardEntity): Long

    @Query("SELECT * FROM saved_cards WHERE yotoUri = :yotoUri LIMIT 1")
    suspend fun findByUri(yotoUri: String): SavedCardEntity?

    @Query("UPDATE saved_cards SET lastWrittenAt = :timestamp WHERE id = :id")
    suspend fun updateLastWrittenAt(id: Long, timestamp: Long)

    @Query("DELETE FROM saved_cards WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM saved_cards ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<SavedCardEntity>
}
