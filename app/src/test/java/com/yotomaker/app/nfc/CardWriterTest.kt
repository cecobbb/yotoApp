package com.yotomaker.app.nfc

import java.io.IOException
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardWriterTest {

    private val inspector = ChipInspector()
    private val formatter = Mf0Ul11Formatter()
    private val codec = YotoNdefCodec()
    private val writer = CardWriter(inspector, formatter, codec)

    @Test
    fun `PageWriteGuard throws IllegalArgumentException for page 2 and page 16 before transceive`() {
        val transport = FakeNfcTagTransport()

        val page2Error = runCatching {
            PageWriteGuard.requireSafeUserPage(2)
        }.exceptionOrNull()
        assertTrue(page2Error is IllegalArgumentException)

        val page16Error = runCatching {
            PageWriteGuard.requireSafeUserPage(16)
        }.exceptionOrNull()
        assertTrue(page16Error is IllegalArgumentException)

        val writePage2Error = runCatching {
            formatter.writePage(transport, 2, byteArrayOf(0x01, 0x02, 0x03, 0x04))
        }.exceptionOrNull()
        assertTrue(writePage2Error is IllegalArgumentException)

        val writePage16Error = runCatching {
            formatter.writePage(transport, 16, byteArrayOf(0x01, 0x02, 0x03, 0x04))
        }.exceptionOrNull()
        assertTrue(writePage16Error is IllegalArgumentException)

        assertTrue(transport.commandHistory.isEmpty())
    }

    @Test
    fun `Mf0Ul11Formatter sends exact A2 03, A2 04, A2 05 hex commands`() {
        val transport = FakeNfcTagTransport()

        val result = formatter.format(transport)

        assertTrue(result.isSuccess)
        assertEquals(3, transport.commandHistory.size)
        assertArrayEquals(
            byteArrayOf(0xA2.toByte(), 0x03, 0xE1.toByte(), 0x10, 0x06, 0x00),
            transport.commandHistory[0],
        )
        assertArrayEquals(
            byteArrayOf(0xA2.toByte(), 0x04, 0x03, 0x04, 0xD8.toByte(), 0x00),
            transport.commandHistory[1],
        )
        assertArrayEquals(
            byteArrayOf(0xA2.toByte(), 0x05, 0x00, 0x00, 0xFE.toByte(), 0x00),
            transport.commandHistory[2],
        )
    }

    @Test
    fun `writeYotoCard rejects target card whose UID matches blockedSourceUid with zero 0xA2 writes`() {
        val transport = FakeNfcTagTransport(
            uid = byteArrayOf(
                0x04,
                0xA1.toByte(),
                0xB2.toByte(),
                0xC3.toByte(),
                0xD4.toByte(),
                0xE5.toByte(),
                0xF6.toByte(),
            ),
        )

        val result = writer.writeYotoCard(
            transport = transport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = "04:a1:b2:c3:d4:e5:f6",
        )

        assertTrue(result.isFailure)
        assertTrue(transport.writeCommands().isEmpty())
    }

    @Test
    fun `writeYotoCard rejects NTAG215 chip with zero 0xA2 writes`() {
        val transport = FakeNfcTagTransport(
            getVersionResponse = byteArrayOf(0x00, 0x04, 0x04, 0x02, 0x01, 0x00, 0x11, 0x03),
        )

        val result = writer.writeYotoCard(
            transport = transport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = null,
        )

        assertTrue(result.isFailure)
        assertTrue(transport.writeCommands().isEmpty())
    }

    @Test
    fun `writeYotoCard auto-formats blank MF0UL11, writes pages 4 to 15, and passes read-back verification`() {
        val transport = FakeNfcTagTransport()
        val yotoUri = "https://yoto.io/7IgEA?AbCdEfGhIjKl=1234567890abc"
        val expected48Bytes = codec.encodeToUserMemory(yotoUri).getOrThrow()

        val writeResult = writer.writeYotoCard(
            transport = transport,
            yotoUri = yotoUri,
            blockedSourceUid = "04:11:22:33:44:55:66",
        )

        assertTrue(writeResult.isSuccess)
        val inspection = writeResult.getOrThrow()
        assertEquals(ChipCompatibility.COMPATIBLE_MF0UL11, inspection.compatibility)
        assertTrue(inspection.isNdefFormattedFor48B)
        assertArrayEquals(byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00), inspection.page3Bytes)

        val writes = transport.writeCommands()
        // 3 writes for format (pages 3, 4, 5) + 12 writes for user memory (pages 4..15)
        assertEquals(15, writes.size)
        assertEquals(3, writes[0][1].toInt() and 0xFF)
        assertEquals(4, writes[1][1].toInt() and 0xFF)
        assertEquals(5, writes[2][1].toInt() and 0xFF)
        for (page in 4..15) {
            val writeCmd = writes[3 + (page - 4)]
            assertEquals(page, writeCmd[1].toInt() and 0xFF)
        }

        assertArrayEquals(byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00), transport.pageBytes(3))
        val actualUserMemory = ByteArray(48)
        for (page in 4..15) {
            transport.pageBytes(page).copyInto(actualUserMemory, destinationOffset = (page - 4) * 4)
        }
        assertArrayEquals(expected48Bytes, actualUserMemory)

        val readResult = writer.readYotoCard(transport)
        assertTrue(readResult.isSuccess)
        val (_, payload) = readResult.getOrThrow()
        assertEquals(yotoUri, payload.uri)
        assertEquals("7IgEA", payload.cardId)
    }

    @Test
    fun `writeYotoCard fails when read-back verification sees corrupted page byte`() {
        val transport = FakeNfcTagTransport(
            onRead = { startPage, bytes16 ->
                if (startPage == 8) {
                    bytes16.copyOf().apply {
                        this[0] = (this[0].toInt() xor 0xFF).toByte()
                    }
                } else {
                    bytes16
                }
            },
        )

        val result = writer.writeYotoCard(
            transport = transport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = null,
        )

        assertTrue(result.isFailure)
    }

    @Test
    fun `readYotoCard reads legacy bridge card without GET_VERSION when NDEF payload is valid`() {
        val uri = "https://yoto.io/7IgEA"
        val encoded = codec.encodeToUserMemory(uri).getOrThrow()
        val transport = FakeNfcTagTransport(getVersionResponse = null).apply {
            setUserMemory(encoded)
        }

        val result = writer.readYotoCard(transport)

        assertTrue(result.isSuccess)
        val (inspection, payload) = result.getOrThrow()
        assertEquals(ChipCompatibility.UNKNOWN_OR_UNSUPPORTED, inspection.compatibility)
        assertEquals(uri, payload.uri)
        assertEquals("7IgEA", payload.cardId)
    }

    @Test
    fun `writeYotoCard skips formatting when MF0UL11 already has valid CC and writes 12 pages`() {
        val transport = FakeNfcTagTransport().apply {
            setPage(3, byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00))
        }
        val yotoUri = "https://yoto.io/7IgEA"

        val result = writer.writeYotoCard(
            transport = transport,
            yotoUri = yotoUri,
            blockedSourceUid = null,
        )

        assertTrue(result.isSuccess)
        val writes = transport.writeCommands()
        assertEquals(12, writes.size)
        for (page in 4..15) {
            assertEquals(page, writes[page - 4][1].toInt() and 0xFF)
        }
    }

    @Test
    fun `readYotoCard wraps READ IOException cleanly in Result failure`() {
        val transport = FakeNfcTagTransport(
            onRead = { startPage, bytes16 ->
                if (startPage == 8) throw IOException("Tag lost during read")
                bytes16
            },
        )

        val result = writer.readYotoCard(transport)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `writeYotoCard rejects non-colon blockedSourceUid formats and legacy non-EV1 bridge cards with BridgeCardProtectionException and zero writes`() {
        val bridgeUid = byteArrayOf(
            0x04,
            0xA1.toByte(),
            0xB2.toByte(),
            0xC3.toByte(),
            0xD4.toByte(),
            0xE5.toByte(),
            0x80.toByte(),
        )

        val hyphenTransport = FakeNfcTagTransport(uid = bridgeUid)
        val hyphenResult = writer.writeYotoCard(
            transport = hyphenTransport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = "04-A1-B2-C3-D4-E5-80",
        )
        assertTrue(hyphenResult.isFailure)
        assertTrue(hyphenResult.exceptionOrNull() is BridgeCardProtectionException)
        assertTrue(hyphenTransport.writeCommands().isEmpty())

        val compactLegacyTransport = FakeNfcTagTransport(
            uid = bridgeUid,
            getVersionResponse = null,
        )
        val compactResult = writer.writeYotoCard(
            transport = compactLegacyTransport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = "04a1b2c3d4e580",
        )
        assertTrue(compactResult.isFailure)
        assertTrue(compactResult.exceptionOrNull() is BridgeCardProtectionException)
        assertTrue(compactLegacyTransport.writeCommands().isEmpty())
    }

    @Test
    fun `writeYotoCard fails when read-back verification sees corrupted page-3 CC bytes`() {
        var page3Reads = 0
        val transport = FakeNfcTagTransport(
            onRead = { startPage, bytes16 ->
                if (startPage == 3) {
                    page3Reads++
                    if (page3Reads > 1) {
                        ByteArray(16) // 00 00 00 00 instead of E1 10 06 00
                    } else {
                        bytes16
                    }
                } else {
                    bytes16
                }
            },
        )

        val result = writer.writeYotoCard(
            transport = transport,
            yotoUri = "https://yoto.io/7IgEA",
            blockedSourceUid = null,
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is IllegalStateException)
    }

    private class FakeNfcTagTransport(
        override val uid: ByteArray = byteArrayOf(
            0x04,
            0xA1.toByte(),
            0xB2.toByte(),
            0xC3.toByte(),
            0xD4.toByte(),
            0xE5.toByte(),
            0xF6.toByte(),
        ),
        override val atqa: ByteArray = byteArrayOf(0x44, 0x00),
        override val sak: Short = 0x00,
        private val getVersionResponse: ByteArray? = byteArrayOf(
            0x00,
            0x04,
            0x03,
            0x01,
            0x01,
            0x00,
            0x0B,
            0x03,
        ),
        private val onRead: ((startPage: Int, bytes16: ByteArray) -> ByteArray)? = null,
    ) : NfcTagTransport {

        private val pages = Array(20) { ByteArray(4) }
        val commandHistory = mutableListOf<ByteArray>()

        fun writeCommands(): List<ByteArray> =
            commandHistory.filter { it.isNotEmpty() && it[0] == 0xA2.toByte() }

        fun pageBytes(page: Int): ByteArray = pages[page].copyOf()

        fun setPage(page: Int, fourBytes: ByteArray) {
            require(fourBytes.size == 4)
            fourBytes.copyInto(pages[page])
        }

        fun setUserMemory(bytes48: ByteArray) {
            require(bytes48.size == 48)
            for (page in 4..15) {
                bytes48.copyInto(
                    destination = pages[page],
                    destinationOffset = 0,
                    startIndex = (page - 4) * 4,
                    endIndex = (page - 4) * 4 + 4,
                )
            }
        }

        override fun transceive(command: ByteArray): ByteArray {
            commandHistory += command.copyOf()
            if (command.isEmpty()) {
                throw IOException("Empty command")
            }

            return when (command[0]) {
                0x60.toByte() ->
                    getVersionResponse?.copyOf() ?: throw IOException("GET_VERSION not supported")

                0x30.toByte() -> {
                    if (command.size != 2) throw IOException("Invalid READ command length")
                    val startPage = command[1].toInt() and 0xFF
                    val out = ByteArray(16)
                    for (i in 0 until 4) {
                        val page = startPage + i
                        if (page in pages.indices) {
                            pages[page].copyInto(out, destinationOffset = i * 4)
                        }
                    }
                    onRead?.invoke(startPage, out) ?: out
                }

                0xA2.toByte() -> {
                    if (command.size != 6) throw IOException("Invalid WRITE command length")
                    val page = command[1].toInt() and 0xFF
                    if (page !in pages.indices) throw IOException("Page $page out of range")
                    command.copyInto(pages[page], destinationOffset = 0, startIndex = 2, endIndex = 6)
                    byteArrayOf(0x0A)
                }

                else -> throw IOException(
                    "Unsupported command 0x%02X".format(Locale.US, command[0].toInt() and 0xFF),
                )
            }
        }
    }
}
