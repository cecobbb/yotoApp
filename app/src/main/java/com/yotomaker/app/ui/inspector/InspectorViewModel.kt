package com.yotomaker.app.ui.inspector

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.yotomaker.app.AppContainer
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipCompatibility
import com.yotomaker.app.nfc.ChipInspectionResult
import com.yotomaker.app.nfc.ChipInspector
import com.yotomaker.app.nfc.Mf0Ul11Formatter
import com.yotomaker.app.nfc.NfcTagSource
import com.yotomaker.app.nfc.NfcTagTransport
import com.yotomaker.app.nfc.YotoCardPayload
import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InspectorUiState(
    val isBusy: Boolean = false,
    val inspection: ChipInspectionResult? = null,
    val decodedPayload: YotoCardPayload? = null,
    val ndefStatusMessage: String? = null,
    val isFormatArmed: Boolean = false,
    val formatMessage: String? = null,
    val isFormatError: Boolean = false,
)

/**
 * Inspects any NFC-A tag for Yoto compatibility (`MF0UL11` / 48B), decodes any Yoto NDEF URI
 * payload, and provides an explicit armed `0xA2` format mode for compatible blank cards.
 */
class InspectorViewModel(
    private val nfcTagSource: NfcTagSource,
    private val chipInspector: ChipInspector,
    private val cardWriter: CardWriter,
    private val formatter: Mf0Ul11Formatter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(InspectorUiState())
    val uiState: StateFlow<InspectorUiState> = _uiState.asStateFlow()

    @Volatile
    private var isActive: Boolean = false

    init {
        viewModelScope.launch {
            nfcTagSource.tagEvents.collect { transport ->
                if (!isActive || _uiState.value.isBusy) return@collect
                handleTag(transport)
            }
        }
    }

    fun setActive(active: Boolean) {
        isActive = active
    }

    fun armFormat() {
        _uiState.update {
            it.copy(
                isFormatArmed = true,
                formatMessage = null,
                isFormatError = false,
            )
        }
    }

    fun cancelFormat() {
        _uiState.update {
            it.copy(isFormatArmed = false)
        }
    }

    fun clearResult() {
        _uiState.value = InspectorUiState()
    }

    private suspend fun handleTag(transport: NfcTagTransport) {
        val armedForFormat = _uiState.value.isFormatArmed
        _uiState.update {
            it.copy(
                isBusy = true,
                formatMessage = null,
                isFormatError = false,
            )
        }

        if (armedForFormat) {
            handleArmedFormat(transport)
        } else {
            handleInspect(transport)
        }
    }

    private suspend fun handleInspect(transport: NfcTagTransport) {
        val outcome = withContext(ioDispatcher) {
            try {
                val inspection = chipInspector.inspect(transport)
                val readResult = cardWriter.readYotoCard(transport)
                Triple(
                    inspection,
                    readResult.getOrNull()?.second,
                    readResult.exceptionOrNull()?.message,
                )
            } finally {
                (transport as? Closeable)?.close()
            }
        }

        _uiState.update {
            it.copy(
                isBusy = false,
                inspection = outcome.first,
                decodedPayload = outcome.second,
                ndefStatusMessage = outcome.third,
            )
        }
    }

    private suspend fun handleArmedFormat(transport: NfcTagTransport) {
        val outcome = withContext(ioDispatcher) {
            try {
                val preCheck = chipInspector.inspect(transport)
                if (preCheck.compatibility != ChipCompatibility.COMPATIBLE_MF0UL11) {
                    return@withContext ArmedFormatOutcome(
                        inspection = preCheck,
                        isError = true,
                        message = "Форматирането е отказано: ${preCheck.chipLabel}.",
                    )
                }

                val formatResult = formatter.format(transport)
                if (formatResult.isSuccess) {
                    val refreshed = chipInspector.inspect(transport)
                    ArmedFormatOutcome(
                        inspection = refreshed,
                        isError = false,
                        message = "Картата е форматирана успешно (CC: E1 10 06 00, празен NDEF TLV).",
                    )
                } else {
                    ArmedFormatOutcome(
                        inspection = preCheck,
                        isError = true,
                        message = formatResult.exceptionOrNull()?.message
                            ?: "Грешка при форматиране на картата.",
                    )
                }
            } finally {
                (transport as? Closeable)?.close()
            }
        }

        _uiState.update {
            it.copy(
                isBusy = false,
                inspection = outcome.inspection,
                decodedPayload = if (outcome.isError) it.decodedPayload else null,
                ndefStatusMessage = if (outcome.isError) {
                    it.ndefStatusMessage
                } else {
                    "Картата е празна — форматирана за NDEF (48B)."
                },
                isFormatArmed = false,
                formatMessage = outcome.message,
                isFormatError = outcome.isError,
            )
        }
    }

    private data class ArmedFormatOutcome(
        val inspection: ChipInspectionResult,
        val isError: Boolean,
        val message: String,
    )

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return InspectorViewModel(
                        nfcTagSource = container.nfcReaderController,
                        chipInspector = container.chipInspector,
                        cardWriter = container.cardWriter,
                        formatter = container.formatter,
                    ) as T
                }
            }
    }
}
