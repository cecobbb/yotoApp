package com.yotomaker.app.data.vault

import kotlinx.coroutines.flow.Flow

class VaultRepository(
    private val dao: SavedCardDao,
    private val backupCodec: VaultBackupCodec,
) {
    fun observeCards(query: String): Flow<List<SavedCardEntity>> {
        return dao.observeCards(query.trim())
    }

    suspend fun saveOrUpdateCard(card: SavedCardEntity): Long {
        val rowId = dao.upsert(card)
        return if (rowId > 0L) rowId else card.id
    }

    suspend fun markWritten(id: Long, timestamp: Long) {
        dao.updateLastWrittenAt(id = id, timestamp = timestamp)
    }

    suspend fun deleteCard(id: Long) {
        dao.deleteById(id)
    }

    suspend fun exportBackupJson(): String {
        return backupCodec.encode(dao.getAllOnce())
    }

    suspend fun importBackupJson(json: String): Result<Int> {
        val decoded = backupCodec.decode(json).getOrElse { error ->
            return Result.failure(error)
        }
        var importedCount = 0
        for (card in decoded) {
            if (dao.findByUri(card.yotoUri) == null) {
                dao.upsert(card.copy(id = 0L))
                importedCount++
            }
        }
        return Result.success(importedCount)
    }
}
