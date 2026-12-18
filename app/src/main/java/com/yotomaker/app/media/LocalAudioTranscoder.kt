package com.yotomaker.app.media

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/**
 * Transcodes non-MP3/M4A/AAC audio files (such as `.opus`, `.ogg`, `.wav`, `.flac`, `.webm`)
 * locally on the device into clean AAC `.m4a` before uploading to Yoto.
 */
interface AudioTranscoder {
    suspend fun transcodeToM4a(inputFile: File, outputFile: File): Result<File>
}

@OptIn(UnstableApi::class)
class Media3AudioTranscoder(
    context: Context,
) : AudioTranscoder {

    private val appContext = context.applicationContext ?: context
    private val mainHandler = Handler(Looper.getMainLooper())

    override suspend fun transcodeToM4a(inputFile: File, outputFile: File): Result<File> =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                if (outputFile.exists()) {
                    outputFile.delete()
                }
                outputFile.parentFile?.mkdirs()

                val mediaItem = MediaItem.fromUri(Uri.fromFile(inputFile))
                val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                    .setRemoveVideo(true)
                    .build()

                val transformer = Transformer.Builder(appContext)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(
                                composition: Composition,
                                exportResult: ExportResult,
                            ) {
                                if (cont.isActive) {
                                    if (outputFile.exists() && outputFile.length() > 0L) {
                                        cont.resume(Result.success(outputFile))
                                    } else {
                                        outputFile.delete()
                                        cont.resume(
                                            Result.failure(
                                                IOException("Локалното конвертиране към .m4a създаде празен файл."),
                                            ),
                                        )
                                    }
                                }
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                outputFile.delete()
                                if (cont.isActive) {
                                    cont.resume(
                                        Result.failure(
                                            IOException(
                                                "Неуспешно локално конвертиране към .m4a (${exportException.errorCodeName}).",
                                                exportException,
                                            ),
                                        ),
                                    )
                                }
                            }
                        },
                    )
                    .build()

                cont.invokeOnCancellation {
                    mainHandler.post {
                        runCatching { transformer.cancel() }
                        outputFile.delete()
                    }
                }

                try {
                    transformer.start(editedMediaItem, outputFile.absolutePath)
                } catch (t: Throwable) {
                    outputFile.delete()
                    if (cont.isActive) {
                        cont.resume(
                            Result.failure(
                                IOException("Грешка при стартиране на конвертирането: ${t.message}", t),
                            ),
                        )
                    }
                }
            }
        }
}
