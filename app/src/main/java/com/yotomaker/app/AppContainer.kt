package com.yotomaker.app

import android.content.Context
import com.yotomaker.app.auth.AppSettingsStore
import com.yotomaker.app.auth.YotoAuthManager
import com.yotomaker.app.data.vault.VaultBackupCodec
import com.yotomaker.app.data.vault.VaultRepository
import com.yotomaker.app.data.vault.YotoDatabase
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipInspector
import com.yotomaker.app.nfc.Mf0Ul11Formatter
import com.yotomaker.app.nfc.NfcReaderController
import com.yotomaker.app.nfc.YotoNdefCodec

/**
 * Manual dependency container holding application-wide singletons for NFC operations and the Room vault.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext ?: context

    val database: YotoDatabase = YotoDatabase.getInstance(appContext)
    val vaultBackupCodec: VaultBackupCodec = VaultBackupCodec()
    val vaultRepository: VaultRepository = VaultRepository(
        dao = database.savedCardDao(),
        backupCodec = vaultBackupCodec,
    )

    val chipInspector: ChipInspector = ChipInspector()
    val ndefCodec: YotoNdefCodec = YotoNdefCodec()
    val formatter: Mf0Ul11Formatter = Mf0Ul11Formatter()
    val cardWriter: CardWriter = CardWriter(
        inspector = chipInspector,
        formatter = formatter,
        codec = ndefCodec,
    )

    val nfcReaderController: NfcReaderController = NfcReaderController(appContext)

    val appSettingsStore: AppSettingsStore = AppSettingsStore(appContext)
    val yotoAuthManager: YotoAuthManager = YotoAuthManager(appContext)
}
