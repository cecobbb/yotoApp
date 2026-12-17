package com.yotomaker.app.nfc

import java.io.IOException
import java.util.Locale

enum class ChipCompatibility {
    COMPATIBLE_MF0UL11,
    INCOMPATIBLE_MF0UL21,
    INCOMPATIBLE_NTAG,
    UNKNOWN_OR_UNSUPPORTED,
}

data class ChipInspectionResult(
    val uidHex: String,
    val atqaHex: String,
    val sakHex: String,
    val compatibility: ChipCompatibility,
    val chipLabel: String,
    val page3Bytes: ByteArray?,
    val isNdefFormattedFor48B: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ChipInspectionResult

        if (uidHex != other.uidHex) return false
        if (atqaHex != other.atqaHex) return false
        if (sakHex != other.sakHex) return false
        if (compatibility != other.compatibility) return false
        if (chipLabel != other.chipLabel) return false
        if (!page3Bytes.contentEquals(other.page3Bytes)) return false
        if (isNdefFormattedFor48B != other.isNdefFormattedFor48B) return false

        return true
    }

    override fun hashCode(): Int {
        var result = uidHex.hashCode()
        result = 31 * result + atqaHex.hashCode()
        result = 31 * result + sakHex.hashCode()
        result = 31 * result + compatibility.hashCode()
        result = 31 * result + chipLabel.hashCode()
        result = 31 * result + (page3Bytes?.contentHashCode() ?: 0)
        result = 31 * result + isNdefFormattedFor48B.hashCode()
        return result
    }
}

/**
 * Inspects an NFC-A tag via `GET_VERSION` (`0x60`) and page 3 `READ` (`0x30 0x03`) to verify
 * whether the chip is a 48-byte MIFARE Ultralight EV1 (`MF0UL11`) suitable for Yoto cards.
 */
class ChipInspector {

    fun inspect(transport: NfcTagTransport): ChipInspectionResult {
        val uidHex = transport.uid.toHexString(separator = ":")
        val atqaHex = transport.atqa.toHexString(separator = " ")
        val sakHex = "%02X".format(Locale.US, transport.sak.toInt() and 0xFF)

        val versionResponse = try {
            transport.transceive(byteArrayOf(CMD_GET_VERSION))
        } catch (_: IOException) {
            return ChipInspectionResult(
                uidHex = uidHex,
                atqaHex = atqaHex,
                sakHex = sakHex,
                compatibility = ChipCompatibility.UNKNOWN_OR_UNSUPPORTED,
                chipLabel = unknownLabelFor(transport.atqa, transport.sak),
                page3Bytes = null,
                isNdefFormattedFor48B = false,
            )
        }

        val (compatibility, chipLabel) = classifyVersion(versionResponse)

        if (compatibility != ChipCompatibility.COMPATIBLE_MF0UL11) {
            return ChipInspectionResult(
                uidHex = uidHex,
                atqaHex = atqaHex,
                sakHex = sakHex,
                compatibility = compatibility,
                chipLabel = chipLabel,
                page3Bytes = null,
                isNdefFormattedFor48B = false,
            )
        }

        val page3Bytes = try {
            val readResponse = transport.transceive(byteArrayOf(CMD_READ, PAGE_CC))
            if (readResponse.size >= PAGE_SIZE_BYTES) {
                readResponse.copyOfRange(0, PAGE_SIZE_BYTES)
            } else {
                null
            }
        } catch (_: IOException) {
            null
        }

        val isNdefFormattedFor48B = page3Bytes != null && page3Bytes.contentEquals(EXPECTED_CC_48B)

        return ChipInspectionResult(
            uidHex = uidHex,
            atqaHex = atqaHex,
            sakHex = sakHex,
            compatibility = compatibility,
            chipLabel = chipLabel,
            page3Bytes = page3Bytes,
            isNdefFormattedFor48B = isNdefFormattedFor48B,
        )
    }

    private fun classifyVersion(resp: ByteArray): Pair<ChipCompatibility, String> {
        if (resp.size < MIN_GET_VERSION_LENGTH || resp[1] != VENDOR_NXP) {
            return ChipCompatibility.UNKNOWN_OR_UNSUPPORTED to "Неразпознат или неподдържан NFC чип"
        }

        return when {
            resp[2] == PRODUCT_MIFARE_ULTRALIGHT && resp[6] == STORAGE_MF0UL11_48B ->
                ChipCompatibility.COMPATIBLE_MF0UL11 to "MIFARE Ultralight EV1 (MF0UL11, 48B)"

            resp[2] == PRODUCT_MIFARE_ULTRALIGHT && resp[6] == STORAGE_MF0UL21_128B ->
                ChipCompatibility.INCOMPATIBLE_MF0UL21 to "MIFARE Ultralight EV1 (MF0UL21, 128B — несъвместим)"

            resp[2] == PRODUCT_NTAG ->
                ChipCompatibility.INCOMPATIBLE_NTAG to "NTAG21x (несъвместим с Yoto)"

            else ->
                ChipCompatibility.UNKNOWN_OR_UNSUPPORTED to "Неразпознат NXP чип"
        }
    }

    private fun unknownLabelFor(atqa: ByteArray, sak: Short): String {
        val isUltralightAtqa = atqa.contentEquals(ATQA_ULTRALIGHT_LE) || atqa.contentEquals(ATQA_ULTRALIGHT_BE)
        return if (isUltralightAtqa && sak == SAK_ULTRALIGHT) {
            "Непотвърден Ultralight без EV1 — само за напреднал тест"
        } else {
            "Неразпознат или неподдържан NFC чип"
        }
    }

    private fun ByteArray.toHexString(separator: String): String =
        joinToString(separator) { "%02X".format(Locale.US, it.toInt() and 0xFF) }

    companion object {
        private const val CMD_GET_VERSION: Byte = 0x60
        private const val CMD_READ: Byte = 0x30
        private const val PAGE_CC: Byte = 0x03
        private const val PAGE_SIZE_BYTES = 4
        private const val MIN_GET_VERSION_LENGTH = 7

        private const val VENDOR_NXP: Byte = 0x04
        private const val PRODUCT_MIFARE_ULTRALIGHT: Byte = 0x03
        private const val PRODUCT_NTAG: Byte = 0x04
        private const val STORAGE_MF0UL11_48B: Byte = 0x0B
        private const val STORAGE_MF0UL21_128B: Byte = 0x0E

        private const val SAK_ULTRALIGHT: Short = 0x00
        private val ATQA_ULTRALIGHT_LE = byteArrayOf(0x44, 0x00)
        private val ATQA_ULTRALIGHT_BE = byteArrayOf(0x00, 0x44)
        private val EXPECTED_CC_48B = byteArrayOf(0xE1.toByte(), 0x10, 0x06, 0x00)
    }
}
