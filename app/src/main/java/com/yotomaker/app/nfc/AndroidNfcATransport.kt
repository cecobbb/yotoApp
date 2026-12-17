package com.yotomaker.app.nfc

import android.nfc.tech.NfcA

/**
 * Android [NfcA] implementation of [NfcTagTransport] configured with a 3-second transceive timeout.
 */
class AndroidNfcATransport(
    private val nfcA: NfcA,
) : NfcTagTransport {

    init {
        nfcA.timeout = DEFAULT_TIMEOUT_MS
    }

    override val uid: ByteArray
        get() = nfcA.tag.id

    override val atqa: ByteArray
        get() = nfcA.atqa

    override val sak: Short
        get() = nfcA.sak

    override fun transceive(command: ByteArray): ByteArray = nfcA.transceive(command)

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 3000
    }
}
