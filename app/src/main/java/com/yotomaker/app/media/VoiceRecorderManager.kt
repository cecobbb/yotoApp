package com.yotomaker.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records family voice stories directly as Yoto-compatible `.m4a` (AAC 44.1 kHz mono 128 kbps)
 * files inside `filesDir/recordings/`.
 */
class VoiceRecorderManager(context: Context) {

    private val appContext = context.applicationContext ?: context
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun startRecording(outputName: String? = null): Result<File> = runCatching {
        stopSilently()
        val recordingsDir = File(appContext.filesDir, RECORDINGS_DIR).apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val base = outputName
            ?.trim()
            ?.replace(Regex("[^a-zA-Z0-9а-яА-Я_-]+"), "_")
            ?.take(40)
            ?.takeIf { it.isNotBlank() }
            ?: "prikazka_$stamp"
        val file = File(recordingsDir, "${base}_$stamp.m4a")

        val instance = createMediaRecorder()
        try {
            instance.setAudioSource(MediaRecorder.AudioSource.MIC)
            instance.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            instance.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            instance.setAudioSamplingRate(44_100)
            instance.setAudioEncodingBitRate(128_000)
            instance.setAudioChannels(1)
            instance.setOutputFile(file.absolutePath)
            instance.prepare()
            instance.start()
            recorder = instance
            currentFile = file
            file
        } catch (t: Throwable) {
            runCatching { instance.reset() }
            runCatching { instance.release() }
            file.delete()
            recorder = null
            currentFile = null
            throw t
        }
    }

    fun pause(): Result<Unit> = runCatching {
        val active = requireNotNull(recorder) { "Няма активен запис." }
        active.pause()
    }

    fun resume(): Result<Unit> = runCatching {
        val active = requireNotNull(recorder) { "Няма активен запис." }
        active.resume()
    }

    fun stop(): Result<File> = runCatching {
        val active = requireNotNull(recorder) { "Няма активен запис." }
        val file = requireNotNull(currentFile) { "Липсва изходен файл за запис." }
        recorder = null
        currentFile = null
        try {
            active.stop()
        } catch (t: Throwable) {
            file.delete()
            throw IllegalStateException("Записът е твърде кратък или неуспешен.", t)
        } finally {
            runCatching { active.reset() }
            runCatching { active.release() }
        }
        if (!file.exists() || file.length() == 0L) {
            file.delete()
            throw IllegalStateException("Записаният аудио файл е празен.")
        }
        file
    }

    fun cancel() {
        val file = currentFile
        stopSilently()
        file?.delete()
    }

    private fun stopSilently() {
        val active = recorder ?: return
        recorder = null
        currentFile = null
        runCatching { active.stop() }
        runCatching { active.reset() }
        runCatching { active.release() }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            MediaRecorder()
        }

    companion object {
        private const val RECORDINGS_DIR = "recordings"
    }
}
