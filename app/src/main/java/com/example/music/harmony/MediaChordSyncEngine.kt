package com.example.music.harmony

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.audio.AppMediaCodecCoordinator
import com.example.music.model.TimeSignature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Decodes real MP4/MP3/M4A/WAV files via Android MediaExtractor + MediaCodec,
 * extracts a second-by-second harmonic chromagram + BPM + energy profile,
 * runs Viterbi-smoothed chord tracking, and builds Basic & Advanced accompaniment plans.
 */
class MediaChordSyncEngine(private val context: Context) {

    data class MediaDecodeResult(
        val fileName: String,
        val isVideo: Boolean,
        val sampleRate: Int,
        val durationMs: Long,
        val pcm: FloatArray
    )

    private data class CandidateChord(
        val rootPc: Int,
        val quality: ChordQuality,
        val template: DoubleArray
    )

    private val candidateChords: List<CandidateChord> = buildCandidateChords()

    suspend fun analyzeMediaUri(
        uri: Uri,
        requestedTier: ArrangementTier? = null,
        onProgress: (stage: String, pct: Int) -> Unit = { _, _ -> }
    ): SongArrangementPlan = withContext(Dispatchers.IO) {
        onProgress("Đang đọc file âm thanh / video...", 12)
        val decoded = decodeUriToMonoPcm(uri, targetSampleRate = 11_025, maxDurationSec = 300.0)
        if (decoded.pcm.size < decoded.sampleRate) {
            throw IllegalArgumentException("File quá ngắn hoặc không có âm thanh để phân tích hợp âm.")
        }

        coroutineContext.ensureActive()
        onProgress("Đang phân tích tần số & hợp âm từng giây...", 48)
        val secondChromas = computeSecondChromagrams(decoded.pcm, decoded.sampleRate)
        val tempoBpm = estimateTempoBpm(decoded.pcm, decoded.sampleRate)
        val energyLevel = computeNormalizedEnergy(decoded.pcm)
        val onsetDensity = computeOnsetDensity(decoded.pcm, decoded.sampleRate)

        coroutineContext.ensureActive()
        onProgress("Đang nhận diện giọng & làm mượt hợp âm...", 74)
        val globalPcWeights = (0..11).map { pc ->
            pc to secondChromas.sumOf { it[pc] }
        }
        val (keyRootPc, isMinor, _) = HarmonyRhythmAnalyzer.estimateKey(globalPcWeights)
        val preferFlat = keyRootPc in setOf(1, 3, 5, 8, 10)
        val keyNames = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        val sharpNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val keyLabel = "${if (preferFlat) keyNames[keyRootPc] else sharpNames[keyRootPc]} ${if (isMinor) "Minor" else "Major"}"

        // Viterbi decode smooth 1-second chord track
        val secondChords = viterbiDecodeChords(
            secondChromas = secondChromas,
            keyRootPc = keyRootPc,
            isMinor = isMinor,
            preferFlat = preferFlat
        )

        // Infer vibe (Ballad vs Rock Driving vs Pop Groove) from real tempo + RMS energy + onset density
        val detectedVibe = when {
            (tempoBpm >= 114 && energyLevel >= 0.24) || onsetDensity >= 3.2 -> ArrangementTier.ADVANCED_ROCK
            tempoBpm <= 86 || energyLevel <= 0.16 -> ArrangementTier.ADVANCED_BALLAD
            else -> ArrangementTier.ADVANCED_GROOVE
        }
        val timeSignature = TimeSignature(4, 4)
        val msPerBar = (timeSignature.measureQuarterBeats * (60_000.0 / tempoBpm)).roundToInt().toLong().coerceAtLeast(1000L)

        // Aggregate 1-second chords into clean measure-aligned ChordSpans for Grand Staff
        val barCount = ((decoded.durationMs + msPerBar - 1L) / msPerBar).toInt().coerceAtLeast(1)
        val measureSpans = ArrayList<ChordSpan>(barCount)
        for (b in 0 until barCount) {
            val startMs = b * msPerBar
            val endMs = ((b + 1) * msPerBar).coerceAtMost(decoded.durationMs.coerceAtLeast(startMs + 500L))
            val overlapping = secondChords.filter { it.endMs > startMs && it.startMs < endMs }
            val chosen = if (overlapping.isNotEmpty()) {
                overlapping.groupBy { it.rootPc to it.quality }
                    .maxByOrNull { (_, list) -> list.size }?.value?.first() ?: overlapping.first()
            } else {
                secondChords.lastOrNull() ?: ChordSpan(
                    index = b, startMs = startMs, endMs = endMs,
                    rootPc = keyRootPc, bassPc = keyRootPc,
                    quality = if (isMinor) ChordQuality.MINOR else ChordQuality.MAJOR,
                    symbol = AccompanimentStyleEngine.chordSymbol(keyRootPc, keyRootPc, if (isMinor) ChordQuality.MINOR else ChordQuality.MAJOR, preferFlat),
                    romanNumeral = if (isMinor) "i" else "I"
                )
            }
            measureSpans.add(chosen.copy(index = b, startMs = startMs, endMs = endMs))
        }

        onProgress("Đang tạo cách đệm cơ bản & nâng cao...", 90)
        val effectiveTier = requestedTier ?: detectedVibe
        val arranged = AccompanimentStyleEngine.arrangeMeasures(
            chordSpans = measureSpans,
            timeSignature = timeSignature,
            tier = effectiveTier,
            keyRootPc = keyRootPc,
            isMinor = isMinor
        )

        val cleanTitle = decoded.fileName.substringBeforeLast('.').ifBlank { "Bài nhạc MP4/MP3" }
        val vibeName = when (detectedVibe) {
            ArrangementTier.ADVANCED_ROCK -> "Rock / Dồn dập"
            ArrangementTier.ADVANCED_BALLAD -> "Ballad"
            else -> "Pop / Groove"
        }
        onProgress("Hoàn tất!", 100)

        SongArrangementPlan(
            title = cleanTitle,
            sourceLabel = "${if (decoded.isVideo) "MP4 Video" else "Audio"} • $tempoBpm BPM • $vibeName",
            mediaUriString = uri.toString(),
            isVideo = decoded.isVideo,
            estimatedKeyLabel = keyLabel,
            keyRootPc = keyRootPc,
            isMinor = isMinor,
            timeSignature = timeSignature,
            tempoBpm = tempoBpm,
            detectedVibe = detectedVibe,
            transposeSemitones = 0,
            totalDurationMs = decoded.durationMs,
            tier = effectiveTier,
            measures = arranged,
            secondBySecondChords = secondChords
        )
    }

    private suspend fun decodeUriToMonoPcm(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): MediaDecodeResult = AppMediaCodecCoordinator.withExclusiveCodec {
        val fileName = resolveDisplayName(uri)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var started = false
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var hasVideo = false
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideo = true
                if (audioTrack < 0 && mime.startsWith("audio/")) {
                    audioTrack = i
                    format = fmt
                }
            }
            if (audioTrack < 0 || format == null) {
                throw IllegalArgumentException("Không tìm thấy luồng âm thanh trong file đã chọn.")
            }

            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            var srcEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            val declaredDurationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
            } else 0L

            codec = AppMediaCodecCoordinator.createPreferredAudioDecoder(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            started = true

            val maxOutSamples = (maxDurationSec * targetSampleRate).toInt()
            val outChunks = ArrayList<FloatArray>()
            var outCount = 0
            var srcFrameAccum = 0.0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idleCount = 0

            while (!outputDone && outCount < maxOutSamples && idleCount < 600) {
                coroutineContext.ensureActive()
                var progressed = false
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }
                when (val outIdx = codec.dequeueOutputBuffer(info, 8_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            srcEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIdx >= 0) {
                        progressed = true
                        val buf = codec.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            val ch = srcChannels.coerceAtLeast(1)
                            val ratio = srcSampleRate.toDouble() / targetSampleRate.toDouble()
                            val chunk = FloatArray((info.size / (2 * ch)) + 4)
                            var wrote = 0

                            if (srcEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val fb = buf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                val frames = fb.remaining() / ch
                                var f = 0
                                while (f < frames) {
                                    if (srcFrameAccum <= 0.0) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += fb.get(f * ch + c)
                                        if (wrote < chunk.size) chunk[wrote++] = (sum / ch).coerceIn(-1f, 1f)
                                        srcFrameAccum += ratio
                                    }
                                    srcFrameAccum -= 1.0
                                    f++
                                }
                            } else {
                                val sb = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val frames = sb.remaining() / ch
                                var f = 0
                                while (f < frames) {
                                    if (srcFrameAccum <= 0.0) {
                                        var sum = 0f
                                        for (c in 0 until ch) sum += sb.get(f * ch + c) / 32768f
                                        if (wrote < chunk.size) chunk[wrote++] = (sum / ch).coerceIn(-1f, 1f)
                                        srcFrameAccum += ratio
                                    }
                                    srcFrameAccum -= 1.0
                                    f++
                                }
                            }
                            if (wrote > 0) {
                                outChunks.add(chunk.copyOf(wrote))
                                outCount += wrote
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
                if (progressed) idleCount = 0 else idleCount++
            }

            val merged = FloatArray(outCount)
            var cursor = 0
            for (c in outChunks) {
                c.copyInto(merged, cursor)
                cursor += c.size
            }
            val actualDurationMs = (outCount * 1000L / targetSampleRate).coerceAtLeast(declaredDurationMs)
            MediaDecodeResult(
                fileName = fileName,
                isVideo = hasVideo || fileName.endsWith(".mp4", ignoreCase = true) || fileName.endsWith(".mov", ignoreCase = true),
                sampleRate = targetSampleRate,
                durationMs = actualDurationMs,
                pcm = merged
            )
        } finally {
            runCatching { if (started) codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            AppMediaCodecCoordinator.markCodecReleased()
        }
    }

    /**
     * Computes one normalized 12-bin chromagram per second using 4096-pt Hann FFT (2.7 Hz resolution).
     */
    private fun computeSecondChromagrams(pcm: FloatArray, sampleRate: Int): List<DoubleArray> {
        val fftSize = 4096
        val window = DoubleArray(fftSize) { i -> 0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1)) }
        val totalSeconds = ((pcm.size + sampleRate - 1) / sampleRate).coerceAtLeast(1)
        val result = ArrayList<DoubleArray>(totalSeconds)

        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)

        for (sec in 0 until totalSeconds) {
            val chroma = DoubleArray(12)
            // Average 2 overlapping FFT frames inside each second for clean stability
            for (sub in 0..1) {
                val start = sec * sampleRate + sub * (sampleRate / 2)
                if (start >= pcm.size) continue
                real.fill(0.0)
                imag.fill(0.0)
                val avail = (pcm.size - start).coerceAtMost(fftSize)
                for (i in 0 until avail) real[i] = pcm[start + i] * window[i]
                fftInPlace(real, imag)

                val minBin = (65.0 * fftSize / sampleRate).toInt().coerceAtLeast(2)
                val maxBin = (2093.0 * fftSize / sampleRate).toInt().coerceAtMost(fftSize / 2 - 1)
                for (k in minBin..maxBin) {
                    val mag = sqrt(real[k] * real[k] + imag[k] * imag[k])
                    if (mag < 1e-4) continue
                    val freq = k.toDouble() * sampleRate / fftSize
                    val midiFloat = 69.0 + 12.0 * (ln(freq / 440.0) / ln(2.0))
                    val pc = (((midiFloat.roundToInt() % 12) + 12) % 12)
                    // Slightly weight bass & mid-harmonic range (piano/guitar body)
                    val bandWeight = when {
                        freq < 260.0 -> 1.35
                        freq < 900.0 -> 1.15
                        else -> 0.85
                    }
                    chroma[pc] += mag * bandWeight
                }
            }
            val norm = sqrt(chroma.sumOf { it * it }).coerceAtLeast(1e-6)
            for (i in 0..11) chroma[i] /= norm
            result.add(chroma)
        }
        return result
    }

    private fun viterbiDecodeChords(
        secondChromas: List<DoubleArray>,
        keyRootPc: Int,
        isMinor: Boolean,
        preferFlat: Boolean
    ): List<ChordSpan> {
        val nFrames = secondChromas.size
        val nStates = candidateChords.size
        if (nFrames == 0 || nStates == 0) return emptyList()

        val stayBonus = 0.24 // discourages jittery 1-second flicker
        val dp = Array(nFrames) { DoubleArray(nStates) }
        val back = Array(nFrames) { IntArray(nStates) }

        fun emission(t: Int, s: Int): Double {
            val chroma = secondChromas[t]
            val c = candidateChords[s]
            var dot = 0.0
            for (i in 0..11) dot += chroma[i] * c.template[i]
            val diatonic = if (isDiatonic(c.rootPc, c.quality, keyRootPc, isMinor)) 0.14 else 0.0
            return dot + diatonic
        }

        for (s in 0 until nStates) {
            dp[0][s] = emission(0, s)
        }
        for (t in 1 until nFrames) {
            for (s in 0 until nStates) {
                var bestPrev = 0
                var bestScore = -1e9
                for (p in 0 until nStates) {
                    val trans = if (p == s) stayBonus else 0.0
                    val cand = dp[t - 1][p] + trans
                    if (cand > bestScore) {
                        bestScore = cand
                        bestPrev = p
                    }
                }
                dp[t][s] = bestScore + emission(t, s)
                back[t][s] = bestPrev
            }
        }

        val path = IntArray(nFrames)
        var lastBest = 0
        for (s in 1 until nStates) if (dp[nFrames - 1][s] > dp[nFrames - 1][lastBest]) lastBest = s
        path[nFrames - 1] = lastBest
        for (t in nFrames - 2 downTo 0) path[t] = back[t + 1][path[t + 1]]

        return List(nFrames) { sec ->
            val chord = candidateChords[path[sec]]
            val conf = emission(sec, path[sec]).toFloat().coerceIn(0.35f, 0.98f)
            ChordSpan(
                index = sec,
                startMs = sec * 1000L,
                endMs = (sec + 1) * 1000L,
                rootPc = chord.rootPc,
                bassPc = chord.rootPc,
                quality = chord.quality,
                symbol = AccompanimentStyleEngine.chordSymbol(chord.rootPc, chord.rootPc, chord.quality, preferFlat),
                romanNumeral = HarmonyRhythmAnalyzer.toRomanNumeral(chord.rootPc, chord.quality, keyRootPc, isMinor),
                confidence = conf
            )
        }
    }

    private fun estimateTempoBpm(pcm: FloatArray, sampleRate: Int): Int {
        val hop = sampleRate / 100 // 10ms envelope
        val frames = pcm.size / hop
        if (frames < 200) return 96
        val env = DoubleArray(frames) { f ->
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val v = pcm[base + i].toDouble()
                sum += v * v
            }
            sqrt(sum / hop)
        }
        val flux = DoubleArray(frames)
        for (i in 1 until frames) flux[i] = (env[i] - env[i - 1]).coerceAtLeast(0.0)

        var bestBpm = 96
        var bestScore = -1.0
        for (bpm in 60..156) {
            val lag = (6000.0 / bpm).roundToInt() // in 10ms frames
            if (lag <= 0 || lag >= frames) continue
            var sum = 0.0
            var i = 0
            val limit = (frames - lag).coerceAtMost(2400)
            while (i < limit) {
                sum += flux[i] * flux[i + lag]
                i++
            }
            // gentle preference toward common 75..130 range
            val prior = 1.0 - kotlin.math.abs(bpm - 102) * 0.002
            val score = sum * prior
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }
        return bestBpm
    }

    private fun computeNormalizedEnergy(pcm: FloatArray): Double {
        if (pcm.isEmpty()) return 0.0
        var sumSq = 0.0
        val step = (pcm.size / 60_000).coerceAtLeast(1)
        var n = 0
        var i = 0
        while (i < pcm.size) {
            val v = pcm[i].toDouble()
            sumSq += v * v
            n++
            i += step
        }
        return sqrt(sumSq / n.coerceAtLeast(1))
    }

    private fun computeOnsetDensity(pcm: FloatArray, sampleRate: Int): Double {
        val hop = sampleRate / 40 // 25ms
        val frames = pcm.size / hop
        if (frames < 40) return 1.5
        val rms = DoubleArray(frames) { f ->
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val v = pcm[base + i].toDouble()
                sum += v * v
            }
            sqrt(sum / hop)
        }
        val avg = rms.average().coerceAtLeast(1e-4)
        var peaks = 0
        for (i in 2 until frames - 1) {
            if (rms[i] > avg * 1.45 && rms[i] > rms[i - 1] && rms[i] >= rms[i + 1]) peaks++
        }
        val seconds = (pcm.size.toDouble() / sampleRate).coerceAtLeast(1.0)
        return peaks / seconds
    }

    private fun buildCandidateChords(): List<CandidateChord> {
        val out = ArrayList<CandidateChord>(24)
        for (root in 0..11) {
            // Major triad template
            val maj = DoubleArray(12)
            maj[root] = 1.0
            maj[(root + 4) % 12] = 0.85
            maj[(root + 7) % 12] = 0.85
            normalize(maj)
            out.add(CandidateChord(root, ChordQuality.MAJOR, maj))

            // Minor triad template
            val min = DoubleArray(12)
            min[root] = 1.0
            min[(root + 3) % 12] = 0.85
            min[(root + 7) % 12] = 0.85
            normalize(min)
            out.add(CandidateChord(root, ChordQuality.MINOR, min))
        }
        return out
    }

    private fun normalize(v: DoubleArray) {
        val norm = sqrt(v.sumOf { it * it }).coerceAtLeast(1e-6)
        for (i in v.indices) v[i] /= norm
    }

    private fun isDiatonic(rootPc: Int, quality: ChordQuality, keyRootPc: Int, isMinor: Boolean): Boolean {
        val rel = (rootPc - keyRootPc + 12) % 12
        return if (!isMinor) {
            when (rel) {
                0, 5, 7 -> quality == ChordQuality.MAJOR
                2, 4, 9 -> quality == ChordQuality.MINOR
                else -> false
            }
        } else {
            when (rel) {
                0, 5 -> quality == ChordQuality.MINOR
                3, 8, 10 -> quality == ChordQuality.MAJOR
                7 -> quality == ChordQuality.MAJOR || quality == ChordQuality.MINOR
                else -> false
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "media_track"
    }

    /**
     * Iterative Cooley-Tukey radix-2 FFT (size must be power of 2).
     */
    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenR = cos(ang)
            val wLenI = sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until len / 2) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                    val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR
                    imag[i + k + len / 2] = uI - vI
                    val nextR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
