package com.example.music.omr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import com.example.ai.AiTranscriptionReport
import com.example.ai.PianoHarmonyAnalyzer
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import com.example.music.pdf.PdfContentClassifier
import com.example.music.pdf.PdfPageContentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.*

/**
 * 100% On-Device Optical Music Recognition (OMR) AI Engine for PDF & Photo Piano Scores.
 *
 * Upgraded Conservatory Vision Pipeline:
 * - High-resolution PDF rendering (2000px width, page-by-page memory-safe luma extraction)
 * - Projection-variance deskew (-6°..+6°) for tilted sheet camera photos
 * - Integral-image adaptive thresholding tuned for anti-aliased thin staff lines
 * - Arithmetic-progression 5-line staff tracker + non-overlapping Grand Staff isolation
 * - Header glyph segmentation with 2D key-signature (#/b) & stacked time-signature digit classifier
 * - Metronome tempo OCR (`= BPM`) above System 1
 * - Stem-anchored elliptical notehead detector preserving close 2nd/3rd chord voicings
 * - Stem-tip beam & single-note flag counter, double augmentation dots, and strict 3-class accidentals
 */
class OnDeviceSheetOmrEngine(private val context: Context) {

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        if (!file.exists()) {
            throw IllegalStateException("Sheet music file not found on device.")
        }

        val allRawMeasures = mutableListOf<RawOmrMeasure>()
        var pagesScanned = 0
        var totalPagesInDoc = 1

        var pdfSummaryLabel = "PDF"
        if (isPdf) {
            onProgress("Classifying PDF structure (vector / scanned / hybrid)...", 8)
            val pdfInspection = withContext(Dispatchers.IO) {
                PdfContentClassifier.inspectFile(file)
            }
            pdfSummaryLabel = pdfInspection.summaryLabel()
            onProgress("Opening ${pdfInspection.summaryLabel()} pages for Studio Vision OMR...", 12)
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { pdf ->
                    totalPagesInDoc = pdf.pageCount.coerceAtLeast(0)
                    if (totalPagesInDoc <= 0) {
                        throw IllegalArgumentException("This PDF contains no readable pages.")
                    }
                    val maxPages = min(24, totalPagesInDoc)
                    for (pageIdx in 0 until maxPages) {
                        coroutineContext.ensureActive()
                        val pageType = pdfInspection.pageTypeFor(pageIdx)
                        val pct = 15 + ((pageIdx + 1) * 70 / maxPages.coerceAtLeast(1))
                        onProgress("Scanning ${pageType.name.lowercase()} page ${pageIdx + 1}/$maxPages...", pct)

                        val bmp = withContext(Dispatchers.IO) {
                            pdf.openPage(pageIdx).use { page ->
                                val pw = page.width.coerceAtLeast(1)
                                val ph = page.height.coerceAtLeast(1)
                                // Vector PDFs benefit from crisper thin-line resolution; scanned/hybrid balance DPI vs memory.
                                val targetW = when {
                                    pageType == PdfPageContentType.VECTOR && pw > ph -> 2600
                                    pageType == PdfPageContentType.VECTOR -> 2400
                                    pw > ph -> 2400
                                    else -> 2000
                                }
                                val targetH = ((targetW.toFloat() / pw) * ph).roundToInt().coerceIn(400, 3600)
                                Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).apply {
                                    eraseColor(android.graphics.Color.WHITE)
                                    page.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }

                        val pageW = bmp.width
                        val pageH = bmp.height
                        val luma = ByteArray(pageW * pageH)
                        val rowBuf = IntArray(pageW)
                        try {
                            for (y in 0 until pageH) {
                                bmp.getPixels(rowBuf, 0, pageW, 0, y, pageW, 1)
                                val off = y * pageW
                                for (x in 0 until pageW) {
                                    val c = rowBuf[x]
                                    val r = (c ushr 16) and 0xFF
                                    val g = (c ushr 8) and 0xFF
                                    val b = c and 0xFF
                                    luma[off + x] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
                                }
                            }
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }

                        // Skip bilinear deskew on pure digital vector PDFs so crisp engraved staff lines stay razor sharp.
                        val useDeskew = pageType != PdfPageContentType.VECTOR
                        val pageMeasures = SheetOmrAnalyzer.analyzeLumaPage(
                            lumaBytes = luma,
                            width = pageW,
                            height = pageH,
                            enableDeskew = useDeskew,
                            pageIndex = pageIdx
                        )
                        allRawMeasures.addAll(pageMeasures)
                        pagesScanned++
                    }
                }
            }
        } else {
            onProgress("Deskewing & analyzing sheet photo on device...", 25)
            val bmp = withContext(Dispatchers.IO) {
                decodeBitmap(file, maxDim = 2200)
            } ?: throw IllegalArgumentException("Unable to decode sheet image.")
            val w = bmp.width
            val h = bmp.height
            val luma = ByteArray(w * h)
            val rowBuf = IntArray(w)
            try {
                for (y in 0 until h) {
                    bmp.getPixels(rowBuf, 0, w, 0, y, w, 1)
                    val off = y * w
                    for (x in 0 until w) {
                        val c = rowBuf[x]
                        val r = (c ushr 16) and 0xFF
                        val g = (c ushr 8) and 0xFF
                        val b = c and 0xFF
                        luma[off + x] = ((r * 77 + g * 150 + b * 29) ushr 8).toByte()
                    }
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
            onProgress("Extracting staves, key signature, meter & notes...", 65)
            allRawMeasures.addAll(
                SheetOmrAnalyzer.analyzeLumaPage(
                    lumaBytes = luma,
                    width = w,
                    height = h,
                    enableDeskew = true,
                    pageIndex = 0
                )
            )
            pagesScanned = 1
        }

        if (allRawMeasures.isEmpty() || allRawMeasures.sumOf { it.notes.size } == 0) {
            throw IllegalStateException(
                "Could not detect clear musical staves in this PDF/photo. Try a sharper, well-lit image or import .mid/.musicxml."
            )
        }

        onProgress("Building Grand Staff, harmony, pedal & fingerings...", 92)
        val docAndReport = SheetOmrAnalyzer.buildScoreDocument(
            rawMeasures = allRawMeasures,
            title = title,
            sourceLabel = if (isPdf) "Studio Vision OMR · $pdfSummaryLabel ($pagesScanned/$totalPagesInDoc pages)" else "Studio Vision OMR (Sheet Photo)",
            pageCount = pagesScanned.coerceAtLeast(1)
        )
        onProgress("Complete!", 100)
        docAndReport
    }

    private fun decodeBitmap(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val exifRotation = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (exifRotation == 0f) return decoded
        val matrix = Matrix().apply { postRotate(exifRotation) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded && !decoded.isRecycled) decoded.recycle()
        return rotated
    }
}

data class DetectedStaff(
    val lineYs: List<Int>,
    val staffSpace: Float,
    val lineThickness: Int,
    val leftX: Int,
    val rightX: Int,
    val lineThicknesses: List<Int> = emptyList()
) {
    val topY: Int get() = lineYs.first()
    val bottomY: Int get() = lineYs.last()
}

data class RawOmrNote(
    val xCenter: Float,
    val yCenter: Float,
    val diatonicIndex: Int,
    val hand: Hand,
    val isHollow: Boolean,
    val hasStem: Boolean,
    val beamCount: Int = 0,
    val dotCount: Int = 0,
    val detectedAlter: Int? = null,
    val stemX: Int? = null,
    val stemIsUp: Boolean? = null,
    val confidence: Float = 0.94f,
    val isUncertain: Boolean = false,
    val isRest: Boolean = false,
    val restType: NoteType? = null,
    val clef: Clef = if (hand == Hand.RIGHT) Clef.TREBLE else Clef.BASS,
    val tieStart: Boolean = false,
    val tieStop: Boolean = false
) {
    val isDotted: Boolean get() = dotCount > 0
    val hasFlagOrBeam: Boolean get() = beamCount > 0
}

data class RawOmrMeasure(
    val notes: List<RawOmrNote>,
    val xStart: Int,
    val xEnd: Int,
    val staffSpace: Float,
    val keyFifthsHint: Int? = null,
    val timeSigHint: TimeSignature? = null,
    val tempoBpmHint: Int? = null,
    val trebleClef: Clef = Clef.TREBLE,
    val bassClef: Clef = Clef.BASS,
    val pageIndex: Int = 0,
    val yTop: Int = 0,
    val yBot: Int = 0,
    val usedFallbackBarSlicing: Boolean = false,
    val headerConflict: Boolean = false
)

data class HeaderInfo(
    val endX: Int,
    val fifths: Int?,
    val timeSignature: TimeSignature? = null,
    val tempoBpm: Int? = null,
    val clef: Clef? = null
)

private data class StemAttachment(
    val stemX: Int,
    val yTop: Int,
    val yBot: Int,
    val isUp: Boolean
)

private data class StemBeamInfo(
    val count: Int,
    val isSingleFlagOnly: Boolean
)

private data class AccidentalDetection(
    val alter: Int?,
    val uncertain: Boolean
)

object SheetOmrAnalyzer {

    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    fun analyzeGrayscalePage(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        enableDeskew: Boolean = false,
        pageIndex: Int = 0
    ): List<RawOmrMeasure> {
        if (width < 64 || height < 64 || argbPixels.size < width * height) return emptyList()
        val luma = IntArray(width * height)
        for (i in 0 until width * height) {
            val c = argbPixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (r * 77 + g * 150 + b * 29) ushr 8
        }
        return analyzeLumaIntPage(luma, width, height, enableDeskew, pageIndex)
    }

    fun analyzeLumaPage(
        lumaBytes: ByteArray,
        width: Int,
        height: Int,
        enableDeskew: Boolean = false,
        pageIndex: Int = 0
    ): List<RawOmrMeasure> {
        if (width < 64 || height < 64 || lumaBytes.size < width * height) return emptyList()
        val luma = IntArray(width * height) { lumaBytes[it].toInt() and 0xFF }
        return analyzeLumaIntPage(luma, width, height, enableDeskew, pageIndex)
    }

    private fun analyzeLumaIntPage(
        initialLuma: IntArray,
        width: Int,
        height: Int,
        enableDeskew: Boolean,
        pageIndex: Int
    ): List<RawOmrMeasure> {
        val contrasted = normalizeContrastIfLow(initialLuma)
        val luma = if (enableDeskew) deskewLumaIfTilted(contrasted, width, height) else contrasted
        val binary = binarizeAdaptive(luma, width, height)
        val staves = detectStaves(binary, width, height)
        if (staves.isEmpty()) return emptyList()

        val systems = pairIntoGrandStaves(staves, binary, width)
        val cleaned = removeIsolatedSpeckles(removeStaffLines(binary, width, height, staves), width, height)

        val measures = mutableListOf<RawOmrMeasure>()
        for (sysIdx in systems.indices) {
            val (treble, bass) = systems[sysIdx]
            val prevSysBot = if (sysIdx > 0) {
                val (pt, pb) = systems[sysIdx - 1]
                pb?.bottomY ?: pt?.bottomY ?: 0
            } else 0
            val nextSysTop = if (sysIdx + 1 < systems.size) {
                val (nt, nb) = systems[sysIdx + 1]
                nt?.topY ?: nb?.topY ?: height
            } else height

            measures.addAll(
                extractSystemMeasures(
                    cleaned = cleaned,
                    rawBinary = binary,
                    width = width,
                    height = height,
                    treble = treble,
                    bass = bass,
                    prevSystemBot = prevSysBot,
                    nextSystemTop = nextSysTop,
                    isFirstSystemOnPage = (sysIdx == 0),
                    pageIndex = pageIndex
                )
            )
        }
        return measures
    }

    private fun deskewLumaIfTilted(luma: IntArray, width: Int, height: Int): IntArray {
        val step = max(2, min(width, height) / 280)
        val sw = width / step
        val sh = height / step
        if (sw < 48 || sh < 48) return luma

        // Compute adaptive threshold so dim/warm/shaded scans still isolate dark staff ink cleanly
        var sampleSum = 0L
        var sampleCnt = 0
        val sampleStride = max(1, luma.size / 12000)
        var si = 0
        while (si < luma.size) {
            sampleSum += luma[si]
            sampleCnt++
            si += sampleStride
        }
        val pageMean = if (sampleCnt > 0) (sampleSum / sampleCnt).toInt() else 200
        val darkThresh = (pageMean * 78) / 100

        // Min-pool downsampling guarantees thin 1px anti-aliased staff lines survive for angle estimation
        val dark = BooleanArray(sw * sh)
        for (sy in 0 until sh) {
            val y0 = sy * step
            val y1 = min(height, y0 + step)
            for (sx in 0 until sw) {
                val x0 = sx * step
                val x1 = min(width, x0 + step)
                var minVal = 255
                for (yy in y0 until y1) {
                    val rowOff = yy * width
                    for (xx in x0 until x1) {
                        val v = luma[rowOff + xx]
                        if (v < minVal) minVal = v
                    }
                }
                dark[sy * sw + sx] = minVal < darkThresh
            }
        }

        fun projectionVariance(angleDeg: Double): Double {
            val rad = Math.toRadians(angleDeg)
            val sinA = sin(rad)
            val cosA = cos(rad)
            val cx = sw * 0.5
            val cy = sh * 0.5
            val rowHits = IntArray(sh)
            for (sy in 0 until sh) {
                for (sx in 0 until sw) {
                    if (!dark[sy * sw + sx]) continue
                    val ny = ((sx - cx) * sinA + (sy - cy) * cosA + cy).roundToInt()
                    if (ny in 0 until sh) rowHits[ny]++
                }
            }
            var sumSq = 0.0
            for (v in rowHits) sumSq += v.toDouble() * v.toDouble()
            return sumSq / sh
        }

        val zeroScore = projectionVariance(0.0)
        var bestAngle = 0.0
        var bestScore = zeroScore
        var a = -12.0
        while (a <= 12.01) {
            if (abs(a) >= 0.4) {
                val sc = projectionVariance(a)
                if (sc > bestScore) {
                    bestScore = sc
                    bestAngle = a
                }
            }
            a += 1.0
        }
        // Fine sub-degree pass around coarse peak for razor-sharp staff leveling
        if (abs(bestAngle) >= 0.4) {
            var fa = bestAngle - 1.0
            while (fa <= bestAngle + 1.01) {
                val sc = projectionVariance(fa)
                if (sc > bestScore) {
                    bestScore = sc
                    bestAngle = fa
                }
                fa += 0.2
            }
        }

        if (abs(bestAngle) < 0.4 || bestScore < zeroScore * 1.08) return luma

        val rad = Math.toRadians(-bestAngle)
        val cosA = cos(rad)
        val sinA = sin(rad)
        val cx = width * 0.5
        val cy = height * 0.5
        val out = IntArray(width * height) { 255 }
        for (y in 0 until height) {
            val dy = y - cy
            val outOff = y * width
            for (x in 0 until width) {
                val dx = x - cx
                val fx = dx * cosA - dy * sinA + cx
                val fy = dx * sinA + dy * cosA + cy
                val x0 = fx.toInt()
                val y0 = fy.toInt()
                if (x0 in 0 until (width - 1) && y0 in 0 until (height - 1)) {
                    val tx = fx - x0
                    val ty = fy - y0
                    val r0 = y0 * width + x0
                    val r1 = r0 + width
                    val top = luma[r0] * (1.0 - tx) + luma[r0 + 1] * tx
                    val bot = luma[r1] * (1.0 - tx) + luma[r1 + 1] * tx
                    out[outOff + x] = (top * (1.0 - ty) + bot * ty).roundToInt().coerceIn(0, 255)
                }
            }
        }
        return out
    }

    /**
     * Stretches luma dynamic range when camera photos are dim or low-contrast so thin staff lines,
     * ledger lines, and accidental stems survive binarization without altering crisp PDF pages.
     */
    private fun normalizeContrastIfLow(luma: IntArray): IntArray {
        if (luma.size < 64) return luma
        val hist = IntArray(256)
        val step = max(1, luma.size / 16000)
        var sampled = 0
        var i = 0
        while (i < luma.size) {
            hist[luma[i].coerceIn(0, 255)]++
            sampled++
            i += step
        }
        val lowTarget = (sampled * 0.02).toInt()
        val highTarget = (sampled * 0.98).toInt()
        var acc = 0
        var pLow = 0
        var pHigh = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= lowTarget) { pLow = v; break }
        }
        acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= highTarget) { pHigh = v; break }
        }
        val range = pHigh - pLow
        if (range < 24 || range >= 195) return luma
        val lut = IntArray(256) { v ->
            (((v - pLow) * 255f) / range).roundToInt().coerceIn(0, 255)
        }
        return IntArray(luma.size) { idx -> lut[luma[idx].coerceIn(0, 255)] }
    }

    /**
     * Sauvola adaptive binarization using dual integral images (local mean + local std dev).
     * Resists shadows, yellowed scans, and JPEG noise while preserving crisp thin staff lines.
     */
    private fun binarizeAdaptive(luma: IntArray, width: Int, height: Int): BooleanArray {
        val stride = width + 1
        val integralSum = LongArray((width + 1) * (height + 1))
        val integralSq = LongArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            var rowSq = 0L
            val yOff = y * width
            val iRow = (y + 1) * stride
            val prevIRow = y * stride
            for (x in 0 until width) {
                val v = luma[yOff + x].toLong()
                rowSum += v
                rowSq += v * v
                integralSum[iRow + x + 1] = integralSum[prevIRow + x + 1] + rowSum
                integralSq[iRow + x + 1] = integralSq[prevIRow + x + 1] + rowSq
            }
        }

        val radius = max(14, min(width, height) / 38)
        val k = 0.22
        val out = BooleanArray(width * height)
        for (y in 0 until height) {
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            val rowOff = y * width
            val iy0 = y0 * stride
            val iy1 = (y1 + 1) * stride
            for (x in 0 until width) {
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)
                val area = ((x1 - x0 + 1) * (y1 - y0 + 1)).toDouble()
                val sum = (integralSum[iy1 + x1 + 1] - integralSum[iy0 + x1 + 1] - integralSum[iy1 + x0] + integralSum[iy0 + x0]).toDouble()
                val sq = (integralSq[iy1 + x1 + 1] - integralSq[iy0 + x1 + 1] - integralSq[iy1 + x0] + integralSq[iy0 + x0]).toDouble()
                val mean = sum / area
                val variance = (sq / area - mean * mean).coerceAtLeast(0.0)
                val stdDev = sqrt(variance)
                val sauvola = mean * (1.0 + k * (stdDev / 128.0 - 1.0))
                val solidInkFloor = if (mean < 95.0) 80.0 else 0.0
                val threshold = max(solidInkFloor, min(228.0, sauvola))
                out[rowOff + x] = luma[rowOff + x] < threshold
            }
        }
        return out
    }

    private fun detectStaves(binary: BooleanArray, width: Int, height: Int): List<DetectedStaff> {
        val minRowInk = (width * 0.18f).toInt()
        val rowProjection = IntArray(height)
        for (y in 0 until height) {
            val rowOff = y * width
            var count = 0
            var run = 0
            var maxRun = 0
            for (x in 0 until width) {
                if (binary[rowOff + x]) {
                    count++
                    run++
                    if (run > maxRun) maxRun = run
                } else {
                    run = 0
                }
            }
            rowProjection[y] = if (maxRun >= max(20, width / 24)) count else 0
        }

        data class LineCand(val yCenter: Int, val thickness: Int, val score: Int)
        val lineCandidates = mutableListOf<LineCand>()
        var y = 0
        while (y < height) {
            if (rowProjection[y] >= minRowInk) {
                val start = y
                var peakScore = rowProjection[y]
                while (y + 1 < height && rowProjection[y + 1] >= minRowInk && (y + 1 - start) < 9) {
                    y++
                    if (rowProjection[y] > peakScore) peakScore = rowProjection[y]
                }
                val thickness = y - start + 1
                if (thickness <= max(6, width / 220)) {
                    lineCandidates.add(LineCand((start + y) / 2, thickness, peakScore))
                }
            }
            y++
        }

        val staves = mutableListOf<DetectedStaff>()
        val used = BooleanArray(lineCandidates.size)

        // Robust arithmetic-progression 5-line finder (resilient to stray horizontal hairpins/beams between staves)
        for (i in lineCandidates.indices) {
            if (used[i]) continue
            val y0 = lineCandidates[i].yCenter
            var bestChain: IntArray? = null
            var bestErr = Float.MAX_VALUE

            for (j in (i + 1) until lineCandidates.size) {
                if (used[j]) continue
                val d = (lineCandidates[j].yCenter - y0).toFloat()
                if (d < 4.0f) continue
                if (d > max(64f, height / 8f)) break

                val idxChain = IntArray(5) { -1 }
                idxChain[0] = i
                idxChain[1] = j
                var err = 0f
                var ok = true
                for (k in 2..4) {
                    val targetY = y0 + k * d
                    var bestK = -1
                    var bestDist = max(2.4f, d * 0.25f)
                    for (m in (idxChain[k - 1] + 1) until lineCandidates.size) {
                        if (used[m]) continue
                        val dist = abs(lineCandidates[m].yCenter - targetY)
                        if (dist < bestDist) {
                            bestDist = dist
                            bestK = m
                        }
                        if (lineCandidates[m].yCenter > targetY + d) break
                    }
                    if (bestK < 0) {
                        ok = false
                        break
                    }
                    idxChain[k] = bestK
                    err += bestDist
                }
                if (ok && err < bestErr) {
                    bestErr = err
                    bestChain = idxChain
                }
            }

            if (bestChain != null) {
                val ys = bestChain.map { lineCandidates[it].yCenter }
                val thicks = bestChain.map { lineCandidates[it].thickness.coerceIn(1, 6) }
                val gaps = (0..3).map { ys[it + 1] - ys[it] }
                val avgGap = gaps.average().toFloat()
                val avgThick = thicks.maxOrNull() ?: 3
                val (lx, rx) = measureStaffHorizontalBounds(binary, width, ys)
                if (rx - lx >= width * 0.25f) {
                    bestChain.forEach { used[it] = true }
                    staves.add(
                        DetectedStaff(
                            lineYs = ys,
                            staffSpace = avgGap,
                            lineThickness = avgThick,
                            leftX = lx,
                            rightX = rx,
                            lineThicknesses = thicks
                        )
                    )
                }
            }
        }
        return staves.sortedBy { it.topY }
    }

    private fun measureStaffHorizontalBounds(binary: BooleanArray, width: Int, lineYs: List<Int>): Pair<Int, Int> {
        val height = binary.size / width
        var firstX = width
        var lastX = 0
        for (x in 0 until width) {
            var hits = 0
            for (ly in lineYs) {
                if (binary[ly * width + x] ||
                    (ly > 0 && binary[(ly - 1) * width + x]) ||
                    (ly + 1 < height && binary[(ly + 1) * width + x])
                ) {
                    hits++
                }
            }
            if (hits >= 4) {
                if (x < firstX) firstX = x
                if (x > lastX) lastX = x
            }
        }
        if (firstX >= lastX) return (width / 12) to (width - width / 12)
        return firstX to lastX
    }

    private fun pairIntoGrandStaves(
        staves: List<DetectedStaff>,
        binary: BooleanArray,
        width: Int
    ): List<Pair<DetectedStaff?, DetectedStaff?>> {
        val result = mutableListOf<Pair<DetectedStaff?, DetectedStaff?>>()
        var i = 0
        while (i < staves.size) {
            val curr = staves[i]
            val next = staves.getOrNull(i + 1)
            if (next != null) {
                val gap = next.topY - curr.bottomY
                val similarSpacing = abs(curr.staffSpace - next.staffSpace) <= max(2.5f, curr.staffSpace * 0.35f)
                val alignedLeft = abs(curr.leftX - next.leftX) <= max(16f, curr.staffSpace * 2.5f)
                val validGap = gap in (curr.staffSpace * 1.2f).toInt()..(curr.staffSpace * 16f).toInt()
                if (similarSpacing && alignedLeft && validGap) {
                    // Require actual structural evidence linking the two staves (connecting left barline,
                    // right/inner full-system barline, or left piano brace) so two stacked single-staff
                    // melody systems are NOT falsely merged into a single Grand Staff.
                    val spanH = (next.bottomY - curr.topY + 1).coerceAtLeast(1)
                    val leftSearchStart = max(0, min(curr.leftX, next.leftX) - (curr.staffSpace * 2.5f).roundToInt())
                    val leftSearchEnd = min(width - 1, min(curr.leftX, next.leftX) + (curr.staffSpace * 1.1f).roundToInt())
                    val hasConnectingLeftBar = (leftSearchStart..leftSearchEnd).any { x ->
                        isVerticalBarColumn(binary, width, curr.topY, next.bottomY, spanH, x, 0.72f)
                    }
                    val rightSearchStart = max(0, max(curr.rightX, next.rightX) - (curr.staffSpace * 1.1f).roundToInt())
                    val rightSearchEnd = min(width - 1, max(curr.rightX, next.rightX) + (curr.staffSpace * 0.8f).roundToInt())
                    val hasConnectingRightBar = (rightSearchStart..rightSearchEnd).any { x ->
                        isVerticalBarColumn(binary, width, curr.topY, next.bottomY, spanH, x, 0.72f)
                    }
                    // Also accept a curved piano brace bridging the inter-staff gap on the left margin
                    val braceX0 = max(0, min(curr.leftX, next.leftX) - (curr.staffSpace * 2.8f).roundToInt())
                    val braceX1 = max(braceX0, min(curr.leftX, next.leftX) + 2)
                    var gapBraceRows = 0
                    val gapSpan = (next.topY - curr.bottomY - 1).coerceAtLeast(1)
                    for (y in (curr.bottomY + 1) until next.topY) {
                        var hit = false
                        for (x in braceX0..braceX1) {
                            if (binary[y * width + x]) {
                                hit = true
                                break
                            }
                        }
                        if (hit) gapBraceRows++
                    }
                    val hasBraceBridge = gapBraceRows >= (gapSpan * 0.65f).toInt()
                    if (hasConnectingLeftBar || hasConnectingRightBar || hasBraceBridge) {
                        result.add(curr to next)
                        i += 2
                        continue
                    }
                }
            }
            result.add(curr to null)
            i++
        }
        return result
    }

    private fun removeStaffLines(
        binary: BooleanArray,
        width: Int,
        height: Int,
        staves: List<DetectedStaff>
    ): BooleanArray {
        val out = binary.copyOf()
        for (staff in staves) {
            for (idx in staff.lineYs.indices) {
                val ly = staff.lineYs[idx]
                val lineThick = staff.lineThicknesses.getOrNull(idx) ?: staff.lineThickness
                val strictMax = max(2, lineThick)
                val yMin = max(0, ly - strictMax)
                val yMax = min(height - 1, ly + strictMax)
                for (x in staff.leftX..staff.rightX) {
                    for (y in yMin..yMax) {
                        if (!binary[y * width + x]) continue
                        var top = y
                        while (top > 0 && binary[(top - 1) * width + x] && (y - top) <= strictMax + 3) top--
                        var bot = y
                        while (bot + 1 < height && binary[(bot + 1) * width + x] && (bot - y) <= strictMax + 3) bot++
                        val vRun = bot - top + 1
                        if (vRun <= strictMax) {
                            out[y * width + x] = false
                        } else if (vRun == strictMax + 1) {
                            val leftThin = x <= 1 || !binary[y * width + (x - 2)] ||
                                ((top > 0 && !binary[(top - 1) * width + (x - 2)]) && (bot + 1 < height && !binary[(bot + 1) * width + (x - 2)]))
                            val rightThin = x >= width - 2 || !binary[y * width + (x + 2)] ||
                                ((top > 0 && !binary[(top - 1) * width + (x + 2)]) && (bot + 1 < height && !binary[(bot + 1) * width + (x + 2)]))
                            if (leftThin && rightThin) {
                                out[y * width + x] = false
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    /**
     * Removes isolated 1-pixel paper grain / JPEG specks (0 or 1 dark 8-neighbors) after staff removal
     * without affecting thin stems, augmentation dots, or notehead rims.
     */
    private fun removeIsolatedSpeckles(binary: BooleanArray, width: Int, height: Int): BooleanArray {
        val out = binary.copyOf()
        for (y in 1 until (height - 1)) {
            val rowOff = y * width
            for (x in 1 until (width - 1)) {
                val idx = rowOff + x
                if (!binary[idx]) continue
                var neighbors = 0
                if (binary[idx - width - 1]) neighbors++
                if (binary[idx - width]) neighbors++
                if (binary[idx - width + 1]) neighbors++
                if (binary[idx - 1]) neighbors++
                if (binary[idx + 1]) neighbors++
                if (binary[idx + width - 1]) neighbors++
                if (binary[idx + width]) neighbors++
                if (binary[idx + width + 1]) neighbors++
                if (neighbors <= 1) out[idx] = false
            }
        }
        return out
    }

    private fun extractSystemMeasures(
        cleaned: BooleanArray,
        rawBinary: BooleanArray,
        width: Int,
        height: Int,
        treble: DetectedStaff?,
        bass: DetectedStaff?,
        prevSystemBot: Int,
        nextSystemTop: Int,
        isFirstSystemOnPage: Boolean,
        pageIndex: Int = 0
    ): List<RawOmrMeasure> {
        val topRef = treble ?: bass ?: return emptyList()
        val d = topRef.staffSpace
        val leftX = min(treble?.leftX ?: Int.MAX_VALUE, bass?.leftX ?: Int.MAX_VALUE)
        val rightX = max(treble?.rightX ?: 0, bass?.rightX ?: 0)
        if (leftX >= rightX) return emptyList()

        val sysTop = (treble?.topY ?: bass!!.topY)
        val sysBot = (bass?.bottomY ?: treble!!.bottomY)
        val sysHeight = (sysBot - sysTop + 1).coerceAtLeast(1)

        // Require an unbroken continuous vertical barline (prevents aligned chord notes + stems from making false barlines)
        val barXs = mutableListOf<Int>()
        val trebleH = treble?.let { (it.bottomY - it.topY + 1).coerceAtLeast(1) } ?: 1
        var x = leftX
        while (x <= rightX) {
            val isBarCol = isVerticalBarColumn(rawBinary, width, sysTop, sysBot, sysHeight, x) ||
                (bass == null && treble != null && isVerticalBarColumn(rawBinary, width, treble.topY, treble.bottomY, trebleH, x))
            if (isBarCol) {
                val startX = x
                while (x + 1 <= rightX && (
                        isVerticalBarColumn(rawBinary, width, sysTop, sysBot, sysHeight, x + 1, 0.78f) ||
                            (bass == null && treble != null && isVerticalBarColumn(rawBinary, width, treble.topY, treble.bottomY, trebleH, x + 1, 0.80f))
                        )
                ) {
                    x++
                }
                val barWidth = x - startX + 1
                val barCenter = (startX + x) / 2
                val looksLikeNoteStem = bass == null && treble != null &&
                    hasAttachedNoteheadOnStem(cleaned, width, height, treble, barCenter, d)
                if (barWidth <= max(5, (d * 0.45f).roundToInt()) && !looksLikeNoteStem) {
                    barXs.add(barCenter)
                }
            }
            x++
        }

        val trebleHeader = treble?.let { detectHeader(cleaned, width, height, it, barXs) }
        val bassHeader = bass?.let { detectHeader(cleaned, width, height, it, barXs) }
        val tempoBpm = if (isFirstSystemOnPage && treble != null) {
            detectTempoBpmAboveStaff(cleaned, width, height, treble)
        } else null

        val headerConflict = trebleHeader?.fifths != null && bassHeader?.fifths != null &&
            trebleHeader.fifths != bassHeader.fifths
        val headerFifths = when {
            trebleHeader?.fifths != null && bassHeader?.fifths != null && trebleHeader.fifths == bassHeader.fifths ->
                trebleHeader.fifths
            headerConflict -> null // Conflicting RH/LH key signatures: retain uncertainty rather than silently picking one
            trebleHeader?.fifths != null -> trebleHeader.fifths
            else -> bassHeader?.fifths
        }
        val headerTimeSig = when {
            trebleHeader?.timeSignature != null && bassHeader?.timeSignature != null &&
                trebleHeader.timeSignature != bassHeader.timeSignature -> null
            else -> trebleHeader?.timeSignature ?: bassHeader?.timeSignature
        }
        // Single-staff systems respect detected clef (Bass-only staff -> LEFT/F clef, not hardcoded Treble!)
        val topStaffClef = trebleHeader?.clef ?: Clef.TREBLE
        val bottomStaffClef = bassHeader?.clef ?: Clef.BASS

        val defaultStart = leftX + (d * 5.2f).roundToInt()
        val maxHeaderEnd = max(trebleHeader?.endX ?: 0, bassHeader?.endX ?: 0)
        val headerStart = maxHeaderEnd + (d * 0.55f).roundToInt()
        val contentStart = max(defaultStart, headerStart)
            .coerceAtMost(leftX + (d * 25f).roundToInt())
            .coerceAtMost(rightX - 10)

        val filteredBars = mutableListOf<Int>()
        for (bx in barXs) {
            if (bx <= contentStart + (d * 2.5f).roundToInt()) continue
            if (filteredBars.isEmpty() || bx - filteredBars.last() > (d * 4.5f).roundToInt()) {
                filteredBars.add(bx)
            }
        }

        val measureBounds = mutableListOf<Pair<Int, Int>>()
        var prevX = contentStart
        for (bx in filteredBars) {
            if (bx - prevX > (d * 4.0f).roundToInt()) {
                measureBounds.add(prevX to bx)
            }
            prevX = bx
        }
        if (rightX - prevX > (d * 4.5f).roundToInt()) {
            measureBounds.add(prevX to rightX)
        }

        var usedFallbackBarSlicing = false
        if (measureBounds.isEmpty()) {
            // Keep the full system measure intact if barlines were missed — never invent fake equal-width bars
            // silently without flagging the region uncertain.
            usedFallbackBarSlicing = true
            if (rightX - contentStart > (d * 3f).roundToInt()) {
                measureBounds.add(contentStart to rightX)
            }
        }

        // Compute non-overlapping vertical bounds for treble & bass staves
        val midGapY = if (treble != null && bass != null) {
            ((treble.bottomY + bass.topY) * 0.5f).roundToInt()
        } else null

        val trebleYTop = treble?.let {
            max(prevSystemBot + (d * 1.4f).roundToInt(), it.topY - (d * 2.75f).roundToInt()).coerceAtLeast(0)
        } ?: 0
        val trebleYBot = treble?.let {
            val maxExt = it.bottomY + (d * 3.0f).roundToInt()
            val bounded = if (midGapY != null) min(maxExt, midGapY + (d * 0.25f).roundToInt()) else maxExt
            bounded.coerceAtMost(height - 1)
        } ?: 0

        val bassYTop = bass?.let {
            val minExt = it.topY - (d * 3.0f).roundToInt()
            val bounded = if (midGapY != null) max(minExt, midGapY - (d * 0.25f).roundToInt()) else minExt
            bounded.coerceAtLeast(0)
        } ?: 0
        val bassYBot = bass?.let {
            min(nextSystemTop - (d * 1.4f).roundToInt(), it.bottomY + (d * 3.4f).roundToInt()).coerceAtMost(height - 1)
        } ?: 0

        val stemless = stripVerticalStems(cleaned, width, height, sysTop, sysBot, d)

        val outMeasures = mutableListOf<RawOmrMeasure>()
        for ((measureIdx, bounds) in measureBounds.withIndex()) {
            val (mx0, mx1) = bounds
            val measureNotes = mutableListOf<RawOmrNote>()
            if (treble != null && trebleYTop < trebleYBot) {
                val topHand = if (bass == null && topStaffClef == Clef.BASS) Hand.LEFT else Hand.RIGHT
                val topDetectedNotes = detectNotesInStaffMeasure(
                    stemless = stemless,
                    cleanedWithStems = cleaned,
                    width = width,
                    height = height,
                    staff = treble,
                    hand = topHand,
                    clef = topStaffClef,
                    xStart = mx0,
                    xEnd = mx1,
                    ySearchTop = trebleYTop,
                    ySearchBot = trebleYBot
                )
                val topDetectedRests = detectRestsInStaffMeasure(
                    cleanedWithStems = cleaned,
                    stemless = stemless,
                    width = width,
                    height = height,
                    staff = treble,
                    hand = topHand,
                    clef = topStaffClef,
                    xStart = mx0,
                    xEnd = mx1,
                    existingNotes = topDetectedNotes
                )
                val topWithTies = detectTiesInStaffMeasure(stemless, width, height, topDetectedNotes, d)
                measureNotes.addAll(topWithTies)
                measureNotes.addAll(topDetectedRests)
            }
            if (bass != null && bassYTop < bassYBot) {
                val botDetectedNotes = detectNotesInStaffMeasure(
                    stemless = stemless,
                    cleanedWithStems = cleaned,
                    width = width,
                    height = height,
                    staff = bass,
                    hand = Hand.LEFT,
                    clef = bottomStaffClef,
                    xStart = mx0,
                    xEnd = mx1,
                    ySearchTop = bassYTop,
                    ySearchBot = bassYBot
                )
                val botDetectedRests = detectRestsInStaffMeasure(
                    cleanedWithStems = cleaned,
                    stemless = stemless,
                    width = width,
                    height = height,
                    staff = bass,
                    hand = Hand.LEFT,
                    clef = bottomStaffClef,
                    xStart = mx0,
                    xEnd = mx1,
                    existingNotes = botDetectedNotes
                )
                val botWithTies = detectTiesInStaffMeasure(stemless, width, height, botDetectedNotes, d)
                measureNotes.addAll(botWithTies)
                measureNotes.addAll(botDetectedRests)
            }
            outMeasures.add(
                RawOmrMeasure(
                    notes = measureNotes,
                    xStart = mx0,
                    xEnd = mx1,
                    staffSpace = d,
                    keyFifthsHint = if (measureIdx == 0) headerFifths else null,
                    timeSigHint = if (measureIdx == 0) headerTimeSig else null,
                    tempoBpmHint = if (measureIdx == 0) tempoBpm else null,
                    trebleClef = topStaffClef,
                    bassClef = bottomStaffClef,
                    pageIndex = pageIndex,
                    yTop = sysTop,
                    yBot = sysBot,
                    usedFallbackBarSlicing = usedFallbackBarSlicing,
                    headerConflict = headerConflict || (
                        trebleHeader?.timeSignature != null &&
                            bassHeader?.timeSignature != null &&
                            trebleHeader.timeSignature != bassHeader.timeSignature
                        )
                )
            )
        }
        return outMeasures
    }

    private fun isVerticalBarColumn(
        rawBinary: BooleanArray,
        width: Int,
        yTop: Int,
        yBot: Int,
        spanH: Int,
        x: Int,
        minFrac: Float = 0.85f
    ): Boolean {
        var darkCount = 0
        var longestRun = 0
        var curRun = 0
        var gapTol = 0
        for (y in yTop..yBot) {
            if (rawBinary[y * width + x]) {
                darkCount++
                curRun += 1 + gapTol
                gapTol = 0
                if (curRun > longestRun) longestRun = curRun
            } else if (curRun > 0 && gapTol == 0 && y + 1 <= yBot && rawBinary[(y + 1) * width + x]) {
                gapTol = 1
            } else {
                curRun = 0
                gapTol = 0
            }
        }
        return darkCount >= (spanH * minFrac).toInt() && longestRun >= (spanH * (minFrac - 0.03f)).toInt()
    }

    private fun hasAttachedNoteheadOnStem(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        staff: DetectedStaff,
        barX: Int,
        d: Float
    ): Boolean {
        val y0 = (staff.topY - (d * 0.6f).roundToInt()).coerceAtLeast(0)
        val y1 = (staff.bottomY + (d * 0.6f).roundToInt()).coerceAtMost(height - 1)
        val minW = max(4, (d * 0.55f).roundToInt())
        val minH = max(4, (d * 0.45f).roundToInt())
        val maxSide = (d * 1.35f).roundToInt().coerceAtLeast(8)

        for (dir in intArrayOf(-1, 1)) {
            var y = y0
            while (y <= y1) {
                var run = 0
                for (dx in 2..maxSide) {
                    val px = barX + dir * dx
                    if (px !in 0 until width) break
                    if (cleaned[y * width + px]) run++ else break
                }
                if (run >= minW) {
                    var thickRows = 1
                    var yy = y + 1
                    while (yy <= y1) {
                        var r = 0
                        for (dx in 2..maxSide) {
                            val px = barX + dir * dx
                            if (px !in 0 until width) break
                            if (cleaned[yy * width + px]) r++ else break
                        }
                        if (r >= minW - 1) {
                            thickRows++
                            yy++
                        } else break
                    }
                    if (thickRows >= minH) return true
                    y = yy + 1
                } else {
                    y++
                }
            }
        }
        return false
    }

    private fun detectHeader(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        staff: DetectedStaff,
        barXs: List<Int>
    ): HeaderInfo {
        val d = staff.staffSpace
        val fallback = HeaderInfo(staff.leftX + (d * 5.2f).roundToInt(), null, null)
        val firstInnerBar = barXs.firstOrNull { it > staff.leftX + (d * 5.5f).roundToInt() }
        val maxSearchEnd = min(
            min(staff.rightX, width - 1),
            min(staff.leftX + (d * 25f).roundToInt(), (firstInnerBar ?: Int.MAX_VALUE) - (d * 1.2f).roundToInt())
        )
        val xFrom = staff.leftX.coerceIn(0, width - 1)
        if (xFrom >= maxSearchEnd) return fallback

        val yTop = max(0, staff.topY - (d * 1.15f).roundToInt())
        val yBot = min(height - 1, staff.bottomY + (d * 1.15f).roundToInt())

        // minGap ~ 0.30*d bridges the 1-2px break between a flat's vertical stem and its curved belly after staff removal
        val minGap = max(3, (d * 0.30f).roundToInt())

        data class RawGroup(val x0: Int, val x1: Int)

        val rawGroups = mutableListOf<RawGroup>()
        var gx0 = -1
        var lastInk = -1
        for (x in xFrom..maxSearchEnd) {
            var has = false
            for (y in yTop..yBot) {
                if (cleaned[y * width + x]) {
                    has = true
                    break
                }
            }
            if (has) {
                if (gx0 < 0) gx0 = x
                lastInk = x
            } else if (gx0 >= 0 && x - lastInk >= minGap) {
                rawGroups.add(RawGroup(gx0, lastInk))
                gx0 = -1
            }
        }
        if (gx0 >= 0) rawGroups.add(RawGroup(gx0, lastInk))
        if (rawGroups.isEmpty()) return fallback

        // Skip left system barline and curved piano brace ('{', may reach 1.5*d wide on grand staves) before Clef
        var idx = 0
        while (idx < rawGroups.size) {
            val g = rawGroups[idx]
            val gw = g.x1 - g.x0 + 1
            if (gw < (d * 1.15f).roundToInt()) {
                idx++
                continue
            }
            // Check if a flush-left group continues down below the staff toward bass (Grand Staff brace)
            val atLeftEdge = g.x0 <= staff.leftX + max(4, (d * 0.55f).roundToInt())
            if (atLeftEdge && gw <= d * 2.2f) {
                val belowBotY0 = min(height - 1, staff.bottomY + (d * 1.6f).roundToInt())
                val belowBotY1 = min(height - 1, staff.bottomY + (d * 3.0f).roundToInt())
                var braceTail = false
                if (belowBotY0 < belowBotY1) {
                    for (y in belowBotY0..belowBotY1) {
                        for (x in g.x0..g.x1) {
                            if (cleaned[y * width + x]) {
                                braceTail = true
                                break
                            }
                        }
                        if (braceTail) break
                    }
                }
                if (braceTail) {
                    idx++
                    continue
                }
            }
            break
        }
        if (idx >= rawGroups.size) return fallback

        val clef = rawGroups[idx]
        val clefW = clef.x1 - clef.x0 + 1
        if (clefW < d * 1.0f || clefW > d * 6.5f) return fallback

        val detectedClef = detectClefType(cleaned, width, height, staff, clef.x0, clef.x1, d)

        var endX = clef.x1
        var prevEnd = clef.x1
        var sharps = 0
        var flats = 0
        var detectedTimeSig: TimeSignature? = null
        idx++

        // Bass clef includes two small flanking dots around line 1 (F3); skip them so they are not misread as a sharp
        if (detectedClef == Clef.BASS && idx < rawGroups.size) {
            val g = rawGroups[idx]
            val gw = g.x1 - g.x0 + 1
            val gap = g.x0 - prevEnd
            if (gw <= (d * 0.75f).roundToInt() && gap <= (d * 0.95f).roundToInt()) {
                val f3Y = staff.lineYs[1]
                var aboveInk = 0
                var belowInk = 0
                var maxColRun = 0
                for (cx in g.x0..g.x1) {
                    var run = 0
                    for (y in max(0, staff.lineYs[0] - 2)..min(height - 1, staff.lineYs[2] + 2)) {
                        if (cleaned[y * width + cx]) {
                            run++
                            if (run > maxColRun) maxColRun = run
                            if (y < f3Y - 1) aboveInk++
                            else if (y > f3Y + 1) belowInk++
                        } else {
                            run = 0
                        }
                    }
                }
                if (aboveInk >= 4 && belowInk >= 4 && maxColRun < (d * 0.85f).roundToInt()) {
                    endX = g.x1
                    prevEnd = g.x1
                    idx++
                }
            }
        }

        while (idx < rawGroups.size && detectedTimeSig == null) {
            val g = rawGroups[idx]
            val gap = g.x0 - prevEnd
            val gw = g.x1 - g.x0 + 1
            if (gap > d * 2.2f) break

            // Inspect vertical span & internal ink of this group within staff bounds [topY-1.25d .. bottomY+1.25d]
            var gy0 = Int.MAX_VALUE
            var gy1 = -1
            for (y in max(0, staff.topY - (d * 1.25f).roundToInt())..min(height - 1, staff.bottomY + (d * 1.25f).roundToInt())) {
                for (x in g.x0..g.x1) {
                    if (cleaned[y * width + x]) {
                        if (y < gy0) gy0 = y
                        if (y > gy1) gy1 = y
                    }
                }
            }
            if (gy1 < gy0) break
            val gh = gy1 - gy0 + 1

            // Check stacked Time Signature digits (supports 2/4, 3/4, 4/4, 5/4, 6/8, 9/8, 12/8, 2/2, 3/8, 7/8)
            val looksLikeStackedTime = gh >= d * 3.1f &&
                gw in (d * 0.72f).toInt()..(d * 3.5f).toInt() &&
                gy0 >= staff.lineYs[0] - d * 0.60f &&
                gy0 <= staff.lineYs[0] + d * 0.75f &&
                gy1 <= staff.lineYs[4] + d * 0.60f &&
                gy1 >= staff.lineYs[4] - d * 0.75f &&
                hasMiddleHorizontalSplit(cleaned, width, g.x0, g.x1, staff.lineYs[2], d) &&
                topAndBottomHorizontallyAligned(cleaned, width, g.x0, g.x1, gy0, staff.lineYs[2], gy1, d)

            if (looksLikeStackedTime) {
                detectedTimeSig = classifyStackedTimeSignature(
                    cleaned = cleaned,
                    width = width,
                    x0 = g.x0,
                    x1 = g.x1,
                    topY = gy0,
                    midY = staff.lineYs[2],
                    botY = gy1,
                    d = d
                )
                endX = g.x1
                break
            }

            // Common time 'C' (4/4) or Cut time '¢' (2/2) centered around middle staff line
            val looksLikeCommonTime = gw in (d * 1.0f).toInt()..(d * 2.4f).toInt() &&
                gh in (d * 1.65f).toInt()..(d * 3.4f).toInt() &&
                abs((gy0 + gy1) * 0.5f - staff.lineYs[2]) <= d * 0.55f &&
                isOpenRightCShape(cleaned, width, g.x0, g.x1, gy0, gy1)
            if (looksLikeCommonTime) {
                val isCut = hasVerticalCutSlash(cleaned, width, g.x0, g.x1, gy0, gy1, d)
                detectedTimeSig = if (isCut) TimeSignature(2, 2) else TimeSignature(4, 4)
                endX = g.x1
                break
            }

            // Key Signature Accidental (single or adjacent cluster e.g. Ab4 + Db5 flats with ~3px gap)
            if (gw <= d * 6.5f) {
                val subBoxes = splitTouchClusterByValleys(cleaned, width, g.x0, g.x1, gy0, gy1, d * 0.85f)
                var validAll = true
                for ((sx0, sx1) in subBoxes) {
                    val sw = sx1 - sx0 + 1
                    if (sw > d * 1.55f || sw < max(3, (d * 0.32f).roundToInt())) {
                        validAll = false
                        break
                    }
                    // Compute per-slice vertical span so staggered flats (e.g. Ab4 + Db5) keep individual height ~2.3*d
                    var sy0 = Int.MAX_VALUE
                    var sy1 = -1
                    for (y in gy0..gy1) {
                        for (x in sx0..sx1) {
                            if (cleaned[y * width + x]) {
                                if (y < sy0) sy0 = y
                                if (y > sy1) sy1 = y
                            }
                        }
                    }
                    val sh = sy1 - sy0 + 1
                    if (sh !in (d * 1.35f).toInt()..(d * 3.35f).toInt()) {
                        validAll = false
                        break
                    }
                    val accType = classifyKeyAccidental(cleaned, width, height, sx0, sx1, sy0, sy1, d)
                    when (accType) {
                        -1 -> flats++
                        1 -> sharps++
                        else -> validAll = false
                    }
                }
                if (!validAll) break
                endX = g.x1
                prevEnd = g.x1
                idx++
            } else {
                break
            }
        }

        val count = sharps + flats
        val fifths = when {
            count == 0 -> 0
            count > 7 -> null
            flats >= sharps -> -flats
            else -> sharps
        }
        return HeaderInfo(endX = endX, fifths = fifths, timeSignature = detectedTimeSig, clef = detectedClef)
    }

    /**
     * Distinguishes Treble (G) vs Bass (F) clef from glyph geometry around the 5 staff lines:
     * - Treble clef extends above top line and below bottom line.
     * - Bass clef starts near top line, terminates before/at bottom line, and carries heavier upper-half ink + two F-line dots.
     */
    private fun detectClefType(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        staff: DetectedStaff,
        x0: Int,
        x1: Int,
        d: Float
    ): Clef {
        val yMin = max(0, staff.topY - (d * 1.9f).roundToInt())
        val yMax = min(height - 1, staff.bottomY + (d * 1.9f).roundToInt())
        var gy0 = yMax
        var gy1 = yMin
        var topExtInk = 0
        var botExtInk = 0
        var upperInk = 0
        var lowerInk = 0
        val midY = staff.lineYs[2]

        for (y in yMin..yMax) {
            for (x in x0..x1) {
                if (!cleaned[y * width + x]) continue
                if (y < gy0) gy0 = y
                if (y > gy1) gy1 = y
                if (y < staff.topY - max(2, (d * 0.35f).roundToInt())) topExtInk++
                if (y > staff.bottomY + max(2, (d * 0.35f).roundToInt())) botExtInk++
                if (y < midY) upperInk++ else lowerInk++
            }
        }
        val gh = gy1 - gy0 + 1
        // Classic Treble clef reaches well above line 0 and/or below line 4 (~5.5..7.5 * d)
        if (topExtInk >= max(4, (d * 0.45f).roundToInt()) || botExtInk >= max(4, (d * 0.45f).roundToInt()) || gh > d * 4.9f) {
            return Clef.TREBLE
        }
        // Check for two small Bass clef dots immediately to the right of the curl flanking line 1 (F3)
        val dotX0 = (x1 + 2).coerceAtMost(width - 1)
        val dotX1 = (x1 + (d * 1.35f).roundToInt()).coerceAtMost(width - 1)
        var upperDotInk = 0
        var lowerDotInk = 0
        if (dotX0 < dotX1) {
            val uY0 = (staff.lineYs[0] + d * 0.15f).roundToInt().coerceIn(0, height - 1)
            val uY1 = (staff.lineYs[1] - d * 0.10f).roundToInt().coerceIn(0, height - 1)
            val lY0 = (staff.lineYs[1] + d * 0.10f).roundToInt().coerceIn(0, height - 1)
            val lY1 = (staff.lineYs[2] - d * 0.10f).roundToInt().coerceIn(0, height - 1)
            for (y in uY0..uY1) for (x in dotX0..dotX1) if (cleaned[y * width + x]) upperDotInk++
            for (y in lY0..lY1) for (x in dotX0..dotX1) if (cleaned[y * width + x]) lowerDotInk++
        }
        if (upperDotInk >= 3 && lowerDotInk >= 3) return Clef.BASS
        // Compact upper-heavy glyph stopping above bottom line 4 -> Bass clef
        if (gy1 <= staff.bottomY - d * 0.25f && upperInk >= lowerInk * 1.15f) return Clef.BASS
        // Symmetric C-clef (Alto centered on line 2 / Tenor centered on line 1): exact staff height, double left bar, balanced top/bottom
        val w = (x1 - x0 + 1).coerceAtLeast(1)
        if (abs(gy0 - staff.topY) <= d * 0.45f && abs(gy1 - staff.bottomY) <= d * 0.45f && w.toFloat() in d * 1.25f..d * 2.85f) {
            var leftBarInk = 0
            for (y in staff.topY..staff.bottomY) {
                for (x in x0..(x0 + max(2, (w * 0.25f).roundToInt())).coerceAtMost(x1)) {
                    if (cleaned[y * width + x]) leftBarInk++
                }
            }
            val ratio = if (max(upperInk, lowerInk) > 0) min(upperInk, lowerInk).toFloat() / max(upperInk, lowerInk) else 0f
            val leftBarDensity = leftBarInk.toFloat() / ((staff.bottomY - staff.topY + 1) * max(3, (w * 0.25f).roundToInt()))
            if (ratio >= 0.72f && leftBarDensity >= 0.62f) {
                return if (abs((gy0 + gy1) * 0.5f - staff.lineYs[1]) < abs((gy0 + gy1) * 0.5f - staff.lineYs[2]) - d * 0.25f) {
                    Clef.TENOR
                } else {
                    Clef.ALTO
                }
            }
        }
        return Clef.TREBLE
    }

    private fun hasVerticalCutSlash(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int,
        d: Float
    ): Boolean {
        val midX = (x0 + x1) / 2
        val spanH = (y1 - y0 + 1).coerceAtLeast(1)
        for (x in (midX - max(2, (d * 0.22f).roundToInt()))..(midX + max(2, (d * 0.22f).roundToInt()))) {
            if (x !in 0 until width) continue
            var dark = 0
            for (y in y0..y1) if (cleaned[y * width + x]) dark++
            if (dark >= (spanH * 0.78f).toInt()) return true
        }
        return false
    }

    private fun topAndBottomHorizontallyAligned(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        topY: Int,
        midStaffY: Int,
        botY: Int,
        d: Float
    ): Boolean {
        var topSumX = 0L
        var topCnt = 0L
        var botSumX = 0L
        var botCnt = 0L
        for (y in topY until midStaffY) {
            for (x in x0..x1) {
                if (cleaned[y * width + x]) {
                    topSumX += x
                    topCnt++
                }
            }
        }
        for (y in (midStaffY + 1)..botY) {
            for (x in x0..x1) {
                if (cleaned[y * width + x]) {
                    botSumX += x
                    botCnt++
                }
            }
        }
        if (topCnt < 6 || botCnt < 6) return false
        val topMean = topSumX.toFloat() / topCnt
        val botMean = botSumX.toFloat() / botCnt
        return abs(topMean - botMean) <= d * 0.55f
    }

    private fun hasMiddleHorizontalSplit(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        midStaffY: Int,
        d: Float
    ): Boolean {
        val w = (x1 - x0 + 1).coerceAtLeast(1)
        val maxNoise = max(3, (w * 0.42f).roundToInt())
        val scanMin = max(0, midStaffY - (d * 0.48f).roundToInt())
        val scanMax = midStaffY + (d * 0.48f).roundToInt()
        for (y in scanMin..scanMax) {
            var rowInk = 0
            for (x in x0..x1) {
                if (cleaned[y * width + x]) rowInk++
            }
            if (rowInk <= maxNoise) return true
        }
        return false
    }

    private fun isOpenRightCShape(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int
    ): Boolean {
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        if (w < 6 || h < 8) return false
        var leftEdgeInk = 0
        var rightMidInk = 0
        val midY0 = y0 + (h * 0.35f).roundToInt()
        val midY1 = y0 + (h * 0.65f).roundToInt()
        for (y in midY0..midY1) {
            for (x in x0..(x0 + w / 3)) if (cleaned[y * width + x]) leftEdgeInk++
            for (x in (x1 - w / 3)..x1) if (cleaned[y * width + x]) rightMidInk++
        }
        return leftEdgeInk > rightMidInk * 3 + 4
    }

    private fun splitTouchClusterByValleys(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int,
        d: Float
    ): List<Pair<Int, Int>> {
        val w = x1 - x0 + 1
        if (w <= (d * 1.25f).roundToInt()) return listOf(x0 to x1)

        // Find near-zero vertical ink projection columns (<= 1 pixel) separated by >= 0.45*d
        val colCounts = IntArray(w) { dx ->
            var cnt = 0
            for (y in y0..y1) if (cleaned[y * width + (x0 + dx)]) cnt++
            cnt
        }
        val minSymW = max(3, (d * 0.48f).roundToInt())
        val splits = mutableListOf<Int>()
        var lastSplit = 0
        for (dx in minSymW until (w - minSymW)) {
            if (colCounts[dx] <= 1 && dx - lastSplit >= minSymW) {
                splits.add(x0 + dx)
                lastSplit = dx
            }
        }
        if (splits.isEmpty()) return listOf(x0 to x1)

        val result = mutableListOf<Pair<Int, Int>>()
        var start = x0
        for (sp in splits) {
            if (sp - start >= minSymW) result.add(start to (sp - 1))
            start = sp + 1
        }
        if (x1 - start + 1 >= minSymW) result.add(start to x1)
        return if (result.isEmpty()) listOf(x0 to x1) else result
    }

    /**
     * Classifies a key signature glyph strictly as Flat (-1) or Sharp (+1), or null if ambiguous.
     */
    private fun classifyKeyAccidental(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        x0: Int,
        x1: Int,
        ySearchTop: Int,
        ySearchBot: Int,
        d: Float
    ): Int? {
        // Compute tight vertical bounds for THIS accidental column slice
        var gy0 = Int.MAX_VALUE
        var gy1 = -1
        for (y in max(0, ySearchTop)..min(height - 1, ySearchBot)) {
            for (x in x0..x1) {
                if (cleaned[y * width + x]) {
                    if (y < gy0) gy0 = y
                    if (y > gy1) gy1 = y
                }
            }
        }
        if (gy1 <= gy0) return null
        val gh = gy1 - gy0 + 1
        val gw = x1 - x0 + 1
        if (gh < d * 1.3f || gw < 3) return null

        val midY = (gy0 + gy1) / 2
        val midX = (x0 + x1) / 2
        var topLeft = 0
        var topRight = 0
        var botLeft = 0
        var botRight = 0
        for (y in gy0..gy1) {
            for (x in x0..x1) {
                if (cleaned[y * width + x]) {
                    if (y < midY) {
                        if (x <= midX) topLeft++ else topRight++
                    } else {
                        if (x <= midX) botLeft++ else botRight++
                    }
                }
            }
        }
        val upper = topLeft + topRight
        val lower = botLeft + botRight
        if (upper + lower < 8) return null

        // Flat (b): tall vertical stem on left (empty top-right), rounded belly at bottom-right
        if (topRight <= topLeft * 0.42f && lower >= upper * 1.20f) return -1
        // Sharp (#): symmetric vertical bars spanning top & bottom on both halves
        if (topRight >= topLeft * 0.45f && botLeft >= botRight * 0.40f && min(upper, lower) >= max(upper, lower) * 0.50f) {
            return 1
        }
        return null
    }

    private fun classifyStackedTimeSignature(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        topY: Int,
        midY: Int,
        botY: Int,
        d: Float
    ): TimeSignature? {
        val boxW = x1 - x0 + 1
        // Support 2-digit numerators like 12/8 when top row is significantly wider than 1 digit
        val topSub = if (boxW >= d * 1.55f) {
            splitTouchClusterByValleys(cleaned, width, x0, x1, topY, midY - 1, d * 0.65f)
        } else listOf(x0 to x1)
        val topDigit = if (topSub.size == 2) {
            val d1 = classifyDigitInBox(cleaned, width, topSub[0].first, topSub[0].second, topY, midY - 1, listOf(1))
            val d2 = classifyDigitInBox(cleaned, width, topSub[1].first, topSub[1].second, topY, midY - 1, listOf(0, 2, 4, 6))
            if (d1 != null && d2 != null) d1 * 10 + d2 else classifyDigitInBox(cleaned, width, x0, x1, topY, midY - 1, listOf(2, 3, 4, 5, 6, 7, 9))
        } else {
            classifyDigitInBox(cleaned, width, x0, x1, topY, midY - 1, listOf(2, 3, 4, 5, 6, 7, 9))
        }
        val botDigit = classifyDigitInBox(cleaned, width, x0, x1, midY + 1, botY, listOf(2, 4, 8, 16))
        if (topDigit == null || botDigit == null) return TimeSignature(4, 4)
        return TimeSignature(topDigit, botDigit)
    }

    private fun classifyDigitInBox(
        cleaned: BooleanArray,
        width: Int,
        x0: Int,
        x1: Int,
        y0: Int,
        y1: Int,
        candidates: List<Int>
    ): Int? {
        // Trim empty margins around the digit
        var tx0 = x1
        var tx1 = x0
        var ty0 = y1
        var ty1 = y0
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (cleaned[y * width + x]) {
                    if (x < tx0) tx0 = x
                    if (x > tx1) tx1 = x
                    if (y < ty0) ty0 = y
                    if (y > ty1) ty1 = y
                }
            }
        }
        val tw = tx1 - tx0 + 1
        val th = ty1 - ty0 + 1
        if (tw < 4 || th < 6) return null

        // Build 3x5 normalized ink density grid [row 0..4][col 0..2]
        val grid = Array(5) { FloatArray(3) }
        for (r in 0 until 5) {
            val ry0 = ty0 + (r * th) / 5
            val ry1 = ty0 + ((r + 1) * th) / 5 - 1
            for (c in 0 until 3) {
                val cx0 = tx0 + (c * tw) / 3
                val cx1 = tx0 + ((c + 1) * tw) / 3 - 1
                var ink = 0
                var area = 0
                for (y in ry0..max(ry0, ry1)) {
                    for (x in cx0..max(cx0, cx1)) {
                        area++
                        if (cleaned[y * width + x]) ink++
                    }
                }
                grid[r][c] = if (area > 0) ink.toFloat() / area else 0f
            }
        }

        // Canonical 3x5 digit density prototypes for engraved music numerals
        val templates = mapOf(
            0 to floatArrayOf(
                0.55f, 0.85f, 0.55f,
                0.75f, 0.05f, 0.75f,
                0.80f, 0.05f, 0.80f,
                0.75f, 0.05f, 0.75f,
                0.55f, 0.85f, 0.55f
            ),
            1 to floatArrayOf(
                0.15f, 0.75f, 0.25f,
                0.20f, 0.85f, 0.25f,
                0.05f, 0.85f, 0.20f,
                0.05f, 0.85f, 0.20f,
                0.35f, 0.90f, 0.45f
            ),
            2 to floatArrayOf(
                0.55f, 0.75f, 0.65f,
                0.20f, 0.10f, 0.75f,
                0.20f, 0.65f, 0.40f,
                0.65f, 0.35f, 0.10f,
                0.90f, 0.90f, 0.85f
            ),
            3 to floatArrayOf(
                0.50f, 0.75f, 0.70f,
                0.10f, 0.15f, 0.75f,
                0.10f, 0.65f, 0.65f,
                0.10f, 0.15f, 0.75f,
                0.50f, 0.75f, 0.70f
            ),
            4 to floatArrayOf(
                0.05f, 0.60f, 0.35f,
                0.30f, 0.55f, 0.55f,
                0.70f, 0.45f, 0.75f,
                0.65f, 0.85f, 0.85f,
                0.05f, 0.50f, 0.55f
            ),
            5 to floatArrayOf(
                0.85f, 0.85f, 0.75f,
                0.75f, 0.10f, 0.05f,
                0.70f, 0.75f, 0.50f,
                0.10f, 0.10f, 0.75f,
                0.55f, 0.75f, 0.65f
            ),
            6 to floatArrayOf(
                0.35f, 0.75f, 0.55f,
                0.75f, 0.15f, 0.05f,
                0.85f, 0.75f, 0.55f,
                0.75f, 0.10f, 0.75f,
                0.45f, 0.80f, 0.55f
            ),
            7 to floatArrayOf(
                0.85f, 0.85f, 0.85f,
                0.10f, 0.25f, 0.75f,
                0.10f, 0.60f, 0.35f,
                0.25f, 0.55f, 0.15f,
                0.35f, 0.45f, 0.10f
            ),
            8 to floatArrayOf(
                0.50f, 0.80f, 0.50f,
                0.70f, 0.15f, 0.70f,
                0.35f, 0.75f, 0.35f,
                0.70f, 0.15f, 0.70f,
                0.50f, 0.80f, 0.50f
            ),
            9 to floatArrayOf(
                0.50f, 0.80f, 0.55f,
                0.75f, 0.10f, 0.75f,
                0.45f, 0.75f, 0.85f,
                0.05f, 0.25f, 0.75f,
                0.45f, 0.75f, 0.45f
            )
        )

        var bestDigit: Int? = null
        var bestErr = Float.MAX_VALUE
        for (dVal in candidates) {
            val tmpl = templates[dVal] ?: continue
            var err = 0f
            for (r in 0 until 5) {
                for (c in 0 until 3) {
                    val diff = grid[r][c] - tmpl[r * 3 + c]
                    err += diff * diff
                }
            }
            if (err < bestErr) {
                bestErr = err
                bestDigit = dVal
            }
        }
        return bestDigit
    }

    /**
     * Reads `♩ = <BPM>` metronome marking above System 1 Treble staff when printed.
     */
    private fun detectTempoBpmAboveStaff(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        treble: DetectedStaff
    ): Int? {
        val d = treble.staffSpace
        val y0 = max(0, treble.topY - (d * 5.2f).roundToInt())
        val y1 = max(0, treble.topY - (d * 1.1f).roundToInt())
        val x0 = treble.leftX.coerceIn(0, width - 1)
        val x1 = min(width - 1, treble.leftX + (d * 26f).roundToInt())
        if (y0 >= y1 || x0 >= x1) return null

        data class GlyphBox(val x0: Int, val x1: Int, val y0: Int, val y1: Int)
        val boxes = mutableListOf<GlyphBox>()
        var gx0 = -1
        var lastX = -1
        var gy0 = Int.MAX_VALUE
        var gy1 = -1
        for (x in x0..x1) {
            var has = false
            for (y in y0..y1) {
                if (cleaned[y * width + x]) {
                    has = true
                    if (gx0 < 0) {
                        gx0 = x
                        gy0 = Int.MAX_VALUE
                        gy1 = -1
                    }
                    if (y < gy0) gy0 = y
                    if (y > gy1) gy1 = y
                }
            }
            if (has) {
                lastX = x
            } else if (gx0 >= 0 && x - lastX >= 1) {
                boxes.add(GlyphBox(gx0, lastX, gy0, gy1))
                gx0 = -1
            }
        }
        if (gx0 >= 0) boxes.add(GlyphBox(gx0, lastX, gy0, gy1))

        // Locate '=' glyph: width ~ 0.65*d..1.85*d, height ~ 0.35*d..1.15*d, empty horizontal band in vertical center
        val eqIdx = boxes.indexOfFirst { b ->
            val bw = b.x1 - b.x0 + 1
            val bh = b.y1 - b.y0 + 1
            if (bw !in (d * 0.65f).toInt()..(d * 1.85f).toInt() || bh !in (d * 0.35f).toInt()..(d * 1.15f).toInt()) {
                return@indexOfFirst false
            }
            val midY = (b.y0 + b.y1) / 2
            var midEmpty = true
            for (x in b.x0..b.x1) {
                if (cleaned[midY * width + x]) {
                    midEmpty = false
                    break
                }
            }
            midEmpty && bw >= bh * 0.9f
        }
        if (eqIdx < 0) return null

        val eqBox = boxes[eqIdx]
        val digits = StringBuilder()
        var prevX = eqBox.x1
        for (i in (eqIdx + 1) until boxes.size) {
            val b = boxes[i]
            if (b.x0 - prevX > d * 1.8f) break
            val bw = b.x1 - b.x0 + 1
            val bh = b.y1 - b.y0 + 1
            if (bh < d * 0.95f || bh > d * 2.5f) break
            val subBoxes = if (bw > d * 1.45f) {
                splitTouchClusterByValleys(cleaned, width, b.x0, b.x1, b.y0, b.y1, d * 0.72f)
            } else {
                listOf(b.x0 to b.x1)
            }
            for ((sx0, sx1) in subBoxes) {
                if (sx1 - sx0 + 1 > d * 1.55f) continue
                val digit = classifyDigitInBox(cleaned, width, sx0, sx1, b.y0, b.y1, (0..9).toList()) ?: continue
                digits.append(digit)
                if (digits.length >= 3) break
            }
            prevX = b.x1
            if (digits.length >= 3) break
        }
        val parsed = digits.toString().toIntOrNull() ?: return null
        return parsed.takeIf { it in 40..220 }
    }

    private fun hasLedgerSupport(
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        staff: DetectedStaff
    ): Boolean {
        val d = staff.staffSpace
        val half = d / 2f
        val halfSteps = ((cy - staff.lineYs[0]) / half).roundToInt()
        if (halfSteps in -1..9) return true
        val targetLedgerHs = when {
            halfSteps < 0 -> if (halfSteps % 2 == 0) halfSteps else halfSteps + 1
            else -> if (halfSteps % 2 == 0) halfSteps else halfSteps - 1
        }
        fun thinLineAt(ly: Int, xa: Int, xb: Int): Boolean {
            for (x in min(xa, xb)..max(xa, xb)) {
                if (x !in 0 until width) continue
                for (y in (ly - 1)..(ly + 1)) {
                    if (y in 0 until height && cleanedWithStems[y * width + x]) {
                        var vSpan = 1
                        if (y > 0 && cleanedWithStems[(y - 1) * width + x]) vSpan++
                        if (y + 1 < height && cleanedWithStems[(y + 1) * width + x]) vSpan++
                        if (vSpan <= max(3, staff.lineThickness + 1)) return true
                    }
                }
            }
            return false
        }

        // Verify the ledger line at the notehead AND every intermediate ledger line back to the staff
        val ledgerRange = if (targetLedgerHs < 0) (targetLedgerHs..-2 step 2) else (10..targetLedgerHs step 2)
        for (hs in ledgerRange) {
            val ly = (staff.lineYs[0] + hs * half).roundToInt()
            val left = thinLineAt(ly, (cx - d * 1.15f).roundToInt(), (cx - d * 0.48f).roundToInt())
            val right = thinLineAt(ly, (cx + d * 0.48f).roundToInt(), (cx + d * 1.15f).roundToInt())
            if (!left || !right) return false
        }
        return true
    }

    private fun stripVerticalStems(
        cleaned: BooleanArray,
        width: Int,
        height: Int,
        sysTop: Int,
        sysBot: Int,
        d: Float
    ): BooleanArray {
        val out = cleaned.copyOf()
        val y0 = max(0, sysTop - (d * 4f).roundToInt())
        val y1 = min(height - 1, sysBot + (d * 4f).roundToInt())
        val maxStemThickness = max(2, (d * 0.28f).roundToInt())
        val minStemHeight = max(8, (d * 1.85f).roundToInt())

        for (x in 0 until width) {
            var y = y0
            while (y <= y1) {
                if (!cleaned[y * width + x]) {
                    y++
                    continue
                }
                val startY = y
                while (y + 1 <= y1 && cleaned[(y + 1) * width + x]) y++
                val runH = y - startY + 1
                if (runH >= minStemHeight) {
                    var thinCount = 0
                    for (sy in startY..y) {
                        var lx = x
                        while (lx > 0 && cleaned[sy * width + lx - 1] && x - lx <= maxStemThickness + 1) lx--
                        var rx = x
                        while (rx + 1 < width && cleaned[sy * width + rx + 1] && rx - x <= maxStemThickness + 1) rx++
                        if (rx - lx + 1 <= maxStemThickness) thinCount++
                    }
                    if (thinCount >= (runH * 0.65f).roundToInt()) {
                        for (sy in startY..y) {
                            var lx = x
                            while (lx > 0 && cleaned[sy * width + lx - 1] && x - lx <= maxStemThickness) lx--
                            var rx = x
                            while (rx + 1 < width && cleaned[sy * width + rx + 1] && rx - x <= maxStemThickness) rx++
                            if (rx - lx + 1 <= maxStemThickness) {
                                for (ex in lx..rx) out[sy * width + ex] = false
                            }
                        }
                    }
                }
                y++
            }
        }
        return out
    }

    private fun detectNotesInStaffMeasure(
        stemless: BooleanArray,
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        staff: DetectedStaff,
        hand: Hand,
        clef: Clef,
        xStart: Int,
        xEnd: Int,
        ySearchTop: Int,
        ySearchBot: Int
    ): List<RawOmrNote> {
        val d = staff.staffSpace
        val yTop = ySearchTop.coerceIn(0, height - 1)
        val yBot = ySearchBot.coerceIn(0, height - 1)
        val barClear = max(3, (d * 0.28f).roundToInt())
        val x0 = max(0, xStart + barClear)
        val x1 = min(width - 1, xEnd - barClear)
        if (x0 >= x1 || yTop >= yBot) return emptyList()

        val rx = max(2, (d * 0.64f).roundToInt())
        val ry = max(2, (d * 0.42f).roundToInt())
        val topLineY = staff.lineYs[0].toFloat()
        val halfSpace = d / 2.0f
        // Map top staff line diatonically from ACTUAL detected clef (F5=38 Treble, A3=26 Bass, G4=32 Alto, E4=30 Tenor)
        val topRefDiatonic = when (clef) {
            Clef.TREBLE -> 38
            Clef.BASS -> 26
            Clef.ALTO -> 32
            Clef.TENOR -> 30
        }
        val ledgerTol = max(1, (staff.lineThickness + 1) / 2)

        data class Hit(val x: Int, val y: Int, val score: Float, val innerFill: Float, val hollow: Boolean)
        val hits = mutableListOf<Hit>()

        val stepX = max(1, (d * 0.18f).roundToInt())
        val stepY = max(1, (d * 0.13f).roundToInt())

        var cy = yTop + ry
        while (cy <= yBot - ry) {
            val outsideStaff = cy < staff.topY - d * 0.25f || cy > staff.bottomY + d * 0.25f
            // When scanning ledger-line positions outside the staff, avoid penalizing horizontal ledger bars in sideHalo
            val candHs = ((cy - topLineY) / halfSpace).roundToInt()
            val nearestLedgerY = if (outsideStaff) {
                val evenHs = if (candHs < 0) {
                    if (candHs % 2 == 0) candHs else candHs + 1
                } else {
                    if (candHs % 2 == 0) candHs else candHs - 1
                }
                (topLineY + evenHs * halfSpace).roundToInt()
            } else Int.MIN_VALUE

            var cx = x0 + rx
            while (cx <= x1 - rx) {
                var innerInk = 0
                var innerTotal = 0
                var ringInk = 0
                var ringTotal = 0
                var sideHaloInk = 0
                var sideHaloTotal = 0
                var capInk = 0
                var capTotal = 0

                for (dy in -(ry + 2)..(ry + 2)) {
                    val py = cy + dy
                    if (py !in 0 until height) continue
                    val rowOff = py * width
                    val onLedgerRow = outsideStaff && abs(py - nearestLedgerY) <= ledgerTol
                    for (dx in -(rx + 2)..(rx + 2)) {
                        val px = cx + dx
                        if (px !in 0 until width) continue
                        val normDist = (dx * dx).toFloat() / (rx * rx) + (dy * dy).toFloat() / (ry * ry)
                        val ink = stemless[rowOff + px]
                        when {
                            normDist <= 0.45f -> {
                                innerTotal++
                                if (ink) innerInk++
                            }
                            normDist <= 1.05f -> {
                                ringTotal++
                                if (ink) ringInk++
                            }
                            normDist <= 2.05f -> {
                                if (abs(dy) <= max(1, (ry * 0.55f).roundToInt())) {
                                    if (!onLedgerRow) {
                                        sideHaloTotal++
                                        if (ink) sideHaloInk++
                                    }
                                } else {
                                    capTotal++
                                    if (ink) capInk++
                                }
                            }
                        }
                    }
                }

                val innerFill = if (innerTotal > 0) innerInk.toFloat() / innerTotal else 0f
                val ringFill = if (ringTotal > 0) ringInk.toFloat() / ringTotal else 0f
                val sideFill = if (sideHaloTotal > 0) sideHaloInk.toFloat() / sideHaloTotal else 0f
                val capFill = if (capTotal > 0) capInk.toFloat() / capTotal else 1f
                val totalFill = if (innerTotal + ringTotal > 0) {
                    (innerInk + ringInk).toFloat() / (innerTotal + ringTotal)
                } else 0f

                val isFilledHit = innerFill >= 0.68f && totalFill >= 0.58f &&
                    (sideFill < 0.42f || (innerFill >= 0.80f && sideFill < 0.58f)) && capFill < 0.80f
                var isHollowHit = innerFill <= 0.34f && ringFill >= 0.50f && sideFill < 0.38f && capFill < 0.66f
                var hollowScoreBoost = 0f

                // Wider whole-note ('o') check: whole notes have thick side walls & a narrow central hole (nd <= 0.18f)
                if (!isFilledHit && !isHollowHit && innerFill <= 0.56f) {
                    val rxW = max(3, (d * 0.82f).roundToInt())
                    val ryW = max(2, (d * 0.46f).roundToInt())
                    if (cx - rxW >= x0 && cx + rxW <= x1) {
                        var wIn = 0; var wInTot = 0
                        var wRing = 0; var wRingTot = 0
                        var wSide = 0; var wSideTot = 0
                        var wCap = 0; var wCapTot = 0
                        for (dy in -(ryW + 2)..(ryW + 2)) {
                            val py = cy + dy
                            if (py !in 0 until height) continue
                            val rowOff = py * width
                            val onLedgerRow = outsideStaff && abs(py - nearestLedgerY) <= ledgerTol
                            for (dx in -(rxW + 2)..(rxW + 2)) {
                                val px = cx + dx
                                if (px !in 0 until width) continue
                                val nd = (dx * dx).toFloat() / (rxW * rxW) + (dy * dy).toFloat() / (ryW * ryW)
                                val ink = stemless[rowOff + px]
                                when {
                                    nd <= 0.18f -> { wInTot++; if (ink) wIn++ }
                                    nd <= 1.05f -> { wRingTot++; if (ink) wRing++ }
                                    nd <= 2.0f -> {
                                        if (abs(dy) <= max(1, (ryW * 0.55f).roundToInt())) {
                                            if (!onLedgerRow) { wSideTot++; if (ink) wSide++ }
                                        } else { wCapTot++; if (ink) wCap++ }
                                    }
                                }
                            }
                        }
                        val wInF = if (wInTot > 0) wIn.toFloat() / wInTot else 1f
                        val wRingF = if (wRingTot > 0) wRing.toFloat() / wRingTot else 0f
                        val wSideF = if (wSideTot > 0) wSide.toFloat() / wSideTot else 0f
                        val wCapF = if (wCapTot > 0) wCap.toFloat() / wCapTot else 1f
                        if (wInF <= 0.25f && wRingF >= 0.48f && wSideF < 0.32f && wCapF < 0.62f) {
                            isHollowHit = true
                            hollowScoreBoost = wRingF * 1.3f - wInF * 0.5f - wSideF * 0.45f
                        }
                    }
                }

                if (isFilledHit || isHollowHit) {
                    val score = if (isFilledHit) {
                        // Strongly prioritize inner core density so true note centers always beat inter-chord gaps
                        innerFill * 1.5f + totalFill * 0.85f - sideFill * 0.35f - capFill * 0.08f
                    } else if (hollowScoreBoost > 0f) {
                        hollowScoreBoost
                    } else {
                        ringFill * 1.2f - innerFill * 0.45f - sideFill * 0.45f
                    }
                    hits.add(Hit(cx, cy, score, innerFill, isHollowHit))
                }
                cx += stepX
            }
            cy += stepY
        }

        val sortedHits = hits.sortedByDescending { it.score }
        val kept = mutableListOf<Hit>()
        val suppressX = max(3f, d * 0.74f)
        val suppressY = max(2.5f, d * 0.68f)
        for (h in sortedHits) {
            val overlaps = kept.any { k ->
                abs(k.x - h.x) < suppressX && abs(k.y - h.y) < suppressY
            }
            if (!overlaps) kept.add(h)
        }

        val validHits = kept.sortedBy { it.x }.filter { h ->
            hasLedgerSupport(cleanedWithStems, width, height, h.x, h.y, staff)
        }
        val validCoords = validHits.map { it.x to it.y }

        data class AttachedHit(val hit: Hit, val stem: StemAttachment?, val beamInfo: StemBeamInfo)
        val attachedHits = validHits.mapNotNull { h ->
            val stem = findAttachedStem(cleanedWithStems, width, height, h.x, h.y, d)
            if (!h.hollow && stem == null) {
                null
            } else if (h.hollow && stem == null && !isValidWholeNoteShape(cleanedWithStems, stemless, width, height, h.x, h.y, d, validCoords)) {
                null
            } else {
                val beamInfo = if (stem != null && !h.hollow) {
                    countBeamsAndFlagsOnStem(cleanedWithStems, width, height, stem, d)
                } else {
                    StemBeamInfo(0, false)
                }
                AttachedHit(h, stem, beamInfo)
            }
        }

        val stemTol = max(5, (d * 0.45f).roundToInt())
        return attachedHits.mapNotNull { (h, stem, beamInfo) ->
            // Sub-pixel intensity-weighted centroid prevents integer-grid rounding from flipping line vs space pitches!
            val (refinedX, refinedY) = refineNoteheadCentroid(stemless, width, height, h.x, h.y, rx, ry)
            val halfSteps = ((refinedY - topLineY) / halfSpace).roundToInt()
            val rawDistFromHalf = abs(((refinedY - topLineY) / halfSpace) - halfSteps)
            // Engraved noteheads always align cleanly onto a staff line or space center
            if (rawDistFromHalf > 0.40f || (h.hollow && stem == null && rawDistFromHalf > 0.34f)) {
                return@mapNotNull null
            }
            val diatonic = (topRefDiatonic - halfSteps).coerceIn(5, 75)

            // Reject beam/flag ink blobs near the free stem tip (including hollow loops formed between double 16th flags)
            if (stem != null) {
                val distFromTip = if (stem.isUp) h.y - stem.yTop else stem.yBot - h.y
                val hasBasePartner = attachedHits.any { other ->
                    other.hit !== h && other.stem != null && abs(other.stem.stemX - stem.stemX) <= stemTol &&
                        (if (stem.isUp) other.hit.y > h.y + d * 0.8f else other.hit.y < h.y - d * 0.8f)
                }
                if (h.hollow) {
                    val hasFilledPartnerOnStem = attachedHits.any { other ->
                        other.hit !== h && !other.hit.hollow && other.stem != null &&
                            abs(other.stem.stemX - stem.stemX) <= stemTol
                    }
                    if (hasFilledPartnerOnStem) return@mapNotNull null
                } else {
                    val inSingleFlagZone = beamInfo.isSingleFlagOnly && h.x > stem.stemX && distFromTip < d * 2.35f && hasBasePartner
                    if (distFromTip < d * 0.75f ||
                        inSingleFlagZone ||
                        (distFromTip < d * 1.55f && hasBasePartner) ||
                        (distFromTip < d * 1.35f && h.innerFill < 0.90f)
                    ) {
                        return@mapNotNull null
                    }
                }
            }

            val dotCount = countRightAugmentationDots(stemless, width, height, refinedX.roundToInt(), refinedY.roundToInt(), d)
            // Use refined notehead centroid AND cleanedWithStems (NOT stemless) so vertical legs of
            // natural (♮), flat (b), and sharp (#) remain intact and horizontally aligned with the notehead!
            val accDet = detectLeftAccidental(cleanedWithStems, width, height, refinedX.roundToInt(), refinedY.roundToInt(), stem, d, validCoords)
            val pitchMarginPenalty = if (rawDistFromHalf > 0.34f) (rawDistFromHalf - 0.34f) * 1.2f else 0f
            val fillConfidence = if (h.hollow) {
                (0.92f - pitchMarginPenalty).coerceIn(0.45f, 0.98f)
            } else {
                ((0.68f + (h.innerFill - 0.65f) * 0.9f) - pitchMarginPenalty).coerceIn(0.42f, 0.99f)
            }
            val finalConfidence = if (accDet.uncertain) min(fillConfidence, 0.66f) else fillConfidence
            val noteUncertain = finalConfidence < 0.72f || accDet.uncertain

            RawOmrNote(
                xCenter = refinedX,
                yCenter = refinedY,
                diatonicIndex = diatonic,
                hand = hand,
                isHollow = h.hollow,
                hasStem = stem != null,
                beamCount = beamInfo.count,
                dotCount = dotCount,
                detectedAlter = accDet.alter,
                stemX = stem?.stemX,
                stemIsUp = stem?.isUp,
                confidence = finalConfidence,
                isUncertain = noteUncertain,
                clef = clef
            )
        }
    }

    private fun refineNoteheadCentroid(
        stemless: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        rx: Int,
        ry: Int
    ): Pair<Float, Float> {
        var sumX = 0.0
        var sumY = 0.0
        var count = 0
        for (dy in -(ry + 1)..(ry + 1)) {
            val py = cy + dy
            if (py !in 0 until height) continue
            val rowOff = py * width
            for (dx in -(rx + 1)..(rx + 1)) {
                val px = cx + dx
                if (px !in 0 until width) continue
                val nd = (dx * dx).toFloat() / ((rx + 1) * (rx + 1)) + (dy * dy).toFloat() / ((ry + 1) * (ry + 1))
                if (nd <= 1.1f && stemless[rowOff + px]) {
                    sumX += px
                    sumY += py
                    count++
                }
            }
        }
        return if (count >= 4) {
            (sumX / count).toFloat() to (sumY / count).toFloat()
        } else {
            cx.toFloat() to cy.toFloat()
        }
    }

    /**
     * Detects curved tie arcs connecting consecutive same-pitch notes on the stemless cleaned map
     * so tied notes sustain cleanly across beats instead of re-attacking.
     */
    private fun detectTiesInStaffMeasure(
        stemless: BooleanArray,
        width: Int,
        height: Int,
        notes: List<RawOmrNote>,
        d: Float
    ): List<RawOmrNote> {
        if (notes.size < 2) return notes
        val out = notes.toMutableList()
        val sortedIdx = out.indices.sortedBy { out[it].xCenter }
        for (aPos in 0 until sortedIdx.size - 1) {
            val ai = sortedIdx[aPos]
            val a = out[ai]
            if (a.isRest) continue
            // Find the next note on the exact same diatonic pitch within reasonable horizontal span
            var matchBi = -1
            for (bPos in (aPos + 1) until sortedIdx.size) {
                val bi = sortedIdx[bPos]
                val b = out[bi]
                if (b.isRest || b.hand != a.hand) continue
                val dx = b.xCenter - a.xCenter
                if (dx > d * 14f) break
                if (dx >= d * 1.35f && b.diatonicIndex == a.diatonicIndex) {
                    matchBi = bi
                    break
                }
            }
            if (matchBi < 0) continue
            val b = out[matchBi]
            val xStart = (a.xCenter + d * 0.4f).roundToInt().coerceIn(0, width - 1)
            val xEnd = (b.xCenter - d * 0.4f).roundToInt().coerceIn(0, width - 1)
            val spanX = xEnd - xStart
            if (spanX < max(6, (d * 0.85f).roundToInt())) continue

            val yBase = ((a.yCenter + b.yCenter) * 0.5f)
            val minOff = max(4, (d * 0.35f).roundToInt())
            val maxOff = max(14, (d * 2.5f).roundToInt())
            val maxThinRun = max(4, (d * 0.42f).roundToInt())
            val minBow = (d * 0.25f).coerceAtLeast(3f)
            var foundTie = false
            for (dir in intArrayOf(-1, 1)) {
                val ys = IntArray(spanX + 1) { -1 }
                val dists = FloatArray(spanX + 1) { -1f }
                var hitCols = 0
                val rowCounts = HashMap<Int, Int>()
                val scanStart = xStart + 2
                val scanEnd = xEnd - 2
                val totalCols = (scanEnd - scanStart + 1).coerceAtLeast(0)
                if (totalCols < 6) continue

                for (px in scanStart..scanEnd) {
                    val colIdx = px - xStart
                    // Find the thin ink segment furthest from yBase in direction dir within [minOff..maxOff]
                    var bestDist = -1f
                    var bestY = -1
                    var off = maxOff
                    while (off >= minOff) {
                        val py = (yBase + dir * off).roundToInt()
                        if (py in 0 until height && stemless[py * width + px]) {
                            // Measure contiguous vertical ink thickness of this candidate stroke
                            var top = py
                            var bot = py
                            while (top > 0 && stemless[(top - 1) * width + px] && py - top < maxThinRun + 2) top--
                            while (bot < height - 1 && stemless[(bot + 1) * width + px] && bot - py < maxThinRun + 2) bot++
                            val thick = bot - top + 1
                            if (thick <= maxThinRun) {
                                val cy = (top + bot) * 0.5f
                                bestY = cy.roundToInt()
                                bestDist = off.toFloat()
                                break
                            }
                            off -= thick
                            continue
                        }
                        off--
                    }
                    if (bestY >= 0) {
                        ys[colIdx] = bestY
                        dists[colIdx] = bestDist
                        hitCols++
                        rowCounts[bestY] = (rowCounts[bestY] ?: 0) + 1
                    }
                }

                if (hitCols.toFloat() / totalCols < 0.60f) continue
                // Reject flat horizontal lines (staff remnants / ledger fragments / beams)
                val maxRowHit = rowCounts.values.maxOrNull() ?: 0
                if (maxRowHit.toFloat() / totalCols >= 0.45f) continue

                // Compute average outward distance in left third, middle third, and right third
                var leftSum = 0f; var leftCnt = 0
                var midSum = 0f; var midCnt = 0
                var rightSum = 0f; var rightCnt = 0
                var prevIdx = -1
                var smoothViolations = 0
                var transitions = 0
                for (i in 0..spanX) {
                    val dist = dists[i]
                    if (dist < 0f) continue
                    val t = i.toFloat() / spanX
                    when {
                        t < 0.28f -> { leftSum += dist; leftCnt++ }
                        t in 0.36f..0.64f -> { midSum += dist; midCnt++ }
                        t > 0.72f -> { rightSum += dist; rightCnt++ }
                    }
                    if (prevIdx >= 0) {
                        transitions++
                        val dxStep = (i - prevIdx).coerceAtLeast(1)
                        val dyStep = kotlin.math.abs(ys[i] - ys[prevIdx])
                        if (dyStep > dxStep * 1.4f + max(3f, d * 0.28f)) {
                            smoothViolations++
                        }
                    }
                    prevIdx = i
                }

                if (leftCnt < 2 || midCnt < 3 || rightCnt < 2) continue
                val leftAvg = leftSum / leftCnt
                val midAvg = midSum / midCnt
                val rightAvg = rightSum / rightCnt
                val bowsOutward = midAvg > leftAvg + minBow * 0.55f &&
                    midAvg > rightAvg + minBow * 0.55f &&
                    (midAvg - (leftAvg + rightAvg) * 0.5f) >= minBow
                val isSmooth = transitions > 0 && smoothViolations.toFloat() / transitions <= 0.10f
                if (bowsOutward && isSmooth) {
                    foundTie = true
                    break
                }
            }
            if (foundTie) {
                out[ai] = out[ai].copy(tieStart = true)
                out[matchBi] = out[matchBi].copy(tieStop = true)
            }
        }
        return out
    }

    /**
     * Detects genuine printed rests inside empty horizontal gaps of a staff measure:
     * whole rest (hanging below line 1), half rest (sitting on line 2),
     * quarter rest (tall zigzag centered in staff), and 8th/16th/32nd flagged rests,
     * plus right-side augmentation dots for dotted rests.
     */
    private fun detectRestsInStaffMeasure(
        cleanedWithStems: BooleanArray,
        stemless: BooleanArray,
        width: Int,
        height: Int,
        staff: DetectedStaff,
        hand: Hand,
        clef: Clef,
        xStart: Int,
        xEnd: Int,
        existingNotes: List<RawOmrNote>
    ): List<RawOmrNote> {
        val d = staff.staffSpace
        val barClear = max(4, (d * 0.45f).roundToInt())
        val x0 = max(0, xStart + barClear)
        val x1 = min(width - 1, xEnd - barClear)
        if (x1 - x0 < (d * 0.8f).roundToInt()) return emptyList()

        val yScanTop = max(0, staff.lineYs[0] - (d * 0.35f).roundToInt())
        val yScanBot = min(height - 1, staff.lineYs[4] + (d * 0.35f).roundToInt())
        if (yScanBot <= yScanTop) return emptyList()

        val results = mutableListOf<RawOmrNote>()
        val minNoteClear = d * 1.15f

        var x = x0
        while (x <= x1) {
            var hasInk = false
            for (y in yScanTop..yScanBot) {
                if (cleanedWithStems[y * width + x]) {
                    hasInk = true
                    break
                }
            }
            if (!hasInk) {
                x++
                continue
            }
            val gx0 = x
            var lastInk = x
            var emptyStreak = 0
            var xEnd = x + 1
            while (xEnd <= x1) {
                var col = false
                for (y in yScanTop..yScanBot) {
                    if (cleanedWithStems[y * width + xEnd]) {
                        col = true
                        break
                    }
                }
                if (col) {
                    lastInk = xEnd
                    emptyStreak = 0
                } else {
                    emptyStreak++
                    if (emptyStreak >= max(2, (d * 0.22f).roundToInt())) break
                }
                xEnd++
            }
            val gx1 = lastInk
            x = xEnd + 1
            val gw = gx1 - gx0 + 1
            val gcx = (gx0 + gx1) * 0.5f

            // Skip any component overlapping an existing detected notehead or its stem/accidental zone
            val nearNote = existingNotes.any { n ->
                abs(n.xCenter - gcx) < minNoteClear || (n.stemX != null && abs(n.stemX - gcx) < d * 0.72f)
            }
            if (nearNote) continue

            var by0 = yScanBot
            var by1 = yScanTop
            var totalInk = 0
            for (y in yScanTop..yScanBot) {
                for (cx in gx0..gx1) {
                    if (cleanedWithStems[y * width + cx]) {
                        totalInk++
                        if (y < by0) by0 = y
                        if (y > by1) by1 = y
                    }
                }
            }
            if (totalInk < 8 || by1 <= by0) continue
            val bh = by1 - by0 + 1
            val fill = totalInk.toFloat() / (gw * bh).coerceAtLeast(1)
            val midY = (by0 + by1) * 0.5f

            // 1) Whole rest: filled solid rectangle hanging BELOW line 1 (D5 treble / F3 bass)
            val line1 = staff.lineYs[1].toFloat()
            val line2 = staff.lineYs[2].toFloat()
            if (gw.toFloat() in d * 0.85f..d * 1.65f &&
                bh.toFloat() in d * 0.30f..d * 0.72f &&
                fill >= 0.72f
            ) {
                if (abs(by0 - line1) <= d * 0.30f && by1 > line1 + d * 0.25f) {
                    val dots = countRightAugmentationDots(stemless, width, height, gcx.roundToInt(), midY.roundToInt(), d)
                    results.add(
                        RawOmrNote(
                            xCenter = gcx,
                            yCenter = midY,
                            diatonicIndex = if (clef == Clef.BASS) 20 else 32,
                            hand = hand,
                            isHollow = true,
                            hasStem = false,
                            dotCount = dots,
                            confidence = 0.92f,
                            isRest = true,
                            restType = NoteType.WHOLE,
                            clef = clef
                        )
                    )
                    continue
                }
                // 2) Half rest: filled solid rectangle sitting ON TOP OF line 2 (B4 treble / D3 bass)
                if (abs(by1 - line2) <= d * 0.30f && by0 < line2 - d * 0.25f) {
                    val dots = countRightAugmentationDots(stemless, width, height, gcx.roundToInt(), midY.roundToInt(), d)
                    results.add(
                        RawOmrNote(
                            xCenter = gcx,
                            yCenter = midY,
                            diatonicIndex = if (clef == Clef.BASS) 20 else 32,
                            hand = hand,
                            isHollow = true,
                            hasStem = true,
                            dotCount = dots,
                            confidence = 0.92f,
                            isRest = true,
                            restType = NoteType.HALF,
                            clef = clef
                        )
                    )
                    continue
                }
            }

            // 3) Quarter rest: tall vertical zigzag spanning ~2.2..3.4*d centered in the staff
            val staffCenterY = staff.lineYs[2].toFloat()
            if (bh.toFloat() in d * 2.15f..d * 3.55f &&
                gw.toFloat() in d * 0.58f..d * 1.48f &&
                abs(midY - staffCenterY) <= d * 0.75f &&
                fill in 0.18f..0.72f
            ) {
                // Measure left-side horizontal center-of-mass alternation across 4 vertical bands
                val qH = max(1, bh / 4)
                val bandComX = FloatArray(4) { b ->
                    val sy0 = by0 + b * qH
                    val sy1 = if (b == 3) by1 else min(by1, sy0 + qH - 1)
                    var sx = 0L; var sc = 0L
                    for (y in sy0..sy1) {
                        for (cx in gx0..gx1) if (cleanedWithStems[y * width + cx]) { sx += cx; sc++ }
                    }
                    if (sc > 0) sx.toFloat() / sc else gcx
                }
                val zigSpan = abs(bandComX[1] - bandComX[0]) + abs(bandComX[2] - bandComX[1]) + abs(bandComX[3] - bandComX[2])
                val d0 = bandComX[1] - bandComX[0]
                val d1 = bandComX[2] - bandComX[1]
                val d2 = bandComX[3] - bandComX[2]
                val alternatesTwice = (d0 * d1 < 0f && d1 * d2 < 0f && abs(d0) >= d * 0.14f && abs(d1) >= d * 0.14f)
                val hasNoSolidStem = (gx0..gx1).all { cx ->
                    var maxRun = 0; var r = 0
                    for (y in by0..by1) {
                        if (cleanedWithStems[y * width + cx]) { r++; if (r > maxRun) maxRun = r } else r = 0
                    }
                    maxRun < (bh * 0.80f).toInt()
                }
                if ((zigSpan >= d * 0.45f && hasNoSolidStem) || (alternatesTwice && zigSpan >= d * 0.65f)) {
                    val dots = countRightAugmentationDots(stemless, width, height, gcx.roundToInt(), midY.roundToInt(), d)
                    results.add(
                        RawOmrNote(
                            xCenter = gcx,
                            yCenter = midY,
                            diatonicIndex = if (clef == Clef.BASS) 20 else 32,
                            hand = hand,
                            isHollow = false,
                            hasStem = false,
                            dotCount = dots,
                            confidence = 0.88f,
                            isRest = true,
                            restType = NoteType.QUARTER,
                            clef = clef
                        )
                    )
                    continue
                }
            }

            // 4) Flagged rests (8th, 16th, 32nd): slanted spine with 1/2/3 stacked left-side bulbous flags
            if (gw.toFloat() in d * 0.55f..d * 1.55f && bh.toFloat() in d * 1.45f..d * 3.9f && fill in 0.14f..0.52f) {
                val leftProbeX = (gx0 + max(1, (gw * 0.25f).roundToInt())).coerceIn(gx0, gx1)
                var blobs = 0
                var y = by0
                while (y <= by1) {
                    if (cleanedWithStems[y * width + leftProbeX]) {
                        val s = y
                        while (y + 1 <= by1 && cleanedWithStems[(y + 1) * width + leftProbeX]) y++
                        val hRun = y - s + 1
                        if (hRun in max(2, (d * 0.18f).roundToInt())..(d * 0.85f).roundToInt()) blobs++
                    }
                    y++
                }
                // Check diagonal top-right -> bottom-left orientation
                var trInk = 0; var blInk = 0; var tlInk = 0; var brInk = 0
                for (ry in by0..by1) {
                    for (rx in gx0..gx1) {
                        if (!cleanedWithStems[ry * width + rx]) continue
                        if (ry < midY) { if (rx >= gcx) trInk++ else tlInk++ }
                        else { if (rx <= gcx) blInk++ else brInk++ }
                    }
                }
                val isSlantedRest = (trInk + blInk > tlInk + brInk * 0.9f) && blobs in 1..3 &&
                    ((blobs == 1 && bh <= d * 2.35f) || (blobs == 2 && bh.toFloat() in d * 1.9f..d * 3.25f) || (blobs >= 3 && bh >= d * 2.5f))
                if (isSlantedRest) {
                    val rType = when (blobs) {
                        1 -> NoteType.EIGHTH
                        2 -> NoteType.SIXTEENTH
                        else -> NoteType.THIRTY_SECOND
                    }
                    val dots = countRightAugmentationDots(stemless, width, height, gcx.roundToInt(), midY.roundToInt(), d)
                    results.add(
                        RawOmrNote(
                            xCenter = gcx,
                            yCenter = midY,
                            diatonicIndex = if (clef == Clef.BASS) 20 else 32,
                            hand = hand,
                            isHollow = false,
                            hasStem = true,
                            beamCount = blobs,
                            dotCount = dots,
                            confidence = 0.84f,
                            isRest = true,
                            restType = rType,
                            clef = clef
                        )
                    )
                }
            }
        }
        return results
    }

    private fun findAttachedStem(
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        d: Float
    ): StemAttachment? {
        val xOff = (d * 0.62f).roundToInt().coerceAtLeast(2)
        val maxSpan = (d * 9.5f).roundToInt().coerceAtLeast(24)
        val minStemH = (d * 1.75f).roundToInt().coerceAtLeast(6)

        var bestStem: StemAttachment? = null
        var bestLen = 0

        for ((isRightSide, baseX) in listOf(true to cx + xOff, false to cx - xOff)) {
            for (sx in (baseX - 2)..(baseX + 2)) {
                if (sx !in 0 until width) continue
                var yTop = cy
                while (yTop > max(0, cy - maxSpan) && cleanedWithStems[(yTop - 1) * width + sx]) {
                    yTop--
                }
                var yBot = cy
                while (yBot + 1 < min(height, cy + maxSpan) && cleanedWithStems[(yBot + 1) * width + sx]) {
                    yBot++
                }
                val runH = yBot - yTop + 1
                if (runH >= minStemH && runH > bestLen) {
                    val upDist = cy - yTop
                    val downDist = yBot - cy
                    // Standard engraving: stem on right side is UP unless strongly extending downward (e.g. 2nd chord)
                    val isUp = if (isRightSide) {
                        downDist <= upDist + d * 1.4f
                    } else {
                        upDist > downDist + d * 1.4f
                    }
                    // Reject thick blocks/letters/clef trunks: a real stem must be predominantly thin outside the notehead
                    val extStart = if (isUp) yTop else min(height - 1, cy + max(2, (d * 0.55f).roundToInt()))
                    val extEnd = if (isUp) max(0, cy - max(2, (d * 0.55f).roundToInt())) else yBot
                    val maxStemW = max(3, (d * 0.36f).roundToInt())
                    var extRows = 0
                    var thinRows = 0
                    for (sy in extStart..extEnd) {
                        if (sy !in 0 until height) continue
                        extRows++
                        var lx = sx
                        while (lx > 0 && cleanedWithStems[sy * width + lx - 1] && sx - lx <= maxStemW + 1) lx--
                        var rx = sx
                        while (rx + 1 < width && cleanedWithStems[sy * width + rx + 1] && rx - sx <= maxStemW + 1) rx++
                        if (rx - lx + 1 <= maxStemW) thinRows++
                    }
                    val stemIsThin = extRows >= 4 && thinRows >= (extRows * 0.55f).roundToInt()
                    if (stemIsThin) {
                        bestLen = runH
                        bestStem = StemAttachment(stemX = sx, yTop = yTop, yBot = yBot, isUp = isUp)
                    }
                }
            }
        }
        return bestStem
    }

    /**
     * Verifies a stemless hollow hit is genuinely an oval whole note and NOT the open loop of
     * a sharp (#), natural (♮), flat (b), lyric character, dynamic mark, or clef curl.
     */
    private fun isValidWholeNoteShape(
        cleanedWithStems: BooleanArray,
        stemless: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        d: Float,
        noteCoords: List<Pair<Int, Int>>
    ): Boolean {
        val rx = max(3, (d * 0.80f).roundToInt())
        val ry = max(2, (d * 0.48f).roundToInt())

        // 1) Whole notes must be balanced horizontally (thick left and right rim cheeks)
        var leftInk = 0
        var rightInk = 0
        for (dy in -(ry - 1)..(ry - 1)) {
            val py = cy + dy
            if (py !in 0 until height) continue
            for (dx in 2..rx) {
                if (cx - dx in 0 until width && stemless[py * width + (cx - dx)]) leftInk++
                if (cx + dx in 0 until width && stemless[py * width + (cx + dx)]) rightInk++
            }
        }
        if (leftInk < 3 || rightInk < 3) return false
        val minSide = min(leftInk, rightInk).toFloat()
        val maxSide = max(leftInk, rightInk).toFloat()
        if (minSide / maxSide < 0.45f) return false

        // 2) Reject glyphs with vertical accidental legs (b, ♮, #) or letter ascenders/descenders sticking above/below
        val legYTop0 = max(0, (cy - d * 1.35f).roundToInt())
        val legYTop1 = max(0, (cy - d * 0.68f).roundToInt())
        val legYBot0 = min(height - 1, (cy + d * 0.68f).roundToInt())
        val legYBot1 = min(height - 1, (cy + d * 1.35f).roundToInt())
        val legX0 = max(0, cx - rx)
        val legX1 = min(width - 1, cx + rx)
        var aboveInk = 0
        var belowInk = 0
        if (legYTop0 <= legYTop1) {
            for (y in legYTop0..legYTop1) {
                for (x in legX0..legX1) if (cleanedWithStems[y * width + x]) aboveInk++
            }
        }
        if (legYBot0 <= legYBot1) {
            for (y in legYBot0..legYBot1) {
                for (x in legX0..legX1) if (cleanedWithStems[y * width + x]) belowInk++
            }
        }
        // Genuine whole notes have clean vertical air above and below (only thin ledger lines if any)
        val maxLegInk = max(4, (d * 0.55f).roundToInt())
        val isSittingRightOfNote = noteCoords.any { (nx, ny) ->
            nx > cx && (nx - cx) in (d * 0.7f).roundToInt()..(d * 2.75f).roundToInt() && abs(ny - cy) <= (d * 1.2f).roundToInt()
        }
        if (isSittingRightOfNote && (aboveInk >= maxLegInk || belowInk >= maxLegInk)) {
            return false
        }
        if (aboveInk >= maxLegInk * 2 && belowInk >= maxLegInk * 2) {
            return false
        }
        return true
    }

    /**
     * Inspects ONLY the tip zone of the note's actual attached stem for connecting horizontal beams
     * or single-note flags, preventing chord notes or staff markings from inflating beam counts.
     */
    private fun countBeamsAndFlagsOnStem(
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        stem: StemAttachment,
        d: Float
    ): StemBeamInfo {
        val tipWindow = (d * 2.55f).roundToInt().coerceAtLeast(10)
        val scanY0 = if (stem.isUp) max(0, stem.yTop - (d * 0.25f).roundToInt()) else max(0, stem.yBot - tipWindow)
        val scanY1 = if (stem.isUp) min(height - 1, stem.yTop + tipWindow) else min(height - 1, stem.yBot + (d * 0.25f).roundToInt())
        if (scanY0 >= scanY1) return StemBeamInfo(0, false)

        val beamMinThick = max(2, (d * 0.20f).roundToInt())
        val beamMaxThick = max(5, (d * 0.80f).roundToInt())
        val probeDist = max(3, (d * 0.55f).roundToInt())
        val hSpanNeed = max(5, (d * 1.10f).roundToInt())

        // 1) Check beamed connections extending left or right from the stem tip (supports 8th, 16th, 32nd!)
        var maxBeams = 0
        for (dir in intArrayOf(1, -1)) {
            val probeX = (stem.stemX + dir * probeDist).coerceIn(0, width - 1)
            var beams = 0
            var y = scanY0
            while (y <= scanY1) {
                if (cleanedWithStems[y * width + probeX]) {
                    val start = y
                    while (y + 1 <= scanY1 && cleanedWithStems[(y + 1) * width + probeX]) y++
                    val thick = y - start + 1
                    if (thick in beamMinThick..beamMaxThick) {
                        val midY = (start + y) / 2
                        var continuousH = 0
                        var px = stem.stemX
                        while (px in 0 until width && continuousH < hSpanNeed + 4) {
                            val hit = cleanedWithStems[midY * width + px] ||
                                (midY > 0 && cleanedWithStems[(midY - 1) * width + px]) ||
                                (midY + 1 < height && cleanedWithStems[(midY + 1) * width + px])
                            if (!hit) break
                            continuousH++
                            px += dir
                        }
                        if (continuousH >= hSpanNeed) beams++
                    }
                }
                y++
            }
            if (beams > maxBeams) maxBeams = beams
        }
        if (maxBeams > 0) return StemBeamInfo(maxBeams.coerceAtMost(3), isSingleFlagOnly = false)

        // 2) Check single-note flag curling strictly to the RIGHT of the stem tip (supports 1, 2, or 3 flags)
        val flagX = (stem.stemX + max(2, (d * 0.42f).roundToInt())).coerceIn(0, width - 1)
        var flagCrossings = 0
        var fy = scanY0
        while (fy <= scanY1) {
            if (cleanedWithStems[fy * width + flagX]) {
                val start = fy
                while (fy + 1 <= scanY1 && cleanedWithStems[(fy + 1) * width + flagX]) fy++
                val thick = fy - start + 1
                if (thick in max(1, (d * 0.14f).roundToInt())..beamMaxThick) {
                    flagCrossings++
                }
            }
            fy++
        }
        val count = flagCrossings.coerceAtMost(3)
        return StemBeamInfo(count, isSingleFlagOnly = count > 0)
    }

    /**
     * Counts 0, 1 (dotted), or 2 (double-dotted) small isolated augmentation dots to the right of a notehead.
     * Supports both space-note dots (centered on cy) and line-note dots (shifted ~0.48*d upward) while
     * rejecting continuous horizontal ledger-line extensions.
     */
    private fun countRightAugmentationDots(
        stemless: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        d: Float
    ): Int {
        val gapStart = (cx + d * 0.56f).roundToInt()
        val dotHalfR = max(2, (d * 0.25f).roundToInt())
        val searchEnd = (cx + d * 1.85f).roundToInt()

        fun findDotCenterX(xFrom: Int, xTo: Int, yCenter: Int): Int? {
            val dx0 = max(0, xFrom)
            val dx1 = min(width - 1, xTo)
            val dy0 = max(0, yCenter - dotHalfR)
            val dy1 = min(height - 1, yCenter + dotHalfR)
            if (dx0 >= dx1 || dy0 >= dy1) return null

            // Locate horizontal ink runs separated by a clean empty gap column from the notehead/previous dot
            var runStart = -1
            var lastDark = -1
            var bestRunCenter: Int? = null
            var clearGapSeen = false

            for (x in dx0..dx1) {
                var colInk = 0
                for (y in dy0..dy1) {
                    if (stemless[y * width + x]) colInk++
                }
                if (colInk == 0) {
                    clearGapSeen = true
                    if (runStart >= 0) {
                        val rw = lastDark - runStart + 1
                        if (rw in max(2, (d * 0.14f).roundToInt())..(d * 0.55f).roundToInt()) {
                            var totalInk = 0
                            var minY = dy1
                            var maxY = dy0
                            for (y in dy0..dy1) {
                                for (rx in runStart..lastDark) {
                                    if (stemless[y * width + rx]) {
                                        totalInk++
                                        if (y < minY) minY = y
                                        if (y > maxY) maxY = y
                                    }
                                }
                            }
                            val rh = maxY - minY + 1
                            // Check empty padding 2px above & below so stems/beams/ledger clusters don't pass
                            var padInk = 0
                            val pTop = max(0, minY - 2)
                            val pBot = min(height - 1, maxY + 2)
                            for (rx in runStart..lastDark) {
                                if (stemless[pTop * width + rx]) padInk++
                                if (stemless[pBot * width + rx]) padInk++
                            }
                            if (clearGapSeen && totalInk >= 4 && rh in max(2, (d * 0.14f).roundToInt())..(d * 0.58f).roundToInt() && padInk <= 2) {
                                bestRunCenter = (runStart + lastDark) / 2
                                break
                            }
                        }
                        runStart = -1
                    }
                } else {
                    if (runStart < 0 && clearGapSeen) runStart = x
                    lastDark = x
                }
            }
            return bestRunCenter
        }

        // Check space-note Y center first, then line-note upward-shifted space
        val candidateYs = listOf(cy, (cy - d * 0.48f).roundToInt())
        for (dotY in candidateYs) {
            val dot1X = findDotCenterX(gapStart, searchEnd, dotY) ?: continue
            val dot2SearchStart = dot1X + max(2, (d * 0.24f).roundToInt())
            val dot2SearchEnd = dot1X + (d * 1.15f).roundToInt()
            val hasSecondDot = findDotCenterX(dot2SearchStart, dot2SearchEnd, dotY) != null
            return if (hasSecondDot) 2 else 1
        }
        return 0
    }

    /**
     * Strict geometric accidental classifier immediately left of a notehead.
     * Supports flat (b), natural, sharp (#), double-sharp (x), and double-flat (bb),
     * and flags genuinely ambiguous accidental glyphs as uncertain instead of silently guessing.
     */
    private fun detectLeftAccidental(
        glyphMap: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        stem: StemAttachment?,
        d: Float,
        noteCoords: List<Pair<Int, Int>>
    ): AccidentalDetection {
        // Shift left clearance past a left-side down-stem if present
        val leftMarginMult = if (stem != null && !stem.isUp) 1.08f else 0.76f
        val ax0 = max(0, (cx - d * (leftMarginMult + 1.85f)).roundToInt())
        val ax1 = max(0, (cx - d * leftMarginMult).roundToInt())
        val ay0 = max(0, (cy - d * 1.45f).roundToInt())
        val ay1 = min(height - 1, (cy + d * 1.45f).roundToInt())
        if (ax1 - ax0 < 4 || ay1 - ay0 < 6) return AccidentalDetection(null, false)

        // Verify at least 1 clean empty column separating any accidental from the notehead/stem
        var sepX = -1
        for (x in ax1 downTo max(ax0, (cx - d * (leftMarginMult + 0.45f)).roundToInt())) {
            var colInk = 0
            for (y in (cy - (d * 0.6f).roundToInt()).coerceAtLeast(0)..(cy + (d * 0.6f).roundToInt()).coerceAtMost(height - 1)) {
                if (glyphMap[y * width + x]) colInk++
            }
            if (colInk <= 1) {
                sepX = x
                break
            }
        }
        if (sepX < 0) return AccidentalDetection(null, false)

        // Walk left from sepX to isolate the closest cohesive accidental glyph (avoids merging an earlier note/barline)
        val searchRight = (sepX - 1).coerceAtLeast(ax0)
        var glyphRight = -1
        for (x in searchRight downTo ax0) {
            var colInk = 0
            for (y in ay0..ay1) {
                if (glyphMap[y * width + x]) colInk++
            }
            if (colInk >= 2) {
                glyphRight = x
                break
            }
        }
        if (glyphRight < 0) return AccidentalDetection(null, false)

        var glyphLeft = glyphRight
        var emptyStreak = 0
        for (x in (glyphRight - 1) downTo ax0) {
            var colInk = 0
            for (y in ay0..ay1) {
                if (glyphMap[y * width + x]) colInk++
            }
            if (colInk == 0) {
                emptyStreak++
                if (emptyStreak >= 2) break
            } else {
                emptyStreak = 0
                glyphLeft = x
            }
        }

        // Find tight bounding box inside [glyphLeft..glyphRight, ay0..ay1]
        var bx0 = glyphRight
        var bx1 = glyphLeft
        var by0 = ay1
        var by1 = ay0
        for (y in ay0..ay1) {
            for (x in glyphLeft..glyphRight) {
                if (glyphMap[y * width + x]) {
                    if (x < bx0) bx0 = x
                    if (x > bx1) bx1 = x
                    if (y < by0) by0 = y
                    if (y > by1) by1 = y
                }
            }
        }
        val bw = bx1 - bx0 + 1
        val bh = by1 - by0 + 1
        // Reject tiny dots/ledger slivers and overly wide neighboring clusters
        if (bh < d * 0.72f || bh > d * 3.05f || bw < max(3, (d * 0.35f).roundToInt()) || bw > d * 1.68f) {
            return AccidentalDetection(null, false)
        }

        // Reject if candidate box actually belongs to a neighboring notehead (e.g. fast 16th/8th sequence)
        val midBx = (bx0 + bx1) * 0.5f
        val midBy = (by0 + by1) * 0.5f
        if (noteCoords.any { (nx, ny) -> !(nx == cx && ny == cy) && abs(nx - midBx) < d * 0.78f && abs(ny - midBy) < d * 1.35f }) {
            return AccidentalDetection(null, false)
        }

        val midY = (by0 + by1) / 2
        val midX = (bx0 + bx1) / 2
        var topLeft = 0
        var topRight = 0
        var botLeft = 0
        var botRight = 0
        var centerInk = 0
        var centerTotal = 0
        var totalInk = 0
        // Top & bottom outer bands sharply separate natural (♮: top-left & bot-right legs only),
        // sharp (#: both left & right legs at top & bottom), and flat (b: top-left stem + bottom belly).
        val topBandEnd = by0 + max(1, (bh * 0.27f).roundToInt())
        val botBandStart = by1 - max(1, (bh * 0.27f).roundToInt())
        var topBandL = 0
        var topBandR = 0
        var botBandL = 0
        var botBandR = 0

        val cTolX = max(1, (bw * 0.22f).roundToInt())
        val cTolY = max(1, (bh * 0.22f).roundToInt())
        for (y in by0..by1) {
            for (x in bx0..bx1) {
                val ink = glyphMap[y * width + x]
                if (abs(x - midX) <= cTolX && abs(y - midY) <= cTolY) {
                    centerTotal++
                    if (ink) centerInk++
                }
                if (ink) {
                    totalInk++
                    val isLeft = x <= midX
                    if (y < midY) {
                        if (isLeft) topLeft++ else topRight++
                    } else {
                        if (isLeft) botLeft++ else botRight++
                    }
                    if (y <= topBandEnd) {
                        if (isLeft) topBandL++ else topBandR++
                    }
                    if (y >= botBandStart) {
                        if (isLeft) botBandL++ else botBandR++
                    }
                }
            }
        }
        val fill = totalInk.toFloat() / (bw * bh).coerceAtLeast(1)
        val centerFill = if (centerTotal > 0) centerInk.toFloat() / centerTotal else 0f
        if (fill !in 0.14f..0.72f || totalInk < 8) return AccidentalDetection(null, false)

        // Double-sharp (x): compact near-square X glyph (~1.0 staff-space high and wide)
        if (bh.toFloat() in d * 0.72f..d * 1.32f && bw.toFloat() in d * 0.72f..d * 1.32f &&
            centerFill >= 0.40f &&
            min(min(topLeft, topRight), min(botLeft, botRight)) >= max(2, totalInk / 10)
        ) {
            return AccidentalDetection(2, false)
        }

        // Tall accidental classes (b, bb, natural, #) require standard glyph height
        if (bh < d * 1.25f) return AccidentalDetection(null, false)

        val upper = topLeft + topRight
        val lower = botLeft + botRight

        // Natural (♮): unmistakable left ascender in top band AND right descender in bottom band
        val hasTopLeftLegOnly = topBandL >= 2 && topBandR <= max(1, (topBandL * 0.45f).roundToInt())
        val hasBotRightLegOnly = botBandR >= 2 && botBandL <= max(1, (botBandR * 0.45f).roundToInt())
        if (hasTopLeftLegOnly && hasBotRightLegOnly) {
            return AccidentalDetection(0, false)
        }
        // Secondary skewed-natural geometry check
        if (topLeft > topRight * 1.22f && botRight > botLeft * 1.22f && min(topLeft, botRight) >= 4) {
            return AccidentalDetection(0, false)
        }

        // Double-flat (bb): wider glyph with dual tall stems + sparse upper-right corners
        if (bw >= d * 0.96f && topRight <= topLeft * 0.62f && lower > upper * 1.24f) {
            return AccidentalDetection(-2, false)
        }
        // Flat (b): tall stem on left, empty top-right, rounded lower belly (NOT a bot-right descending tail)
        if (topRight <= topLeft * 0.42f && lower > upper * 1.28f && !hasBotRightLegOnly) {
            return AccidentalDetection(-1, false)
        }
        // Sharp (#): two vertical bars extending through BOTH top and bottom bands
        val sharpBands = topBandL >= 2 && topBandR >= 2 && botBandL >= 2 && botBandR >= 2
        if (sharpBands && min(upper, lower) >= max(upper, lower) * 0.55f) {
            return AccidentalDetection(1, false)
        }
        if (topRight >= topLeft * 0.50f && botLeft >= botRight * 0.46f && min(upper, lower) >= max(upper, lower) * 0.58f && !hasTopLeftLegOnly && !hasBotRightLegOnly) {
            return AccidentalDetection(1, false)
        }
        // Unrecognized vertical symbol right next to notehead: flag uncertain rather than guessing silently
        return AccidentalDetection(null, uncertain = bh >= d * 1.35f && fill in 0.20f..0.64f)
    }

    fun buildScoreDocument(
        rawMeasures: List<RawOmrMeasure>,
        title: String,
        sourceLabel: String,
        pageCount: Int = 1
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val scoreId = "omr_${UUID.randomUUID().toString().take(8)}"
        val globalTimeSig = inferTimeSignature(rawMeasures)
        val globalTempoBpm = rawMeasures.firstNotNullOfOrNull { it.tempoBpmHint } ?: 100
        val globalKeySig = estimateKeySignature(rawMeasures)

        val finalMeasures = mutableListOf<ScoreMeasure>()
        var activeTimeSig = globalTimeSig
        var activeKeySig = globalKeySig
        var activeTrebleClef = rawMeasures.firstOrNull()?.trebleClef ?: Clef.TREBLE
        var activeBassClef = rawMeasures.firstOrNull()?.bassClef ?: Clef.BASS

        rawMeasures.forEachIndexed { idx, raw ->
            val mNumber = idx + 1
            val measureTimeChange = raw.timeSigHint?.takeIf { idx > 0 && it != activeTimeSig }
            val measureKeyChange = raw.keyFifthsHint?.takeIf { idx > 0 && it != activeKeySig.fifths }?.let { KeySignature(it, activeKeySig.mode) }
            if (measureTimeChange != null) activeTimeSig = measureTimeChange
            if (measureKeyChange != null) activeKeySig = measureKeyChange
            val barBeats = activeTimeSig.measureQuarterBeats
            val measureSpan = (raw.xEnd - raw.xStart).toFloat().coerceAtLeast(raw.staffSpace * 4f)
            val notesInBar = mutableListOf<ScoreNote>()
            var measureMaxEnd = 0.0
            var measureShapesFillShort = true

            for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
                val handRaw = raw.notes.filter { it.hand == hand }.sortedBy { it.xCenter }
                if (handRaw.isEmpty()) {
                    val (wrType, wrDots) = NoteType.fromDurationWithDots(barBeats)
                    notesInBar.add(
                        ScoreNote(
                            id = "${scoreId}_m${mNumber}_${hand.name.first()}_rest",
                            pitch = null,
                            isRest = true,
                            hand = hand,
                            staff = if (hand == Hand.RIGHT) 1 else 2,
                            voice = if (hand == Hand.RIGHT) 1 else 2,
                            startBeatInMeasure = 0.0,
                            durationBeats = barBeats,
                            noteType = wrType,
                            dotted = wrDots > 0,
                            dotCount = wrDots
                        )
                    )
                    continue
                }

                // Multi-voice separation: split opposite-stem simultaneous symbols on the same staff into independent voices
                val voicedGroups = splitIntoVoices(handRaw, hand, raw.staffSpace)
                // True bar-level accidental persistence shared across voices on the same staff (resets at barline!)
                val activeMeasureAlters = HashMap<Pair<Char, Int>, Int>()

                for ((voiceId, voiceRaw) in voicedGroups) {
                    val clusters = clusterByChordAndX(voiceRaw.sortedBy { it.xCenter }, raw.staffSpace * 0.55f, raw.staffSpace * 0.45f)
                    val clusterReps = clusters.map { cl ->
                        // Prefer modal beam/dot counts weighted by confidence so one stray stem artifact
                        // cannot corrupt the rhythmic value of an entire chord.
                        val modalBeam = cl.groupBy { it.beamCount }
                            .maxByOrNull { (_, members) -> members.sumOf { it.confidence.toDouble() } }
                            ?.key ?: cl.first().beamCount
                        val modalDot = cl.groupBy { it.dotCount }
                            .maxByOrNull { (_, members) -> members.sumOf { it.confidence.toDouble() } }
                            ?.key ?: cl.first().dotCount
                        cl.first().copy(beamCount = modalBeam, dotCount = modalDot)
                    }

                    // Detect 3:2 triplet groups (8th, quarter, or 16th) when 3 evenly-spaced same-value symbols
                    // improve bar-duration fit across any meter (2/4, 3/4, 4/4, 2/2, etc.)
                    val tripletClusterFlags = BooleanArray(clusters.size)
                    val rawShapeDurations = clusterReps.map { shapeBeats(it, barBeats) }
                    val rawTotalShape = rawShapeDurations.sum()
                    if (clusters.size >= 3 && rawTotalShape > barBeats + 0.12) {
                        var idxTri = 0
                        while (idxTri + 2 < clusterReps.size) {
                            val a = clusterReps[idxTri]
                            val b = clusterReps[idxTri + 1]
                            val c = clusterReps[idxTri + 2]
                            val sameValue = !a.isRest && !b.isRest && !c.isRest &&
                                !a.isHollow && !b.isHollow && !c.isHollow &&
                                a.dotCount == 0 && b.dotCount == 0 && c.dotCount == 0 &&
                                a.beamCount == b.beamCount && b.beamCount == c.beamCount &&
                                a.beamCount in 0..2
                            if (sameValue) {
                                val d1 = b.xCenter - a.xCenter
                                val d2 = c.xCenter - b.xCenter
                                val minGap = min(d1, d2).coerceAtLeast(1f)
                                val maxGap = max(d1, d2)
                                val saving = shapeBeats(a, barBeats) // 3 * v - 2 * v = v
                                if (maxGap / minGap <= 1.45f) {
                                    val nextTriSum = rawTotalShape - saving
                                    if (abs(nextTriSum - barBeats) < abs(rawTotalShape - barBeats) - (saving * 0.45)) {
                                        tripletClusterFlags[idxTri] = true
                                        tripletClusterFlags[idxTri + 1] = true
                                        tripletClusterFlags[idxTri + 2] = true
                                        idxTri += 3
                                        continue
                                    }
                                }
                            }
                            idxTri++
                        }
                    }

                    val shapeDurations = clusterReps.mapIndexed { cIdx, rep ->
                        if (tripletClusterFlags[cIdx]) (shapeBeats(rep, barBeats) * 2.0 / 3.0) else shapeBeats(rep, barBeats)
                    }
                    val totalShape = shapeDurations.sum()
                    val shapesFillBar = abs(totalShape - barBeats) < 0.08
                    // Authentic pickup (anacrusis) or complementary incomplete final bar: do NOT stretch into a full bar!
                    val isAuthenticShortBar = !shapesFillBar &&
                        !raw.usedFallbackBarSlicing &&
                        !raw.headerConflict &&
                        rawMeasures.size >= 2 &&
                        (idx == 0 || idx == rawMeasures.lastIndex) &&
                        totalShape >= 0.25 && totalShape < barBeats - 0.20 &&
                        (totalShape * 8.0).let { abs(it - it.roundToInt()) < 0.12 }
                    if (!isAuthenticShortBar && totalShape < barBeats - 0.20) {
                        measureShapesFillShort = false
                    }
                    val beatGrid = if (clusterReps.any { it.beamCount >= 3 || it.restType == NoteType.THIRTY_SECOND }) 0.125 else 0.25
                    val firstX = clusters.first().map { it.xCenter }.average().toFloat()
                    val contentStart = if (firstX - raw.xStart <= raw.staffSpace * 3.6f) {
                        (firstX - raw.staffSpace * 0.5f).coerceAtLeast(raw.xStart.toFloat())
                    } else {
                        raw.xStart.toFloat()
                    }
                    val contentSpan = (raw.xEnd - contentStart).coerceAtLeast(raw.staffSpace * 4f)

                    val mappedBeats = if (shapesFillBar || isAuthenticShortBar) {
                        var acc = 0.0
                        shapeDurations.map { dur -> val b = acc; acc += dur; b }.toMutableList()
                    } else if (clusters.size >= 2 && totalShape in (barBeats * 0.72)..(barBeats * 1.28)) {
                        val scale = barBeats / totalShape.coerceAtLeast(0.125)
                        var acc = if (firstX - raw.xStart <= raw.staffSpace * 3.6f) 0.0 else {
                            val leadRatio = ((firstX - raw.xStart) / measureSpan).coerceIn(0f, 0.5f)
                            ((leadRatio * barBeats / beatGrid).roundToInt() * beatGrid)
                        }
                        shapeDurations.mapIndexed { cIdx, dur ->
                            val b = acc.coerceIn(0.0, (barBeats - beatGrid).coerceAtLeast(0.0))
                            val step = if (tripletClusterFlags[cIdx]) 1.0 / 3.0 else (((dur * scale) / beatGrid).roundToInt() * beatGrid).coerceAtLeast(beatGrid)
                            acc += step
                            b
                        }.toMutableList()
                    } else clusters.map { cluster ->
                        val avgX = cluster.map { it.xCenter }.average().toFloat()
                        val ratio = ((avgX - contentStart) / contentSpan).coerceIn(0f, 0.96f)
                        val rawBeat = ratio * barBeats
                        ((rawBeat / beatGrid).roundToInt() * beatGrid)
                            .coerceIn(0.0, (barBeats - beatGrid).coerceAtLeast(0.0))
                    }.toMutableList()

                    if (!shapesFillBar && !isAuthenticShortBar && mappedBeats.isNotEmpty() && mappedBeats[0] in 0.12..0.26) {
                        if (firstX - raw.xStart <= raw.staffSpace * 3.6f) {
                            mappedBeats[0] = 0.0
                        }
                    }

                    for (cIdx in (if (shapesFillBar || isAuthenticShortBar) mappedBeats.size else 1) until mappedBeats.size) {
                        if (!tripletClusterFlags[cIdx] && mappedBeats[cIdx] <= mappedBeats[cIdx - 1]) {
                            mappedBeats[cIdx] = (mappedBeats[cIdx - 1] + beatGrid).coerceAtMost((barBeats - beatGrid).coerceAtLeast(0.0))
                        }
                    }

                    clusters.forEachIndexed { cIdx, cluster ->
                        val isTriplet = tripletClusterFlags[cIdx]
                        val beat = if (isTriplet) mappedBeats[cIdx] else snapBeat(mappedBeats[cIdx])
                        val nextBeat = if (cIdx + 1 < mappedBeats.size) mappedBeats[cIdx + 1] else (if (isAuthenticShortBar) totalShape else barBeats)
                        val gapBeats = (nextBeat - beat).coerceIn(0.125, barBeats)

                        val rep = clusterReps[cIdx]
                        val rawShape = shapeBeats(rep, barBeats)
                        val shapeTarget = if (isTriplet) (rawShape * 2.0 / 3.0) else rawShape
                        // Trust detected symbol shapes (hollow/stem/beam/dot) rather than overriding rhythm from X spacing.
                        // When a bar doesn't sum cleanly, flag the affected notes uncertain instead of silently mutating durations.
                        val baseTarget = when {
                            shapesFillBar || isAuthenticShortBar || isTriplet -> shapeTarget
                            rep.isRest -> shapeTarget.coerceAtMost(barBeats - beat)
                            else -> shapeTarget.coerceAtMost((barBeats - beat).coerceAtLeast(0.125))
                        }.coerceAtMost((barBeats - beat).coerceAtLeast(0.125))

                        val rhythmForced = !shapesFillBar && !isAuthenticShortBar && (
                            raw.usedFallbackBarSlicing ||
                                raw.headerConflict ||
                                abs(totalShape - barBeats) > 0.25
                            )

                        val (noteType, dotCnt) = when {
                            isTriplet -> when (rep.beamCount) {
                                0 -> NoteType.QUARTER to 0
                                2 -> NoteType.SIXTEENTH to 0
                                else -> NoteType.EIGHTH to 0
                            }
                            rep.isRest && rep.restType != null -> rep.restType to rep.dotCount.coerceIn(0, 2)
                            else -> NoteType.fromDurationWithDots(baseTarget)
                        }
                        val finalDots = if (isTriplet) 0 else max(dotCnt, if (rep.dotCount >= 2 && abs(baseTarget - noteType.baseBeats * 1.75) < 0.08) 2 else 0)
                        val quantizedDur = when {
                            isTriplet -> (noteType.baseBeats * 2.0 / 3.0)
                            else -> NoteType.exactDurationFor(noteType, finalDots).coerceAtMost((barBeats - beat).coerceAtLeast(0.125))
                        }

                        if (beat + quantizedDur > measureMaxEnd) measureMaxEnd = beat + quantizedDur

                        if (rep.isRest) {
                            notesInBar.add(
                                ScoreNote(
                                    id = "${scoreId}_m${mNumber}_${hand.name.first()}_v${voiceId}_r$cIdx",
                                    pitch = null,
                                    isRest = true,
                                    hand = hand,
                                    staff = if (hand == Hand.RIGHT) 1 else 2,
                                    voice = voiceId,
                                    startBeatInMeasure = beat,
                                    durationBeats = quantizedDur,
                                    noteType = noteType,
                                    dotted = finalDots > 0,
                                    dotCount = finalDots,
                                    confidence = rep.confidence,
                                    isUncertain = rep.isUncertain,
                                    clef = rep.clef
                                )
                            )
                            return@forEachIndexed
                        }

                        val seenDiatonic = HashSet<Int>()
                        cluster.forEachIndexed { nIdx, rn ->
                            if (!seenDiatonic.add(rn.diatonicIndex)) return@forEachIndexed
                            val basePitch = Pitch.fromDiatonicIndex(rn.diatonicIndex, alter = 0)
                            val keyAlter = activeKeySig.keyAlterForStep(basePitch.step)
                            val stepOct = basePitch.step to basePitch.octave
                            val prevailing = activeMeasureAlters[stepOct] ?: keyAlter
                            val alter = rn.detectedAlter ?: prevailing
                            val pitch = Pitch(step = basePitch.step, alter = alter, octave = basePitch.octave)
                            val acc = if (rn.detectedAlter != null && alter != prevailing) {
                                activeMeasureAlters[stepOct] = alter
                                when (alter) {
                                    2 -> Accidental.DOUBLE_SHARP
                                    1 -> Accidental.SHARP
                                    0 -> Accidental.NATURAL
                                    -1 -> Accidental.FLAT
                                    -2 -> Accidental.DOUBLE_FLAT
                                    else -> Accidental.NONE
                                }
                            } else {
                                if (rn.detectedAlter != null) {
                                    activeMeasureAlters[stepOct] = alter
                                }
                                Accidental.NONE
                            }

                            val effectiveConf = if (rhythmForced) min(rn.confidence, 0.65f) else rn.confidence
                            val effectiveUncertain = rn.isUncertain || rhythmForced || effectiveConf < 0.72f
                            notesInBar.add(
                                ScoreNote(
                                    id = "${scoreId}_m${mNumber}_${hand.name.first()}_v${voiceId}_${cIdx}_$nIdx",
                                    pitch = pitch,
                                    isRest = false,
                                    hand = hand,
                                    staff = if (hand == Hand.RIGHT) 1 else 2,
                                    voice = voiceId,
                                    startBeatInMeasure = beat,
                                    durationBeats = quantizedDur,
                                    noteType = noteType,
                                    dotted = finalDots > 0,
                                    accidental = acc,
                                    chordWithPrevious = nIdx > 0,
                                    velocity = if (hand == Hand.RIGHT) 88 else 72,
                                    confidence = effectiveConf,
                                    isUncertain = effectiveUncertain,
                                    tupletActual = if (isTriplet) 3 else null,
                                    tupletNormal = if (isTriplet) 2 else null,
                                    dotCount = finalDots,
                                    clef = rn.clef,
                                    tieStart = rn.tieStart,
                                    tieStop = rn.tieStop
                                )
                            )
                        }
                    }
                }
            }

            val isPickupBar = idx == 0 && rawMeasures.size >= 2 &&
                !raw.usedFallbackBarSlicing && !raw.headerConflict &&
                measureShapesFillShort && measureMaxEnd > 0.2 && measureMaxEnd < barBeats - 0.2
            val isIncompleteEndBar = idx == rawMeasures.lastIndex && rawMeasures.size >= 2 &&
                !raw.usedFallbackBarSlicing && !raw.headerConflict &&
                measureShapesFillShort && measureMaxEnd > 0.2 && measureMaxEnd < barBeats - 0.2
            val actualDur = if (isPickupBar || isIncompleteEndBar) snapBeat(measureMaxEnd) else null
            // Trim auto-generated empty-hand placeholder whole rests in pickup/incomplete ending bars to actualDur
            val trimmedNotes = if (actualDur != null) {
                val (rType, rDots) = NoteType.fromDurationWithDots(actualDur)
                notesInBar.map { n ->
                    if (n.isRest && n.id.endsWith("_rest") && n.durationBeats > actualDur + 0.05) {
                        n.copy(durationBeats = actualDur, noteType = rType, dotted = rDots > 0, dotCount = rDots)
                    } else n
                }
            } else notesInBar
            val sorted = trimmedNotes.sortedWith(
                compareBy({ it.startBeatInMeasure }, { it.staff }, { it.voice }, { -(it.pitch?.midiNumber ?: 0) })
            )
            val clefMap = buildMap<Int, Clef> {
                if (idx == 0) {
                    put(1, raw.trebleClef)
                    put(2, raw.bassClef)
                } else {
                    if (raw.trebleClef != activeTrebleClef) put(1, raw.trebleClef)
                    if (raw.bassClef != activeBassClef) put(2, raw.bassClef)
                }
            }
            activeTrebleClef = raw.trebleClef
            activeBassClef = raw.bassClef
            finalMeasures.add(
                ScoreMeasure(
                    number = mNumber,
                    notes = sorted,
                    keySignature = measureKeyChange,
                    timeSignature = measureTimeChange,
                    tempoBpm = raw.tempoBpmHint?.takeIf { idx > 0 },
                    isPickup = isPickupBar,
                    actualDurationBeats = actualDur,
                    clefChanges = clefMap
                )
            )
        }

        val cleanTitle = title.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { "Studio Vision OMR Score" }

        val prelimDoc = ScoreDocument(
            id = scoreId,
            title = cleanTitle,
            composer = "Studio Vision OMR AI",
            genre = "Vision OMR",
            difficulty = "Custom",
            keySignature = globalKeySig,
            timeSignature = globalTimeSig,
            tempoBpm = globalTempoBpm,
            measures = finalMeasures,
            pedalEvents = emptyList(),
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true,
            pageCount = pageCount.coerceAtLeast(1),
            isAiArrangement = false,
            sourceProvenance = "Original · Vision OMR"
        )

        val withPedals = prelimDoc.copy(pedalEvents = PianoHarmonyAnalyzer.generateSmartPedalEvents(prelimDoc))
        val withFingers = FingeringAnalyzer.applyAiFingeringToScore(withPedals, overwriteExisting = false)
        val enriched = ScoreSanitizer.clean(withFingers)
        val verification = OmrSelfVerifier.verify(enriched, validateXmlRoundtrip = true)

        val report = PianoHarmonyAnalyzer.buildReport(
            score = enriched,
            sourceLabel = sourceLabel,
            mediaDurationMs = 0L,
            usedVisualKeyframes = true,
            confidencePercent = verification.confidencePercent
        )
        return enriched to report
    }

    private fun shapeBeats(n: RawOmrNote, barBeats: Double = 4.0): Double {
        val base = if (n.isRest && n.restType != null) {
            if (n.restType == NoteType.WHOLE) barBeats else n.restType.baseBeats
        } else when {
            n.isHollow && !n.hasStem -> 4.0
            n.isHollow -> 2.0
            n.beamCount >= 3 -> 0.125
            n.beamCount == 2 -> 0.25
            n.beamCount == 1 -> 0.5
            else -> 1.0
        }
        return when {
            n.dotCount >= 2 && base in 0.125..2.0 -> base * 1.75
            n.dotCount == 1 && base in 0.125..2.0 -> base * 1.5
            else -> base
        }
    }

    /**
     * Separates true multi-voice writing on a single staff (e.g., stem-up melody + stem-down accompaniment
     * overlapping horizontally) while keeping same-stem chords together.
     */
    private fun splitIntoVoices(handRaw: List<RawOmrNote>, hand: Hand, staffSpace: Float): List<Pair<Int, List<RawOmrNote>>> {
        val baseVoice = if (hand == Hand.RIGHT) 1 else 2
        val altVoice = if (hand == Hand.RIGHT) 3 else 4
        val notesOnly = handRaw.filter { !it.isRest && it.stemIsUp != null }
        val hasUp = notesOnly.any { it.stemIsUp == true }
        val hasDown = notesOnly.any { it.stemIsUp == false }
        val overlapTol = (staffSpace * 1.45f).coerceAtLeast(10f)
        // Only split into 2 voices if opposite-stem notes actually overlap horizontally (same beat column)
        val hasOppositeOverlap = hasUp && hasDown && notesOnly.any { a ->
            a.stemIsUp == true && notesOnly.any { b ->
                b.stemIsUp == false && abs(a.xCenter - b.xCenter) <= overlapTol
            }
        }
        if (!hasOppositeOverlap) return listOf(baseVoice to handRaw)

        val v1 = mutableListOf<RawOmrNote>()
        val v2 = mutableListOf<RawOmrNote>()
        for (n in handRaw) {
            if (n.isRest) {
                v1.add(n)
            } else if (n.stemIsUp == false) {
                v2.add(n)
            } else {
                v1.add(n)
            }
        }
        return buildList {
            if (v1.isNotEmpty()) add(baseVoice to v1)
            if (v2.isNotEmpty()) add(altVoice to v2)
        }
    }

    private fun clusterByChordAndX(
        handRaw: List<RawOmrNote>,
        xTol: Float,
        stemTol: Float
    ): List<List<RawOmrNote>> {
        val clusters = mutableListOf<MutableList<RawOmrNote>>()
        for (n in handRaw) {
            if (n.isRest) {
                clusters.add(mutableListOf(n))
                continue
            }
            val match = clusters.lastOrNull { cl ->
                if (cl.first().isRest) return@lastOrNull false
                val sameStem = n.stemX != null && cl.any { prev ->
                    prev.stemX != null &&
                        prev.stemIsUp == n.stemIsUp &&
                        abs(prev.stemX - n.stemX) <= stemTol
                }
                val stemlessAligned = n.stemX == null && cl.all { it.stemX == null } && abs(cl.first().xCenter - n.xCenter) <= xTol
                val sameDirClose = n.stemIsUp == cl.first().stemIsUp && abs(cl.first().xCenter - n.xCenter) <= xTol
                sameStem || stemlessAligned || sameDirClose
            }
            if (match != null) match.add(n) else clusters.add(mutableListOf(n))
        }
        return clusters
    }

    private fun inferTimeSignature(measures: List<RawOmrMeasure>): TimeSignature {
        // 1) Prefer explicit engraved time signature digits when detected on system headers
        val explicitHints = measures.mapNotNull { it.timeSigHint }
        if (explicitHints.isNotEmpty()) {
            return explicitHints.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
        }

        // 2) Otherwise vote by total engraved rhythmic shape durations per measure (supports compound & simple meters)
        val candidates = listOf(
            TimeSignature(4, 4) to 4.0,
            TimeSignature(3, 4) to 3.0,
            TimeSignature(2, 4) to 2.0,
            TimeSignature(2, 2) to 4.0,
            TimeSignature(6, 8) to 3.0,
            TimeSignature(9, 8) to 4.5,
            TimeSignature(12, 8) to 6.0,
            TimeSignature(3, 8) to 1.5,
            TimeSignature(5, 4) to 5.0
        )
        val votes = IntArray(candidates.size)
        for (m in measures) {
            if (m.usedFallbackBarSlicing) continue
            for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
                val handRaw = m.notes.filter { it.hand == hand }.sortedBy { it.xCenter }
                if (handRaw.size < 2) continue
                val clusters = clusterByChordAndX(handRaw, m.staffSpace * 0.55f, m.staffSpace * 0.45f)
                val sum = clusters.sumOf { shapeBeats(it.first()) }
                val eighthCount = clusters.count { it.first().beamCount == 1 }
                candidates.forEachIndexed { i, (ts, len) ->
                    if (abs(sum - len) < 0.05) {
                        if (ts.beatType == 8 && eighthCount < ts.beats / 2) return@forEachIndexed
                        if (ts == TimeSignature(2, 2)) return@forEachIndexed // require explicit cut sign for 2/2 vs 4/4
                        votes[i]++
                    }
                }
            }
        }
        val best = votes.indices.maxByOrNull { votes[it] } ?: 0
        return if (votes[best] == 0 || votes[best] <= votes[0]) TimeSignature(4, 4) else candidates[best].first
    }

    private fun estimateKeySignature(measures: List<RawOmrMeasure>): KeySignature {
        val hints = measures.mapNotNull { it.keyFifthsHint }
        // Non-zero header key signatures carry higher confidence than accidental fallback 0
        val nonZeroHints = hints.filter { it != 0 }
        val fifthsFromHeader = if (nonZeroHints.isNotEmpty()) {
            nonZeroHints.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        } else {
            hints.firstOrNull()
        }

        val pcWeights = DoubleArray(12)
        var sharpSigns = 0
        var flatSigns = 0
        for (m in measures) {
            for (n in m.notes) {
                val alter = n.detectedAlter ?: if (fifthsFromHeader != null) {
                    val step = Pitch.fromDiatonicIndex(n.diatonicIndex, 0).step
                    KeySignature(fifthsFromHeader, "major").keyAlterForStep(step)
                } else 0
                val p = Pitch.fromDiatonicIndex(n.diatonicIndex, alter = alter)
                pcWeights[p.midiNumber % 12] += 1.0
                when (n.detectedAlter) {
                    1 -> sharpSigns++
                    -1 -> flatSigns++
                }
            }
        }

        val majorFifthsMap = intArrayOf(0, -5, 2, -3, 4, -1, 6, 1, -4, 3, -2, 5)
        val minorFifthsMap = intArrayOf(-3, 4, -1, -6, 1, -4, 3, -2, 5, 0, -5, 2)

        if (fifthsFromHeader != null) {
            val f = fifthsFromHeader.coerceIn(-7, 7)
            val majTonic = majorFifthsMap.indexOfFirst { it == f }.coerceAtLeast(0)
            val minTonic = minorFifthsMap.indexOfFirst { it == f }.coerceAtLeast(0)
            val majCorr = pearsonCorr(DoubleArray(12) { pcWeights[(majTonic + it) % 12] }, MAJOR_PROFILE)
            val minCorr = pearsonCorr(DoubleArray(12) { pcWeights[(minTonic + it) % 12] }, MINOR_PROFILE)
            return if (minCorr > majCorr + 0.08) KeySignature(f, "minor") else KeySignature(f, "major")
        }

        if (sharpSigns + flatSigns == 0) {
            val majCorr = pearsonCorr(pcWeights, MAJOR_PROFILE)
            val minCorr = pearsonCorr(DoubleArray(12) { pcWeights[(9 + it) % 12] }, MINOR_PROFILE)
            return if (minCorr > majCorr + 0.12) KeySignature(0, "minor") else KeySignature(0, "major")
        }

        val biasFifths = when {
            sharpSigns > flatSigns * 1.8 && sharpSigns >= 3 -> 1
            flatSigns > sharpSigns * 1.8 && flatSigns >= 3 -> -1
            else -> 0
        }
        return KeySignature(fifths = biasFifths, mode = "major")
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
}
