package com.yotomaker.app.data.vault

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "saved_cards",
    indices = [Index(value = ["yotoUri"])],
)
data class SavedCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val cardId: String,
    val yotoUri: String,
    val sourceTagUid: String? = null,
    val yotoPlaylistId: String? = null,
    val notes: String? = null,
    val createdAt: Long,
    val lastWrittenAt: Long? = null,
)
