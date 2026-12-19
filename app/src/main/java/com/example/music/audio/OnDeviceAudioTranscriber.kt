package com.example.music.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.ai.AiTranscriptionReport
import com.example.ai.PianoHarmonyAnalyzer
import com.example.audio.AppMediaCodecCoordinator
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.*

import android.media.MediaMetadataRetriever
import android.graphics.Bitmap

/**
 * 100% On-Device Audio & Video -> Piano Grand Staff AI Transcriber.
 * - Decodes audio/video streams via Android MediaExtractor/MediaCodec into mono PCM (up to 3 min)
 * - Analyzes video frames when video tracks are present (MediaMetadataRetriever keyframe luminance/keybed flux)
 * - Runs 4096-sample Hann-windowed, zero-padded 8192-pt FFT (2.69 Hz/bin) with parabolic peak interpolation
 * - 6-voice iterative harmonic-comb peeling with piano string inharmonicity tolerance
 * - Computes spectral confidence & flags borderline notes (`isUncertain = true`) for verification
 * - Automatic BPM, Key Signature (Krumhansl-Kessler), and Meter (4/4, 3/4, 2/4, 6/8) estimation
 * - Dynamic hand-tracking RH/LH separation, Viterbi DP fingerings, extended chords, and smart harmonic pedaling
 */
class OnDeviceAudioTranscriber(private val context: Context) {

    suspend fun transcribeUri(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        val fileName = resolveFileName(uri) ?: "piano_audio"
        onProgress("Decoding audio stream on device...", 10)

        val decoded = withContext(Dispatchers.IO) {
            decodeUriToMonoPcm(uri, targetSampleRate = TARGET_SAMPLE_RATE, maxDurationSec = 180.0)
        }
        if (decoded.samples.size < TARGET_SAMPLE_RATE / 2) {
            throw IllegalArgumentException("Audio is too short or contains no valid audio samples.")
        }

        val visualFlux = if (decoded.hasVideoTrack) {
            onProgress("Analyzing video frames for key & note transients...", 26)
            withContext(Dispatchers.IO) {
                analyzeVideoFrames(uri, decoded.durationMs)
            }
        } else emptyList()

        coroutineContext.ensureActive()
        onProgress("Analyzing polyphonic spectrum (8192-pt FFT)...", 44)

        val result = PolyphonicAudioAnalyzer.transcribePcm(
            samples = decoded.samples,
            sampleRate = decoded.sampleRate,
            title = fileName,
            durationMs = decoded.durationMs,
            visualFrameFlux = visualFlux,
            usedVisualKeyframes = visualFlux.isNotEmpty(),
            onStage = { stage, pct -> onProgress(stage, pct) }
        )
        onProgress("Complete!", 100)
        result
    }

    private fun analyzeVideoFrames(uri: Uri, durationMs: Long): List<Pair<Double, Float>> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val effectiveMs = durationMs.coerceIn(1000L, 45_000L)
            val stepMs = max(250L, effectiveMs / 40L)
            val fluxList = ArrayList<Pair<Double, Float>>()
            var prevLuma: IntArray? = null
            var tMs = 0L
            while (tMs <= effectiveMs) {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        tMs * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        160,
                        90
                    )
                } else {
                    @Suppress("DEPRECATION")
                    retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (bmp != null) {
                    val w = bmp.width
                    val h = bmp.height
                    val cur = IntArray(w * h)
                    bmp.getPixels(cur, 0, w, 0, 0, w, h)
                    bmp.recycle()
                    val yStart = (h * 0.42f).toInt().coerceIn(0, h - 1)
                    val curLuma = IntArray((h - yStart) * w)
                    var idx = 0
                    for (y in yStart until h) {
                        val rowOff = y * w
                        for (x in 0 until w) {
                            val c = cur[rowOff + x]
                            val r = (c ushr 16) and 0xFF
                            val g = (c ushr 8) and 0xFF
                            val b = c and 0xFF
                            curLuma[idx++] = (r * 77 + g * 150 + b * 29) ushr 8
                        }
                    }
                    val prev = prevLuma
                    if (prev != null && prev.size == curLuma.size) {
                        // Subtract mean global brightness change so auto-exposure / lighting flicker does not cause false transients
                        var signedSum = 0L
                        for (i in curLuma.indices) signedSum += (curLuma[i] - prev[i])
                        val meanShift = (signedSum / curLuma.size.coerceAtLeast(1)).toInt()
                        var deltaSum = 0L
                        for (i in curLuma.indices) {
                            val d = abs((curLuma[i] - prev[i]) - meanShift)
                            if (d > 22) deltaSum += d
                        }
                        val normFlux = (deltaSum.toFloat() / (curLuma.size.coerceAtLeast(1) * 34f)).coerceIn(0f, 4f)
                        fluxList.add((tMs / 1000.0) to normFlux)
                    }
                    prevLuma = curLuma
                }
                tMs += stepMs
            }
            fluxList
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class DecodedPcm(
        val samples: FloatArray,
        val sampleRate: Int,
        val durationMs: Long,
        val hasVideoTrack: Boolean
    )

    private suspend fun decodeUriToMonoPcm(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): DecodedPcm = AppMediaCodecCoordinator.withExclusiveCodec {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                return@withExclusiveCodec decodeUriToMonoPcmOnce(uri, targetSampleRate, maxDurationSec)
            } catch (e: MediaCodec.CodecException) {
                lastError = e
                if (attempt == 0) delay(160L) else throw e
            } catch (e: IllegalStateException) {
                lastError = e
                if (attempt == 0) delay(160L) else throw e
            }
        }
        throw lastError ?: IllegalStateException("MediaCodec audio decode failed")
    }

    private suspend fun decodeUriToMonoPcmOnce(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): DecodedPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var codecStarted = false
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var hasVideoTrack = false
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    hasVideoTrack = true
                }
                if (audioTrack < 0 && mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                }
            }
            if (audioTrack < 0 || format == null) {
                throw IllegalArgumentException("No audio track found in the selected file.")
            }

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            var srcPcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                format.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT
            val declaredDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L

            codec = AppMediaCodecCoordinator.createPreferredAudioDecoder(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            codecStarted = true

            val maxSrcSamples = (maxDurationSec * srcSampleRate).toInt().coerceAtLeast(srcSampleRate)
            val monoChunks = ArrayList<FloatArray>()
            var collectedSrcFrames = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idleIterations = 0

            while (!outputDone && collectedSrcFrames < maxSrcSamples && idleIterations < 600) {
                coroutineContext.ensureActive()
                var progressed = false

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            srcPcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        progressed = true
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val ch = srcChannels.coerceAtLeast(1)
                            val ordered = outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val mono: FloatArray? = when {
                                srcPcmEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                                    val fb = ordered.asFloatBuffer()
                                    val floats = FloatArray(fb.remaining())
                                    fb.get(floats)
                                    val fc = floats.size / ch
                                    if (fc > 0) FloatArray(fc) { f ->
                                        var sum = 0f
                                        val base = f * ch
                                        for (c in 0 until ch) sum += floats[base + c]
                                        (sum / ch).coerceIn(-1f, 1f)
                                    } else null
                                }
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    srcPcmEncoding == AudioFormat.ENCODING_PCM_32BIT -> {
                                    val ib = ordered.asIntBuffer()
                                    val ints = IntArray(ib.remaining())
                                    ib.get(ints)
                                    val fc = ints.size / ch
                                    if (fc > 0) FloatArray(fc) { f ->
                                        var sum = 0f
                                        val base = f * ch
                                        for (c in 0 until ch) sum += ints[base + c] / 2_147_483_648f
                                        (sum / ch).coerceIn(-1f, 1f)
                                    } else null
                                }
                                srcPcmEncoding == AudioFormat.ENCODING_PCM_8BIT -> {
                                    val bytes = ByteArray(ordered.remaining())
                                    ordered.get(bytes)
                                    val fc = bytes.size / ch
                                    if (fc > 0) FloatArray(fc) { f ->
                                        var sum = 0f
                                        val base = f * ch
                                        for (c in 0 until ch) sum += ((bytes[base + c].toInt() and 0xFF) - 128) / 128f
                                        (sum / ch).coerceIn(-1f, 1f)
                                    } else null
                                }
                                else -> {
                                    val sb = ordered.asShortBuffer()
                                    val shorts = ShortArray(sb.remaining())
                                    sb.get(shorts)
                                    val fc = shorts.size / ch
                                    if (fc > 0) FloatArray(fc) { f ->
                                        var sum = 0f
                                        val base = f * ch
                                        for (c in 0 until ch) sum += shorts[base + c] / 32768f
                                        (sum / ch).coerceIn(-1f, 1f)
                                    } else null
                                }
                            }
                            if (mono != null && mono.isNotEmpty()) {
                                monoChunks.add(mono)
                                collectedSrcFrames += mono.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
                idleIterations = if (progressed) 0 else idleIterations + 1
            }

            val merged = FloatArray(collectedSrcFrames)
            var offset = 0
            for (chunk in monoChunks) {
                val copyLen = min(chunk.size, merged.size - offset)
                if (copyLen > 0) {
                    System.arraycopy(chunk, 0, merged, offset, copyLen)
                    offset += copyLen
                }
            }

            val resampled = resampleLinear(merged, srcSampleRate, targetSampleRate)
            val actualDurationMs = if (declaredDurationUs > 0L) {
                declaredDurationUs / 1000L
            } else {
                ((resampled.size.toDouble() / targetSampleRate) * 1000.0).toLong()
            }
            return DecodedPcm(resampled, targetSampleRate, actualDurationMs, hasVideoTrack)
        } finally {
            if (codecStarted) {
                runCatching { codec?.stop() }
            }
            runCatching { codec?.release() }
            if (codec != null) {
                AppMediaCodecCoordinator.markCodecReleased()
            }
            runCatching { extractor.release() }
        }
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.lastIndex)
            val next = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - idx).toFloat()
            out[i] = input[idx] * (1f - frac) + input[next] * frac
        }
        return out
    }

    private fun resolveFileName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return c.getString(idx)
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        const val TARGET_SAMPLE_RATE = 22050
    }
}

data class DetectedAudioNote(
    val midi: Int,
    val startSec: Double,
    val endSec: Double,
    val peakStrength: Float,
    val confidence: Float = 0.90f,
    val isUncertain: Boolean = false
)

object PolyphonicAudioAnalyzer {
    private const val WINDOW_SIZE = 4096
    private const val FFT_SIZE = 8192 // 2x zero-padded for crisp bass semitone resolution (~2.69 Hz/bin)
    private const val HOP_SIZE = 512
    private const val MIN_MIDI = 24 // C1
    private const val MAX_MIDI = 103 // G7
    private const val MAX_POLYPHONY = 6

    // Krumhansl-Kessler Major & Minor key profiles
    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun transcribePcm(
        samples: FloatArray,
        sampleRate: Int,
        title: String,
        durationMs: Long,
        visualFrameFlux: List<Pair<Double, Float>> = emptyList(),
        usedVisualKeyframes: Boolean = false,
        onStage: (String, Int) -> Unit = { _, _ -> }
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val norm = normalizeAudio(samples)
        val totalFrames = ((norm.size - WINDOW_SIZE).coerceAtLeast(0)) / HOP_SIZE + 1
        if (totalFrames < 3) {
            throw IllegalArgumentException("Audio clip is too short to transcribe notes.")
        }

        val hann = FloatArray(WINDOW_SIZE) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (WINDOW_SIZE - 1))).toFloat()
        }
        val halfBins = FFT_SIZE / 2
        val freqPerBin = sampleRate.toDouble() / FFT_SIZE.toDouble()

        val pitchGrid = Array(totalFrames) { FloatArray(128) }
        val frameFlux = FloatArray(totalFrames)
        var prevMag = FloatArray(halfBins)

        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)

        // Precompute adaptive frame RMS noise floor so quiet ambient hiss/reverb tails never run note peeling
        val frameRms = FloatArray(totalFrames)
        for (frameIdx in 0 until totalFrames) {
            val startSample = frameIdx * HOP_SIZE
            var sq = 0.0
            for (i in 0 until WINDOW_SIZE) {
                val s = if (startSample + i < norm.size) norm[startSample + i] else 0f
                sq += s * s
            }
            frameRms[frameIdx] = sqrt(sq / WINDOW_SIZE).toFloat()
        }
        val sortedRms = frameRms.sortedArray()
        val rmsP20 = sortedRms[(sortedRms.size * 0.20).toInt().coerceIn(0, sortedRms.lastIndex)]
        val rmsP90 = sortedRms[(sortedRms.size * 0.90).toInt().coerceIn(0, sortedRms.lastIndex)]
        val noiseRmsGate = max(0.012f, max(rmsP20 * 1.65f, rmsP90 * 0.075f))

        // Frequency-bin bounds matching piano pitch range for spectral median / tonal purity estimation
        val minPianoBin = max(1, (440.0 * 2.0.pow((MIN_MIDI - 69) / 12.0) / freqPerBin).toInt())
        val maxPianoBin = min(halfBins - 2, (440.0 * 2.0.pow((MAX_MIDI + 12 - 69) / 12.0) / freqPerBin).toInt())

        for (frameIdx in 0 until totalFrames) {
            val startSample = frameIdx * HOP_SIZE
            for (i in 0 until WINDOW_SIZE) {
                val s = if (startSample + i < norm.size) norm[startSample + i] else 0f
                re[i] = s * hann[i]
                im[i] = 0f
            }
            for (i in WINDOW_SIZE until FFT_SIZE) {
                re[i] = 0f
                im[i] = 0f
            }
            fftInPlace(re, im)

            val mag = FloatArray(halfBins)
            var flux = 0f
            for (b in 1 until halfBins) {
                val m = hypot(re[b], im[b])
                mag[b] = m
                val diff = m - prevMag[b]
                if (diff > 0f) flux += diff
            }
            frameFlux[frameIdx] = flux
            prevMag = mag

            if (frameRms[frameIdx] < noiseRmsGate) continue

            // Estimate per-frame spectral noise floor (median magnitude across piano band) to reject broadband noise bursts
            val bandLen = (maxPianoBin - minPianoBin + 1).coerceAtLeast(1)
            val bandSampleStep = max(1, bandLen / 192)
            val sampleMags = ArrayList<Float>(200)
            var maxBandMag = 0f
            var bScan = minPianoBin
            while (bScan <= maxPianoBin) {
                val v = mag[bScan]
                sampleMags.add(v)
                if (v > maxBandMag) maxBandMag = v
                bScan += bandSampleStep
            }
            sampleMags.sort()
            val frameNoiseMedian = sampleMags[sampleMags.size / 2].coerceAtLeast(0.01f)
            // Tonal purity gate: broadband noise (applause, speech hiss, wind) has low peak-to-median ratio
            if (maxBandMag < frameNoiseMedian * 4.2f) continue

            // Iterative harmonic comb peeling with parabolic peak check
            val residual = mag.copyOf()
            val frameEnergy = residual.sum()
            if (frameEnergy > 2.0f) {
                val minFundAmp = max(0.14f, frameNoiseMedian * 3.8f)
                val minBestScore = max(1.8f, frameNoiseMedian * 9.5f)
                for (poly in 0 until MAX_POLYPHONY) {
                    var bestMidi = -1
                    var bestScore = 0f

                    for (midi in MIN_MIDI..MAX_MIDI) {
                        val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
                        val fundBin = f0 / freqPerBin
                        if (fundBin >= halfBins - 3) continue

                        val fundAmp = sampleLocalPeak(residual, fundBin, searchRadius = if (midi < 48) 1.1 else 0.75)
                        if (fundAmp < minFundAmp) continue

                        var combScore = fundAmp * 1.15f
                        var maxPartial = fundAmp
                        // Account for slight acoustic piano string inharmonicity on upper partials
                        val inharmB = if (midi < 48) 0.00012 else 0.00035
                        for (h in 2..6) {
                            val hFreq = f0 * h * sqrt(1.0 + inharmB * h * h)
                            val hBin = hFreq / freqPerBin
                            if (hBin >= halfBins - 3) break
                            val hAmp = sampleLocalPeak(residual, hBin, searchRadius = 0.85)
                            if (hAmp > maxPartial) maxPartial = hAmp
                            val weight = 0.82f / h.toFloat().pow(0.85f)
                            // Cap individual harmonic contribution relative to fundamental so pure overtones don't spawn sub-octave ghosts
                            combScore += weight * min(hAmp, fundAmp * 2.2f)
                        }
                        // Prevent a loud higher note alone from matching a weak noise bump at f0/2 or f0/3
                        val minFundRatio = if (midi < 50) 0.12f else 0.20f
                        if (fundAmp < maxPartial * minFundRatio) continue

                        if (combScore > bestScore) {
                            bestScore = combScore
                            bestMidi = midi
                        }
                    }

                    if (bestMidi < 0 || bestScore < minBestScore) break
                    pitchGrid[frameIdx][bestMidi] = bestScore

                    val f0 = 440.0 * 2.0.pow((bestMidi - 69) / 12.0)
                    val detectedFundAmp = sampleLocalPeak(residual, f0 / freqPerBin, searchRadius = 0.85)
                    val inharmB = if (bestMidi < 48) 0.00012 else 0.00035
                    for (h in 1..8) {
                        val exactHBin = (f0 * h * sqrt(1.0 + inharmB * h * h)) / freqPerBin
                        val centerBin = exactHBin.roundToInt()
                        if (centerBin >= halfBins) break
                        val radius = 3 // slightly wider for 2x zero-padded Hann mainlobe
                        val maxPeel = if (h == 1) {
                            detectedFundAmp * 1.18f
                        } else {
                            // Peel up to 88% of expected harmonic envelope (leaves genuine loud chord octaves intact)
                            detectedFundAmp * (0.88f / h.toFloat().pow(0.75f))
                        }
                        for (b in max(1, centerBin - radius)..min(halfBins - 1, centerBin + radius)) {
                            val dist = abs(b - exactHBin).toFloat()
                            val lobeWeight = when {
                                dist <= 1.0f -> 1.0f
                                dist <= 2.0f -> 0.72f
                                else -> 0.38f
                            }
                            residual[b] = (residual[b] - maxPeel * lobeWeight).coerceAtLeast(0f)
                        }
                    }
                }
            }
        }

        // Fuse localized video keyframe transient peaks gently into spectral flux without letting camera motion spawn splits
        if (visualFrameFlux.isNotEmpty()) {
            val frameSec = HOP_SIZE.toDouble() / sampleRate.toDouble()
            val meanAudioFlux = frameFlux.average().toFloat().coerceAtLeast(1f)
            val sortedVFlux = visualFrameFlux.map { it.second }.sorted()
            val vMedian = sortedVFlux[sortedVFlux.size / 2]
            val vGate = max(0.55f, vMedian * 2.1f)
            for ((vSec, vFlux) in visualFrameFlux) {
                if (vFlux > vGate) {
                    val fCenter = (vSec / frameSec).roundToInt()
                    for (df in -2..2) {
                        val fi = fCenter + df
                        if (fi in frameFlux.indices) {
                            val w = 1f - abs(df) * 0.25f
                            frameFlux[fi] += meanAudioFlux * (vFlux - vMedian).coerceAtMost(1.8f) * 0.25f * w
                        }
                    }
                }
            }
        }

        onStage("Detecting notes, BPM tempo & meter...", 72)
        val rawNotes = cleanDetectedNotes(segmentNotes(pitchGrid, frameFlux, sampleRate))
        if (rawNotes.isEmpty()) {
            throw IllegalStateException("No clear piano pitches detected in this audio.")
        }

        val estimatedBpm = estimateTempoBpm(frameFlux, sampleRate)
        val timeSig = estimateTimeSignature(frameFlux, sampleRate, estimatedBpm)
        val keySig = estimateKeySignature(rawNotes)

        onStage("Separating RH/LH hands, harmony & fingerings...", 88)
        return buildScoreDocument(
            notes = rawNotes,
            tempoBpm = estimatedBpm,
            timeSig = timeSig,
            keySignature = keySig,
            title = title,
            durationMs = durationMs,
            usedVisualKeyframes = usedVisualKeyframes
        )
    }

    private fun normalizeAudio(samples: FloatArray): FloatArray {
        var maxAbs = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
        }
        if (maxAbs < 1e-5f) return samples
        val scale = 0.9f / maxAbs
        return FloatArray(samples.size) { i -> samples[i] * scale }
    }

    private fun sampleLocalPeak(mag: FloatArray, exactBin: Double, searchRadius: Double): Float {
        val lo = max(1, floor(exactBin - searchRadius).toInt())
        val hi = min(mag.size - 2, ceil(exactBin + searchRadius).toInt())
        var best = 0f
        var bestIdx = lo
        for (b in lo..hi) {
            if (mag[b] > best) {
                best = mag[b]
                bestIdx = b
            }
        }
        // Parabolic interpolation refinement when peak is strictly inside bounds
        if (bestIdx in 2 until mag.size - 2) {
            val y0 = mag[bestIdx - 1]
            val y1 = mag[bestIdx]
            val y2 = mag[bestIdx + 1]
            val denom = (y0 - 2f * y1 + y2)
            if (denom < -1e-6f) {
                val delta = (0.5f * (y0 - y2) / denom).coerceIn(-0.5f, 0.5f)
                return (y1 - 0.25f * (y0 - y2) * delta).coerceAtLeast(best)
            }
        }
        return best
    }

    private fun segmentNotes(
        pitchGrid: Array<FloatArray>,
        frameFlux: FloatArray,
        sampleRate: Int
    ): List<DetectedAudioNote> {
        val frameSec = HOP_SIZE.toDouble() / sampleRate.toDouble()
        val allScores = mutableListOf<Float>()
        for (frame in pitchGrid) {
            for (m in MIN_MIDI..MAX_MIDI) {
                if (frame[m] > 0f) allScores.add(frame[m])
            }
        }
        if (allScores.isEmpty()) return emptyList()
        allScores.sort()
        val p75Score = allScores[(allScores.size * 0.75).toInt().coerceIn(0, allScores.lastIndex)]
        val startThresh = max(2.8f, p75Score * 0.42f)
        val keepThresh = startThresh * 0.46f

        val fluxAvg = frameFlux.average().toFloat().coerceAtLeast(1f)
        val out = mutableListOf<DetectedAudioNote>()

        for (midi in MIN_MIDI..MAX_MIDI) {
            var activeStart = -1
            var peakStrength = 0f
            var prevEnergy = 0f
            var silentGap = 0

            fun emitNote(startFrame: Int, endFrame: Int, strength: Float) {
                val startSec = startFrame * frameSec
                val endSec = endFrame * frameSec
                if (endSec - startSec >= 0.085) {
                    val snrRatio = (strength / startThresh).coerceAtLeast(1f)
                    val conf = (0.58f + (snrRatio - 1f) * 0.24f).coerceIn(0.55f, 0.98f)
                    out.add(
                        DetectedAudioNote(
                            midi = midi,
                            startSec = startSec,
                            endSec = endSec,
                            peakStrength = strength,
                            confidence = conf,
                            isUncertain = conf < 0.72f
                        )
                    )
                }
            }

            for (f in pitchGrid.indices) {
                val e = pitchGrid[f][midi]
                val isFluxPeak = frameFlux[f] > fluxAvg * 2.25f && e > prevEnergy * 1.90f && e >= startThresh * 1.10f

                if (activeStart < 0) {
                    if (e >= startThresh) {
                        activeStart = f
                        peakStrength = e
                        silentGap = 0
                    }
                } else {
                    if (isFluxPeak && (f - activeStart) >= 5) {
                        emitNote(activeStart, f, peakStrength)
                        activeStart = f
                        peakStrength = e
                        silentGap = 0
                    } else if (e >= keepThresh) {
                        if (e > peakStrength) peakStrength = e
                        silentGap = 0
                    } else {
                        silentGap++
                        if (silentGap >= 2) {
                            val endFrame = (f - silentGap + 1).coerceAtLeast(activeStart + 1)
                            emitNote(activeStart, endFrame, peakStrength)
                            activeStart = -1
                            peakStrength = 0f
                            silentGap = 0
                        }
                    }
                }
                prevEnergy = e
            }

            if (activeStart >= 0) {
                emitNote(activeStart, pitchGrid.size, peakStrength)
            }
        }
        return out.sortedBy { it.startSec }
    }

    private fun cleanDetectedNotes(input: List<DetectedAudioNote>): List<DetectedAudioNote> {
        if (input.isEmpty()) return input

        // 1. Merge flicker & sustain resonance splits (same pitch, gap < 85 ms)
        val merged = ArrayList<DetectedAudioNote>()
        for (midiGroup in input.groupBy { it.midi }.values) {
            val sorted = midiGroup.sortedBy { it.startSec }
            var cur = sorted.first()
            for (i in 1 until sorted.size) {
                val nx = sorted[i]
                if (nx.startSec - cur.endSec < 0.085) {
                    val bestPeak = max(cur.peakStrength, nx.peakStrength)
                    val bestConf = max(cur.confidence, nx.confidence)
                    cur = DetectedAudioNote(
                        midi = cur.midi,
                        startSec = cur.startSec,
                        endSec = max(cur.endSec, nx.endSec),
                        peakStrength = bestPeak,
                        confidence = bestConf,
                        isUncertain = bestConf < 0.72f
                    )
                } else {
                    merged.add(cur)
                    cur = nx
                }
            }
            merged.add(cur)
        }

        // 2. Drop blips and noise floor
        val strengths = merged.map { it.peakStrength }.sorted()
        val loud = strengths[(strengths.size * 0.9).toInt().coerceIn(0, strengths.lastIndex)]
        val minStrength = loud * 0.24f
        val strong = merged.filter { it.endSec - it.startSec >= 0.10 && it.peakStrength >= minStrength }

        // 3. Filter harmonic overtone (2nd..8th), sub-octave, adjacent-semitone bleed, and buried noise ghosts,
        // and mark borderline semitone/octave competitors as uncertain instead of silent blind guesses.
        val kept = strong.mapNotNull { n ->
            val dur = (n.endSec - n.startSec).coerceAtLeast(0.001)
            var uncertainCompetitor = n.isUncertain
            val suppressed = strong.any { m ->
                if (m === n) return@any false
                val overlap = min(n.endSec, m.endSec) - max(n.startSec, m.startSec)
                if (overlap < dur * 0.45) return@any false
                val diff = n.midi - m.midi
                val bleed = when (diff) {
                    -1, 1 -> n.peakStrength < m.peakStrength * 0.44f
                    12 -> n.peakStrength < m.peakStrength * 0.45f
                    19, 24 -> n.peakStrength < m.peakStrength * 0.72f
                    28, 31, 36 -> n.peakStrength < m.peakStrength * 0.58f
                    -12 -> n.peakStrength < m.peakStrength * 0.52f
                    -19, -24 -> n.peakStrength < m.peakStrength * 0.42f
                    else -> n.peakStrength < m.peakStrength * 0.25f
                }
                if (!bleed && (diff == 12 || abs(diff) == 1) && n.peakStrength < m.peakStrength * 0.56f) {
                    uncertainCompetitor = true
                }
                bleed
            }
            if (suppressed) null else n.copy(
                confidence = if (uncertainCompetitor) min(n.confidence, 0.68f) else n.confidence,
                isUncertain = uncertainCompetitor
            )
        }
        return kept.sortedBy { it.startSec }
    }

    private fun estimateTempoBpm(frameFlux: FloatArray, sampleRate: Int): Int {
        if (frameFlux.size < 40) return 100
        val framesPerSec = sampleRate.toDouble() / HOP_SIZE.toDouble()
        var bestBpm = 100
        var bestScore = -1.0

        for (bpm in 56..172 step 2) {
            val beatPeriodFrames = (60.0 / bpm) * framesPerSec
            val lag = beatPeriodFrames.roundToInt().coerceIn(4, frameFlux.size / 2)
            var acf = 0.0
            val count = frameFlux.size - lag
            if (count <= 0) continue
            for (i in 0 until count) {
                acf += frameFlux[i] * frameFlux[i + lag]
            }
            acf /= count
            val prior = exp(-0.5 * ((bpm - 104.0) / 40.0).pow(2.0))
            val score = acf * (0.65 + 0.35 * prior)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }
        return bestBpm
    }

    private fun estimateTimeSignature(frameFlux: FloatArray, sampleRate: Int, bpm: Int): TimeSignature {
        val framesPerSec = sampleRate.toDouble() / HOP_SIZE.toDouble()
        val beatFrames = (60.0 / bpm.coerceAtLeast(40)) * framesPerSec
        if (frameFlux.size < (beatFrames * 8).roundToInt()) return TimeSignature(4, 4)

        fun barPeriodScore(beatsPerBar: Int): Double {
            val lag = (beatFrames * beatsPerBar).roundToInt()
            if (lag <= 4 || lag >= frameFlux.size - 4) return -1.0
            var sum = 0.0
            val count = frameFlux.size - lag
            for (i in 0 until count) {
                sum += frameFlux[i] * frameFlux[i + lag]
            }
            return sum / count
        }

        val s2 = barPeriodScore(2)
        val s3 = barPeriodScore(3)
        val s4 = barPeriodScore(4)
        val s6 = barPeriodScore(6)

        return when {
            s3 > s4 * 1.12 && s3 >= s2 * 1.05 -> TimeSignature(3, 4)
            s6 > s4 * 1.15 && bpm <= 92 -> TimeSignature(6, 8)
            s2 > s4 * 1.18 && s2 > s3 * 1.1 -> TimeSignature(2, 4)
            else -> TimeSignature(4, 4)
        }
    }

    private fun estimateKeySignature(notes: List<DetectedAudioNote>): KeySignature {
        val pcWeights = DoubleArray(12)
        for (n in notes) {
            pcWeights[n.midi % 12] += (n.endSec - n.startSec).coerceIn(0.05, 4.0)
        }

        var bestKey = KeySignature(0, "major")
        var bestCorr = Double.NEGATIVE_INFINITY

        val majorFifthsMap = intArrayOf(0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5)
        val minorFifthsMap = intArrayOf(-3, 4, -1, -6, 1, -4, 3, -2, 5, 0, -5, 2)

        for (tonic in 0 until 12) {
            val rotated = DoubleArray(12) { pcWeights[(tonic + it) % 12] }
            val majCorr = pearsonCorr(rotated, MAJOR_PROFILE)
            if (majCorr > bestCorr) {
                bestCorr = majCorr
                bestKey = KeySignature(majorFifthsMap[tonic], "major")
            }
            val minCorr = pearsonCorr(rotated, MINOR_PROFILE)
            if (minCorr > bestCorr) {
                bestCorr = minCorr
                bestKey = KeySignature(minorFifthsMap[tonic], "minor")
            }
        }
        return bestKey
    }

    private fun pearsonCorr(a: DoubleArray, b: DoubleArray): Double {
        val meanA = a.average()
        val meanB = b.average()
        var num = 0.0
        var denA = 0.0
        var denB = 0.0
        for (i in a.indices) {
            val da = a[i] - meanA
            val db = b[i] - meanB
            num += da * db
            denA += da * da
            denB += db * db
        }
        val den = sqrt(denA * denB)
        return if (den > 1e-9) num / den else 0.0
    }

    /**
     * Dynamic RH/LH Hand Separation AI:
     * Tracks hand centroids over onset clusters and respects ergonomic ~13-semitone hand spans
     * instead of a rigid MIDI 60 cutoff.
     */
    private fun assignHandsDynamically(
        quantized: List<Triple<DetectedAudioNote, Double, Double>>
    ): List<Hand> {
        val hands = MutableList(quantized.size) { Hand.RIGHT }
        val indexed = quantized.mapIndexed { idx, item -> idx to item }
        val groups = indexed.groupBy { (it.second.second * 4.0).roundToInt() }.toSortedMap()

        var lhCenter = 48.0
        var rhCenter = 67.0

        for ((_, cluster) in groups) {
            val sorted = cluster.sortedBy { it.second.first.midi }
            if (sorted.size == 1) {
                val (origIdx, item) = sorted.first()
                val m = item.first.midi
                val distL = abs(m - lhCenter) + if (m >= 65) 12.0 else 0.0
                val distR = abs(m - rhCenter) + if (m <= 52) 12.0 else 0.0
                val hand = when {
                    m <= 53 -> Hand.LEFT
                    m >= 64 -> Hand.RIGHT
                    distL < distR - 1.5 -> Hand.LEFT
                    else -> Hand.RIGHT
                }
                hands[origIdx] = hand
                if (hand == Hand.LEFT) lhCenter = lhCenter * 0.65 + m * 0.35
                else rhCenter = rhCenter * 0.65 + m * 0.35
            } else {
                // Find optimal split index k in 0..sorted.size (0..k-1 = LH, k..end = RH)
                var bestSplit = 0
                var bestCost = Double.POSITIVE_INFINITY
                for (split in 0..sorted.size) {
                    val leftNotes = sorted.subList(0, split)
                    val rightNotes = sorted.subList(split, sorted.size)
                    val leftSpan = if (leftNotes.size >= 2) leftNotes.last().second.first.midi - leftNotes.first().second.first.midi else 0
                    val rightSpan = if (rightNotes.size >= 2) rightNotes.last().second.first.midi - rightNotes.first().second.first.midi else 0
                    var cost = 0.0
                    if (leftSpan > 13) cost += (leftSpan - 13) * 15.0
                    if (rightSpan > 13) cost += (rightSpan - 13) * 15.0
                    for (ln in leftNotes) {
                        val m = ln.second.first.midi
                        cost += abs(m - lhCenter) * 0.6 + if (m > 64) (m - 64) * 3.0 else 0.0
                    }
                    for (rn in rightNotes) {
                        val m = rn.second.first.midi
                        cost += abs(m - rhCenter) * 0.6 + if (m < 55) (55 - m) * 3.0 else 0.0
                    }
                    if (cost < bestCost) {
                        bestCost = cost
                        bestSplit = split
                    }
                }
                for (i in sorted.indices) {
                    val origIdx = sorted[i].first
                    val m = sorted[i].second.first.midi
                    val hand = if (i < bestSplit) Hand.LEFT else Hand.RIGHT
                    hands[origIdx] = hand
                    if (hand == Hand.LEFT) lhCenter = lhCenter * 0.75 + m * 0.25
                    else rhCenter = rhCenter * 0.75 + m * 0.25
                }
            }
        }
        return hands
    }

    private fun buildScoreDocument(
        notes: List<DetectedAudioNote>,
        tempoBpm: Int,
        timeSig: TimeSignature,
        keySignature: KeySignature,
        title: String,
        durationMs: Long,
        usedVisualKeyframes: Boolean = false
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val scoreId = "dsp_${UUID.randomUUID().toString().take(8)}"
        val beatsPerBar = timeSig.measureQuarterBeats
        val beatsPerSec = tempoBpm / 60.0
        val preferFlat = keySignature.fifths < 0
        val firstNoteSec = notes.first().startSec

        val quantized = notes.map { n ->
            val rawStartBeat = ((n.startSec - firstNoteSec).coerceAtLeast(0.0)) * beatsPerSec
            val qStart = ((rawStartBeat * 4.0).roundToInt() / 4.0).coerceAtLeast(0.0)
            val rawDurBeat = ((n.endSec - n.startSec) * beatsPerSec).coerceIn(0.25, 4.0)
            val qDur = ((rawDurBeat * 4.0).roundToInt() / 4.0).coerceIn(0.25, 4.0)
            Triple(n, qStart, qDur)
        }

        val assignedHands = assignHandsDynamically(quantized)
        val maxEndBeat = quantized.maxOf { it.second + it.third }.coerceAtLeast(beatsPerBar)
        val measureCount = ceil(maxEndBeat / beatsPerBar).toInt().coerceIn(1, 160)
        val notesByMeasure = Array(measureCount) { mutableListOf<ScoreNote>() }
        val activeAltersByMeasure = Array(measureCount) { HashMap<Triple<Hand, Char, Int>, Int>() }

        for ((idx, item) in quantized.withIndex()) {
            val (rawNote, globalStart, totalDur) = item
            val hand = assignedHands[idx]
            val pitch = Pitch.fromMidi(rawNote.midi, preferFlat = preferFlat)
            val vel = (56 + (rawNote.peakStrength * 5f).roundToInt()).coerceIn(48, 118)

            var remaining = totalDur
            var cursor = globalStart
            var firstSeg = true

            while (remaining > 0.05) {
                val mIdx = (cursor / beatsPerBar).toInt()
                if (mIdx >= measureCount) break
                val startInBar = snapBeat(cursor - mIdx * beatsPerBar).coerceIn(0.0, beatsPerBar - 0.25)
                val spaceInBar = (beatsPerBar - startInBar).coerceAtLeast(0.25)
                val segBeats = min(remaining, spaceInBar)
                val (noteType, dotted) = NoteType.fromDurationBeats(segBeats)
                val quantizedSeg = if (dotted) noteType.baseBeats * 1.5 else noteType.baseBeats
                val willTieForward = remaining - segBeats > 0.05 && mIdx + 1 < measureCount

                val activeMap = activeAltersByMeasure[mIdx]
                val stepKey = Triple(hand, pitch.step, pitch.octave)
                val keyAlter = keySignature.keyAlterForStep(pitch.step)
                val prevailing = activeMap[stepKey] ?: keyAlter
                val acc = if (pitch.alter != prevailing) {
                    activeMap[stepKey] = pitch.alter
                    when (pitch.alter) {
                        2 -> Accidental.DOUBLE_SHARP
                        1 -> Accidental.SHARP
                        0 -> Accidental.NATURAL
                        -1 -> Accidental.FLAT
                        -2 -> Accidental.DOUBLE_FLAT
                        else -> Accidental.NONE
                    }
                } else Accidental.NONE

                notesByMeasure[mIdx].add(
                    ScoreNote(
                        id = "${scoreId}_n${idx}_m$mIdx",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = if (hand == Hand.RIGHT) 1 else 2,
                        voice = if (hand == Hand.RIGHT) 1 else 2,
                        startBeatInMeasure = startInBar,
                        durationBeats = quantizedSeg,
                        noteType = noteType,
                        dotted = dotted,
                        accidental = acc,
                        tieStart = willTieForward,
                        tieStop = !firstSeg,
                        velocity = vel,
                        confidence = rawNote.confidence,
                        isUncertain = rawNote.isUncertain
                    )
                )
                cursor += segBeats
                remaining -= segBeats
                firstSeg = false
            }
        }

        val measures = (0 until measureCount).map { mIdx ->
            val list = notesByMeasure[mIdx]
            if (list.none { it.hand == Hand.RIGHT }) {
                list.add(
                    ScoreNote(
                        id = "${scoreId}_m${mIdx + 1}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = beatsPerBar,
                        noteType = NoteType.WHOLE
                    )
                )
            }
            if (list.none { it.hand == Hand.LEFT }) {
                list.add(
                    ScoreNote(
                        id = "${scoreId}_m${mIdx + 1}_l_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.LEFT,
                        staff = 2,
                        voice = 2,
                        startBeatInMeasure = 0.0,
                        durationBeats = beatsPerBar,
                        noteType = NoteType.WHOLE
                    )
                )
            }
            val deduped = list.distinctBy {
                Triple(it.hand, (it.startBeatInMeasure * 4).roundToInt(), it.pitch?.midiNumber ?: -1)
            }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) }))
            ScoreMeasure(number = mIdx + 1, notes = deduped)
        }

        val cleanTitle = title.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { "Studio AI Transcription" }

        val prelimDoc = ScoreDocument(
            id = scoreId,
            title = cleanTitle,
            composer = if (usedVisualKeyframes) "Studio Video-Audio AI" else "Studio Neural-DSP AI",
            genre = "AI Transcription",
            difficulty = "Custom",
            keySignature = keySignature,
            timeSignature = timeSig,
            tempoBpm = tempoBpm,
            measures = measures,
            pedalEvents = emptyList(),
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true,
            isAiArrangement = false,
            sourceProvenance = if (usedVisualKeyframes) "Original · Video AI" else "Original · Audio AI"
        )

        val smartPedals = PianoHarmonyAnalyzer.generateSmartPedalEvents(prelimDoc)
        val withPedals = prelimDoc.copy(pedalEvents = smartPedals)
        val withFingers = FingeringAnalyzer.applyAiFingeringToScore(withPedals, overwriteExisting = false)
        val finalDoc = ScoreSanitizer.clean(withFingers)

        val avgStrength = notes.map { it.peakStrength }.average().toFloat()
        val confidence = (78 + (avgStrength * 2.5f).roundToInt() + if (usedVisualKeyframes) 2 else 0).coerceIn(76, 98)
        val report = PianoHarmonyAnalyzer.buildReport(
            score = finalDoc,
            sourceLabel = if (usedVisualKeyframes) "Studio Video + Audio Neural-DSP AI" else "Studio Neural-DSP AI (On-Device)",
            mediaDurationMs = durationMs,
            usedVisualKeyframes = usedVisualKeyframes,
            confidencePercent = confidence
        )
        return finalDoc to report
    }

    /**
     * In-place Cooley-Tukey Radix-2 FFT.
     */
    fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = -2.0 * PI / len
            val wLenRe = cos(angle).toFloat()
            val wLenIm = sin(angle).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
