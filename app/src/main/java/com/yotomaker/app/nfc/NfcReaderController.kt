package com.yotomaker.app.nfc

import android.app.Activity
import android.content.Context
import android.nfc.NfcAdapter
import android.nfc.tech.NfcA
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Abstraction over Android NFC tag discovery so ViewModels can be unit-tested with a fake source.
 */
interface NfcTagSource {
    val tagEvents: SharedFlow<NfcTagTransport>
    val nfcAvailable: Boolean
    val nfcEnabled: Boolean
}

/**
 * Manages [NfcAdapter] reader mode for NFC-A tags and emits [AndroidNfcATransport] instances on [tagEvents].
 */
class NfcReaderController(
    context: Context,
) : NfcTagSource {

    private val adapter: NfcAdapter? =
        NfcAdapter.getDefaultAdapter(context.applicationContext ?: context)

    private val _tagEvents = MutableSharedFlow<NfcTagTransport>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override val tagEvents: SharedFlow<NfcTagTransport> = _tagEvents.asSharedFlow()

    override val nfcAvailable: Boolean
        get() = adapter != null

    override val nfcEnabled: Boolean
        get() = adapter?.isEnabled == true

    private val readerCallback = NfcAdapter.ReaderCallback { tag ->
        val nfcA = NfcA.get(tag) ?: return@ReaderCallback
        _tagEvents.tryEmit(AndroidNfcATransport(nfcA))
    }

    fun startReader(activity: Activity) {
        adapter?.enableReaderMode(
            activity,
            readerCallback,
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null,
        )
    }

    fun stopReader(activity: Activity) {
        adapter?.disableReaderMode(activity)
    }
}
