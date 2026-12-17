package com.yotomaker.app.data.vault

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultBackupCodecTest {

    private val codec = VaultBackupCodec(clock = { 1_700_000_000_000L })

    @Test
    fun `encode and decode round-trip preserves all SavedCardEntity fields with schemaVersion 1`() {
        val cards = listOf(
            SavedCardEntity(
                id = 1L,
                title = "Bedtime Stories",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA?AbCdEfGhIjKl=1234567890abc",
                sourceTagUid = "04:A1:B2:C3:D4:E5:F6",
                yotoPlaylistId = "pl_12345",
                notes = "Favorite evening card",
                createdAt = 1_699_000_000_000L,
                lastWrittenAt = 1_699_500_000_000L,
            ),
            SavedCardEntity(
                id = 2L,
                title = "Morning Songs",
                cardId = "xyz12",
                yotoUri = "https://share.yoto.co/p/xyz12",
                sourceTagUid = null,
                yotoPlaylistId = null,
                notes = null,
                createdAt = 1_699_100_000_000L,
                lastWrittenAt = null,
            ),
        )

        val encodedJson = codec.encode(cards)

        val envelope = Json.decodeFromString<VaultBackupEnvelope>(encodedJson)
        assertEquals(1, envelope.schemaVersion)
        assertEquals(1_700_000_000_000L, envelope.exportedAt)
        assertEquals(2, envelope.cards.size)

        val decodedResult = codec.decode(encodedJson)
        assertTrue(decodedResult.isSuccess)
        assertEquals(cards, decodedResult.getOrThrow())
    }

    @Test
    fun `decode fails gracefully on corrupt JSON`() {
        assertTrue(codec.decode("{not valid json").isFailure)
        assertTrue(codec.decode("").isFailure)
        assertTrue(codec.decode("null").isFailure)
        assertTrue(codec.decode("{}").isFailure)
    }

    @Test
    fun `decode fails on unsupported schemaVersion != 1`() {
        val futureSchemaJson = """
            {
              "schemaVersion": 2,
              "exportedAt": 1700000000000,
              "cards": []
            }
        """.trimIndent()

        val zeroSchemaJson = """
            {
              "schemaVersion": 0,
              "exportedAt": 1700000000000,
              "cards": []
            }
        """.trimIndent()

        val futureResult = codec.decode(futureSchemaJson)
        assertTrue(futureResult.isFailure)

        val zeroResult = codec.decode(zeroSchemaJson)
        assertTrue(zeroResult.isFailure)
    }

    @Test
    fun `decode fails when schemaVersion is missing`() {
        val missingSchemaJson = """
            {
              "exportedAt": 1700000000000,
              "cards": []
            }
        """.trimIndent()

        val result = codec.decode(missingSchemaJson)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }
}
