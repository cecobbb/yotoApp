package com.yotomaker.app

import android.content.Context
import android.net.Uri
import com.yotomaker.app.auth.AppSettingsStore
import com.yotomaker.app.auth.YotoAuthManager
import com.yotomaker.app.data.vault.VaultBackupCodec
import com.yotomaker.app.data.vault.VaultRepository
import com.yotomaker.app.data.vault.YotoDatabase
import com.yotomaker.app.media.AudioTranscoder
import com.yotomaker.app.media.LocalAudioInspector
import com.yotomaker.app.media.Media3AudioTranscoder
import com.yotomaker.app.media.PlaylistLimitValidator
import com.yotomaker.app.media.VoiceRecorderManager
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipInspector
import com.yotomaker.app.nfc.Mf0Ul11Formatter
import com.yotomaker.app.nfc.NfcReaderController
import com.yotomaker.app.nfc.YotoNdefCodec
import com.yotomaker.app.network.AudioBinaryUploader
import com.yotomaker.app.network.YotoApiClientFactory
import com.yotomaker.app.network.YotoApiService
import com.yotomaker.app.network.YotoTranscodePoller
import com.yotomaker.app.podcasts.PodcastRepository
import com.yotomaker.app.podcasts.RssFeedParser
import com.yotomaker.app.radio.RadioStreamValidator
import com.yotomaker.app.worker.PlaylistPublishCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    val plainHttpClient = YotoApiClientFactory.createPlainHttpClient()
    val authenticatedHttpClient = YotoApiClientFactory.createAuthenticatedClient(yotoAuthManager)
    val yotoApiService: YotoApiService = YotoApiClientFactory.createYotoApiService(authenticatedHttpClient)
    val audioBinaryUploader: AudioBinaryUploader = AudioBinaryUploader(plainHttpClient)
    val yotoTranscodePoller: YotoTranscodePoller = YotoTranscodePoller(yotoApiService)

    val playlistLimitValidator: PlaylistLimitValidator = PlaylistLimitValidator()
    val localAudioInspector: LocalAudioInspector = LocalAudioInspector(appContext, playlistLimitValidator)
    val audioTranscoder: AudioTranscoder = Media3AudioTranscoder(appContext)
    val voiceRecorderManager: VoiceRecorderManager = VoiceRecorderManager(appContext)
    val podcastRepository: PodcastRepository = PodcastRepository(
        dao = database.podcastFeedDao(),
        httpClient = plainHttpClient,
        parser = RssFeedParser(),
    )
    val radioStreamValidator: RadioStreamValidator = RadioStreamValidator()
    val playlistPublishCoordinator: PlaylistPublishCoordinator = PlaylistPublishCoordinator(appContext)

    private val _pendingSharedAudioUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingSharedAudioUris: StateFlow<List<Uri>> = _pendingSharedAudioUris.asStateFlow()

    fun enqueueSharedAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _pendingSharedAudioUris.update { it + uris }
    }

    fun consumeSharedAudioUris(): List<Uri> {
        var taken: List<Uri> = emptyList()
        _pendingSharedAudioUris.update { current ->
            taken = current
            emptyList()
        }
        return taken
    }
}
