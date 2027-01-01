package com.example.music

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Records a short audio snippet (AAC/M4A) ONLY when the user explicitly starts
 * Music Discovery and grants `RECORD_AUDIO`. Immediately releases the microphone on stop/cancel.
 */
class AudioClipRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun startRecording(): Result<File> = runCatching {
        stopAndRelease(deleteFile = true)
        val dir = File(context.cacheDir, "music_clips").apply { mkdirs() }
        val file = File(dir, "clip_${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioSamplingRate(44_100)
            mediaRecorder.setAudioEncodingBitRate(96_000)
            mediaRecorder.setOutputFile(file.absolutePath)
            mediaRecorder.prepare()
            mediaRecorder.start()
            recorder = mediaRecorder
            outputFile = file
            file
        } catch (t: Throwable) {
            runCatching { mediaRecorder.reset() }
            runCatching { mediaRecorder.release() }
            runCatching { file.delete() }
            throw t
        }
    }

    fun finishAndReturnFile(): File? {
        val currentRecorder = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (currentRecorder != null) {
            runCatching { currentRecorder.stop() }
            runCatching { currentRecorder.reset() }
            runCatching { currentRecorder.release() }
        }
        return file?.takeIf { it.exists() && it.length() > 1_024L }
    }

    fun stopAndRelease(deleteFile: Boolean = true) {
        val currentRecorder = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (currentRecorder != null) {
            runCatching { currentRecorder.stop() }
            runCatching { currentRecorder.reset() }
            runCatching { currentRecorder.release() }
        }
        if (deleteFile && file != null) {
            runCatching { file.delete() }
        }
    }
}
