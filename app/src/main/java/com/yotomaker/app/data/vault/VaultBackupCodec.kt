package com.yotomaker.app.data.vault

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VaultBackupEnvelope(
    val schemaVersion: Int = VaultBackupCodec.SCHEMA_VERSION,
    val exportedAt: Long,
    val cards: List<VaultBackupCard>,
)

@Serializable
data class VaultBackupCard(
    val id: Long = 0,
    val title: String,
    val cardId: String,
    val yotoUri: String,
    val sourceTagUid: String? = null,
    val yotoPlaylistId: String? = null,
    val notes: String? = null,
    val createdAt: Long,
    val lastWrittenAt: Long? = null,
)

class VaultBackupCodec(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val jsonFormat = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(cards: List<SavedCardEntity>): String {
        val envelope = VaultBackupEnvelope(
            schemaVersion = SCHEMA_VERSION,
            exportedAt = clock(),
            cards = cards.map { it.toBackupCard() },
        )
        return jsonFormat.encodeToString(envelope)
    }

    fun decode(json: String): Result<List<SavedCardEntity>> {
        if (json.isBlank()) {
            return Result.failure(IllegalArgumentException("Backup JSON is empty."))
        }
        return try {
            val envelope = jsonFormat.decodeFromString<VaultBackupEnvelope>(json)
            if (envelope.schemaVersion != SCHEMA_VERSION) {
                return Result.failure(
                    IllegalArgumentException(
                        "Unsupported backup schemaVersion: ${envelope.schemaVersion} (expected $SCHEMA_VERSION).",
                    ),
                )
            }
            Result.success(envelope.cards.map { it.toEntity() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun SavedCardEntity.toBackupCard(): VaultBackupCard = VaultBackupCard(
        id = id,
        title = title,
        cardId = cardId,
        yotoUri = yotoUri,
        sourceTagUid = sourceTagUid,
        yotoPlaylistId = yotoPlaylistId,
        notes = notes,
        createdAt = createdAt,
        lastWrittenAt = lastWrittenAt,
    )

    private fun VaultBackupCard.toEntity(): SavedCardEntity = SavedCardEntity(
        id = id,
        title = title,
        cardId = cardId,
        yotoUri = yotoUri,
        sourceTagUid = sourceTagUid,
        yotoPlaylistId = yotoPlaylistId,
        notes = notes,
        createdAt = createdAt,
        lastWrittenAt = lastWrittenAt,
    )

    companion object {
        const val SCHEMA_VERSION = 1
    }
}
