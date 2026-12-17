package com.yotomaker.app.ui.vault

import com.yotomaker.app.data.vault.SavedCardDao
import com.yotomaker.app.data.vault.SavedCardEntity
import com.yotomaker.app.data.vault.VaultBackupCodec
import com.yotomaker.app.data.vault.VaultRepository
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipInspector
import com.yotomaker.app.nfc.Mf0Ul11Formatter
import com.yotomaker.app.nfc.NfcTagSource
import com.yotomaker.app.nfc.NfcTagTransport
import com.yotomaker.app.nfc.YotoNdefCodec
import java.io.Closeable
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val codec = YotoNdefCodec()
    private val cardWriter = CardWriter(
        inspector = ChipInspector(),
        formatter = Mf0Ul11Formatter(),
        codec = codec,
    )

    private var currentTime = 1_700_000_000_000L
    private lateinit var tagSource: FakeNfcTagSource
    private lateinit var dao: FakeSavedCardDao
    private lateinit var repository: VaultRepository
    private lateinit var viewModel: VaultViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        currentTime = 1_700_000_000_000L
        tagSource = FakeNfcTagSource()
        dao = FakeSavedCardDao()
        repository = VaultRepository(
            dao = dao,
            backupCodec = VaultBackupCodec(clock = { currentTime }),
        )
        viewModel = VaultViewModel(
            nfcTagSource = tagSource,
            cardWriter = cardWriter,
            vaultRepository = repository,
            ioDispatcher = testDispatcher,
            clock = { currentTime },
        )
        viewModel.setActive(true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `VaultViewModel search filters saved cards and 1-tap write updates lastWrittenAt`() = runTest(testDispatcher) {
        val bedtimeId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Приказки за лека нощ",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                sourceTagUid = "04:11:22:33:44:55:66",
                createdAt = 100L,
            ),
        )
        repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Динозаври",
                cardId = "dino1",
                yotoUri = "https://yoto.io/dino1",
                sourceTagUid = "04:99:88:77:66:55:44",
                createdAt = 200L,
            ),
        )

        assertEquals(2, viewModel.uiState.value.cards.size)

        viewModel.onSearchQueryChanged("лека нощ")
        assertEquals(1, viewModel.uiState.value.cards.size)
        val targetCard = viewModel.uiState.value.cards.single()
        assertEquals(bedtimeId, targetCard.id)
        assertNull(targetCard.lastWrittenAt)

        // Start 1-tap write modal
        viewModel.startWrite(targetCard)
        assertNotNull(viewModel.uiState.value.activeWriteModal)

        currentTime = 1_700_000_555_000L
        val blankCard = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte()),
        )
        tagSource.emitTag(blankCard)

        val modal = viewModel.uiState.value.activeWriteModal
        assertNotNull(modal)
        assertNotNull(modal?.successInspection)
        assertEquals("04:AA:BB:CC:DD:EE:FF", modal?.successInspection?.uidHex)
        assertTrue(modal?.wifiQuirkReminder?.contains("Wi-Fi") == true)
        assertTrue(blankCard.isClosed)

        val updatedCard = viewModel.uiState.value.cards.single()
        assertEquals(1_700_000_555_000L, updatedCard.lastWrittenAt)

        val writtenPayload = cardWriter.readYotoCard(blankCard).getOrThrow().second
        assertEquals("https://yoto.io/7IgEA", writtenPayload.uri)
    }

    @Test
    fun `VaultViewModel blocks bridge UID during 1-tap write and ignores tags when inactive or modal closed`() = runTest(testDispatcher) {
        val cardId = repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Bridge Card",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                sourceTagUid = "04:11:22:33:44:55:66",
                createdAt = 100L,
            ),
        )
        val storedCard = repository.observeCards("").first().single()

        // Modal is closed -> tag event must be ignored
        val ignoredWhenClosed = FakeNfcTagTransport()
        tagSource.emitTag(ignoredWhenClosed)
        assertTrue(ignoredWhenClosed.commandHistory.isEmpty())
        assertFalse(ignoredWhenClosed.isClosed)

        // Open write modal, but set tab inactive -> tag event must be ignored
        viewModel.startWrite(storedCard)
        viewModel.setActive(false)
        val ignoredWhenInactive = FakeNfcTagTransport()
        tagSource.emitTag(ignoredWhenInactive)
        assertTrue(ignoredWhenInactive.commandHistory.isEmpty())
        assertFalse(ignoredWhenInactive.isClosed)

        // Re-activate tab and tap bridge UID -> must reject without writing or updating lastWrittenAt
        viewModel.setActive(true)
        val bridgeRetap = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66),
        )
        tagSource.emitTag(bridgeRetap)

        val modal = viewModel.uiState.value.activeWriteModal
        assertNotNull(modal)
        assertNull(modal?.successInspection)
        assertTrue(modal?.isBridgeProtectionBlocked == true)
        assertTrue(modal?.errorMessage?.contains("Забранен запис") == true)
        assertTrue(bridgeRetap.writeCommands().isEmpty())
        assertTrue(bridgeRetap.isClosed)
        assertNull(repository.observeCards("").first().single { it.id == cardId }.lastWrittenAt)
    }

    @Test
    fun `VaultViewModel supports edit, delete and JSON backup export and import`() = runTest(testDispatcher) {
        repository.saveOrUpdateCard(
            SavedCardEntity(
                title = "Initial Title",
                cardId = "7IgEA",
                yotoUri = "https://yoto.io/7IgEA",
                createdAt = 100L,
            ),
        )
        val original = viewModel.uiState.value.cards.single()

        viewModel.saveEdit(original, newTitle = "Updated Title", newNotes = "Bedroom shelf")
        val edited = viewModel.uiState.value.cards.single()
        assertEquals("Updated Title", edited.title)
        assertEquals("Bedroom shelf", edited.notes)

        var exportedJson = ""
        viewModel.exportBackup { json ->
            exportedJson = json
            Result.success(Unit)
        }
        assertTrue(exportedJson.contains("Updated Title"))

        viewModel.confirmDelete(edited)
        assertTrue(viewModel.uiState.value.cards.isEmpty())

        viewModel.importBackupJson(exportedJson)
        assertEquals(1, viewModel.uiState.value.cards.size)
        assertEquals("Updated Title", viewModel.uiState.value.cards.single().title)
        assertTrue(viewModel.uiState.value.bannerMessage?.contains("1") == true)
        assertFalse(viewModel.uiState.value.isBannerError)
    }

    private class FakeNfcTagSource(
        override val nfcAvailable: Boolean = true,
        override val nfcEnabled: Boolean = true,
    ) : NfcTagSource {
        private val _tagEvents = MutableSharedFlow<NfcTagTransport>(extraBufferCapacity = 4)
        override val tagEvents: SharedFlow<NfcTagTransport> = _tagEvents.asSharedFlow()

        suspend fun emitTag(transport: NfcTagTransport) {
            _tagEvents.emit(transport)
        }
    }

    private class FakeNfcTagTransport(
        override val uid: ByteArray = byteArrayOf(
            0x04,
            0xA1.toByte(),
            0xB2.toByte(),
            0xC3.toByte(),
            0xD4.toByte(),
            0xE5.toByte(),
            0xF6.toByte(),
        ),
        override val atqa: ByteArray = byteArrayOf(0x44, 0x00),
        override val sak: Short = 0x00,
        private val getVersionResponse: ByteArray? = byteArrayOf(
            0x00,
            0x04,
            0x03,
            0x01,
            0x01,
            0x00,
            0x0B,
            0x03,
        ),
    ) : NfcTagTransport, Closeable {

        private val pages = Array(20) { ByteArray(4) }
        val commandHistory = mutableListOf<ByteArray>()
        var isClosed: Boolean = false
            private set

        fun writeCommands(): List<ByteArray> =
            commandHistory.filter { it.isNotEmpty() && it[0] == 0xA2.toByte() }

        override fun transceive(command: ByteArray): ByteArray {
            commandHistory += command.copyOf()
            if (command.isEmpty()) throw IOException("Empty command")
            return when (command[0]) {
                0x60.toByte() ->
                    getVersionResponse?.copyOf() ?: throw IOException("GET_VERSION not supported")

                0x30.toByte() -> {
                    val startPage = command[1].toInt() and 0xFF
                    val out = ByteArray(16)
                    for (i in 0 until 4) {
                        val page = startPage + i
                        if (page in pages.indices) {
                            pages[page].copyInto(out, destinationOffset = i * 4)
                        }
                    }
                    out
                }

                0xA2.toByte() -> {
                    val page = command[1].toInt() and 0xFF
                    if (page !in pages.indices) throw IOException("Page $page out of range")
                    command.copyInto(pages[page], destinationOffset = 0, startIndex = 2, endIndex = 6)
                    byteArrayOf(0x0A)
                }

                else -> throw IOException(
                    "Unsupported command 0x%02X".format(Locale.US, command[0].toInt() and 0xFF),
                )
            }
        }

        override fun close() {
            isClosed = true
        }
    }

    private class FakeSavedCardDao : SavedCardDao {
        private val cards = mutableListOf<SavedCardEntity>()
        private val cardsFlow = MutableStateFlow<List<SavedCardEntity>>(emptyList())
        private var nextId = 1L

        override fun observeCards(query: String): Flow<List<SavedCardEntity>> {
            return cardsFlow.map { list ->
                val trimmed = query.trim()
                list
                    .filter { card ->
                        trimmed.isEmpty() ||
                            card.title.contains(trimmed, ignoreCase = true) ||
                            card.cardId.contains(trimmed, ignoreCase = true)
                    }
                    .sortedByDescending { it.createdAt }
            }
        }

        override suspend fun upsert(card: SavedCardEntity): Long {
            if (card.id == 0L) {
                val inserted = card.copy(id = nextId++)
                cards.add(inserted)
                cardsFlow.value = cards.toList()
                return inserted.id
            }
            val existingIndex = cards.indexOfFirst { it.id == card.id }
            if (existingIndex >= 0) {
                cards[existingIndex] = card
                cardsFlow.value = cards.toList()
                return -1L
            }
            cards.add(card)
            cardsFlow.value = cards.toList()
            return card.id
        }

        override suspend fun findByUri(yotoUri: String): SavedCardEntity? =
            cards.firstOrNull { it.yotoUri == yotoUri }

        override suspend fun updateLastWrittenAt(id: Long, timestamp: Long) {
            val index = cards.indexOfFirst { it.id == id }
            if (index >= 0) {
                cards[index] = cards[index].copy(lastWrittenAt = timestamp)
                cardsFlow.value = cards.toList()
            }
        }

        override suspend fun deleteById(id: Long) {
            cards.removeAll { it.id == id }
            cardsFlow.value = cards.toList()
        }

        override suspend fun getAllOnce(): List<SavedCardEntity> =
            cards.sortedByDescending { it.createdAt }
    }
}
