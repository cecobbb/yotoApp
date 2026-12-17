package com.yotomaker.app.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YotoNdefCodecTest {

    private val codec = YotoNdefCodec()

    @Test
    fun `encodeToUserMemory then decodeFromUserMemory round-trips real 45-byte yoto URI`() {
        val uri = "https://yoto.io/7IgEA?AbCdEfGhIjKl=1234567890abc"

        val encodeResult = codec.encodeToUserMemory(uri)
        assertTrue(encodeResult.isSuccess)

        val encoded = encodeResult.getOrThrow()
        assertEquals(48, encoded.size)
        assertEquals(0x03, encoded[0].toInt() and 0xFF)
        assertEquals(45, encoded[1].toInt() and 0xFF)
        assertEquals(0xFE, encoded[47].toInt() and 0xFF)

        val decodeResult = codec.decodeFromUserMemory(encoded)
        assertTrue(decodeResult.isSuccess)

        val decoded = decodeResult.getOrThrow()
        assertEquals(uri, decoded.uri)
        assertEquals("7IgEA", decoded.cardId)
        assertEquals(48, decoded.payloadByteCount)

        // Shorter URI verifies 0xFE terminator immediately precedes zero-padding.
        val shortUri = "https://yoto.io/7IgEA"
        val shortEncoded = codec.encodeToUserMemory(shortUri).getOrThrow()
        assertEquals(48, shortEncoded.size)
        assertEquals(0x03, shortEncoded[0].toInt() and 0xFF)
        val shortNdefLen = shortEncoded[1].toInt() and 0xFF
        val terminatorIndex = 2 + shortNdefLen
        assertEquals(0xFE, shortEncoded[terminatorIndex].toInt() and 0xFF)
        for (i in (terminatorIndex + 1) until 48) {
            assertEquals(0x00, shortEncoded[i].toInt() and 0xFF)
        }

        val shortDecoded = codec.decodeFromUserMemory(shortEncoded).getOrThrow()
        assertEquals(shortUri, shortDecoded.uri)
        assertEquals("7IgEA", shortDecoded.cardId)
    }

    @Test
    fun `decodeFromUserMemory accepts share dot yoto dot co host and http prefix 0x03`() {
        val rawWithNullTlv = buildRawNdefTlv48(
            prefixCode = 0x03,
            uriBody = "share.yoto.co/p/xyz12",
            leadingNullTlvs = 1,
        )

        val decodeResult = codec.decodeFromUserMemory(rawWithNullTlv)
        assertTrue(decodeResult.isSuccess)

        val decoded = decodeResult.getOrThrow()
        assertEquals("http://share.yoto.co/p/xyz12", decoded.uri)
        assertEquals("xyz12", decoded.cardId)

        val shareShortEncoded = codec.encodeToUserMemory("https://share.yoto.co/s/abc99").getOrThrow()
        val shareShortDecoded = codec.decodeFromUserMemory(shareShortEncoded).getOrThrow()
        assertEquals("https://share.yoto.co/s/abc99", shareShortDecoded.uri)
        assertEquals("abc99", shareShortDecoded.cardId)
    }

    @Test
    fun `encodeToUserMemory fails when TLV payload exceeds 48 bytes`() {
        // 46-byte NDEF record + 3 bytes TLV framing = 49 bytes (> 48 bytes max).
        val oversizedUri = "https://yoto.io/7IgEA?AbCdEfGhIjKl=1234567890abcd"

        val result = codec.encodeToUserMemory(oversizedUri)

        assertTrue(result.isFailure)
    }

    @Test
    fun `decodeFromUserMemory fails when host is not yoto dot io or share dot yoto dot co`() {
        val invalidHostBytes = buildRawNdefTlv48(
            prefixCode = 0x04,
            uriBody = "example.com/abc",
        )
        assertTrue(codec.decodeFromUserMemory(invalidHostBytes).isFailure)

        val spoofedHostBytes = buildRawNdefTlv48(
            prefixCode = 0x04,
            uriBody = "evil-yoto.io/abc",
        )
        assertTrue(codec.decodeFromUserMemory(spoofedHostBytes).isFailure)
    }

    @Test
    fun `decodeFromUserMemory fails when 0xFE TLV terminator is missing or input is not 48 bytes`() {
        val valid = codec.encodeToUserMemory("https://yoto.io/7IgEA").getOrThrow()
        val ndefLen = valid[1].toInt() and 0xFF
        val terminatorIndex = 2 + ndefLen
        assertEquals(0xFE, valid[terminatorIndex].toInt() and 0xFF)

        val missingTerminator = valid.copyOf().apply {
            this[terminatorIndex] = 0x00
        }
        assertTrue(codec.decodeFromUserMemory(missingTerminator).isFailure)

        val tooShort = valid.copyOf(47)
        assertTrue(codec.decodeFromUserMemory(tooShort).isFailure)

        val tooLong = valid + byteArrayOf(0x00)
        assertTrue(codec.decodeFromUserMemory(tooLong).isFailure)
    }

    private fun buildRawNdefTlv48(
        prefixCode: Int,
        uriBody: String,
        leadingNullTlvs: Int = 0,
    ): ByteArray {
        val bodyBytes = uriBody.encodeToByteArray()
        val payloadLen = 1 + bodyBytes.size
        val ndefLen = 4 + payloadLen
        val out = ByteArray(48)

        var offset = 0
        repeat(leadingNullTlvs) {
            out[offset++] = 0x00
        }
        out[offset++] = 0x03
        out[offset++] = ndefLen.toByte()
        out[offset++] = 0xD1.toByte()
        out[offset++] = 0x01
        out[offset++] = payloadLen.toByte()
        out[offset++] = 0x55
        out[offset++] = prefixCode.toByte()
        bodyBytes.copyInto(out, destinationOffset = offset)
        offset += bodyBytes.size
        out[offset] = 0xFE.toByte()

        return out
    }
}
