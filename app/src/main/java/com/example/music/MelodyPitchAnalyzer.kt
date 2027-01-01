package com.example.music

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class MelodyContourResult(
    val detectedFrequenciesHz: List<Double>,
    val noteNames: List<String>,
    val contourSummary: String,
    val dominantNote: String,
    val durationSeconds: Double,
    val message: String,
)

/**
 * Real on-device pitch-contour analyzer for **Sing or Hum** mode.
 *
 * Uses normalized autocorrelation on 16-bit PCM microphone audio (no fake results, no network
 * upload required). Importantly, audio-fingerprint APIs like AudD match recorded master audio
 * waveforms and CANNOT match hummed melodies — this analyzer extracts the real pitch contour
 * honestly and explains that limitation clearly while offering melody/metadata search helpers.
 */
object MelodyPitchAnalyzer {
    private const val SAMPLE_RATE = 16_000
    private const val FRAME_SIZE = 1024
    private const val HOP_SIZE = 800
    private const val MIN_FREQ_HZ = 75.0
    private const val MAX_FREQ_HZ = 950.0
    private const val MIN_RMS_THRESHOLD = 0.015

    private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    @SuppressLint("MissingPermission")
    suspend fun recordAndAnalyze(
        durationMs: Long = 6_000L,
    ): Result<MelodyContourResult> = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            return@withContext Result.failure(IllegalStateException("Microphone buffer unavailable on this device."))
        }

        val totalSamples = ((SAMPLE_RATE * durationMs) / 1000L).toInt().coerceAtLeast(FRAME_SIZE * 2)
        val buffer = ShortArray(totalSamples)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, SAMPLE_RATE),
            )
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext Result.failure(IllegalStateException("Could not initialize microphone."))
        }

        var readSoFar = 0
        try {
            recorder.startRecording()
            val chunk = ShortArray(FRAME_SIZE)
            while (readSoFar < totalSamples) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, totalSamples - readSoFar))
                if (read <= 0) break
                chunk.copyInto(buffer, readSoFar, 0, read)
                readSoFar += read
            }
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        val recorded = if (readSoFar < totalSamples) buffer.copyOf(readSoFar) else buffer
        val result = analyzePcmSamples(recorded, SAMPLE_RATE)
        Result.success(result)
    }

    /**
     * Pure-Kotlin pitch contour extractor suitable for direct JVM unit testing.
     */
    fun analyzePcmSamples(samples: ShortArray, sampleRate: Int = SAMPLE_RATE): MelodyContourResult {
        val durationSec = samples.size.toDouble() / sampleRate.toDouble()
        if (samples.size < FRAME_SIZE) {
            return MelodyContourResult(
                detectedFrequenciesHz = emptyList(),
                noteNames = emptyList(),
                contourSummary = "",
                dominantNote = "",
                durationSeconds = durationSec,
                message = "Recording too short. Hum steadily for 5–6 seconds closer to the mic.",
            )
        }

        val floatFrame = DoubleArray(FRAME_SIZE)
        val freqs = mutableListOf<Double>()
        val midiNotes = mutableListOf<Int>()

        var offset = 0
        while (offset + FRAME_SIZE <= samples.size) {
            for (i in 0 until FRAME_SIZE) {
                floatFrame[i] = samples[offset + i].toDouble() / 32768.0
            }
            val hz = estimatePitchHz(floatFrame, sampleRate)
            if (hz != null && hz in MIN_FREQ_HZ..MAX_FREQ_HZ) {
                freqs.add(hz)
                midiNotes.add(frequencyToMidi(hz))
            }
            offset += HOP_SIZE
        }

        if (freqs.isEmpty()) {
            return MelodyContourResult(
                detectedFrequenciesHz = emptyList(),
                noteNames = emptyList(),
                contourSummary = "",
                dominantNote = "",
                durationSeconds = durationSec,
                message = "No clear hummed pitch detected. Try humming louder in a quiet room.",
            )
        }

        // Collapse consecutive identical notes into melody steps
        val dedupedNotes = mutableListOf<Int>()
        for (m in midiNotes) {
            if (dedupedNotes.isEmpty() || dedupedNotes.last() != m) {
                dedupedNotes.add(m)
            }
        }
        val names = dedupedNotes.map { midiToNoteName(it) }
        val dominantMidi = midiNotes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: midiNotes.first()
        val dominantNote = midiToNoteName(dominantMidi)

        val intervals = buildString {
            for (i in 1 until minOf(dedupedNotes.size, 14)) {
                val diff = dedupedNotes[i] - dedupedNotes[i - 1]
                when {
                    diff > 0 -> append("↑$diff ")
                    diff < 0 -> append("↓${abs(diff)} ")
                    else -> append("→0 ")
                }
            }
        }.trim()

        return MelodyContourResult(
            detectedFrequenciesHz = freqs.take(64),
            noteNames = names.take(16),
            contourSummary = intervals.ifBlank { names.take(8).joinToString(" – ") },
            dominantNote = dominantNote,
            durationSeconds = durationSec,
            message = "Captured ${freqs.size} pitched frames (center note $dominantNote). Note: audio-fingerprint APIs like AudD only recognize recorded songs, not hummed melodies — use Search Catalog below to look up lyrics, artist, or rhythm hints.",
        )
    }

    /**
     * Normalized autocorrelation pitch estimator returning fundamental frequency in Hz,
     * or null when the frame is unvoiced/silence.
     */
    fun estimatePitchHz(frame: DoubleArray, sampleRate: Int): Double? {
        var rmsSum = 0.0
        for (v in frame) rmsSum += v * v
        val rms = sqrt(rmsSum / frame.size)
        if (rms < MIN_RMS_THRESHOLD) return null

        val minLag = (sampleRate / MAX_FREQ_HZ).toInt().coerceAtLeast(2)
        val maxLag = (sampleRate / MIN_FREQ_HZ).toInt().coerceAtMost(frame.size / 2)
        if (maxLag <= minLag) return null

        val correlations = DoubleArray(maxLag + 1)
        var bestCorr = 0.0
        val n = frame.size

        for (lag in minLag..maxLag) {
            var num = 0.0
            var denomA = 0.0
            var denomB = 0.0
            var i = 0
            while (i + lag < n) {
                val a = frame[i]
                val b = frame[i + lag]
                num += a * b
                denomA += a * a
                denomB += b * b
                i++
            }
            val denom = sqrt(denomA * denomB)
            val corr = if (denom > 1e-9) num / denom else 0.0
            correlations[lag] = corr
            if (corr > bestCorr) {
                bestCorr = corr
            }
        }

        if (bestCorr < 0.52) return null

        // Pick the earliest strong local peak (>= 88% of max correlation) to avoid subharmonic/octave errors
        val peakThreshold = bestCorr * 0.88
        var bestLag = -1
        for (lag in (minLag + 1) until maxLag) {
            val c = correlations[lag]
            if (c >= peakThreshold && c >= correlations[lag - 1] && c >= correlations[lag + 1]) {
                bestLag = lag
                break
            }
        }
        if (bestLag <= 0) {
            bestLag = (minLag..maxLag).maxByOrNull { correlations[it] } ?: -1
        }
        if (bestLag <= 0) return null
        return sampleRate.toDouble() / bestLag.toDouble()
    }

    fun frequencyToMidi(hz: Double): Int {
        return (69.0 + 12.0 * (ln(hz / 440.0) / ln(2.0))).roundToInt()
    }

    fun midiToNoteName(midi: Int): String {
        val noteIndex = ((midi % 12) + 12) % 12
        val octave = (midi / 12) - 1
        return "${NOTE_NAMES[noteIndex]}$octave"
    }
}
