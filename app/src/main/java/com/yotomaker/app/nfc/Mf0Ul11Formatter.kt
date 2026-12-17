package com.yotomaker.app.nfc

import java.io.IOException

/**
 * Formats a blank 48-byte MIFARE Ultralight EV1 (`MF0UL11`) tag with the Type 2 NDEF
 * Capability Container and empty NDEF TLV, and writes individual safe pages (`3..15`).
 */
class Mf0Ul11Formatter {

    fun format(transport: NfcTagTransport): Result<Unit> {
        return try {
            writePage(transport, PAGE_CC, CC_48B_BYTES.copyOf())
            writePage(transport, PAGE_EMPTY_NDEF_HEAD, EMPTY_NDEF_PAGE4_BYTES.copyOf())
            writePage(transport, PAGE_EMPTY_NDEF_TAIL, EMPTY_NDEF_PAGE5_BYTES.copyOf())
            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }
    }

    fun writePage(transport: NfcTagTransport, page: Int, fourBytes: ByteArray) {
        PageWriteGuard.requireSafeUserPage(page)
        require(fourBytes.size == PAGE_SIZE_BYTES) {
            "Страница $page изисква точно $PAGE_SIZE_BYTES байта (подадени ${fourBytes.size})."
        }

        val command = byteArrayOf(CMD_WRITE, page.toByte()) + fourBytes
        transport.transceive(command)
    }

    companion object {
        private const val CMD_WRITE: Byte = 0xA2.toByte()
        private const val PAGE_SIZE_BYTES = 4
        private const val PAGE_CC = 3
        private const val PAGE_EMPTY_NDEF_HEAD = 4
        private const val PAGE_EMPTY_NDEF_TAIL = 5

        private val CC_48B_BYTES = byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00)
        private val EMPTY_NDEF_PAGE4_BYTES = byteArrayOf(0x03, 0x04, 0xD8.toByte(), 0x00)
        private val EMPTY_NDEF_PAGE5_BYTES = byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0x00)
    }
}
