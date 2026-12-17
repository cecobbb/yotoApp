package com.yotomaker.app.nfc

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

data class YotoCardPayload(
    val uri: String,
    val cardId: String,
    val payloadByteCount: Int,
)

/**
 * Encodes and decodes Yoto NDEF URI records within the 48-byte user memory (pages 4..15)
 * of a MIFARE Ultralight EV1 (`MF0UL11`) tag.
 */
class YotoNdefCodec {

    fun decodeFromUserMemory(bytes48: ByteArray): Result<YotoCardPayload> {
        if (bytes48.size != USER_MEMORY_SIZE) {
            return Result.failure(
                IllegalArgumentException(
                    "Невалиден размер на потребителската памет: ${bytes48.size} байта (очаквани $USER_MEMORY_SIZE).",
                ),
            )
        }

        var index = 0
        while (index < bytes48.size && (bytes48[index].toInt() and 0xFF) == TLV_NULL) {
            index++
        }
        if (index >= bytes48.size) {
            return Result.failure(IllegalArgumentException("Картата е празна — липсва NDEF TLV (0x03)."))
        }

        val tlvStart = index
        val tlvTag = bytes48[tlvStart].toInt() and 0xFF
        if (tlvTag != TLV_NDEF_MESSAGE) {
            return Result.failure(
                IllegalArgumentException(
                    "Неочакван TLV таг 0x%02X (очакван 0x03).".format(Locale.US, tlvTag),
                ),
            )
        }

        val lengthIndex = tlvStart + 1
        if (lengthIndex >= bytes48.size) {
            return Result.failure(IllegalArgumentException("Непълен NDEF TLV хедър (липсва дължина)."))
        }

        val ndefLength = bytes48[lengthIndex].toInt() and 0xFF
        if (ndefLength == TLV_LONG_LENGTH_MARKER) {
            return Result.failure(
                IllegalArgumentException("3-байтова NDEF TLV дължина (0xFF) не се поддържа за 48-байтов чип."),
            )
        }
        if (ndefLength == 0) {
            return Result.failure(IllegalArgumentException("NDEF записът е празен (дължина 0)."))
        }

        val recordStart = lengthIndex + 1
        val terminatorIndex = recordStart + ndefLength
        if (terminatorIndex >= bytes48.size) {
            return Result.failure(
                IllegalArgumentException("NDEF записът надвишава 48 байта или липсва TLV terminator 0xFE."),
            )
        }

        val terminator = bytes48[terminatorIndex].toInt() and 0xFF
        if (terminator != TLV_TERMINATOR) {
            return Result.failure(
                IllegalArgumentException(
                    "Липсва TLV terminator 0xFE след NDEF записа (намерено 0x%02X).".format(Locale.US, terminator),
                ),
            )
        }

        val uri = parseShortUriRecord(bytes48, recordStart, ndefLength, terminatorIndex)
            .getOrElse { return Result.failure(it) }

        val cardId = validateAndExtractCardId(uri)
            .getOrElse { return Result.failure(it) }

        val totalTlvByteCount = terminatorIndex - tlvStart + 1
        return Result.success(
            YotoCardPayload(
                uri = uri,
                cardId = cardId,
                payloadByteCount = totalTlvByteCount,
            ),
        )
    }

    fun encodeToUserMemory(uri: String): Result<ByteArray> {
        if (uri.isBlank()) {
            return Result.failure(IllegalArgumentException("Yoto URL адресът не може да бъде празен."))
        }

        validateAndExtractCardId(uri)
            .getOrElse { return Result.failure(it) }

        val (prefixCode, uriBody) = when {
            uri.startsWith(PREFIX_HTTPS, ignoreCase = true) ->
                URI_PREFIX_HTTPS to uri.substring(PREFIX_HTTPS.length)
            uri.startsWith(PREFIX_HTTP, ignoreCase = true) ->
                URI_PREFIX_HTTP to uri.substring(PREFIX_HTTP.length)
            else -> return Result.failure(
                IllegalArgumentException("Yoto URL адресът трябва да започва с https:// или http://."),
            )
        }

        val uriBodyBytes = uriBody.encodeToByteArray()
        val payloadLength = 1 + uriBodyBytes.size
        val ndefRecordLength = SHORT_RECORD_BASE_OVERHEAD + payloadLength
        val totalTlvLength = TLV_FRAMING_OVERHEAD + ndefRecordLength

        if (totalTlvLength > USER_MEMORY_SIZE) {
            return Result.failure(
                IllegalArgumentException(
                    "Кодираният NDEF TLV пакет е $totalTlvLength байта и надвишава лимита от $USER_MEMORY_SIZE байта.",
                ),
            )
        }

        val result = ByteArray(USER_MEMORY_SIZE)
        result[0] = TLV_NDEF_MESSAGE.toByte()
        result[1] = ndefRecordLength.toByte()
        result[2] = NDEF_HEADER_SHORT_WELL_KNOWN.toByte()
        result[3] = 0x01.toByte()
        result[4] = payloadLength.toByte()
        result[5] = NDEF_TYPE_URI.toByte()
        result[6] = prefixCode.toByte()
        uriBodyBytes.copyInto(result, destinationOffset = 7)
        result[2 + ndefRecordLength] = TLV_TERMINATOR.toByte()

        return Result.success(result)
    }

    private fun parseShortUriRecord(
        bytes48: ByteArray,
        recordStart: Int,
        ndefLength: Int,
        terminatorIndex: Int,
    ): Result<String> {
        if (ndefLength < MIN_NDEF_SHORT_URI_RECORD_SIZE) {
            return Result.failure(
                IllegalArgumentException("Невалидна дължина на NDEF URI запис ($ndefLength байта)."),
            )
        }

        val header = bytes48[recordStart].toInt() and 0xFF
        val hasMb = (header and FLAG_MB) != 0
        val hasMe = (header and FLAG_ME) != 0
        val isChunked = (header and FLAG_CF) != 0
        val isShortRecord = (header and FLAG_SR) != 0
        val hasIdLength = (header and FLAG_IL) != 0
        val tnf = header and MASK_TNF

        if (!hasMb || !hasMe || isChunked || !isShortRecord || tnf != TNF_WELL_KNOWN) {
            return Result.failure(
                IllegalArgumentException(
                    "Неподдържан NDEF хедър 0x%02X (очакван единичен Short Record с TNF=0x01).".format(
                        Locale.US,
                        header,
                    ),
                ),
            )
        }

        val headerSize = if (hasIdLength) 4 else 3
        if (ndefLength < headerSize + 2) {
            return Result.failure(IllegalArgumentException("Непълен NDEF Short Record хедър."))
        }

        val typeLength = bytes48[recordStart + 1].toInt() and 0xFF
        val payloadLength = bytes48[recordStart + 2].toInt() and 0xFF
        val idLength = if (hasIdLength) bytes48[recordStart + 3].toInt() and 0xFF else 0

        val typeOffset = recordStart + headerSize
        val payloadOffset = typeOffset + typeLength + idLength
        if (typeLength != 1 || payloadLength < 1 || payloadOffset + payloadLength != terminatorIndex) {
            return Result.failure(
                IllegalArgumentException("Несъответствие в дължината на NDEF Short Record полетата."),
            )
        }

        val recordType = bytes48[typeOffset].toInt() and 0xFF
        if (recordType != NDEF_TYPE_URI) {
            return Result.failure(
                IllegalArgumentException(
                    "Очакван NDEF URI запис ('U' / 0x55), намерено 0x%02X.".format(Locale.US, recordType),
                ),
            )
        }

        val prefixCode = bytes48[payloadOffset].toInt() and 0xFF
        val prefix = when (prefixCode) {
            URI_PREFIX_NONE -> ""
            URI_PREFIX_HTTP -> PREFIX_HTTP
            URI_PREFIX_HTTPS -> PREFIX_HTTPS
            else -> return Result.failure(
                IllegalArgumentException(
                    "Неподдържан NDEF URI prefix код 0x%02X.".format(Locale.US, prefixCode),
                ),
            )
        }

        val bodyStart = payloadOffset + 1
        val payloadEnd = payloadOffset + payloadLength
        val uriBody = try {
            bytes48.decodeToString(
                startIndex = bodyStart,
                endIndex = payloadEnd,
                throwOnInvalidSequence = true,
            )
        } catch (e: CharacterCodingException) {
            return Result.failure(IllegalArgumentException("Невалидни UTF-8 данни в NDEF записа.", e))
        }
        return Result.success(prefix + uriBody)
    }

    private fun validateAndExtractCardId(rawUri: String): Result<String> {
        val parsed = try {
            URI(rawUri)
        } catch (_: URISyntaxException) {
            return Result.failure(IllegalArgumentException("Невалиден синтаксис на Yoto URL: $rawUri"))
        }

        val scheme = parsed.scheme?.lowercase(Locale.US)
        if (scheme != "https" && scheme != "http") {
            return Result.failure(
                IllegalArgumentException(
                    "Невалидна URL схема (${parsed.scheme ?: "<липсва>"}). Очаквана https или http.",
                ),
            )
        }

        if (parsed.userInfo != null || parsed.port != -1 || parsed.fragment != null) {
            return Result.failure(
                IllegalArgumentException(
                    "Невалиден Yoto URL формат (не се допускат userInfo, порт или фрагмент).",
                ),
            )
        }

        val host = parsed.host?.lowercase(Locale.US)
        if (host !in ALLOWED_HOSTS) {
            return Result.failure(
                IllegalArgumentException(
                    "Неподдържан хост: ${parsed.host ?: "<липсва>"}. Разрешени са само yoto.io и share.yoto.co.",
                ),
            )
        }

        val segments = parsed.path
            ?.split('/')
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val cardId = when {
            segments.isEmpty() -> null
            segments[0] == "p" || segments[0] == "s" -> segments.getOrNull(1)
            else -> segments[0]
        }

        if (cardId.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Липсва cardId в Yoto URL адреса."))
        }

        return Result.success(cardId)
    }

    companion object {
        const val USER_MEMORY_SIZE = 48

        private const val TLV_NULL = 0x00
        private const val TLV_NDEF_MESSAGE = 0x03
        private const val TLV_TERMINATOR = 0xFE
        private const val TLV_LONG_LENGTH_MARKER = 0xFF
        private const val TLV_FRAMING_OVERHEAD = 3 // 0x03 + length + 0xFE

        private const val FLAG_MB = 0x80
        private const val FLAG_ME = 0x40
        private const val FLAG_CF = 0x20
        private const val FLAG_SR = 0x10
        private const val FLAG_IL = 0x08
        private const val MASK_TNF = 0x07
        private const val TNF_WELL_KNOWN = 0x01

        private const val NDEF_HEADER_SHORT_WELL_KNOWN = 0xD1 // MB | ME | SR | TNF=0x01
        private const val NDEF_TYPE_URI = 0x55 // 'U'
        private const val SHORT_RECORD_BASE_OVERHEAD = 4 // header + typeLen + payloadLen + 'U'
        private const val MIN_NDEF_SHORT_URI_RECORD_SIZE = 5 // base overhead + 1B prefix code

        private const val URI_PREFIX_NONE = 0x00
        private const val URI_PREFIX_HTTP = 0x03
        private const val URI_PREFIX_HTTPS = 0x04

        private const val PREFIX_HTTP = "http://"
        private const val PREFIX_HTTPS = "https://"

        private val ALLOWED_HOSTS = setOf("yoto.io", "share.yoto.co")
    }
}
