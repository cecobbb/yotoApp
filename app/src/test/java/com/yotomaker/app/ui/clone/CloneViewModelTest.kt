package com.yotomaker.app.ui.clone

import com.yotomaker.app.data.vault.SavedCardDao
import com.yotomaker.app.data.vault.SavedCardEntity
import com.yotomaker.app.data.vault.VaultBackupCodec
import com.yotomaker.app.data.vault.VaultRepository
import com.yotomaker.app.nfc.CardWriter
import com.yotomaker.app.nfc.ChipCompatibility
import com.yotomaker.app.nfc.ChipInspector
import com.yotomaker.app.nfc.Mf0Ul11Formatter
import com.yotomaker.app.nfc.NfcTagSource
import com.yotomaker.app.nfc.NfcTagTransport
import com.yotomaker.app.nfc.YotoNdefCodec
import java.io.Closeable
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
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
class CloneViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val codec = YotoNdefCodec()
    private val cardWriter = CardWriter(
        inspector = ChipInspector(),
        formatter = Mf0Ul11Formatter(),
        codec = codec,
    )

    private lateinit var tagSource: FakeNfcTagSource
    private lateinit var dao: FakeSavedCardDao
    private lateinit var vaultRepository: VaultRepository
    private lateinit var viewModel: CloneViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tagSource = FakeNfcTagSource()
        dao = FakeSavedCardDao()
        vaultRepository = VaultRepository(
            dao = dao,
            backupCodec = VaultBackupCodec(clock = { 1_700_000_000_000L }),
        )
        viewModel = CloneViewModel(
            nfcTagSource = tagSource,
            cardWriter = cardWriter,
            vaultRepository = vaultRepository,
            ioDispatcher = testDispatcher,
            clock = { 1_700_000_000_000L },
        )
        viewModel.setActive(true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `CloneViewModel reads bridge card in step 1, blocks writing back to same UID in step 2, and succeeds on distinct blank MF0UL11`() = runTest(testDispatcher) {
        val bridgeUri = "https://yoto.io/7IgEA"
        val bridgeUid = byteArrayOf(
            0x04,
            0x11,
            0x22,
            0x33,
            0x44,
            0x55,
            0x66,
        )
        val bridgeCard = FakeNfcTagTransport(uid = bridgeUid).apply {
            setPage(3, byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00))
            setUserMemory(codec.encodeToUserMemory(bridgeUri).getOrThrow())
        }

        // Step 1: read official Yoto bridge card
        tagSource.emitTag(bridgeCard)

        val readyState = viewModel.uiState.value
        assertEquals(CloneStep.READY_TO_WRITE, readyState.step)
        assertEquals("04:11:22:33:44:55:66", readyState.sourceTagUid)
        assertEquals(bridgeUri, readyState.yotoUri)
        assertEquals("7IgEA", readyState.cardId)
        assertTrue(bridgeCard.isClosed)

        // Step 2a: tapping the same bridge card UID must be blocked with zero writes
        val bridgeCardRetap = FakeNfcTagTransport(uid = bridgeUid).apply {
            setPage(3, byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00))
            setUserMemory(codec.encodeToUserMemory(bridgeUri).getOrThrow())
        }
        tagSource.emitTag(bridgeCardRetap)

        val blockedState = viewModel.uiState.value
        assertEquals(CloneStep.ERROR, blockedState.step)
        assertTrue(blockedState.isBridgeProtectionBlocked)
        assertTrue(blockedState.errorMessage?.contains("Забранен запис") == true)
        assertTrue(bridgeCardRetap.writeCommands().isEmpty())
        assertTrue(bridgeCardRetap.isClosed)

        // Step 2b: tapping a distinct blank MF0UL11 succeeds
        val blankCard = FakeNfcTagTransport(
            uid = byteArrayOf(
                0x04,
                0xAA.toByte(),
                0xBB.toByte(),
                0xCC.toByte(),
                0xDD.toByte(),
                0xEE.toByte(),
                0xFF.toByte(),
            ),
        )
        tagSource.emitTag(blankCard)

        val successState = viewModel.uiState.value
        assertEquals(CloneStep.WRITE_SUCCESS, successState.step)
        assertFalse(successState.isBridgeProtectionBlocked)
        assertNull(successState.errorMessage)
        assertEquals(ChipCompatibility.COMPATIBLE_MF0UL11, successState.targetChipInspection?.compatibility)
        assertEquals("04:AA:BB:CC:DD:EE:FF", successState.targetChipInspection?.uidHex)
        assertTrue(blankCard.writeCommands().isNotEmpty())
        assertTrue(blankCard.isClosed)

        val decodedWritten = cardWriter.readYotoCard(blankCard).getOrThrow().second
        assertEquals(bridgeUri, decodedWritten.uri)
    }

    @Test
    fun `CloneViewModel exposes Wi-Fi Download Quirk reminder after successful write`() = runTest(testDispatcher) {
        val bridgeUri = "https://yoto.io/7IgEA"
        val bridgeCard = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0x10, 0x20, 0x30, 0x40, 0x50, 0x60),
        ).apply {
            setPage(3, byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00))
            setUserMemory(codec.encodeToUserMemory(bridgeUri).getOrThrow())
        }
        val blankCard = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0x70, 0x80.toByte(), 0x90.toByte(), 0xA0.toByte(), 0xB0.toByte(), 0xC0.toByte()),
        )

        tagSource.emitTag(bridgeCard)
        tagSource.emitTag(blankCard)

        val state = viewModel.uiState.value
        assertEquals(CloneStep.WRITE_SUCCESS, state.step)
        assertNotNull(state.wifiQuirkReminder)
        assertTrue(state.wifiQuirkReminder!!.contains("Wi-Fi"))
        assertEquals(CloneViewModel.WIFI_QUIRK_REMINDER, state.wifiQuirkReminder)
    }

    @Test
    fun `CloneViewModel saves source card to vault with prefill playlistId and ignores tags when inactive`() = runTest(testDispatcher) {
        viewModel.setActive(false)
        val ignoredCard = FakeNfcTagTransport().apply {
            setUserMemory(codec.encodeToUserMemory("https://yoto.io/7IgEA").getOrThrow())
        }
        tagSource.emitTag(ignoredCard)
        assertEquals(CloneStep.WAIT_SOURCE, viewModel.uiState.value.step)
        assertFalse(ignoredCard.isClosed)

        viewModel.setActive(true)
        viewModel.preparePrefill(title = "Приказки за лека нощ", yotoPlaylistId = "pl_bedtime_1")
        val bridgeCard = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66),
        ).apply {
            setUserMemory(codec.encodeToUserMemory("https://yoto.io/7IgEA").getOrThrow())
        }
        tagSource.emitTag(bridgeCard)

        viewModel.saveSourceToVault("Приказки за лека нощ")
        val stored = vaultRepository.observeCards("").first()
        assertEquals(1, stored.size)
        assertEquals("Приказки за лека нощ", stored[0].title)
        assertEquals("04:11:22:33:44:55:66", stored[0].sourceTagUid)
        assertEquals("pl_bedtime_1", stored[0].yotoPlaylistId)
        assertEquals("7IgEA", stored[0].cardId)
        assertTrue(viewModel.uiState.value.savedToVault)

        viewModel.reset()
        assertEquals(CloneStep.WAIT_SOURCE, viewModel.uiState.value.step)
        assertNull(viewModel.uiState.value.yotoUri)
    }

    @Test
    fun `saveSourceToVault ignores duplicate taps while saving or already saved and resets isSavingToVault on error`() = runTest(testDispatcher) {
        val bridgeCard = FakeNfcTagTransport(
            uid = byteArrayOf(0x04, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66),
        ).apply {
            setUserMemory(codec.encodeToUserMemory("https://yoto.io/7IgEA").getOrThrow())
        }
        tagSource.emitTag(bridgeCard)

        // Error path resets isSavingToVault so user can retry.
        dao.onUpsert = { throw IllegalStateException("DB write failed") }
        viewModel.saveSourceToVault("Първи опит")
        assertFalse(viewModel.uiState.value.isSavingToVault)
        assertFalse(viewModel.uiState.value.savedToVault)
        assertEquals(1, dao.upsertCallCount)

        // Double-tap while save is in flight is ignored.
        val gate = CompletableDeferred<Unit>()
        dao.onUpsert = { gate.await() }
        viewModel.saveSourceToVault("Приказки")
        assertTrue(viewModel.uiState.value.isSavingToVault)
        assertFalse(viewModel.uiState.value.savedToVault)

        viewModel.saveSourceToVault("Дублиран клик")
        assertEquals(2, dao.upsertCallCount)

        gate.complete(Unit)
        assertFalse(viewModel.uiState.value.isSavingToVault)
        assertTrue(viewModel.uiState.value.savedToVault)

        // Tap after already saved is ignored too.
        viewModel.saveSourceToVault("Трети клик")
        assertEquals(2, dao.upsertCallCount)
        assertEquals("Приказки", vaultRepository.observeCards("").first().single().title)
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

        fun setPage(page: Int, fourBytes: ByteArray) {
            require(fourBytes.size == 4)
            fourBytes.copyInto(pages[page])
        }

        fun setUserMemory(bytes48: ByteArray) {
            require(bytes48.size == 48)
            for (page in 4..15) {
                bytes48.copyInto(
                    destination = pages[page],
                    destinationOffset = 0,
                    startIndex = (page - 4) * 4,
                    endIndex = (page - 4) * 4 + 4,
                )
            }
        }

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
        var upsertCallCount: Int = 0
            private set
        var onUpsert: (suspend () -> Unit)? = null

        override fun observeAll(): Flow<List<SavedCardEntity>> {
            return cardsFlow.map { list ->
                list.sortedByDescending { it.createdAt }
            }
        }

        override suspend fun upsert(card: SavedCardEntity): Long {
            upsertCallCount++
            onUpsert?.invoke()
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
