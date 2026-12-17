package com.yotomaker.app.ui.vault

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
import com.yotomaker.app.ui.clone.CloneViewModel
import java.io.Closeable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class VaultWriteModalState(
    val target: SavedCardEntity,
    val isWriting: Boolean = false,
    val successInspection: ChipInspectionResult? = null,
    val errorMessage: String? = null,
    val isBridgeProtectionBlocked: Boolean = false,
    val wifiQuirkReminder: String? = null,
)

data class VaultUiState(
    val searchQuery: String = "",
    val cards: List<SavedCardEntity> = emptyList(),
    val activeWriteModal: VaultWriteModalState? = null,
    val editingCard: SavedCardEntity? = null,
    val deletingCard: SavedCardEntity? = null,
    val bannerMessage: String? = null,
    val isBannerError: Boolean = false,
)

/**
 * Manages the saved Yoto card Vault: live search, 1-tap NFC write modal, metadata editing,
 * deletion, and JSON backup import/export.
 */
class VaultViewModel(
    private val nfcTagSource: NfcTagSource,
    private val cardWriter: CardWriter,
    private val vaultRepository: VaultRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _uiState = MutableStateFlow(VaultUiState())
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    @Volatile
    private var isActive: Boolean = false

    init {
        viewModelScope.launch {
            @OptIn(ExperimentalCoroutinesApi::class)
            _searchQuery
                .flatMapLatest { query -> vaultRepository.observeCards(query) }
                .collect { cards ->
                    _uiState.update { it.copy(cards = cards) }
                }
        }

        viewModelScope.launch {
            nfcTagSource.tagEvents.collect { transport ->
                val modal = _uiState.value.activeWriteModal
                if (!isActive || modal == null || modal.isWriting || modal.successInspection != null) {
                    return@collect
                }
                handleWriteTag(transport, modal.target)
            }
        }
    }

    fun setActive(active: Boolean) {
        isActive = active
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun startWrite(card: SavedCardEntity) {
        _uiState.update {
            it.copy(
                activeWriteModal = VaultWriteModalState(target = card),
            )
        }
    }

    fun dismissWriteModal() {
        _uiState.update { it.copy(activeWriteModal = null) }
    }

    fun requestEdit(card: SavedCardEntity) {
        _uiState.update { it.copy(editingCard = card) }
    }

    fun dismissEdit() {
        _uiState.update { it.copy(editingCard = null) }
    }

    fun saveEdit(card: SavedCardEntity, newTitle: String, newNotes: String?) {
        val resolvedTitle = newTitle.trim().ifEmpty { card.title }
        val resolvedNotes = newNotes?.trim()?.takeIf { it.isNotEmpty() }
        val updated = card.copy(title = resolvedTitle, notes = resolvedNotes)

        _uiState.update { it.copy(editingCard = null) }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                vaultRepository.saveOrUpdateCard(updated)
            }
            _uiState.update {
                it.copy(
                    bannerMessage = "Картата „$resolvedTitle“ е обновена.",
                    isBannerError = false,
                )
            }
        }
    }

    fun requestDelete(card: SavedCardEntity) {
        _uiState.update { it.copy(deletingCard = card) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(deletingCard = null) }
    }

    fun confirmDelete(card: SavedCardEntity) {
        _uiState.update { it.copy(deletingCard = null) }
        viewModelScope.launch {
            withContext(ioDispatcher) {
                vaultRepository.deleteCard(card.id)
            }
            _uiState.update {
                it.copy(
                    bannerMessage = "Картата „${card.title}“ е изтрита.",
                    isBannerError = false,
                )
            }
        }
    }

    fun exportBackup(writeContent: suspend (String) -> Result<Unit>) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                runCatching {
                    val json = vaultRepository.exportBackupJson()
                    writeContent(json).getOrThrow()
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                }
            }
            if (result.isSuccess) {
                _uiState.update {
                    it.copy(
                        bannerMessage = "JSON бекъпът е експортиран успешно.",
                        isBannerError = false,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        bannerMessage = result.exceptionOrNull()?.message ?: "Грешка при експорт на бекъп.",
                        isBannerError = true,
                    )
                }
            }
        }
    }

    fun importBackup(readJson: suspend () -> Result<String>) {
        viewModelScope.launch {
            val result = withContext(ioDispatcher) {
                val json = readJson().getOrElse { error ->
                    return@withContext Result.failure(error)
                }
                vaultRepository.importBackupJson(json)
            }
            if (result.isSuccess) {
                val importedCount = result.getOrThrow()
                _uiState.update {
                    it.copy(
                        bannerMessage = "Импортирани карти: $importedCount.",
                        isBannerError = false,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        bannerMessage = result.exceptionOrNull()?.message ?: "Невалиден JSON бекъп файл.",
                        isBannerError = true,
                    )
                }
            }
        }
    }

    fun importBackupJson(json: String) {
        importBackup { Result.success(json) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(bannerMessage = null, isBannerError = false) }
    }

    private suspend fun handleWriteTag(
        transport: NfcTagTransport,
        target: SavedCardEntity,
    ) {
        _uiState.update { state ->
            state.copy(
                activeWriteModal = state.activeWriteModal?.copy(
                    isWriting = true,
                    errorMessage = null,
                    isBridgeProtectionBlocked = false,
                ),
            )
        }

        val writeResult = withContext(ioDispatcher) {
            try {
                cardWriter.writeYotoCard(
                    transport = transport,
                    yotoUri = target.yotoUri,
                    blockedSourceUid = target.sourceTagUid,
                )
            } finally {
                (transport as? Closeable)?.close()
            }
        }

        if (writeResult.isSuccess) {
            val inspection = writeResult.getOrThrow()
            withContext(ioDispatcher) {
                vaultRepository.markWritten(target.id, clock())
            }
            _uiState.update { state ->
                state.copy(
                    activeWriteModal = state.activeWriteModal?.copy(
                        isWriting = false,
                        successInspection = inspection,
                        errorMessage = null,
                        isBridgeProtectionBlocked = false,
                        wifiQuirkReminder = WIFI_QUIRK_REMINDER,
                    ),
                )
            }
        } else {
            val error = writeResult.exceptionOrNull()
            val errorMessage = error?.message
                ?: "Неуспешен запис върху NFC картата."
            val isBlocked = error is BridgeCardProtectionException
            _uiState.update { state ->
                state.copy(
                    activeWriteModal = state.activeWriteModal?.copy(
                        isWriting = false,
                        errorMessage = errorMessage,
                        isBridgeProtectionBlocked = isBlocked,
                    ),
                )
            }
        }
    }

    companion object {
        const val WIFI_QUIRK_REMINDER = CloneViewModel.WIFI_QUIRK_REMINDER

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return VaultViewModel(
                        nfcTagSource = container.nfcReaderController,
                        cardWriter = container.cardWriter,
                        vaultRepository = container.vaultRepository,
                    ) as T
                }
            }
    }
}
