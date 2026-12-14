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
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.*

/**
 * 100% On-Device Audio & Video -> Piano Grand Staff Transcriber.
 * Decodes the audio track with Android MediaExtractor/MediaCodec into mono PCM,
 * runs Hann-windowed 4096-pt FFT + iterative harmonic-comb peeling + onset tracking,
 * estimates BPM and KeySignature via Krumhansl-Kessler profiles, and builds a playable ScoreDocument.
 */
class OnDeviceAudioTranscriber(private val context: Context) {

    suspend fun transcribeUri(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        val fileName = resolveFileName(uri) ?: "piano_audio"
        onProgress("Đang giải mã luồng âm thanh trên máy...", 15)

        val decoded = withContext(Dispatchers.IO) {
            decodeUriToMonoPcm(uri, targetSampleRate = TARGET_SAMPLE_RATE, maxDurationSec = 60.0)
        }
        if (decoded.samples.size < TARGET_SAMPLE_RATE / 2) {
            throw IllegalArgumentException("Âm thanh quá ngắn hoặc không chứa dữ liệu âm thanh hợp lệ.")
        }

        coroutineContext.ensureActive()
        onProgress("Đang phân tích phổ tần số & cao độ đa âm (FFT)...", 45)

        val result = PolyphonicAudioAnalyzer.transcribePcm(
            samples = decoded.samples,
            sampleRate = decoded.sampleRate,
            title = fileName,
            durationMs = decoded.durationMs,
            onStage = { stage, pct -> onProgress(stage, pct) }
        )
        onProgress("Hoàn tất!", 100)
        result
    }

    private data class DecodedPcm(
        val samples: FloatArray,
        val sampleRate: Int,
        val durationMs: Long
    )

    private fun decodeUriToMonoPcm(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): DecodedPcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                    break
                }
            }
            if (audioTrack < 0 || format == null) {
                throw IllegalArgumentException("Không tìm thấy track âm thanh trong tệp này.")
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

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val maxSrcSamples = (maxDurationSec * srcSampleRate).toInt().coerceAtLeast(srcSampleRate)
            val monoChunks = ArrayList<FloatArray>()
            var collectedSrcFrames = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone && collectedSrcFrames < maxSrcSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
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

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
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
            return DecodedPcm(resampled, targetSampleRate, actualDurationMs)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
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
    val peakStrength: Float
)

object PolyphonicAudioAnalyzer {
    private const val FFT_SIZE = 4096
    private const val HOP_SIZE = 512
    private const val MIN_MIDI = 28 // E1
    private const val MAX_MIDI = 103 // G7
    private const val MAX_POLYPHONY = 4

    // Krumhansl-Kessler Major & Minor key profiles
    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun transcribePcm(
        samples: FloatArray,
        sampleRate: Int,
        title: String,
        durationMs: Long,
        onStage: (String, Int) -> Unit = { _, _ -> }
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val norm = normalizeAudio(samples)
        val totalFrames = ((norm.size - FFT_SIZE).coerceAtLeast(0)) / HOP_SIZE + 1
        if (totalFrames < 3) {
            throw IllegalArgumentException("Đoạn âm thanh quá ngắn để tách nốt nhạc.")
        }

        val hann = FloatArray(FFT_SIZE) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
        }
        val halfBins = FFT_SIZE / 2
        val freqPerBin = sampleRate.toDouble() / FFT_SIZE.toDouble()

        val pitchGrid = Array(totalFrames) { FloatArray(128) }
        val frameFlux = FloatArray(totalFrames)
        var prevMag = FloatArray(halfBins)

        val re = FloatArray(FFT_SIZE)
        val im = FloatArray(FFT_SIZE)

        for (frameIdx in 0 until totalFrames) {
            val startSample = frameIdx * HOP_SIZE
            for (i in 0 until FFT_SIZE) {
                val s = if (startSample + i < norm.size) norm[startSample + i] else 0f
                re[i] = s * hann[i]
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

            // Iterative harmonic comb peeling to detect polyphonic fundamentals without octave ghosts
            val residual = mag.copyOf()
            val frameEnergy = residual.sum()
            if (frameEnergy > 1.5f) {
                for (poly in 0 until MAX_POLYPHONY) {
                    var bestMidi = -1
                    var bestScore = 0f

                    for (midi in MIN_MIDI..MAX_MIDI) {
                        val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
                        val fundBin = f0 / freqPerBin
                        if (fundBin >= halfBins - 2) continue

                        val fundAmp = sampleInterpolatedBin(residual, fundBin)
                        // Gate out subharmonic ghosts where fundamental has negligible energy
                        if (fundAmp < 0.08f) continue

                        // Penalize octave-below subharmonic candidates slightly unless their fundamental is substantial
                        var combScore = fundAmp
                        for (h in 2..5) {
                            val hBin = fundBin * h
                            if (hBin >= halfBins - 2) break
                            val weight = 1f / h.toFloat().pow(0.8f)
                            combScore += weight * sampleInterpolatedBin(residual, hBin)
                        }

                        if (combScore > bestScore) {
                            bestScore = combScore
                            bestMidi = midi
                        }
                    }

                    if (bestMidi < 0 || bestScore < 1.2f) break
                    pitchGrid[frameIdx][bestMidi] = bestScore

                    // Peel off detected pitch's fundamental completely (including Hann mainlobe)
                    // and subtract expected harmonic energy without wiping out true simultaneous octave doubles.
                    val f0 = 440.0 * 2.0.pow((bestMidi - 69) / 12.0)
                    val detectedFundAmp = sampleInterpolatedBin(residual, f0 / freqPerBin)
                    for (h in 1..6) {
                        val exactHBin = (f0 * h) / freqPerBin
                        val centerBin = exactHBin.roundToInt()
                        if (centerBin >= halfBins) break
                        val radius = if (h == 1) 2 else 2
                        val maxPeel = if (h == 1) {
                            detectedFundAmp * 1.15f
                        } else {
                            detectedFundAmp * (0.68f / h.toFloat().pow(0.85f))
                        }
                        for (b in max(1, centerBin - radius)..min(halfBins - 1, centerBin + radius)) {
                            val dist = abs(b - exactHBin).toFloat()
                            val lobeWeight = when {
                                dist <= 0.75f -> 1.0f
                                dist <= 1.55f -> 0.78f
                                else -> 0.45f
                            }
                            residual[b] = (residual[b] - maxPeel * lobeWeight).coerceAtLeast(0f)
                        }
                    }
                }
            }
        }

        onStage("Đang tách nốt, tempo (BPM) và nhịp...", 74)
        val rawNotes = cleanDetectedNotes(segmentNotes(pitchGrid, frameFlux, sampleRate))
        if (rawNotes.isEmpty()) {
            throw IllegalStateException("Không nhận diện được cao độ piano rõ nét trong đoạn âm thanh này.")
        }

        val estimatedBpm = estimateTempoBpm(frameFlux, sampleRate)
        val keySig = estimateKeySignature(rawNotes)

        onStage("Đang dựng Grand Staff & ngón tay...", 88)
        return buildScoreDocument(
            notes = rawNotes,
            tempoBpm = estimatedBpm,
            keySignature = keySig,
            title = title,
            durationMs = durationMs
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

    private fun sampleInterpolatedBin(mag: FloatArray, exactBin: Double): Float {
        val lo = floor(exactBin).toInt().coerceIn(1, mag.size - 2)
        val hi = (lo + 1).coerceAtMost(mag.size - 1)
        val frac = (exactBin - lo).toFloat().coerceIn(0f, 1f)
        return mag[lo] * (1f - frac) + mag[hi] * frac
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
        val medianScore = allScores[allScores.size / 2]
        val startThresh = max(2.2f, medianScore * 0.75f)
        val keepThresh = startThresh * 0.42f

        val fluxAvg = frameFlux.average().toFloat().coerceAtLeast(1f)
        val out = mutableListOf<DetectedAudioNote>()

        for (midi in MIN_MIDI..MAX_MIDI) {
            var activeStart = -1
            var peakStrength = 0f
            var prevEnergy = 0f
            var silentGap = 0

            for (f in pitchGrid.indices) {
                val e = pitchGrid[f][midi]
                val isFluxPeak = frameFlux[f] > fluxAvg * 1.9f && e > prevEnergy * 1.75f && e >= startThresh

                if (activeStart < 0) {
                    if (e >= startThresh) {
                        activeStart = f
                        peakStrength = e
                        silentGap = 0
                    }
                } else {
                    if (isFluxPeak && (f - activeStart) >= 4) {
                        // Re-articulated repeated note at same pitch
                        val startSec = activeStart * frameSec
                        val endSec = f * frameSec
                        if (endSec - startSec >= 0.065) {
                            out.add(DetectedAudioNote(midi, startSec, endSec, peakStrength))
                        }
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
                            val startSec = activeStart * frameSec
                            val endSec = endFrame * frameSec
                            if (endSec - startSec >= 0.065) {
                                out.add(DetectedAudioNote(midi, startSec, endSec, peakStrength))
                            }
                            activeStart = -1
                            peakStrength = 0f
                            silentGap = 0
                        }
                    }
                }
                prevEnergy = e
            }

            if (activeStart >= 0) {
                val startSec = activeStart * frameSec
                val endSec = pitchGrid.size * frameSec
                if (endSec - startSec >= 0.065) {
                    out.add(DetectedAudioNote(midi, startSec, endSec, peakStrength))
                }
            }
        }
        return out.sortedBy { it.startSec }
    }

    /**
     * Removes the false notes a harmonic-comb detector produces:
     *  - flicker: same pitch split by a tiny gap is merged back into one note
     *  - very short blips
     *  - much weaker notes compared with the loudest notes of the take
     *  - overtone ghosts: a much weaker note 12/19/24 semitones above a stronger sounding note
     *  - sub-octave ghosts: a much weaker note 12 semitones below a stronger sounding note
     */
    private fun cleanDetectedNotes(input: List<DetectedAudioNote>): List<DetectedAudioNote> {
        if (input.isEmpty()) return input

        // 1. Merge flicker (same pitch, gap < 70 ms)
        val merged = ArrayList<DetectedAudioNote>()
        for (midiGroup in input.groupBy { it.midi }.values) {
            val sorted = midiGroup.sortedBy { it.startSec }
            var cur = sorted.first()
            for (i in 1 until sorted.size) {
                val nx = sorted[i]
                if (nx.startSec - cur.endSec < 0.07) {
                    cur = DetectedAudioNote(cur.midi, cur.startSec, max(cur.endSec, nx.endSec), max(cur.peakStrength, nx.peakStrength))
                } else {
                    merged.add(cur)
                    cur = nx
                }
            }
            merged.add(cur)
        }

        // 2. Drop blips and notes far weaker than the loud ones
        val strengths = merged.map { it.peakStrength }.sorted()
        val loud = strengths[(strengths.size * 0.9).toInt().coerceIn(0, strengths.lastIndex)]
        val minStrength = loud * 0.22f
        val strong = merged.filter { it.endSec - it.startSec >= 0.09 && it.peakStrength >= minStrength }

        // 3. Overtone, sub-octave, and adjacent-semitone spectral bleed ghosts
        val kept = strong.filter { n ->
            val dur = (n.endSec - n.startSec).coerceAtLeast(0.001)
            strong.none { m ->
                if (m === n) return@none false
                val overlap = min(n.endSec, m.endSec) - max(n.startSec, m.startSec)
                if (overlap < dur * 0.6) return@none false
                val diff = n.midi - m.midi
                when (diff) {
                    -1, 1 -> n.peakStrength < m.peakStrength * 0.35f           // adjacent-semitone Hann sidelobe bleed
                    12 -> n.peakStrength < m.peakStrength * 0.35f              // octave overtone ghost
                    19, 24 -> n.peakStrength < m.peakStrength * 0.65f          // 12th / double octave overtone
                    -12 -> n.peakStrength < m.peakStrength * 0.40f             // sub-octave ghost below a clearly stronger note
                    else -> false
                }
            }
        }
        return kept.sortedBy { it.startSec }
    }

    private fun estimateTempoBpm(frameFlux: FloatArray, sampleRate: Int): Int {
        if (frameFlux.size < 40) return 100
        val framesPerSec = sampleRate.toDouble() / HOP_SIZE.toDouble()
        var bestBpm = 100
        var bestScore = -1.0

        for (bpm in 60..168 step 2) {
            val beatPeriodFrames = (60.0 / bpm) * framesPerSec
            val lag = beatPeriodFrames.roundToInt().coerceIn(4, frameFlux.size / 2)
            var acf = 0.0
            val count = frameFlux.size - lag
            if (count <= 0) continue
            for (i in 0 until count) {
                acf += frameFlux[i] * frameFlux[i + lag]
            }
            acf /= count
            // Gentle musical prior centered around 105 BPM
            val prior = exp(-0.5 * ((bpm - 105.0) / 38.0).pow(2.0))
            val score = acf * (0.65 + 0.35 * prior)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }
        return bestBpm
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

    private fun buildScoreDocument(
        notes: List<DetectedAudioNote>,
        tempoBpm: Int,
        keySignature: KeySignature,
        title: String,
        durationMs: Long
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val scoreId = "dsp_${UUID.randomUUID().toString().take(8)}"
        val timeSig = TimeSignature(4, 4)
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

        val maxEndBeat = quantized.maxOf { it.second + it.third }.coerceAtLeast(4.0)
        val measureCount = ceil(maxEndBeat / beatsPerBar).toInt().coerceIn(1, 64)
        val notesByMeasure = Array(measureCount) { mutableListOf<ScoreNote>() }
        var totalNotesCount = 0

        for ((idx, item) in quantized.withIndex()) {
            val (rawNote, globalStart, totalDur) = item
            val hand = if (rawNote.midi >= 60) Hand.RIGHT else Hand.LEFT
            val pitch = Pitch.fromMidi(rawNote.midi, preferFlat = preferFlat)
            val vel = (58 + (rawNote.peakStrength * 5f).roundToInt()).coerceIn(48, 118)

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

                val keyAlter = keySignature.keyAlterForStep(pitch.step)
                val acc = if (pitch.alter != keyAlter) {
                    when (pitch.alter) {
                        1 -> Accidental.SHARP
                        -1 -> Accidental.FLAT
                        0 -> Accidental.NATURAL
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
                        velocity = vel
                    )
                )
                if (firstSeg) totalNotesCount++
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
            // Deduplicate identical pitch/beat/hand inside same bar
            val deduped = list.distinctBy {
                Triple(it.hand, (it.startBeatInMeasure * 4).roundToInt(), it.pitch?.midiNumber ?: -1)
            }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) }))
            ScoreMeasure(number = mIdx + 1, notes = deduped)
        }

        val chordProgression = ArrayList<String>()
        val pedalEvents = ArrayList<PedalEvent>()
        measures.forEachIndexed { idx, m ->
            val chord = inferBarChordSymbol(m.notes, keySignature)
            if (chord != null && chordProgression.lastOrNull() != chord) {
                chordProgression.add(chord)
            }
            val barStart = idx * beatsPerBar
            val hasHarmony = m.notes.any { !it.isRest && it.hand == Hand.LEFT } ||
                m.notes.count { !it.isRest } >= 3
            if (hasHarmony) {
                pedalEvents.add(PedalEvent(beatGlobal = barStart, isDown = true, pedalType = PedalType.SUSTAIN))
                pedalEvents.add(
                    PedalEvent(
                        beatGlobal = (barStart + beatsPerBar - 0.125).coerceAtLeast(barStart + 0.5),
                        isDown = false,
                        pedalType = PedalType.SUSTAIN
                    )
                )
            }
        }

        val cleanTitle = title.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { "On-Device Audio Transcription" }

        val prelimDoc = ScoreDocument(
            id = scoreId,
            title = cleanTitle,
            composer = "On-Device AI Audio DSP",
            genre = "On-Device Transcription",
            difficulty = "Custom",
            keySignature = keySignature,
            timeSignature = timeSig,
            tempoBpm = tempoBpm,
            measures = measures,
            pedalEvents = pedalEvents,
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true
        )

        val autoFingers = FingeringAnalyzer.assignFingers(prelimDoc.playbackEvents)
        val finalDoc = ScoreSanitizer.clean(
            prelimDoc.copy(
                measures = prelimDoc.measures.map { m ->
                    m.copy(notes = m.notes.map { n ->
                        if (!n.isRest && n.finger == null) n.copy(finger = autoFingers[n.id]) else n
                    })
                }
            )
        )

        val report = AiTranscriptionReport(
            scoreId = finalDoc.id,
            title = finalDoc.title,
            composer = finalDoc.composer,
            detectedKey = keySignature.displayName,
            mode = keySignature.mode,
            timeSignatureLabel = timeSig.displayName,
            tempoBpm = tempoBpm,
            measureCount = finalDoc.measures.size,
            noteCount = totalNotesCount,
            pedalEventCount = finalDoc.pedalEvents.size,
            chordProgression = chordProgression.take(16),
            musicalAnalysis = "Đã phân tích âm thanh 100% trên thiết bị (4096-pt FFT + Harmonic Comb, không cần mạng hay token): ${finalDoc.measures.size} ô nhịp, $totalNotesCount nốt nhạc, ${tempoBpm} BPM, giọng ${keySignature.displayName}.",
            sourceLabel = "On-Device AI Audio DSP (100% Free)",
            mediaDurationMs = durationMs,
            usedVisualKeyframes = false
        )
        return finalDoc to report
    }

    private fun inferBarChordSymbol(notes: List<ScoreNote>, keySig: KeySignature): String? {
        val sounding = notes.filter { !it.isRest && it.pitch != null }
        if (sounding.size < 2) return null
        val pcs = sounding.map { it.pitch!!.midiNumber % 12 }.toSet()
        val preferFlat = keySig.fifths < 0
        val names = if (preferFlat) {
            arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        } else {
            arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        }
        val bassPc = sounding.minByOrNull { it.pitch!!.midiNumber }?.pitch?.midiNumber?.rem(12)
        var bestLabel: String? = null
        var bestScore = -1
        for (root in pcs) {
            val hasMaj3 = ((root + 4) % 12) in pcs
            val hasMin3 = ((root + 3) % 12) in pcs
            val has5 = ((root + 7) % 12) in pcs
            val hasMin7 = ((root + 10) % 12) in pcs
            val bassBonus = if (root == bassPc) 2 else 0
            if (hasMaj3 && has5 && hasMin7 && 5 + bassBonus > bestScore) {
                bestScore = 5 + bassBonus
                bestLabel = "${names[root]}7"
            } else if (hasMaj3 && has5 && 4 + bassBonus > bestScore) {
                bestScore = 4 + bassBonus
                bestLabel = names[root]
            } else if (hasMin3 && has5 && 4 + bassBonus > bestScore) {
                bestScore = 4 + bassBonus
                bestLabel = "${names[root]}m"
            } else if ((hasMaj3 || has5) && 2 + bassBonus > bestScore) {
                bestScore = 2 + bassBonus
                bestLabel = names[root]
            }
        }
        return bestLabel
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
