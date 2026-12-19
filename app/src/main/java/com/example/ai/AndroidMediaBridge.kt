package com.example.ai

import ai.preprocessing.GrayImage
import ai.preprocessing.ImagePreprocessor
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Thin Android platform media decoder supplying pure JVM GrayImage / FloatArray PCM buffers
 * to the independent `AI/` transcription engine without modifying any legacy backup engines.
 */
object AndroidMediaBridge {

    fun decodeImageFile(file: File, maxDimensionPx: Int = 2200): GrayImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimensionPx || bounds.outHeight / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            bitmapToGray(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun decodeJpegBytes(bytes: ByteArray, maxDimensionPx: Int = 2200): GrayImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimensionPx || bounds.outHeight / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return try {
            bitmapToGray(bmp)
        } finally {
            bmp.recycle()
        }
    }

    fun rasterizePdfPages(file: File, targetWidthPx: Int, maxPages: Int): List<GrayImage> {
        val out = mutableListOf<GrayImage>()
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages.coerceAtLeast(1))
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = (page.width * scale).roundToInt().coerceIn(400, 2600)
                        val h = (page.height * scale).roundToInt().coerceIn(400, 3600)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.add(bitmapToGray(bmp))
                        bmp.recycle()
                    }
                }
            }
        }
        return out
    }

    data class DecodedMedia(
        val pcm: FloatArray,
        val sampleRate: Int,
        val isVideo: Boolean,
        val keyframes: List<GrayImage>,
        val durationMs: Long
    )

    fun decodeMediaUri(context: Context, uri: Uri, targetSampleRate: Int = 22050, maxDurationSec: Double = 180.0): DecodedMedia {
        val extractor = MediaExtractor()
        var trackIndex = -1
        var format: MediaFormat? = null
        var hasVideo = false
        var durationUs = 0L

        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/") && trackIndex < 0) {
                    trackIndex = i
                    format = f
                    if (f.containsKey(MediaFormat.KEY_DURATION)) durationUs = f.getLong(MediaFormat.KEY_DURATION)
                } else if (mime.startsWith("video/")) {
                    hasVideo = true
                    if (durationUs == 0L && f.containsKey(MediaFormat.KEY_DURATION)) durationUs = f.getLong(MediaFormat.KEY_DURATION)
                }
            }
            if (trackIndex < 0 || format == null) {
                return DecodedMedia(FloatArray(0), targetSampleRate, hasVideo, emptyList(), durationUs / 1000L)
            }

            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            val srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else 1

            extractor.selectTrack(trackIndex)
            val codec = MediaCodec.createDecoderByType(mime)
            val maxSrcSamples = (srcRate * maxDurationSec).roundToInt()
            val mono = ArrayList<Float>(minOf(maxSrcSamples, srcRate * 30))

            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var eosIn = false
                var eosOut = false

                while (!eosOut && mono.size < maxSrcSamples) {
                    if (!eosIn) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx) ?: continue
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                eosIn = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val frames = sb.remaining() / channels
                            for (fr in 0 until frames) {
                                var sum = 0f
                                for (ch in 0 until channels) sum += sb.get() / 32768f
                                mono.add(sum / channels)
                                if (mono.size >= maxSrcSamples) break
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eosOut = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            val resampled = if (srcRate == targetSampleRate || mono.isEmpty()) {
                FloatArray(mono.size) { mono[it] }
            } else {
                val ratio = srcRate.toDouble() / targetSampleRate
                val outLen = (mono.size / ratio).roundToInt().coerceAtLeast(1)
                FloatArray(outLen) { i ->
                    val srcPos = i * ratio
                    val idx0 = srcPos.toInt().coerceIn(0, mono.lastIndex)
                    val idx1 = (idx0 + 1).coerceIn(0, mono.lastIndex)
                    val frac = (srcPos - idx0).toFloat()
                    mono[idx0] * (1f - frac) + mono[idx1] * frac
                }
            }

            val keyframes = if (hasVideo) extractVideoKeyframes(context, uri, durationUs / 1000L) else emptyList()
            return DecodedMedia(resampled, targetSampleRate, hasVideo, keyframes, durationUs / 1000L)
        } finally {
            extractor.release()
        }
    }

    private fun extractVideoKeyframes(context: Context, uri: Uri, durationMs: Long): List<GrayImage> {
        val frames = mutableListOf<GrayImage>()
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val safeDur = durationMs.coerceAtLeast(2_000L)
            val stepMs = maxOf(2_500L, safeDur / 6L)
            var tMs = 500L
            while (tMs < safeDur && frames.size < 6) {
                val bmp = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val scale = minOf(1.0f, 1280f / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
                    val scaled = if (scale < 0.99f) {
                        Bitmap.createScaledBitmap(bmp, (bmp.width * scale).roundToInt(), (bmp.height * scale).roundToInt(), true)
                    } else bmp
                    frames.add(bitmapToGray(scaled))
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                }
                tMs += stepMs
            }
            frames
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun bitmapToGray(bmp: Bitmap): GrayImage {
        val w = bmp.width
        val h = bmp.height
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        return ImagePreprocessor.fromArgbPixels(argb, w, h)
    }
}
