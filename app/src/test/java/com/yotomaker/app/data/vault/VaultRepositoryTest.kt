package com.yotomaker.app.data.vault

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultRepositoryTest {

    @Test
    fun `importBackupJson deduplicates existing yotoUri rows and returns count of newly imported cards`() = runTest {
        val dao = FakeSavedCardDao()
        val codec = VaultBackupCodec(clock = { 1_700_000_000_000L })
        val repository = VaultRepository(dao = dao, backupCodec = codec)

        val existingId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Existing Bedtime Card",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                sourceTagUid = "04:11:22:33:44:55:66",
                yotoPlaylistId = "pl_existing",
                notes = "Keep original notes",
                createdAt = 1_699_000_000_000L,
                lastWrittenAt = 1_699_100_000_000L,
            ),
        )
        assertTrue(existingId > 0L)

        val backupJson = codec.encode(
            listOf(
                SavedCardEntity(
                    id = 99L,
                    title = "Duplicate From Backup Should Be Skipped",
                    cardId = "7IgEA",
                    yotoUri = "https://yoto.io/7IgEA",
                    sourceTagUid = null,
                    yotoPlaylistId = null,
                    notes = "Should not overwrite",
                    createdAt = 1_699_200_000_000L,
                    lastWrittenAt = null,
                ),
                SavedCardEntity(
                    id = 100L,
                    title = "Dinosaur Facts",
                    cardId = "abc12",
                    yotoUri = "https://yoto.io/abc12",
                    sourceTagUid = "04:AA:BB:CC:DD:EE:FF",
                    yotoPlaylistId = "pl_dino",
                    notes = null,
                    createdAt = 1_699_300_000_000L,
                    lastWrittenAt = null,
                ),
                SavedCardEntity(
                    id = 101L,
                    title = "Space Adventures",
                    cardId = "xyz99",
                    yotoUri = "https://share.yoto.co/p/xyz99",
                    sourceTagUid = null,
                    yotoPlaylistId = null,
                    notes = "New share card",
                    createdAt = 1_699_400_000_000L,
                    lastWrittenAt = 1_699_450_000_000L,
                ),
                // Also verify duplicate within the same backup payload is imported only once.
                SavedCardEntity(
                    id = 102L,
                    title = "Duplicate Inside Same Backup",
                    cardId = "abc12",
                    yotoUri = "https://yoto.io/abc12",
                    sourceTagUid = null,
                    yotoPlaylistId = null,
                    notes = null,
                    createdAt = 1_699_500_000_000L,
                    lastWrittenAt = null,
                ),
            ),
        )

        val importResult = repository.importBackupJson(backupJson)

        assertTrue(importResult.isSuccess)
        assertEquals(2, importResult.getOrThrow())

        val storedCards = repository.observeCards("").first()
        assertEquals(3, storedCards.size)
        assertEquals(1, storedCards.count { it.yotoUri == "https://yoto.io/7IgEA" })
        assertEquals(
            "Existing Bedtime Card",
            storedCards.first { it.yotoUri == "https://yoto.io/7IgEA" }.title,
        )
        assertEquals(
            "Dinosaur Facts",
            storedCards.first { it.yotoUri == "https://yoto.io/abc12" }.title,
        )
        assertEquals(
            "Space Adventures",
            storedCards.first { it.yotoUri == "https://share.yoto.co/p/xyz99" }.title,
        )

        // Corrupt JSON should fail without modifying stored cards.
        assertTrue(repository.importBackupJson("{corrupt").isFailure)
        assertEquals(3, repository.observeCards("").first().size)
    }

    @Test
    fun `observeCards filters by title or cardId case-insensitively`() = runTest {
        val dao = FakeSavedCardDao()
        val codec = VaultBackupCodec(clock = { 1_700_000_000_000L })
        val repository = VaultRepository(dao = dao, backupCodec = codec)

        val bedtimeId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Bedtime Stories",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                sourceTagUid = null,
                yotoPlaylistId = null,
                notes = null,
                createdAt = 100L,
                lastWrittenAt = null,
            ),
        )
        val morningId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Morning Songs",
                cardId = "AbC12",
                yotoUri = "https://yoto.io/AbC12",
                sourceTagUid = null,
                yotoPlaylistId = null,
                notes = null,
                createdAt = 200L,
                lastWrittenAt = null,
            ),
        )
        val dinoId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Dinosaur Facts",
                cardId = "xyz99",
                yotoUri = "https://yoto.io/xyz99",
                sourceTagUid = null,
                yotoPlaylistId = null,
                notes = null,
                createdAt = 300L,
                lastWrittenAt = null,
            ),
        )

        val allCards = repository.observeCards("").first()
        assertEquals(listOf(dinoId, morningId, bedtimeId), allCards.map { it.id })

        val byTitleUpper = repository.observeCards("BEDTIME").first()
        assertEquals(listOf("Bedtime Stories"), byTitleUpper.map { it.title })

        val byCardIdLower = repository.observeCards("abc12").first()
        assertEquals(listOf("Morning Songs"), byCardIdLower.map { it.title })

        val noMatches = repository.observeCards("nonexistent").first()
        assertTrue(noMatches.isEmpty())

        // Verify markWritten, exportBackupJson, and deleteCard also behave cleanly.
        repository.markWritten(bedtimeId, timestamp = 999L)
        val updatedBedtime = repository.observeCards("7igea").first().single()
        assertEquals(999L, updatedBedtime.lastWrittenAt)

        val exportedJson = repository.exportBackupJson()
        val decodedExport = codec.decode(exportedJson).getOrThrow()
        assertEquals(3, decodedExport.size)

        repository.deleteCard(morningId)
        val afterDelete = repository.observeCards("").first()
        assertEquals(2, afterDelete.size)
        assertNull(afterDelete.firstOrNull { it.id == morningId })
    }

    @Test
    fun `observeCards matches Bulgarian Cyrillic case-insensitively and treats percent literally`() = runTest {
        val dao = FakeSavedCardDao()
        val repository = VaultRepository(
            dao = dao,
            backupCodec = VaultBackupCodec(clock = { 1_700_000_000_000L }),
        )

        repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Приказки за лека нощ",
                cardId = "bg001",
                yotoUri = "https://yoto.io/bg001",
                createdAt = 100L,
            ),
        )
        repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "100% Мечо Пух",
                cardId = "bg002",
                yotoUri = "https://yoto.io/bg002",
                createdAt = 200L,
            ),
        )
        repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "1000 песни за деца",
                cardId = "bg003",
                yotoUri = "https://yoto.io/bg003",
                createdAt = 300L,
            ),
        )

        val cyrillicMatches = repository.observeCards("ПРИКАЗКИ").first()
        assertEquals(listOf("Приказки за лека нощ"), cyrillicMatches.map { it.title })

        val literalPercentMatches = repository.observeCards("100%").first()
        assertEquals(listOf("100% Мечо Пух"), literalPercentMatches.map { it.title })
    }

    @Test
    fun `saveOrUpdateCard updates existing row and preserves positive id when upsert returns -1`() = runTest {
        val dao = FakeSavedCardDao()
        val repository = VaultRepository(
            dao = dao,
            backupCodec = VaultBackupCodec(clock = { 1_700_000_000_000L }),
        )

        val insertedId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Първо заглавие",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                createdAt = 100L,
            ),
        )
        assertTrue(insertedId > 0L)

        val original = repository.observeCards("").first().single()
        val updatedId = repository.saveOrUpdateCard(
            original.copy(title = "Обновено заглавие", notes = "Нова бележка"),
        )

        assertEquals(insertedId, updatedId)
        val stored = repository.observeCards("").first()
        assertEquals(1, stored.size)
        assertEquals("Обновено заглавие", stored.single().title)
        assertEquals("Нова бележка", stored.single().notes)
    }

    private class FakeSavedCardDao : SavedCardDao {
        private val cards = mutableListOf<SavedCardEntity>()
        private val cardsFlow = MutableStateFlow<List<SavedCardEntity>>(emptyList())
        private var nextId = 1L

        override fun observeAll(): Flow<List<SavedCardEntity>> {
            return cardsFlow.map { list ->
                list.sortedByDescending { it.createdAt }
            }
        }

        override suspend fun upsert(card: SavedCardEntity): Long {
            if (card.id == 0L) {
                val inserted = card.copy(id = nextId++)
                cards.add(inserted)
                publish()
                return inserted.id
            }
            val existingIndex = cards.indexOfFirst { it.id == card.id }
            if (existingIndex >= 0) {
                cards[existingIndex] = card
                publish()
                return -1L
            }
            cards.add(card)
            publish()
            return card.id
        }

        override suspend fun findByUri(yotoUri: String): SavedCardEntity? {
            return cards.firstOrNull { it.yotoUri == yotoUri }
        }

        override suspend fun updateLastWrittenAt(id: Long, timestamp: Long) {
            val index = cards.indexOfFirst { it.id == id }
            if (index >= 0) {
                cards[index] = cards[index].copy(lastWrittenAt = timestamp)
                publish()
            }
        }

        override suspend fun deleteById(id: Long) {
            cards.removeAll { it.id == id }
            publish()
        }

        override suspend fun getAllOnce(): List<SavedCardEntity> {
            return cards.sortedByDescending { it.createdAt }
        }

        private fun publish() {
            cardsFlow.value = cards.toList()
        }
    }
}
