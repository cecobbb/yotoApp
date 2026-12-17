package com.yotomaker.app.nfc

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipInspectorTest {

    private val inspector = ChipInspector()

    @Test
    fun `inspect detects MF0UL11 48B as COMPATIBLE_MF0UL11 and valid CC`() {
        val transport = FakeTransport { command ->
            when {
                command.contentEquals(byteArrayOf(0x60)) ->
                    byteArrayOf(0x00, 0x04, 0x03, 0x01, 0x01, 0x00, 0x0B, 0x03)
                command.contentEquals(byteArrayOf(0x30, 0x03)) ->
                    byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00) + ByteArray(12)
                else -> error("Unexpected command: ${command.contentToString()}")
            }
        }

        val result = inspector.inspect(transport)

        assertEquals("04:A1:B2:C3:D4:E5:F6", result.uidHex)
        assertEquals("44 00", result.atqaHex)
        assertEquals("00", result.sakHex)
        assertEquals(ChipCompatibility.COMPATIBLE_MF0UL11, result.compatibility)
        assertTrue(result.isNdefFormattedFor48B)
        assertArrayEquals(byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00), result.page3Bytes)
        assertEquals(2, transport.commands.size)
        assertArrayEquals(byteArrayOf(0x60), transport.commands[0])
        assertArrayEquals(byteArrayOf(0x30, 0x03), transport.commands[1])
    }

    @Test
    fun `inspect detects MF0UL11 with blank CC as COMPATIBLE_MF0UL11 and not formatted`() {
        val transport = FakeTransport { command ->
            when {
                command.contentEquals(byteArrayOf(0x60)) ->
                    byteArrayOf(0x00, 0x04, 0x03, 0x01, 0x01, 0x00, 0x0B, 0x03)
                command.contentEquals(byteArrayOf(0x30, 0x03)) ->
                    ByteArray(16)
                else -> error("Unexpected command: ${command.contentToString()}")
            }
        }

        val result = inspector.inspect(transport)

        assertEquals(ChipCompatibility.COMPATIBLE_MF0UL11, result.compatibility)
        assertFalse(result.isNdefFormattedFor48B)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 0x00), result.page3Bytes)
    }

    @Test
    fun `inspect rejects MF0UL21 128B as INCOMPATIBLE_MF0UL21`() {
        val transport = FakeTransport { command ->
            when {
                command.contentEquals(byteArrayOf(0x60)) ->
                    byteArrayOf(0x00, 0x04, 0x03, 0x01, 0x01, 0x00, 0x0E, 0x03)
                else -> error("Unexpected command: ${command.contentToString()}")
            }
        }

        val result = inspector.inspect(transport)

        assertEquals(ChipCompatibility.INCOMPATIBLE_MF0UL21, result.compatibility)
        assertFalse(result.isNdefFormattedFor48B)
        assertNull(result.page3Bytes)
    }

    @Test
    fun `inspect rejects NTAG215 as INCOMPATIBLE_NTAG`() {
        val transport = FakeTransport { command ->
            when {
                command.contentEquals(byteArrayOf(0x60)) ->
                    byteArrayOf(0x00, 0x04, 0x04, 0x02, 0x01, 0x00, 0x11, 0x03)
                else -> error("Unexpected command: ${command.contentToString()}")
            }
        }

        val result = inspector.inspect(transport)

        assertEquals(ChipCompatibility.INCOMPATIBLE_NTAG, result.compatibility)
        assertFalse(result.isNdefFormattedFor48B)
        assertNull(result.page3Bytes)
    }

    @Test
    fun `inspect returns UNKNOWN_OR_UNSUPPORTED without throwing when GET_VERSION throws IOException`() {
        val transport = FakeTransport(
            atqa = byteArrayOf(0x04, 0x00),
            sak = 0x08,
        ) {
            throw IOException("GET_VERSION not supported")
        }

        val result = inspector.inspect(transport)

        assertEquals("04:A1:B2:C3:D4:E5:F6", result.uidHex)
        assertEquals("04 00", result.atqaHex)
        assertEquals("08", result.sakHex)
        assertEquals(ChipCompatibility.UNKNOWN_OR_UNSUPPORTED, result.compatibility)
        assertFalse(result.isNdefFormattedFor48B)
        assertNull(result.page3Bytes)
    }

    private class FakeTransport(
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
        private val handler: (ByteArray) -> ByteArray,
    ) : NfcTagTransport {
        val commands = mutableListOf<ByteArray>()

        override fun transceive(command: ByteArray): ByteArray {
            commands += command.copyOf()
            return handler(command)
        }
    }
}
