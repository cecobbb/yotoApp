package com.yotomaker.app.nfc

/**
 * Low-level NFC-A tag transport abstraction allowing protocol logic to be unit-tested on pure JVM.
 */
interface NfcTagTransport {
    val uid: ByteArray
    val atqa: ByteArray
    val sak: Short
    fun transceive(command: ByteArray): ByteArray
}

/**
 * Safety guard preventing writes outside the user and Capability Container pages (3..15)
 * of a 48-byte MIFARE Ultralight EV1 (MF0UL11) tag.
 */
object PageWriteGuard {
    private const val MIN_SAFE_PAGE = 3
    private const val MAX_SAFE_PAGE = 15

    fun requireSafeUserPage(page: Int) {
        require(page in MIN_SAFE_PAGE..MAX_SAFE_PAGE) {
            "Забранен запис в страница $page. Разрешени са само страници 3..15."
        }
    }
}
