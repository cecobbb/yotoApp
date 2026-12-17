package com.yotomaker.app.data.cloud

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastFeedDao {
    @Query("SELECT * FROM podcast_feeds ORDER BY isBuiltIn DESC, id ASC")
    fun observeAll(): Flow<List<PodcastFeedEntity>>

    @Query("SELECT COUNT(*) FROM podcast_feeds")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(feeds: List<PodcastFeedEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(feed: PodcastFeedEntity): Long

    @Query("DELETE FROM podcast_feeds WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustom(id: Long)
}
