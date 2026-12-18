package com.example.music.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.example.ai.SeparatedStemResult
import com.example.ai.StemType
import com.example.audio.AppMediaCodecCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.*

/**
 * 100% On-Device Time-Frequency Mid-Side & Spectral-Mask Stem Separator.
 * Separates stereo/mono audio or video tracks into playable WAV stems:
 * - VOCALS (center-panned 220Hz-3.8kHz Wiener mask)
 * - PIANO / ACCOMPANIMENT (stereo side + harmonic piano residual)
 * - BASS (low-band < 245Hz)
 * - DRUMS / TRANSIENTS (percussive spectral flux residual)
 */
class AudioStemSeparator(private val context: Context) {

    suspend fun separateUri(
        uri: Uri,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): List<SeparatedStemResult> = withContext(Dispatchers.Default) {
        onProgress("Decoding stereo audio stream...", 12)
        val decoded = withContext(Dispatchers.IO) {
            decodeStereoPcm(uri, targetSampleRate = TARGET_SR, maxDurationSec = 90.0)
        }
        if (decoded.left.size < TARGET_SR / 2) {
            throw IllegalArgumentException("Audio stream is too short for stem separation.")
        }

        coroutineContext.ensureActive()
        onProgress("Running STFT Mid-Side & spectral stem masks...", 48)
        val separated = StereoStemDsp.separateStereoPcm(
            left = decoded.left,
            right = decoded.right,
            sampleRate = decoded.sampleRate
        )

        onProgress("Writing playable WAV stems...", 82)
        val outDir = File(context.cacheDir, "stems").apply { mkdirs() }
        val stamp = System.currentTimeMillis()

        val results = withContext(Dispatchers.IO) {
            listOf(StemType.VOCALS, StemType.PIANO, StemType.BASS, StemType.DRUMS).mapNotNull { stemType ->
                val pair = separated[stemType] ?: return@mapNotNull null
                val outFile = File(outDir, "stem_${stemType.name.lowercase()}_$stamp.wav")
                StereoStemDsp.writeStereoWav(outFile, pair.first, pair.second, decoded.sampleRate)
                SeparatedStemResult(
                    stemType = stemType,
                    outputFile = outFile,
                    sampleRateHz = decoded.sampleRate
                )
            }
        }
        onProgress("Stem separation complete!", 100)
        results
    }

    private data class DecodedStereo(
        val left: FloatArray,
        val right: FloatArray,
        val sampleRate: Int
    )

    private suspend fun decodeStereoPcm(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): DecodedStereo = AppMediaCodecCoordinator.withExclusiveCodec {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            try {
                return@withExclusiveCodec decodeStereoPcmOnce(uri, targetSampleRate, maxDurationSec)
            } catch (e: MediaCodec.CodecException) {
                lastError = e
                if (attempt == 0) delay(160L) else throw e
            } catch (e: IllegalStateException) {
                lastError = e
                if (attempt == 0) delay(160L) else throw e
            }
        }
        throw lastError ?: IllegalStateException("MediaCodec stereo decode failed")
    }

    private suspend fun decodeStereoPcmOnce(
        uri: Uri,
        targetSampleRate: Int,
        maxDurationSec: Double
    ): DecodedStereo {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var codecStarted = false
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
                throw IllegalArgumentException("No audio track found.")
            }
            extractor.selectTrack(audioTrack)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var srcCh = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            var pcmEnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                format.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT

            codec = AppMediaCodecCoordinator.createPreferredAudioDecoder(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            codecStarted = true

            val maxFrames = (maxDurationSec * srcRate).toInt().coerceAtLeast(srcRate)
            val leftChunks = ArrayList<FloatArray>()
            val rightChunks = ArrayList<FloatArray>()
            var totalFrames = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idle = 0

            while (!outputDone && totalFrames < maxFrames && idle < 600) {
                coroutineContext.ensureActive()
                var progressed = false
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        progressed = true
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        if (sz < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcCh = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEnc = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        progressed = true
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val ordered = outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val ch = srcCh.coerceAtLeast(1)
                            val pair = extractStereoChunk(ordered, ch, pcmEnc)
                            if (pair != null && pair.first.isNotEmpty()) {
                                leftChunks.add(pair.first)
                                rightChunks.add(pair.second)
                                totalFrames += pair.first.size
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
                idle = if (progressed) 0 else idle + 1
            }

            val rawL = FloatArray(totalFrames)
            val rawR = FloatArray(totalFrames)
            var off = 0
            for (i in leftChunks.indices) {
                val cL = leftChunks[i]
                val cR = rightChunks[i]
                val len = min(cL.size, rawL.size - off)
                if (len > 0) {
                    System.arraycopy(cL, 0, rawL, off, len)
                    System.arraycopy(cR, 0, rawR, off, len)
                    off += len
                }
            }
            return DecodedStereo(
                left = resampleLinear(rawL, srcRate, targetSampleRate),
                right = resampleLinear(rawR, srcRate, targetSampleRate),
                sampleRate = targetSampleRate
            )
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

    private fun extractStereoChunk(ordered: ByteBuffer, ch: Int, pcmEnc: Int): Pair<FloatArray, FloatArray>? {
        return when {
            pcmEnc == AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = ordered.asFloatBuffer()
                val arr = FloatArray(fb.remaining())
                fb.get(arr)
                val fc = arr.size / ch
                if (fc <= 0) null else {
                    val l = FloatArray(fc)
                    val r = FloatArray(fc)
                    for (f in 0 until fc) {
                        val b = f * ch
                        l[f] = arr[b].coerceIn(-1f, 1f)
                        r[f] = (if (ch > 1) arr[b + 1] else arr[b]).coerceIn(-1f, 1f)
                    }
                    l to r
                }
            }
            else -> {
                val sb = ordered.asShortBuffer()
                val arr = ShortArray(sb.remaining())
                sb.get(arr)
                val fc = arr.size / ch
                if (fc <= 0) null else {
                    val l = FloatArray(fc)
                    val r = FloatArray(fc)
                    for (f in 0 until fc) {
                        val b = f * ch
                        l[f] = (arr[b] / 32768f).coerceIn(-1f, 1f)
                        r[f] = ((if (ch > 1) arr[b + 1] else arr[b]) / 32768f).coerceIn(-1f, 1f)
                    }
                    l to r
                }
            }
        }
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate <= 0 || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        return FloatArray(outLen) { i ->
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.lastIndex)
            val next = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - idx).toFloat()
            input[idx] * (1f - frac) + input[next] * frac
        }
    }

    companion object {
        const val TARGET_SR = 22050
    }
}

object StereoStemDsp {
    private const val WIN = 1024
    private const val HOP = 256

    fun separateStereoPcm(
        left: FloatArray,
        right: FloatArray,
        sampleRate: Int
    ): Map<StemType, Pair<FloatArray, FloatArray>> {
        val len = min(left.size, right.size).coerceAtLeast(WIN)
        val outVocL = FloatArray(len); val outVocR = FloatArray(len)
        val outPnoL = FloatArray(len); val outPnoR = FloatArray(len)
        val outBasL = FloatArray(len); val outBasR = FloatArray(len)
        val outDrmL = FloatArray(len); val outDrmR = FloatArray(len)
        val normAcc = FloatArray(len)

        val hann = FloatArray(WIN) { i -> (0.5 - 0.5 * cos(2.0 * PI * i / (WIN - 1))).toFloat() }
        val half = WIN / 2
        val freqPerBin = sampleRate.toDouble() / WIN.toDouble()

        val lRe = FloatArray(WIN); val lIm = FloatArray(WIN)
        val rRe = FloatArray(WIN); val rIm = FloatArray(WIN)
        val vLRe = FloatArray(WIN); val vLIm = FloatArray(WIN)
        val vRRe = FloatArray(WIN); val vRIm = FloatArray(WIN)
        val pLRe = FloatArray(WIN); val pLIm = FloatArray(WIN)
        val pRRe = FloatArray(WIN); val pRIm = FloatArray(WIN)
        val bLRe = FloatArray(WIN); val bLIm = FloatArray(WIN)
        val bRRe = FloatArray(WIN); val bRIm = FloatArray(WIN)
        val dLRe = FloatArray(WIN); val dLIm = FloatArray(WIN)
        val dRRe = FloatArray(WIN); val dRIm = FloatArray(WIN)

        var prevMidMag = FloatArray(half + 1)

        var pos = 0
        while (pos < len) {
            for (i in 0 until WIN) {
                val idx = pos + i
                val w = hann[i]
                lRe[i] = if (idx < left.size) left[idx] * w else 0f
                lIm[i] = 0f
                rRe[i] = if (idx < right.size) right[idx] * w else 0f
                rIm[i] = 0f
            }
            PolyphonicAudioAnalyzer.fftInPlace(lRe, lIm)
            PolyphonicAudioAnalyzer.fftInPlace(rRe, rIm)

            val curMidMag = FloatArray(half + 1)
            for (k in 0..half) {
                val midRe = 0.5f * (lRe[k] + rRe[k])
                val midIm = 0.5f * (lIm[k] + rIm[k])
                val sideRe = 0.5f * (lRe[k] - rRe[k])
                val sideIm = 0.5f * (lIm[k] - rIm[k])

                val midMag = hypot(midRe, midIm)
                val sideMag = hypot(sideRe, sideIm)
                curMidMag[k] = midMag

                val freq = k * freqPerBin
                // Mid-Side Wiener center mask tuned to human vocal formants (210Hz - 3.9kHz)
                val bandVocal = when {
                    freq < 180.0 || freq > 4500.0 -> 0f
                    freq < 260.0 -> ((freq - 180.0) / 80.0).toFloat()
                    freq > 3600.0 -> ((4500.0 - freq) / 900.0).toFloat()
                    else -> 1f
                }
                val centerRatio = (midMag * midMag) / (midMag * midMag + sideMag * sideMag * 2.2f + 1e-6f)
                val transientRatio = ((midMag - prevMidMag[k]).coerceAtLeast(0f) / (midMag + 1e-4f)).coerceIn(0f, 1f)

                val bassMask = when {
                    freq <= 220.0 -> 1f
                    freq <= 300.0 -> ((300.0 - freq) / 80.0).toFloat()
                    else -> 0f
                }
                val drumMask = (transientRatio * 0.85f * if (freq in 90.0..7500.0) 1f else 0.3f).coerceIn(0f, 0.9f)
                val vocalMask = (bandVocal * centerRatio * (1f - drumMask * 0.5f)).coerceIn(0f, 1f)
                val pianoMask = (1f - bassMask * 0.85f) * (1f - vocalMask * 0.78f) * (1f - drumMask * 0.45f)

                fun setSymBin(reArr: FloatArray, imArr: FloatArray, reV: Float, imV: Float) {
                    reArr[k] = reV; imArr[k] = imV
                    if (k in 1 until half) {
                        reArr[WIN - k] = reV
                        imArr[WIN - k] = -imV
                    }
                }

                // Vocals focus cleanly on Mid center channel
                setSymBin(vLRe, vLIm, midRe * vocalMask, midIm * vocalMask)
                setSymBin(vRRe, vRIm, midRe * vocalMask, midIm * vocalMask)
                // Piano keeps full stereo width + unmasked harmonic content
                setSymBin(pLRe, pLIm, (sideRe + midRe * pianoMask), (sideIm + midIm * pianoMask))
                setSymBin(pRRe, pRIm, (-sideRe + midRe * pianoMask), (-sideIm + midIm * pianoMask))
                // Bass
                setSymBin(bLRe, bLIm, lRe[k] * bassMask, lIm[k] * bassMask)
                setSymBin(bRRe, bRIm, rRe[k] * bassMask, rIm[k] * bassMask)
                // Drums
                setSymBin(dLRe, dLIm, lRe[k] * drumMask, lIm[k] * drumMask)
                setSymBin(dRRe, dRIm, rRe[k] * drumMask, rIm[k] * drumMask)
            }
            prevMidMag = curMidMag

            ifftInPlace(vLRe, vLIm); ifftInPlace(vRRe, vRIm)
            ifftInPlace(pLRe, pLIm); ifftInPlace(pRRe, pRIm)
            ifftInPlace(bLRe, bLIm); ifftInPlace(bRRe, bRIm)
            ifftInPlace(dLRe, dLIm); ifftInPlace(dRRe, dRIm)

            for (i in 0 until WIN) {
                val idx = pos + i
                if (idx >= len) break
                val w = hann[i]
                outVocL[idx] += vLRe[i] * w; outVocR[idx] += vRRe[i] * w
                outPnoL[idx] += pLRe[i] * w; outPnoR[idx] += pRRe[i] * w
                outBasL[idx] += bLRe[i] * w; outBasR[idx] += bRRe[i] * w
                outDrmL[idx] += dLRe[i] * w; outDrmR[idx] += dRRe[i] * w
                normAcc[idx] += w * w
            }
            pos += HOP
        }

        fun normalizeAcc(l: FloatArray, r: FloatArray): Pair<FloatArray, FloatArray> {
            for (i in 0 until len) {
                val n = normAcc[i].coerceAtLeast(1e-3f)
                l[i] = (l[i] / n).coerceIn(-0.98f, 0.98f)
                r[i] = (r[i] / n).coerceIn(-0.98f, 0.98f)
            }
            return l to r
        }

        return mapOf(
            StemType.VOCALS to normalizeAcc(outVocL, outVocR),
            StemType.PIANO to normalizeAcc(outPnoL, outPnoR),
            StemType.BASS to normalizeAcc(outBasL, outBasR),
            StemType.DRUMS to normalizeAcc(outDrmL, outDrmR)
        )
    }

    private fun ifftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        for (i in 0 until n) im[i] = -im[i]
        PolyphonicAudioAnalyzer.fftInPlace(re, im)
        val inv = 1f / n.toFloat()
        for (i in 0 until n) {
            re[i] *= inv
            im[i] = -im[i] * inv
        }
    }

    fun writeStereoWav(file: File, left: FloatArray, right: FloatArray, sampleRate: Int) {
        val frames = min(left.size, right.size)
        val dataBytes = frames * 4 // 2 channels * 16-bit
        FileOutputStream(file).use { out ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataBytes)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(2) // Stereo
            header.putInt(sampleRate)
            header.putInt(sampleRate * 4)
            header.putShort(4)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataBytes)
            out.write(header.array())

            val chunk = ByteBuffer.allocate(min(frames, 4096) * 4).order(ByteOrder.LITTLE_ENDIAN)
            var i = 0
            while (i < frames) {
                chunk.clear()
                val batchEnd = min(frames, i + 4096)
                while (i < batchEnd) {
                    val sL = (left[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    val sR = (right[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    chunk.putShort(sL)
                    chunk.putShort(sR)
                    i++
                }
                out.write(chunk.array(), 0, chunk.position())
            }
        }
    }
}
