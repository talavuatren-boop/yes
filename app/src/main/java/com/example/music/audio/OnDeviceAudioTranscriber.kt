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
import com.example.music.omr.OmrSelfVerifier
import com.example.music.omr.SheetOmrAnalyzer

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

        val videoAnalysis = if (decoded.hasVideoTrack) {
            onProgress("Analyzing video frames for sheet music & key transients...", 26)
            withContext(Dispatchers.IO) {
                analyzeVideoFrames(uri, decoded.durationMs)
            }
        } else VideoFrameAnalysis()

        coroutineContext.ensureActive()
        onProgress("Analyzing polyphonic spectrum (8192-pt FFT)...", 44)

        val audioResult = PolyphonicAudioAnalyzer.transcribePcm(
            samples = decoded.samples,
            sampleRate = decoded.sampleRate,
            title = fileName,
            durationMs = decoded.durationMs,
            visualFrameFlux = videoAnalysis.keybedFlux,
            usedVisualKeyframes = videoAnalysis.keybedFlux.isNotEmpty(),
            onStage = { stage, pct -> onProgress(stage, pct) }
        )

        // If clear visible sheet-music frames were found in the video, optionally analyze them via Sheet OMR
        // and adopt only if they yield a strictly cleaner, valid multi-measure transcription.
        val finalResult = if (videoAnalysis.sheetFrameLuma != null && videoAnalysis.sheetFrameWidth > 0 && videoAnalysis.sheetFrameHeight > 0) {
            onProgress("Visible sheet music detected in video — cross-checking frame OMR...", 94)
            runCatching {
                val rawMeasures = SheetOmrAnalyzer.analyzeLumaPage(
                    lumaBytes = videoAnalysis.sheetFrameLuma,
                    width = videoAnalysis.sheetFrameWidth,
                    height = videoAnalysis.sheetFrameHeight,
                    enableDeskew = true,
                    pageIndex = 0
                )
                val sheetNoteCount = rawMeasures.sumOf { it.notes.size }
                if (rawMeasures.isNotEmpty() && sheetNoteCount >= 4) {
                    val (sheetDoc, sheetReport) = SheetOmrAnalyzer.buildScoreDocument(
                        rawMeasures = rawMeasures,
                        title = fileName,
                        sourceLabel = "Video Sheet-Frame OMR (${videoAnalysis.detectedSheetFrames} sheet frame(s) detected)",
                        pageCount = 1
                    )
                    val sheetVerify = OmrSelfVerifier.verify(sheetDoc, validateXmlRoundtrip = true)
                    val audioVerify = OmrSelfVerifier.verify(audioResult.first, validateXmlRoundtrip = false)
                    if (sheetVerify.confidencePercent >= audioVerify.confidencePercent + 6 &&
                        sheetVerify.measureTimingValidCount > 0 &&
                        sheetDoc.measures.size >= 2
                    ) {
                        sheetDoc.copy(sourceProvenance = "Original · Video Sheet Frame OMR") to
                            sheetReport.copy(
                                usedVisualKeyframes = true,
                                mediaDurationMs = decoded.durationMs,
                                confidencePercent = sheetVerify.confidencePercent
                            )
                    } else {
                        val updatedReport = audioResult.second.copy(
                            sourceLabel = "${audioResult.second.sourceLabel} · ${videoAnalysis.detectedSheetFrames} sheet frame(s) checked"
                        )
                        audioResult.first to updatedReport
                    }
                } else audioResult
            }.getOrDefault(audioResult)
        } else {
            audioResult
        }

        onProgress("Complete!", 100)
        finalResult
    }

    private data class VideoFrameAnalysis(
        val keybedFlux: List<Pair<Double, Float>> = emptyList(),
        val detectedSheetFrames: Int = 0,
        val sheetFrameLuma: ByteArray? = null,
        val sheetFrameWidth: Int = 0,
        val sheetFrameHeight: Int = 0
    )

    private fun analyzeVideoFrames(uri: Uri, durationMs: Long): VideoFrameAnalysis {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val effectiveMs = durationMs.coerceIn(1000L, 45_000L)
            val stepMs = max(250L, effectiveMs / 40L)
            val fluxList = ArrayList<Pair<Double, Float>>()
            var prevLuma: IntArray? = null
            var sheetFrameCount = 0
            var bestSheetScore = 0.0
            var bestSheetLuma: ByteArray? = null
            var bestSheetW = 0
            var bestSheetH = 0
            var tMs = 0L
            var sampleIdx = 0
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

                    val fullLuma = ByteArray(w * h)
                    for (i in cur.indices) {
                        val c = cur[i]
                        val r = (c ushr 16) and 0xFF
                        val g = (c ushr 8) and 0xFF
                        val b = c and 0xFF
                        fullLuma[i] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
                    }

                    // Check every 4th keyframe for visible sheet-music horizontal 5-line staves on bright page background
                    if (sampleIdx % 4 == 0) {
                        val sheetScore = VideoSheetFrameDetector.scoreSheetLikelihood(fullLuma, w, h)
                        if (sheetScore >= 0.58) {
                            sheetFrameCount++
                            if (sheetScore > bestSheetScore) {
                                bestSheetScore = sheetScore
                                // Fetch higher-res frame only when a promising sheet frame is found
                                val hiBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                    retriever.getScaledFrameAtTime(
                                        tMs * 1000L,
                                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                        1280,
                                        720
                                    )
                                } else null
                                if (hiBmp != null) {
                                    val hw = hiBmp.width
                                    val hh = hiBmp.height
                                    val hPix = IntArray(hw * hh)
                                    hiBmp.getPixels(hPix, 0, hw, 0, 0, hw, hh)
                                    hiBmp.recycle()
                                    val hLuma = ByteArray(hw * hh)
                                    for (i in hPix.indices) {
                                        val c = hPix[i]
                                        val r = (c ushr 16) and 0xFF
                                        val g = (c ushr 8) and 0xFF
                                        val b = c and 0xFF
                                        hLuma[i] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
                                    }
                                    bestSheetLuma = hLuma
                                    bestSheetW = hw
                                    bestSheetH = hh
                                }
                            }
                        }
                    }

                    val yStart = (h * 0.42f).toInt().coerceIn(0, h - 1)
                    val curLuma = IntArray((h - yStart) * w)
                    var idx = 0
                    for (y in yStart until h) {
                        val rowOff = y * w
                        for (x in 0 until w) {
                            curLuma[idx++] = fullLuma[rowOff + x].toInt() and 0xFF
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
                sampleIdx++
            }
            VideoFrameAnalysis(
                keybedFlux = fluxList,
                detectedSheetFrames = sheetFrameCount,
                sheetFrameLuma = bestSheetLuma,
                sheetFrameWidth = bestSheetW,
                sheetFrameHeight = bestSheetH
            )
        } catch (_: Throwable) {
            VideoFrameAnalysis()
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

/**
 * Fast, pure-JVM detector estimating whether a video frame displays bright sheet music
 * with horizontal, evenly-spaced staff-line bands (vs dark keyboard visualizers or camera scenes).
 */
object VideoSheetFrameDetector {
    fun scoreSheetLikelihood(luma: ByteArray, width: Int, height: Int): Double {
        if (width < 40 || height < 24 || luma.size < width * height) return 0.0
        var brightPixels = 0
        var total = 0
        val rowDarkFrac = FloatArray(height)
        for (y in 0 until height) {
            val off = y * width
            var dark = 0
            for (x in 0 until width) {
                val v = luma[off + x].toInt() and 0xFF
                if (v >= 185) brightPixels++
                if (v <= 115) dark++
                total++
            }
            rowDarkFrac[y] = dark.toFloat() / width
        }
        val brightRatio = brightPixels.toDouble() / total.coerceAtLeast(1)
        if (brightRatio < 0.45) return (brightRatio * 0.4).coerceIn(0.0, 0.3)

        // Detect horizontal dark rows corresponding to staff lines (high dark fraction relative to neighbors)
        val lineRows = mutableListOf<Int>()
        for (y in 1 until height - 1) {
            val cur = rowDarkFrac[y]
            if (cur >= 0.28f && cur >= rowDarkFrac[y - 1] * 1.10f && cur >= rowDarkFrac[y + 1] * 1.10f) {
                lineRows.add(y)
            } else if (cur >= 0.42f && (lineRows.isEmpty() || y - lineRows.last() >= 2)) {
                lineRows.add(y)
            }
        }
        // Check for at least one evenly-spaced 4+ line staff group
        var bestEvenRun = 0
        if (lineRows.size >= 4) {
            for (i in 0 until lineRows.size - 3) {
                val gaps = (0..2).map { k -> lineRows[i + k + 1] - lineRows[i + k] }
                val minG = gaps.minOrNull() ?: 0
                val maxG = gaps.maxOrNull() ?: 0
                if (minG >= 2 && maxG - minG <= max(2, minG / 2)) {
                    var run = 4
                    var j = i + 3
                    while (j + 1 < lineRows.size) {
                        val nextGap = lineRows[j + 1] - lineRows[j]
                        if (abs(nextGap - minG) <= max(2, minG / 2)) {
                            run++
                            j++
                        } else break
                    }
                    if (run > bestEvenRun) bestEvenRun = run
                }
            }
        }
        val brightScore = ((brightRatio - 0.45) / 0.45).coerceIn(0.0, 1.0)
        val staffScore = when {
            bestEvenRun >= 5 -> 1.0
            bestEvenRun == 4 -> 0.72
            lineRows.size >= 8 -> 0.40
            else -> 0.0
        }
        return (brightScore * 0.35 + staffScore * 0.65).coerceIn(0.0, 1.0)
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
        var highNoiseFrames = 0
        var activeTonalFrames = 0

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
            if (maxBandMag < frameNoiseMedian * 4.2f) {
                highNoiseFrames++
                continue
            }
            activeTonalFrames++
            val broadbandElevated = maxBandMag < frameNoiseMedian * 8.0f

            // Iterative harmonic comb peeling with frequency-locked parabolic peak check
            val residual = mag.copyOf()
            val frameEnergy = residual.sum()
            if (frameEnergy > 2.0f) {
                val minFundAmp = max(0.14f, frameNoiseMedian * (if (broadbandElevated) 4.6f else 3.8f))
                val minBestScore = max(1.8f, frameNoiseMedian * (if (broadbandElevated) 11.0f else 9.5f))
                for (poly in 0 until MAX_POLYPHONY) {
                    var bestMidi = -1
                    var bestScore = 0f

                    for (midi in MIN_MIDI..MAX_MIDI) {
                        val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
                        val fundBin = f0 / freqPerBin
                        if (fundBin >= halfBins - 3) continue
                        val prevF0 = 440.0 * 2.0.pow((midi - 70) / 12.0)
                        val semiSpacingBins = ((f0 - prevF0) / freqPerBin).coerceAtLeast(0.55)
                        // Prevent wide bass search windows from latching onto adjacent semitones
                        val bassRadius = min(0.95, semiSpacingBins * 0.44).coerceAtLeast(0.45)

                        val (fundAmp, peakBin) = sampleLocalPeakWithBin(
                            residual,
                            fundBin,
                            searchRadius = if (midi < 48) bassRadius else 0.72
                        )
                        if (fundAmp < minFundAmp) continue
                        // Verify parabolic peak sits genuinely close to candidate MIDI pitch
                        if (midi >= 36 && abs(peakBin - fundBin) > semiSpacingBins * 0.48) continue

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
                        val minFundRatio = if (midi < 50) 0.14f else 0.22f
                        if (fundAmp < maxPartial * minFundRatio) continue

                        if (combScore > bestScore) {
                            bestScore = combScore
                            bestMidi = midi
                        }
                    }

                    if (bestMidi < 0 || bestScore < minBestScore) break
                    val f0 = 440.0 * 2.0.pow((bestMidi - 69) / 12.0)
                    val detectedFundAmp = sampleLocalPeak(residual, f0 / freqPerBin, searchRadius = 0.85)
                    // Store fundamental-weighted strength (not inflated harmonic sum) so bass roots don't eclipse real treble chord tones.
                    val storedStrength = detectedFundAmp + (bestScore - detectedFundAmp * 1.15f).coerceAtLeast(0f) * 0.42f
                    pitchGrid[frameIdx][bestMidi] = max(pitchGrid[frameIdx][bestMidi], storedStrength)

                    val inharmB = if (bestMidi < 48) 0.00012 else 0.00035
                    for (h in 1..8) {
                        val exactHBin = (f0 * h * sqrt(1.0 + inharmB * h * h)) / freqPerBin
                        val centerBin = exactHBin.roundToInt()
                        if (centerBin >= halfBins) break
                        val radius = 3 // slightly wider for 2x zero-padded Hann mainlobe
                        val maxPeel = if (h == 1) {
                            detectedFundAmp * 1.18f
                        } else {
                            // Peel up to 74% of expected harmonic envelope so genuine loud octaves/fifths in chords survive cleanly
                            detectedFundAmp * (0.74f / h.toFloat().pow(0.85f))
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

        val estimatedBpm = estimateTempoBpm(frameFlux, sampleRate, rawNotes)
        val timeSig = estimateTimeSignature(frameFlux, sampleRate, estimatedBpm)
        val keySig = estimateKeySignature(rawNotes)
        val heavyNoise = highNoiseFrames > activeTonalFrames && activeTonalFrames > 0

        onStage("Separating RH/LH hands, harmony & fingerings...", 88)
        return buildScoreDocument(
            notes = rawNotes,
            tempoBpm = estimatedBpm,
            timeSig = timeSig,
            keySignature = keySig,
            title = title,
            durationMs = durationMs,
            usedVisualKeyframes = usedVisualKeyframes,
            noiseGateApplied = heavyNoise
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

    private fun sampleLocalPeak(mag: FloatArray, exactBin: Double, searchRadius: Double): Float =
        sampleLocalPeakWithBin(mag, exactBin, searchRadius).first

    private fun sampleLocalPeakWithBin(mag: FloatArray, exactBin: Double, searchRadius: Double): Pair<Float, Double> {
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
                val peakAmp = (y1 - 0.25f * (y0 - y2) * delta).coerceAtLeast(best)
                return peakAmp to (bestIdx + delta.toDouble())
            }
        }
        return best to bestIdx.toDouble()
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
        val startThresh = max(1.9f, p75Score * 0.36f)
        val keepThresh = startThresh * 0.28f

        val fluxAvg = frameFlux.average().toFloat().coerceAtLeast(1f)
        val out = mutableListOf<DetectedAudioNote>()

        for (midi in MIN_MIDI..MAX_MIDI) {
            var activeStart = -1
            var peakStrength = 0f
            var prevEnergy = 0f
            var silentGap = 0

            fun emitNote(startFrame: Int, endFrame: Int, strength: Float) {
                // Use Hann-window center time so wide bass/polyphonic windows never bias onsets early.
                val halfWinSec = (WINDOW_SIZE * 0.5) / sampleRate.toDouble()
                val startSec = (startFrame * frameSec + halfWinSec).coerceAtLeast(0.0)
                val endSec = (endFrame * frameSec + halfWinSec).coerceAtLeast(startSec + 0.01)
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
                val winLo = max(0, f - 16)
                val winHi = min(frameFlux.lastIndex, f + 16)
                var locSum = 0f
                for (wf in winLo..winHi) locSum += frameFlux[wf]
                val localFluxAvg = (locSum / (winHi - winLo + 1).coerceAtLeast(1)).coerceAtLeast(1f)
                val adaptiveFluxThresh = max(localFluxAvg * 2.05f, fluxAvg * 1.45f)
                val isFluxPeak = frameFlux[f] > adaptiveFluxThresh && e > prevEnergy * 1.85f && e >= startThresh * 1.10f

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
        val minStrength = loud * 0.20f
        val strong = merged.filter { it.endSec - it.startSec >= 0.10 && it.peakStrength >= minStrength }

        // 3. Filter harmonic overtone (2nd..8th), sub-octave, adjacent-semitone bleed, and buried noise ghosts,
        // without suppressing real RH chord tones (octaves/fifths/thirds) played over a LH bass root.
        val kept = strong.mapNotNull { n ->
            val dur = (n.endSec - n.startSec).coerceAtLeast(0.001)
            var uncertainCompetitor = n.isUncertain
            val suppressed = strong.any { m ->
                if (m === n) return@any false
                val overlap = min(n.endSec, m.endSec) - max(n.startSec, m.startSec)
                if (overlap < dur * 0.45) return@any false
                val diff = n.midi - m.midi
                val bleed = when (diff) {
                    -1, 1 -> n.peakStrength < m.peakStrength * 0.42f
                    -2, 2 -> dur < 0.24 && n.midi < 55 && n.peakStrength < m.peakStrength * 0.55f
                    12 -> n.peakStrength < m.peakStrength * 0.22f
                    19, 24 -> n.peakStrength < m.peakStrength * 0.26f
                    28, 31, 36 -> n.peakStrength < m.peakStrength * 0.28f
                    -12 -> n.peakStrength < m.peakStrength * 0.44f
                    -19, -24 -> n.peakStrength < m.peakStrength * 0.36f
                    else -> n.peakStrength < m.peakStrength * 0.18f
                }
                if (!bleed && abs(diff) == 1 && n.peakStrength < m.peakStrength * 0.56f) {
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

    private fun estimateTempoBpm(
        frameFlux: FloatArray,
        sampleRate: Int,
        notes: List<DetectedAudioNote> = emptyList()
    ): Int {
        if (frameFlux.size < 40) return 100
        val framesPerSec = sampleRate.toDouble() / HOP_SIZE.toDouble()
        // Collect actual inter-onset intervals (IOIs) to break half/double tempo ambiguity accurately
        val onsetTimes = notes.map { it.startSec }.sorted()
        val iois = ArrayList<Double>()
        for (i in 1 until onsetTimes.size) {
            val dt = onsetTimes[i] - onsetTimes[i - 1]
            if (dt in 0.18..1.6) iois.add(dt)
        }

        val bpmScores = DoubleArray(181)
        val bpmAcf = DoubleArray(181)
        val bpmAcf2 = DoubleArray(181)
        val bpmIoiFit = DoubleArray(181)
        var bestBpm = 100
        var bestScore = -1.0

        // Search every 1 BPM in 52..180 (fixes odd-BPM misses like 63, 75, 95, 115, 125 BPM)
        for (bpm in 52..180) {
            val beatPeriodSec = 60.0 / bpm
            val beatPeriodFrames = beatPeriodSec * framesPerSec
            val lag = beatPeriodFrames.roundToInt().coerceIn(4, frameFlux.size / 2)
            var acf = 0.0
            val count = frameFlux.size - lag
            if (count <= 0) continue
            for (i in 0 until count) {
                acf += frameFlux[i] * frameFlux[i + lag]
            }
            acf /= count
            // Include fractional harmonic lag bonus (2x beat bar confirmation)
            val lag2 = (beatPeriodFrames * 2.0).roundToInt()
            val acf2 = if (lag2 in 4 until frameFlux.size - 4) {
                val c2 = frameFlux.size - lag2
                var s2 = 0.0
                for (i in 0 until c2) s2 += frameFlux[i] * frameFlux[i + lag2]
                s2 / c2
            } else 0.0
            // Score alignment between candidate beat period and observed note IOIs
            val ioiFit = if (iois.isNotEmpty()) {
                var hits = 0.0
                for (dt in iois) {
                    val ratio = dt / beatPeriodSec
                    val nearest = ratio.roundToInt().coerceAtLeast(1)
                    val err = abs(ratio - nearest)
                    if (err <= 0.12) hits += 1.0
                    else if (abs(ratio * 2.0 - (ratio * 2.0).roundToInt()) <= 0.12) hits += 0.35
                }
                hits / iois.size
            } else 0.5
            // Perceptual tempo resonance prior centered at ~108 BPM prevents locking onto half-tempo chord-change rates
            val prior = exp(-0.5 * ((bpm - 108.0) / 36.0).pow(2.0))
            val score = (acf * 0.65 + acf2 * 0.42) * (0.45 + 0.38 * prior + 0.32 * ioiFit)
            bpmScores[bpm] = score
            bpmAcf[bpm] = acf
            bpmAcf2[bpm] = acf2
            bpmIoiFit[bpm] = ioiFit
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }
        // Octave disambiguation: when harmonic chords change every 2 beats (e.g. 1.2s -> 50 BPM),
        // prefer 2*BPM when its 2-beat lag matches the observed harmonic periodicity and note IOIs align cleanly.
        if (bestBpm < 68 && bestBpm * 2 in 88..150) {
            val dbl = bestBpm * 2
            val bestDbl = (dbl - 3..dbl + 3).filter { it in 52..180 }.maxByOrNull { bpmScores[it] } ?: dbl
            val dblSupported = bpmScores[bestDbl] >= bestScore * 0.58 ||
                (bpmAcf2[bestDbl] >= bpmAcf[bestBpm] * 0.72 && bpmIoiFit[bestDbl] >= 0.70)
            if (dblSupported) {
                bestBpm = bestDbl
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
        usedVisualKeyframes: Boolean = false,
        noiseGateApplied: Boolean = false
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val scoreId = "dsp_${UUID.randomUUID().toString().take(8)}"
        val beatsPerBar = timeSig.measureQuarterBeats
        val beatsPerSec = tempoBpm / 60.0
        val preferFlat = keySignature.fifths < 0
        val firstNoteSec = notes.first().startSec

        // Estimate optimal beat origin phase from all note onsets so note 0 edge clamping cannot shift notes 1..N early.
        val rawFirstBeats = notes.map { (it.startSec - firstNoteSec).coerceAtLeast(0.0) * beatsPerSec }
        val phaseOffsets = rawFirstBeats.drop(1).map { b -> b - b.roundToInt() }.sorted()
        val medianPhase = if (phaseOffsets.size >= 3) phaseOffsets[phaseOffsets.size / 2].coerceIn(-0.32, 0.32) else 0.0
        val alignedOriginSec = (firstNoteSec + medianPhase / beatsPerSec).coerceAtLeast(0.0)

        // Decide globally whether straight 16th (0.25) or triplet (1/3) grid fits observed onsets better.
        val rawStarts = notes.map { ((it.startSec - alignedOriginSec).coerceAtLeast(0.0)) * beatsPerSec }
        val straightErr = rawStarts.map { abs(it - (it * 4.0).roundToInt() / 4.0) }.average()
        val tripletErr = rawStarts.map { abs(it - (it * 3.0).roundToInt() / 3.0) }.average()
        val tripletOnsetFraction = rawStarts.count { b ->
            val rem = b - floor(b)
            abs(rem - (1.0 / 3.0)) < 0.07 || abs(rem - (2.0 / 3.0)) < 0.07
        }.toDouble() / rawStarts.size.coerceAtLeast(1)
        val useTripletGrid = tripletErr + 0.025 < straightErr && tripletOnsetFraction >= 0.30

        val quantized = notes.map { n ->
            val rawStartBeat = ((n.startSec - alignedOriginSec).coerceAtLeast(0.0)) * beatsPerSec
            // Allow sustained/tied notes longer than 1 whole bar (up to 16 beats) instead of truncating at 4.0.
            val rawDurBeat = ((n.endSec - n.startSec) * beatsPerSec).coerceIn(0.25, 16.0)
            val qStart = if (useTripletGrid) {
                snapBeat((rawStartBeat * 3.0).roundToInt() / 3.0).coerceAtLeast(0.0)
            } else {
                ((rawStartBeat * 4.0).roundToInt() / 4.0).coerceAtLeast(0.0)
            }
            val qDur = if (useTripletGrid) {
                snapBeat((rawDurBeat * 3.0).roundToInt() / 3.0).coerceIn(1.0 / 3.0, 16.0)
            } else {
                ((rawDurBeat * 4.0).roundToInt() / 4.0).coerceIn(0.25, 16.0)
            }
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
            // Fill missing rhythmic gaps per hand with exact rests so every bar is notationally complete and timing-valid.
            for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
                val staff = if (hand == Hand.RIGHT) 1 else 2
                val voice = if (hand == Hand.RIGHT) 1 else 2
                val handNotes = list.filter { it.hand == hand && !it.isRest }
                if (handNotes.isEmpty()) {
                    val (wt, wd) = NoteType.fromDurationBeats(beatsPerBar)
                    list.add(
                        ScoreNote(
                            id = "${scoreId}_m${mIdx + 1}_${if (hand == Hand.RIGHT) "r" else "l"}_rest",
                            pitch = null,
                            isRest = true,
                            hand = hand,
                            staff = staff,
                            voice = voice,
                            startBeatInMeasure = 0.0,
                            durationBeats = beatsPerBar,
                            noteType = wt,
                            dotted = wd
                        )
                    )
                } else {
                    val intervals = handNotes
                        .map { it.startBeatInMeasure to (it.startBeatInMeasure + it.durationBeats) }
                        .sortedBy { it.first }
                    var cursor = 0.0
                    var restIdx = 0
                    for ((s, e) in intervals) {
                        if (s > cursor + 0.20) {
                            val gap = snapBeat(s - cursor)
                            if (gap >= 0.25) {
                                val (rt, rd) = NoteType.fromDurationBeats(gap)
                                list.add(
                                    ScoreNote(
                                        id = "${scoreId}_m${mIdx + 1}_${if (hand == Hand.RIGHT) "r" else "l"}_g${restIdx++}",
                                        pitch = null,
                                        isRest = true,
                                        hand = hand,
                                        staff = staff,
                                        voice = voice,
                                        startBeatInMeasure = snapBeat(cursor),
                                        durationBeats = gap,
                                        noteType = rt,
                                        dotted = rd
                                    )
                                )
                            }
                        }
                        if (e > cursor) cursor = e
                    }
                    if (beatsPerBar > cursor + 0.20) {
                        val tail = snapBeat(beatsPerBar - cursor)
                        if (tail >= 0.25) {
                            val (rt, rd) = NoteType.fromDurationBeats(tail)
                            list.add(
                                ScoreNote(
                                    id = "${scoreId}_m${mIdx + 1}_${if (hand == Hand.RIGHT) "r" else "l"}_tail",
                                    pitch = null,
                                    isRest = true,
                                    hand = hand,
                                    staff = staff,
                                    voice = voice,
                                    startBeatInMeasure = snapBeat(cursor),
                                    durationBeats = tail,
                                    noteType = rt,
                                    dotted = rd
                                )
                            )
                        }
                    }
                }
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

        val verification = OmrSelfVerifier.verify(finalDoc, validateXmlRoundtrip = true)
        val sourceTag = buildString {
            append(if (usedVisualKeyframes) "Studio Video + Audio Neural-DSP AI" else "Studio Neural-DSP AI (On-Device)")
            if (noiseGateApplied) append(" · Noise-Gated")
            if (useTripletGrid) append(" · Triplet Grid")
        }
        val report = PianoHarmonyAnalyzer.buildReport(
            score = finalDoc,
            sourceLabel = sourceTag,
            mediaDurationMs = durationMs,
            usedVisualKeyframes = usedVisualKeyframes,
            confidencePercent = verification.confidencePercent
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
