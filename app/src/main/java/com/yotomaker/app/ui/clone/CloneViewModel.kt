package com.yotomaker.app.ui.clone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yotomaker.app.AppContainer
import com.yotomaker.app.data.vault.SavedCardEntity
import com.yotomaker.app.data.vault.VaultRepository
import com.yotomaker.app.nfc.BridgeCardProtectionException
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipInspectionResult
import com.yotomaker.app.nfc.NfcTagSource
import com.yotomaker.app.nfc.NfcTagTransport
import java.io.Closeable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CloneStep {
    WAIT_SOURCE,
    READY_TO_WRITE,
    WRITE_SUCCESS,
    ERROR,
}

data class CloneUiState(
    val step: CloneStep = CloneStep.WAIT_SOURCE,
    val isBusy: Boolean = false,
    val sourceTagUid: String? = null,
    val sourceChipLabel: String? = null,
    val yotoUri: String? = null,
    val cardId: String? = null,
    val payloadBytes: Int? = null,
    val prefillTitle: String? = null,
    val prefillPlaylistId: String? = null,
    val isSavingToVault: Boolean = false,
    val savedToVault: Boolean = false,
    val targetChipInspection: ChipInspectionResult? = null,
    val errorMessage: String? = null,
    val isBridgeProtectionBlocked: Boolean = false,
    val wifiQuirkReminder: String? = null,
    val statusMessage: String? = null,
)

/**
 * State machine for the 2-step Yoto card clone wizard (`WAIT_SOURCE` -> `READY_TO_WRITE` ->
 * `WRITE_SUCCESS` / `ERROR`) with bridge-card UID overwrite protection and Vault saving.
 */
class CloneViewModel(
    private val nfcTagSource: NfcTagSource,
    private val cardWriter: CardWriter,
    private val vaultRepository: VaultRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _uiState = MutableStateFlow(CloneUiState())
    val uiState: StateFlow<CloneUiState> = _uiState.asStateFlow()

    @Volatile
    private var isActive: Boolean = false

    init {
        viewModelScope.launch {
            nfcTagSource.tagEvents.collect { transport ->
                if (!isActive) return@collect
                handleTag(transport)
            }
        }
    }

    fun setActive(active: Boolean) {
        isActive = active
    }

    fun preparePrefill(title: String?, yotoPlaylistId: String?) {
        _uiState.update {
            val resetDone = it.step == CloneStep.WRITE_SUCCESS
            it.copy(
                step = if (resetDone) CloneStep.WAIT_SOURCE else it.step,
                statusMessage = if (resetDone) null else it.statusMessage,
                targetChipInspection = if (resetDone) null else it.targetChipInspection,
                prefillTitle = title?.trim()?.takeIf { value -> value.isNotEmpty() },
                prefillPlaylistId = yotoPlaylistId?.trim()?.takeIf { value -> value.isNotEmpty() },
            )
        }
    }

    fun saveSourceToVault(title: String) {
        val current = _uiState.value
        if (current.isSavingToVault || current.savedToVault) return
        val yotoUri = current.yotoUri ?: return
        val cardId = current.cardId ?: return
        val resolvedTitle = title.trim().ifEmpty {
            current.prefillTitle ?: "Yoto карта ($cardId)"
        }

        _uiState.update { it.copy(isSavingToVault = true) }

        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    vaultRepository.saveOrUpdateCard(
                        SavedCardEntity(
                            title = resolvedTitle,
                            cardId = cardId,
                            yotoUri = yotoUri,
                            sourceTagUid = current.sourceTagUid,
                            yotoPlaylistId = current.prefillPlaylistId,
                            notes = null,
                            createdAt = clock(),
                            lastWrittenAt = null,
                        ),
                    )
                }
                _uiState.update {
                    it.copy(
                        isSavingToVault = false,
                        savedToVault = true,
                        statusMessage = "Картата е запазена в библиотеката.",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingToVault = false,
                        statusMessage = e.message ?: "Грешка при запазване в библиотеката.",
                    )
                }
            } finally {
                _uiState.update { it.copy(isSavingToVault = false) }
            }
        }
    }

    fun retryAfterError() {
        _uiState.update { current ->
            val nextStep = if (current.yotoUri != null) {
                CloneStep.READY_TO_WRITE
            } else {
                CloneStep.WAIT_SOURCE
            }
            current.copy(
                step = nextStep,
                errorMessage = null,
                isBridgeProtectionBlocked = false,
            )
        }
    }

    fun writeAnotherCopy() {
        _uiState.update { current ->
            if (current.yotoUri == null) return@update current
            current.copy(
                step = CloneStep.READY_TO_WRITE,
                targetChipInspection = null,
                wifiQuirkReminder = null,
                errorMessage = null,
                isBridgeProtectionBlocked = false,
            )
        }
    }

    fun reset() {
        _uiState.value = CloneUiState()
    }

    private suspend fun handleTag(transport: NfcTagTransport) {
        val current = _uiState.value
        if (current.isBusy || current.step == CloneStep.WRITE_SUCCESS) {
            return
        }

        val yotoUri = current.yotoUri
        if (current.step == CloneStep.WAIT_SOURCE || (current.step == CloneStep.ERROR && yotoUri == null)) {
            readBridgeCard(transport)
        } else if (yotoUri != null) {
            writeTargetCard(transport, yotoUri, current.sourceTagUid)
        }
    }

    private suspend fun readBridgeCard(transport: NfcTagTransport) {
        _uiState.update {
            it.copy(
                isBusy = true,
                errorMessage = null,
                isBridgeProtectionBlocked = false,
                statusMessage = null,
            )
        }

        val result = withContext(ioDispatcher) {
            try {
                cardWriter.readYotoCard(transport)
            } finally {
                (transport as? Closeable)?.close()
            }
        }

        result.onSuccess { (inspection, payload) ->
            _uiState.update { current ->
                current.copy(
                    step = CloneStep.READY_TO_WRITE,
                    isBusy = false,
                    sourceTagUid = inspection.uidHex,
                    sourceChipLabel = inspection.chipLabel,
                    yotoUri = payload.uri,
                    cardId = payload.cardId,
                    payloadBytes = payload.payloadByteCount,
                    savedToVault = false,
                    targetChipInspection = null,
                    errorMessage = null,
                    isBridgeProtectionBlocked = false,
                    wifiQuirkReminder = null,
                )
            }
        }.onFailure { error ->
            _uiState.update { current ->
                current.copy(
                    step = CloneStep.ERROR,
                    isBusy = false,
                    errorMessage = error.message ?: "Неуспешно прочитане на картата.",
                    isBridgeProtectionBlocked = false,
                )
            }
        }
    }

    private suspend fun writeTargetCard(
        transport: NfcTagTransport,
        yotoUri: String,
        blockedSourceUid: String?,
    ) {
        _uiState.update {
            it.copy(
                isBusy = true,
                errorMessage = null,
                isBridgeProtectionBlocked = false,
                statusMessage = null,
            )
        }

        val result = withContext(ioDispatcher) {
            try {
                cardWriter.writeYotoCard(
                    transport = transport,
                    yotoUri = yotoUri,
                    blockedSourceUid = blockedSourceUid,
                )
            } finally {
                (transport as? Closeable)?.close()
            }
        }

        result.onSuccess { targetInspection ->
            _uiState.update { current ->
                current.copy(
                    step = CloneStep.WRITE_SUCCESS,
                    isBusy = false,
                    targetChipInspection = targetInspection,
                    errorMessage = null,
                    isBridgeProtectionBlocked = false,
                    wifiQuirkReminder = WIFI_QUIRK_REMINDER,
                )
            }
        }.onFailure { error ->
            val message = error.message ?: "Грешка при запис на резервната карта."
            val isBlocked = error is BridgeCardProtectionException
            _uiState.update { current ->
                current.copy(
                    step = CloneStep.ERROR,
                    isBusy = false,
                    errorMessage = message,
                    isBridgeProtectionBlocked = isBlocked,
                )
            }
        }
    }

    companion object {
        const val WIFI_QUIRK_REMINDER =
            "Ако това е нов плейлист, увери се, че плеърът го е свалил през Wi-Fi с оригиналната карта, преди да пробваш копието."

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CloneViewModel(
                        nfcTagSource = container.nfcReaderController,
                        cardWriter = container.cardWriter,
                        vaultRepository = container.vaultRepository,
                    ) as T
                }
            }
    }
}
