package com.yotomaker.app.nfc

import java.io.IOException
import java.util.Locale

class BridgeCardProtectionException(message: String) : IllegalStateException(message)

/**
 * Coordinates safe reading and writing of Yoto NDEF cards on 48-byte MIFARE Ultralight EV1
 * (`MF0UL11`) tags with chip verification, bridge-card UID guard, auto-formatting, and
 * full read-back verification.
 */
class CardWriter(
    private val inspector: ChipInspector,
    private val formatter: Mf0Ul11Formatter,
    private val codec: YotoNdefCodec,
) {

    fun readYotoCard(transport: NfcTagTransport): Result<Pair<ChipInspectionResult, YotoCardPayload>> {
        val inspection = inspector.inspect(transport)
        val userMemory48 = readUserMemory48(transport)
            .getOrElse { return Result.failure(it) }
        val payload = codec.decodeFromUserMemory(userMemory48)
            .getOrElse { return Result.failure(it) }

        return Result.success(inspection to payload)
    }

    fun writeYotoCard(
        transport: NfcTagTransport,
        yotoUri: String,
        blockedSourceUid: String?,
    ): Result<ChipInspectionResult> {
        val inspection = inspector.inspect(transport)

        val normalizedBlockedUid = blockedSourceUid?.let(::normalizeUid)?.takeIf { it.isNotEmpty() }
        if (normalizedBlockedUid != null && normalizeUid(inspection.uidHex) == normalizedBlockedUid) {
            return Result.failure(
                BridgeCardProtectionException(
                    "Забранен запис: целевата карта (${inspection.uidHex}) е същата като оригиналната карта-мост. Поставете празна резервна карта.",
                ),
            )
        }

        if (inspection.compatibility != ChipCompatibility.COMPATIBLE_MF0UL11) {
            return Result.failure(
                IllegalStateException(
                    "Несъвместим NFC чип: ${inspection.chipLabel}. Изисква се MIFARE Ultralight EV1 (MF0UL11, 48B).",
                ),
            )
        }

        val expected48Bytes = codec.encodeToUserMemory(yotoUri)
            .getOrElse { return Result.failure(it) }

        if (!inspection.isNdefFormattedFor48B) {
            formatter.format(transport)
                .getOrElse { return Result.failure(it) }
        }

        try {
            for (page in FIRST_USER_PAGE..LAST_USER_PAGE) {
                val offset = (page - FIRST_USER_PAGE) * PAGE_SIZE_BYTES
                val fourBytes = expected48Bytes.copyOfRange(offset, offset + PAGE_SIZE_BYTES)
                formatter.writePage(transport, page, fourBytes)
            }
        } catch (e: IOException) {
            return Result.failure(e)
        } catch (e: IllegalArgumentException) {
            return Result.failure(e)
        }

        val actualCc = readAndVerifyCapabilityContainer(transport)
            .getOrElse { return Result.failure(it) }

        val actual48Bytes = readUserMemory48(transport)
            .getOrElse { return Result.failure(it) }

        if (!expected48Bytes.contentEquals(actual48Bytes)) {
            return Result.failure(
                IllegalStateException(
                    "Неуспешна проверка след запис: прочетените 48 байта не съвпадат със записаните данни.",
                ),
            )
        }

        return Result.success(
            inspection.copy(
                page3Bytes = actualCc,
                isNdefFormattedFor48B = true,
            ),
        )
    }

    private fun readAndVerifyCapabilityContainer(transport: NfcTagTransport): Result<ByteArray> {
        val response = try {
            transport.transceive(byteArrayOf(CMD_READ, PAGE_CC.toByte()))
        } catch (e: IOException) {
            return Result.failure(e)
        }

        if (response.size < PAGE_SIZE_BYTES) {
            return Result.failure(
                IOException("Непълен отговор при проверка на страница 3 (CC): ${response.size} байта."),
            )
        }

        val actualCc = response.copyOfRange(0, PAGE_SIZE_BYTES)
        if (!actualCc.contentEquals(EXPECTED_CC_48B)) {
            return Result.failure(
                IllegalStateException(
                    "Неуспешна проверка след запис: невалиден Capability Container (CC) в страница 3.",
                ),
            )
        }

        return Result.success(actualCc)
    }

    private fun readUserMemory48(transport: NfcTagTransport): Result<ByteArray> {
        val buffer = ByteArray(YotoNdefCodec.USER_MEMORY_SIZE)
        for ((chunkIndex, startPage) in READ_CHUNK_PAGES.withIndex()) {
            val response = try {
                transport.transceive(byteArrayOf(CMD_READ, startPage.toByte()))
            } catch (e: IOException) {
                return Result.failure(e)
            }

            if (response.size < READ_RESPONSE_BYTES) {
                return Result.failure(
                    IOException(
                        "Непълен отговор при четене на страница $startPage: ${response.size} байта (очаквани $READ_RESPONSE_BYTES).",
                    ),
                )
            }

            response.copyInto(
                destination = buffer,
                destinationOffset = chunkIndex * READ_RESPONSE_BYTES,
                startIndex = 0,
                endIndex = READ_RESPONSE_BYTES,
            )
        }
        return Result.success(buffer)
    }

    private fun normalizeUid(uid: String): String =
        uid.replace(":", "").replace("-", "").replace(" ", "").trim().uppercase(Locale.US)

    companion object {
        private const val CMD_READ: Byte = 0x30
        private const val PAGE_CC = 3
        private const val FIRST_USER_PAGE = 4
        private const val LAST_USER_PAGE = 15
        private const val PAGE_SIZE_BYTES = 4
        private const val READ_RESPONSE_BYTES = 16

        private val READ_CHUNK_PAGES = intArrayOf(4, 8, 12)
        private val EXPECTED_CC_48B = byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00)
    }
}
