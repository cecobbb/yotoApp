package com.yotomaker.app.nfc

import android.nfc.tech.NfcA
import java.io.Closeable
import java.io.IOException

/**
 * Android [NfcA] implementation of [NfcTagTransport] that connects lazily on transceive with a
 * 3-second timeout and closes the underlying tag connection safely.
 */
class AndroidNfcATransport(
    private val nfcA: NfcA,
) : NfcTagTransport, Closeable {

    override val uid: ByteArray
        get() = nfcA.tag.id

    override val atqa: ByteArray
        get() = nfcA.atqa

    override val sak: Short
        get() = nfcA.sak

    override fun transceive(command: ByteArray): ByteArray {
        return try {
            if (!nfcA.isConnected) {
                nfcA.connect()
                nfcA.timeout = DEFAULT_TIMEOUT_MS
            }
            nfcA.transceive(command)
        } catch (e: SecurityException) {
            throw IOException("NFC тагът вече не е валиден или връзката е изгубена.", e)
        }
    }

    override fun close() {
        try {
            if (nfcA.isConnected) {
                nfcA.close()
            }
        } catch (_: IOException) {
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 3000
    }
}
