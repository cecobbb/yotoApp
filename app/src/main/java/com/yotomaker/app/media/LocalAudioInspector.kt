package com.yotomaker.app.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

data class LocalAudioMetadata(
    val title: String,
    val format: String,
    val mimeType: String,
    val durationSec: Int?,
    val fileSizeBytes: Long,
)

data class ImportedLocalAudio(
    val file: File,
    val metadata: LocalAudioMetadata,
)

/**
 * Inspects Android `content://` or `file://` audio URIs and safely copies them into app-private
 * storage so background `WorkManager` uploads never fail due to expired Share/SAF permissions.
 */
class LocalAudioInspector(
    context: Context,
    private val validator: PlaylistLimitValidator = PlaylistLimitValidator(),
) {
    private val appContext = context.applicationContext ?: context

    fun inspectUri(uri: Uri): Result<LocalAudioMetadata> = runCatching {
        val resolver = appContext.contentResolver
        var displayName: String? = null
        var querySize: Long? = null

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) querySize = cursor.getLong(sizeIdx)
                }
            }

        val mimeType = resolver.getType(uri).orEmpty()
        val ext = displayName
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }

        val detectedFormat = ext?.let { validator.normalizeSupportedFormat(it) }
            ?: validator.normalizeSupportedFormat(mimeType)
            ?: "неизвестен"

        val durationSec = extractDurationSec(uri)
        val sizeBytes = querySize ?: 0L

        validator.validateSingleAudio(
            format = detectedFormat,
            durationSec = durationSec,
            fileSizeBytes = querySize,
        ).getOrThrow()

        val title = displayName
            ?.substringBeforeLast('.')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Аудио файл"

        LocalAudioMetadata(
            title = title,
            format = detectedFormat,
            mimeType = formatToMime(detectedFormat, mimeType),
            durationSec = durationSec,
            fileSizeBytes = sizeBytes,
        )
    }

    fun importUri(uri: Uri): Result<ImportedLocalAudio> = runCatching {
        val metadata = inspectUri(uri).getOrThrow()
        val importsDir = File(appContext.filesDir, IMPORTS_DIR_NAME).apply { mkdirs() }
        val destFile = File(importsDir, "${UUID.randomUUID()}.${metadata.format}")

        val copiedBytes = try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("Файлът не може да бъде отворен.")
            var total = 0L
            input.use { stream ->
                destFile.outputStream().use { out ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > PlaylistLimitValidator.MAX_TRACK_SIZE_BYTES) {
                            throw IllegalArgumentException(
                                "Файлът надвишава максимума от 100 MB за един трак в Yoto MYO.",
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            total
        } catch (t: Throwable) {
            destFile.delete()
            throw t
        }

        val finalDuration = metadata.durationSec ?: extractDurationSecFromFile(destFile)
        validator.validateSingleAudio(
            format = metadata.format,
            durationSec = finalDuration,
            fileSizeBytes = copiedBytes,
        ).onFailure {
            destFile.delete()
        }.getOrThrow()

        ImportedLocalAudio(
            file = destFile,
            metadata = metadata.copy(
                mimeType = formatToMime(metadata.format, metadata.mimeType, destFile),
                durationSec = finalDuration,
                fileSizeBytes = copiedBytes,
            ),
        )
    }

    fun inspectFile(file: File, customTitle: String? = null): Result<LocalAudioMetadata> = runCatching {
        if (!file.exists()) {
            throw IOException("Файлът не съществува: ${file.name}")
        }
        val format = validator.normalizeSupportedFormat(file.extension) ?: "неизвестен"
        val durationSec = extractDurationSecFromFile(file)
        val sizeBytes = file.length()
        validator.validateSingleAudio(format, durationSec, sizeBytes).getOrThrow()
        LocalAudioMetadata(
            title = customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: file.nameWithoutExtension,
            format = format,
            mimeType = formatToMime(format, "", file),
            durationSec = durationSec,
            fileSizeBytes = sizeBytes,
        )
    }

    private fun extractDurationSec(uri: Uri): Int? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ms?.let { (it / 1000L).toInt().coerceAtLeast(1) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractDurationSecFromFile(file: File): Int? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ms?.let { (it / 1000L).toInt().coerceAtLeast(1) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun formatToMime(format: String, fallback: String, file: File? = null): String = when (format) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "opus" -> if (file != null && hasOggContainerHeader(file)) "audio/ogg" else "audio/opus"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "webm" -> "audio/webm"
        else -> fallback.ifBlank { "audio/mpeg" }
    }

    private fun hasOggContainerHeader(file: File): Boolean = runCatching {
        file.inputStream().use { stream ->
            val header = ByteArray(4)
            stream.read(header) == 4 &&
                header[0] == 'O'.code.toByte() &&
                header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() &&
                header[3] == 'S'.code.toByte()
        }
    }.getOrDefault(false)

    companion object {
        private const val IMPORTS_DIR_NAME = "shared_imports"
    }
}
