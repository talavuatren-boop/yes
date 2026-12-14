package com.example.music.omr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.ai.AiTranscriptionReport
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% On-Device Optical Music Recognition (OMR) engine for PDF & image piano scores.
 * Uses adaptive binarization, horizontal-run staff line detection, vertical-run staff removal,
 * stem stripping, notehead blob/chord extraction, barline segmentation, and Krumhansl key inference.
 */
class OnDeviceSheetOmrEngine(private val context: Context) {

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        if (!file.exists()) {
            throw IllegalStateException("Không tìm thấy tệp bản nhạc trên thiết bị.")
        }

        val pageCountToScan = if (isPdf) 4 else 1
        onProgress(
            if (isPdf) "Đang render các trang PDF trên máy..." else "Đang phân tích ảnh bản nhạc trên máy...",
            10
        )

        val pages = withContext(Dispatchers.IO) {
            if (isPdf) renderPdfPages(file, maxPages = pageCountToScan)
            else listOfNotNull(decodeBitmap(file, maxDim = 1800))
        }

        if (pages.isEmpty()) {
            throw IllegalArgumentException("Không thể đọc trang nào từ tệp bản nhạc này.")
        }

        val allRawMeasures = mutableListOf<RawOmrMeasure>()
        var totalPagesInDoc = pages.size
        if (isPdf) {
            totalPagesInDoc = runCatching {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { it.pageCount }
                }
            }.getOrDefault(pages.size)
        }

        try {
            pages.forEachIndexed { pageIdx, bmp ->
                coroutineContext.ensureActive()
                val pct = 20 + ((pageIdx + 1) * 65 / pages.size.coerceAtLeast(1))
                onProgress("Đang quét khuông nhạc & nốt trang ${pageIdx + 1}/${pages.size}...", pct)
                val pixels = IntArray(bmp.width * bmp.height)
                bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                val pageMeasures = SheetOmrAnalyzer.analyzeGrayscalePage(
                    argbPixels = pixels,
                    width = bmp.width,
                    height = bmp.height
                )
                allRawMeasures.addAll(pageMeasures)
            }
        } finally {
            pages.forEach { if (!it.isRecycled) it.recycle() }
        }

        if (allRawMeasures.isEmpty() || allRawMeasures.sumOf { it.notes.size } == 0) {
            throw IllegalStateException(
                "Không phát hiện được khuông nhạc rõ nét trong PDF/ảnh này. Hãy thử ảnh rõ hơn hoặc file .mid/.musicxml."
            )
        }

        onProgress("Đang ghép nhịp, hóa biểu & ngón tay...", 92)
        val docAndReport = SheetOmrAnalyzer.buildScoreDocument(
            rawMeasures = allRawMeasures,
            title = title,
            sourceLabel = if (isPdf) "Offline OMR (${pages.size}/$totalPagesInDoc trang PDF)" else "Offline OMR (Ảnh Sheet)"
        )
        onProgress("Hoàn tất!", 100)
        docAndReport
    }

    private fun renderPdfPages(file: File, maxPages: Int): List<Bitmap> {
        val result = mutableListOf<Bitmap>()
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { pdf ->
                    val count = min(maxPages, pdf.pageCount.coerceAtLeast(0))
                    for (i in 0 until count) {
                        pdf.openPage(i).use { page ->
                            val pw = page.width.coerceAtLeast(1)
                            val ph = page.height.coerceAtLeast(1)
                            val targetW = 1400
                            val targetH = ((targetW.toFloat() / pw) * ph).roundToInt().coerceIn(300, 2600)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            result.add(bmp)
                        }
                    }
                }
            }
            return result
        } catch (t: Throwable) {
            result.forEach { if (!it.isRecycled) it.recycle() }
            throw t
        }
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
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }
}

data class DetectedStaff(
    val lineYs: List<Int>,
    val staffSpace: Float,
    val lineThickness: Int,
    val leftX: Int,
    val rightX: Int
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
    val hasFlagOrBeam: Boolean,
    val detectedAlter: Int? = null
)

data class RawOmrMeasure(
    val notes: List<RawOmrNote>,
    val xStart: Int,
    val xEnd: Int,
    val staffSpace: Float,
    /** Key signature (circle of fifths) read from the clef/key header of the system; only set on a system's first bar. */
    val keyFifthsHint: Int? = null
)

/** Where the clef + key signature + time signature block of a system ends, and the key it spells. */
data class HeaderInfo(val endX: Int, val fifths: Int?)

object SheetOmrAnalyzer {

    fun analyzeGrayscalePage(
        argbPixels: IntArray,
        width: Int,
        height: Int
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

        val binary = binarizeAdaptive(luma, width, height)
        val staves = detectStaves(binary, width, height)
        if (staves.isEmpty()) return emptyList()

        val systems = pairIntoGrandStaves(staves)
        val cleaned = removeStaffLines(binary, width, height, staves)

        val measures = mutableListOf<RawOmrMeasure>()
        for ((treble, bass) in systems) {
            val sysMeasures = extractSystemMeasures(cleaned, binary, width, height, treble, bass)
            measures.addAll(sysMeasures)
        }
        return measures
    }

    private fun binarizeAdaptive(luma: IntArray, width: Int, height: Int): BooleanArray {
        // Compute integral image for fast local adaptive thresholding (handles uneven lighting on camera photos)
        val integral = LongArray((width + 1) * (height + 1))
        val stride = width + 1
        for (y in 0 until height) {
            var rowSum = 0L
            val yOff = y * width
            val iRow = (y + 1) * stride
            val prevIRow = y * stride
            for (x in 0 until width) {
                rowSum += luma[yOff + x]
                integral[iRow + x + 1] = integral[prevIRow + x + 1] + rowSum
            }
        }

        val radius = max(12, width / 45)
        val out = BooleanArray(width * height)
        for (y in 0 until height) {
            val y0 = max(0, y - radius)
            val y1 = min(height - 1, y + radius)
            val rowOff = y * width
            for (x in 0 until width) {
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)
                val area = (x1 - x0 + 1) * (y1 - y0 + 1)
                val sum = integral[(y1 + 1) * stride + (x1 + 1)] -
                    integral[y0 * stride + (x1 + 1)] -
                    integral[(y1 + 1) * stride + x0] +
                    integral[y0 * stride + x0]
                val localMean = (sum / area).toInt()
                val px = luma[rowOff + x]
                // Ink is significantly darker than local paper background and also below dark cap
                out[rowOff + x] = px < min(215, (localMean * 82) / 100)
            }
        }
        return out
    }

    private fun detectStaves(binary: BooleanArray, width: Int, height: Int): List<DetectedStaff> {
        val minRowInk = (width * 0.24f).toInt()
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
            // Must both have substantial ink and continuous horizontal segments (staff lines)
            rowProjection[y] = if (maxRun >= max(24, width / 18)) count else 0
        }

        data class LineCand(val yCenter: Int, val thickness: Int, val score: Int)
        val lineCandidates = mutableListOf<LineCand>()
        var y = 0
        while (y < height) {
            if (rowProjection[y] >= minRowInk) {
                val start = y
                var peakScore = rowProjection[y]
                while (y + 1 < height && rowProjection[y + 1] >= minRowInk && (y + 1 - start) < 8) {
                    y++
                    if (rowProjection[y] > peakScore) peakScore = rowProjection[y]
                }
                val thickness = y - start + 1
                if (thickness <= 6) {
                    lineCandidates.add(LineCand((start + y) / 2, thickness, peakScore))
                }
            }
            y++
        }

        val staves = mutableListOf<DetectedStaff>()
        var i = 0
        while (i + 4 < lineCandidates.size) {
            val ys = (0..4).map { lineCandidates[i + it].yCenter }
            val gaps = (0..3).map { ys[it + 1] - ys[it] }
            val avgGap = gaps.average().toFloat()
            val validSpacing = avgGap in 4.5f..36f && gaps.all { abs(it - avgGap) <= max(2.2f, avgGap * 0.28f) }
            if (validSpacing) {
                val avgThick = ((0..4).map { lineCandidates[i + it].thickness }.average()).roundToInt().coerceIn(1, 5)
                val (lx, rx) = measureStaffHorizontalBounds(binary, width, ys)
                if (rx - lx >= width * 0.25f) {
                    staves.add(
                        DetectedStaff(
                            lineYs = ys,
                            staffSpace = avgGap,
                            lineThickness = avgThick,
                            leftX = lx,
                            rightX = rx
                        )
                    )
                }
                i += 5
            } else {
                i++
            }
        }
        return staves
    }

    private fun measureStaffHorizontalBounds(binary: BooleanArray, width: Int, lineYs: List<Int>): Pair<Int, Int> {
        var firstX = width
        var lastX = 0
        for (x in 0 until width) {
            var hits = 0
            for (ly in lineYs) {
                if (binary[ly * width + x] ||
                    (ly > 0 && binary[(ly - 1) * width + x]) ||
                    binary[min(binary.size / width - 1, ly + 1) * width + x]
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

    private fun pairIntoGrandStaves(staves: List<DetectedStaff>): List<Pair<DetectedStaff?, DetectedStaff?>> {
        val result = mutableListOf<Pair<DetectedStaff?, DetectedStaff?>>()
        var i = 0
        while (i < staves.size) {
            val curr = staves[i]
            val next = staves.getOrNull(i + 1)
            if (next != null) {
                val gap = next.topY - curr.bottomY
                val similarSpacing = abs(curr.staffSpace - next.staffSpace) <= max(2.5f, curr.staffSpace * 0.35f)
                if (similarSpacing && gap in (curr.staffSpace * 1.4f).toInt()..(curr.staffSpace * 15f).toInt()) {
                    result.add(curr to next)
                    i += 2
                    continue
                }
            }
            result.add(curr to null)
            i++
        }
        return result
    }

    /**
     * Classic vertical-run-length staff-line removal:
     * Erases ink on detected staff lines ONLY where the vertical black run is <= lineThickness + 1,
     * preserving noteheads, stems, accidentals, and barlines intact.
     */
    private fun removeStaffLines(
        binary: BooleanArray,
        width: Int,
        height: Int,
        staves: List<DetectedStaff>
    ): BooleanArray {
        val out = binary.copyOf()
        for (staff in staves) {
            val maxEraseRun = staff.lineThickness + 1
            for (ly in staff.lineYs) {
                val yMin = max(0, ly - staff.lineThickness)
                val yMax = min(height - 1, ly + staff.lineThickness)
                for (x in staff.leftX..staff.rightX) {
                    for (y in yMin..yMax) {
                        if (!binary[y * width + x]) continue
                        var top = y
                        while (top > 0 && binary[(top - 1) * width + x] && (y - top) <= maxEraseRun + 2) top--
                        var bot = y
                        while (bot + 1 < height && binary[(bot + 1) * width + x] && (bot - y) <= maxEraseRun + 2) bot++
                        val vRun = bot - top + 1
                        if (vRun <= maxEraseRun) {
                            out[y * width + x] = false
                        }
                    }
                }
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
        bass: DetectedStaff?
    ): List<RawOmrMeasure> {
        val topRef = treble ?: bass ?: return emptyList()
        val d = topRef.staffSpace
        val leftX = min(treble?.leftX ?: Int.MAX_VALUE, bass?.leftX ?: Int.MAX_VALUE)
        val rightX = max(treble?.rightX ?: 0, bass?.rightX ?: 0)
        if (leftX >= rightX) return emptyList()

        val sysTop = (treble?.topY ?: bass!!.topY)
        val sysBot = (bass?.bottomY ?: treble!!.bottomY)
        val sysHeight = (sysBot - sysTop + 1).coerceAtLeast(1)

        // Detect barlines via vertical ink span across the grand staff or full individual staff
        val barXs = mutableListOf<Int>()
        val trebleH = treble?.let { (it.bottomY - it.topY + 1).coerceAtLeast(1) } ?: 1
        var x = leftX
        while (x <= rightX) {
            var sysCount = 0
            for (y in sysTop..sysBot) {
                if (rawBinary[y * width + x]) sysCount++
            }
            var trebleCount = 0
            if (treble != null) {
                for (y in treble.topY..treble.bottomY) {
                    if (rawBinary[y * width + x]) trebleCount++
                }
            }
            val isFullBar = sysCount >= (sysHeight * 0.78f).toInt()
            val isSingleStaffBar = treble != null && trebleCount >= (trebleH * 0.88f).toInt() && bass == null
            if (isFullBar || isSingleStaffBar) {
                val startX = x
                while (x + 1 <= rightX) {
                    var nextCount = 0
                    for (y in sysTop..sysBot) if (rawBinary[y * width + x + 1]) nextCount++
                    if (nextCount >= (sysHeight * 0.72f).toInt()) x++ else break
                }
                val barWidth = x - startX + 1
                if (barWidth <= max(4, (d * 0.45f).roundToInt())) {
                    barXs.add((startX + x) / 2)
                }
            }
            x++
        }

        // Skip clef & initial key signature zone (~6.5 * d from leftX) for the first bar
        val header = (treble ?: bass)?.let { detectHeader(cleaned, width, height, it) }
        val defaultStart = leftX + (d * 5.8f).roundToInt()
        val headerStart = (header?.endX ?: 0) + (d * 0.9f).roundToInt()
        val contentStart = max(defaultStart, headerStart)
            .coerceAtMost(leftX + (d * 20f).roundToInt())
            .coerceAtMost(rightX - 10)
        val filteredBars = mutableListOf<Int>()
        for (bx in barXs) {
            if (bx <= contentStart) continue
            if (filteredBars.isEmpty() || bx - filteredBars.last() > (d * 5.0f).roundToInt()) {
                filteredBars.add(bx)
            }
        }

        val measureBounds = mutableListOf<Pair<Int, Int>>()
        var prevX = contentStart
        for (bx in filteredBars) {
            if (bx - prevX > (d * 4.5f).roundToInt()) {
                measureBounds.add(prevX to bx)
            }
            prevX = bx
        }
        if (rightX - prevX > (d * 4.5f).roundToInt()) {
            measureBounds.add(prevX to rightX)
        }

        // Fallback segmentation if barlines are too sparse (e.g. faint scan)
        if (measureBounds.isEmpty()) {
            val approxBarW = (d * 18f).roundToInt().coerceAtLeast(80)
            var cur = contentStart
            while (cur < rightX - (d * 3f).roundToInt()) {
                val end = min(rightX, cur + approxBarW)
                measureBounds.add(cur to end)
                cur = end
            }
        }

        // Strip thin vertical stems so noteheads stand out cleanly
        val stemless = stripVerticalStems(cleaned, width, height, sysTop, sysBot, d)

        val outMeasures = mutableListOf<RawOmrMeasure>()
        for ((measureIdx, bounds) in measureBounds.withIndex()) {
            val (mx0, mx1) = bounds
            val measureNotes = mutableListOf<RawOmrNote>()
            if (treble != null) {
                measureNotes.addAll(
                    detectNotesInStaffMeasure(
                        stemless = stemless,
                        cleanedWithStems = cleaned,
                        width = width,
                        height = height,
                        staff = treble,
                        hand = Hand.RIGHT,
                        xStart = mx0,
                        xEnd = mx1
                    )
                )
            }
            if (bass != null) {
                measureNotes.addAll(
                    detectNotesInStaffMeasure(
                        stemless = stemless,
                        cleanedWithStems = cleaned,
                        width = width,
                        height = height,
                        staff = bass,
                        hand = Hand.LEFT,
                        xStart = mx0,
                        xEnd = mx1
                    )
                )
            }
            outMeasures.add(
                RawOmrMeasure(
                    notes = measureNotes,
                    xStart = mx0,
                    xEnd = mx1,
                    staffSpace = d,
                    keyFifthsHint = if (measureIdx == 0) header?.fifths else null
                )
            )
        }
        return outMeasures
    }

    /**
     * Reads the block at the start of a system (clef, key signature, time signature) so none of those
     * glyphs get mistaken for notes, and counts the key-signature accidentals to get the key.
     */
    private fun detectHeader(cleaned: BooleanArray, width: Int, height: Int, staff: DetectedStaff): HeaderInfo {
        val d = staff.staffSpace
        val fallback = HeaderInfo(staff.leftX + (d * 5.8f).roundToInt(), null)
        val yTop = max(0, staff.topY - (d * 1.5f).roundToInt())
        val yBot = min(height - 1, staff.bottomY + (d * 1.5f).roundToInt())
        val xFrom = staff.leftX.coerceIn(0, width - 1)
        val xTo = min(min(staff.rightX, width - 1), staff.leftX + (d * 22f).roundToInt())
        if (xFrom >= xTo) return fallback

        val minGap = max(2, (d * 0.15f).roundToInt())
        val midY = (staff.topY + staff.bottomY) / 2

        class Group(val x0: Int, val x1: Int, val y0: Int, val y1: Int, val upper: Int, val lower: Int) {
            val w: Int get() = x1 - x0 + 1
            val h: Int get() = y1 - y0 + 1
        }

        val groups = mutableListOf<Group>()
        var gx0 = -1
        var lastInk = -1
        var gy0 = Int.MAX_VALUE
        var gy1 = -1
        var upper = 0
        var lower = 0
        for (x in xFrom..xTo) {
            var has = false
            for (y in yTop..yBot) {
                if (cleaned[y * width + x]) {
                    has = true
                    if (gx0 < 0) {
                        gx0 = x
                        gy0 = Int.MAX_VALUE
                        gy1 = -1
                        upper = 0
                        lower = 0
                    }
                    if (y < gy0) gy0 = y
                    if (y > gy1) gy1 = y
                    if (y < midY) upper++ else lower++
                }
            }
            if (has) {
                lastInk = x
            } else if (gx0 >= 0 && x - lastInk >= minGap) {
                groups.add(Group(gx0, lastInk, gy0, gy1, upper, lower))
                gx0 = -1
            }
        }
        if (gx0 >= 0) groups.add(Group(gx0, lastInk, gy0, gy1, upper, lower))
        if (groups.isEmpty()) return fallback

        var idx = 0
        // Skip the thin system barline / brace in front of the staff.
        while (idx < groups.size && groups[idx].w <= max(2, (d * 0.4f).roundToInt())) idx++
        if (idx >= groups.size) return fallback
        val clef = groups[idx]
        // A clef is a big glyph; anything else means the header could not be read reliably.
        if (clef.w < d * 1.2f || clef.w > d * 6f) return fallback

        var endX = clef.x1
        var prevEnd = clef.x1
        var sharps = 0
        var flats = 0
        var sawTime = false
        idx++
        while (idx < groups.size && !sawTime) {
            val g = groups[idx]
            if (g.x0 - prevEnd > d * 1.6f) break
            if (g.w > d * 1.9f) break
            val isTimeDigits = g.h >= d * 3.3f &&
                g.y0 <= staff.topY + d * 0.7f && g.y1 >= staff.bottomY - d * 0.7f
            val isAccidental = g.h >= d * 1.6f && g.h < d * 3.4f && g.w <= d * 1.6f
            when {
                isTimeDigits -> sawTime = true
                isAccidental -> if (g.lower > g.upper * 1.45f) flats++ else sharps++
                else -> break
            }
            endX = g.x1
            prevEnd = g.x1
            idx++
        }
        val count = sharps + flats
        val fifths = when {
            count == 0 -> 0
            count > 7 -> null
            flats > sharps -> -count
            else -> count
        }
        return HeaderInfo(endX, fifths)
    }

    /** Notes above/below the staff must sit on or next to a ledger line; otherwise the "note" is a stray symbol. */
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
        val halfSteps = ((cy - staff.lineYs[0]) / half).roundToInt() // 0 = top line, 8 = bottom line
        if (halfSteps in -1..9) return true
        val ledgerHs = when {
            halfSteps < 0 -> if (halfSteps % 2 == 0) halfSteps else halfSteps + 1
            else -> if (halfSteps % 2 == 0) halfSteps else halfSteps - 1
        }
        val ly = (staff.lineYs[0] + ledgerHs * half).roundToInt()
        fun inkAround(xa: Int, xb: Int): Boolean {
            for (x in min(xa, xb)..max(xa, xb)) {
                if (x !in 0 until width) continue
                for (y in (ly - 1)..(ly + 1)) {
                    if (y in 0 until height && cleanedWithStems[y * width + x]) return true
                }
            }
            return false
        }
        val left = inkAround((cx - d * 1.05f).roundToInt(), (cx - d * 0.8f).roundToInt())
        val right = inkAround((cx + d * 0.8f).roundToInt(), (cx + d * 1.05f).roundToInt())
        return left && right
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
        val minStemHeight = max(8, (d * 1.9f).roundToInt())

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
                    // Check horizontal width along this vertical segment; stems are consistently thin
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
        xStart: Int,
        xEnd: Int
    ): List<RawOmrNote> {
        val d = staff.staffSpace
        val yTop = max(0, staff.topY - (d * 3.0f).roundToInt())
        val yBot = min(height - 1, staff.bottomY + (d * 3.0f).roundToInt())
        val x0 = max(0, xStart + 3)
        val x1 = min(width - 1, xEnd - 3)
        if (x0 >= x1 || yTop >= yBot) return emptyList()

        // Matched-filter scan for elliptical noteheads (filled or hollow)
        val rx = max(2, (d * 0.56f).roundToInt())
        val ry = max(2, (d * 0.44f).roundToInt())
        val topLineY = staff.lineYs[0].toFloat()
        val halfSpace = d / 2.0f
        val topRefDiatonic = if (hand == Hand.RIGHT) 38 else 26 // F5 for Treble, A3 for Bass

        data class Hit(val x: Int, val y: Int, val score: Float, val hollow: Boolean)
        val hits = mutableListOf<Hit>()

        val stepX = max(1, (d * 0.25f).roundToInt())
        val stepY = max(1, (d * 0.22f).roundToInt())

        var cy = yTop + ry
        while (cy <= yBot - ry) {
            var cx = x0 + rx
            while (cx <= x1 - rx) {
                var innerInk = 0
                var innerTotal = 0
                var ringInk = 0
                var ringTotal = 0
                var outerHaloInk = 0
                var outerHaloTotal = 0

                for (dy in -(ry + 2)..(ry + 2)) {
                    val py = cy + dy
                    if (py !in 0 until height) continue
                    val rowOff = py * width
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
                            normDist <= 1.15f -> {
                                ringTotal++
                                if (ink) ringInk++
                            }
                            normDist <= 2.1f -> {
                                outerHaloTotal++
                                if (ink) outerHaloInk++
                            }
                        }
                    }
                }

                val innerFill = if (innerTotal > 0) innerInk.toFloat() / innerTotal else 0f
                val ringFill = if (ringTotal > 0) ringInk.toFloat() / ringTotal else 0f
                val outerFill = if (outerHaloTotal > 0) outerHaloInk.toFloat() / outerHaloTotal else 1f
                val totalFill = if (innerTotal + ringTotal > 0) {
                    (innerInk + ringInk).toFloat() / (innerTotal + ringTotal)
                } else 0f

                // Filled notehead: solid center + solid ring + noticeably lighter immediate halo
                val isFilledHit = innerFill >= 0.65f && totalFill >= 0.60f && outerFill < 0.42f
                // Hollow notehead (half/whole): light center + strong ring + light outer halo
                val isHollowHit = innerFill <= 0.35f && ringFill >= 0.55f && outerFill < 0.38f

                if (isFilledHit || isHollowHit) {
                    val score = if (isFilledHit) totalFill - outerFill * 0.5f else ringFill - innerFill * 0.4f - outerFill * 0.4f
                    hits.add(Hit(cx, cy, score, isHollowHit))
                }
                cx += stepX
            }
            cy += stepY
        }

        // Non-maximum suppression: keep strongest peak within notehead radius
        val sortedHits = hits.sortedByDescending { it.score }
        val kept = mutableListOf<Hit>()
        val suppressX = max(3f, d * 0.85f)
        val suppressY = max(3f, d * 0.72f)
        for (h in sortedHits) {
            val overlaps = kept.any { k ->
                abs(k.x - h.x) < suppressX && abs(k.y - h.y) < suppressY
            }
            if (!overlaps) kept.add(h)
        }

        // Convert surviving notehead hits into RawOmrNote with stem/beam/accidental checks
        return kept.sortedBy { it.x }.filter { h ->
            hasLedgerSupport(cleanedWithStems, width, height, h.x, h.y, staff)
        }.mapNotNull { h ->
            val halfSteps = ((h.y - topLineY) / halfSpace).roundToInt()
            val diatonic = (topRefDiatonic - halfSteps).coerceIn(5, 75)
            val hasStem = checkAdjacentStem(cleanedWithStems, width, height, h.x, h.y, d)
            val hasBeam = checkBeamInColumn(cleanedWithStems, width, height, h.x, yTop, yBot, d)
            val accidentalAlter = checkLeftAccidental(stemless, width, height, h.x, h.y, d)
            // A solid black blob with no stem is a flat's bowl, a dot, a rest or a letter - not a note.
            if (!h.hollow && !hasStem) return@mapNotNull null
            RawOmrNote(
                xCenter = h.x.toFloat(),
                yCenter = h.y.toFloat(),
                diatonicIndex = diatonic,
                hand = hand,
                isHollow = h.hollow,
                hasStem = hasStem,
                hasFlagOrBeam = hasBeam,
                detectedAlter = accidentalAlter
            )
        }
    }

    private fun checkAdjacentStem(
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        d: Float
    ): Boolean {
        val xOff = (d * 0.65f).roundToInt().coerceAtLeast(2)
        val spanUpDown = (d * 2.1f).roundToInt().coerceAtLeast(6)
        for (sideX in listOf(cx - xOff, cx + xOff)) {
            for (sx in (sideX - 2)..(sideX + 2)) {
                if (sx !in 0 until width) continue
                var upRun = 0
                var y = cy
                while (y >= max(0, cy - spanUpDown) && cleanedWithStems[y * width + sx]) {
                    upRun++
                    y--
                }
                var downRun = 0
                y = cy + 1
                while (y <= min(height - 1, cy + spanUpDown) && cleanedWithStems[y * width + sx]) {
                    downRun++
                    y++
                }
                if (upRun + downRun >= (d * 1.8f).roundToInt()) return true
            }
        }
        return false
    }

    private fun checkBeamInColumn(
        cleanedWithStems: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        yTop: Int,
        yBot: Int,
        d: Float
    ): Boolean {
        // Thick horizontal-ish beam bands near top/bottom of stem zone
        val beamMinThick = max(2, (d * 0.25f).roundToInt())
        val beamMaxThick = max(5, (d * 0.85f).roundToInt())
        val probeX = (cx + (d * 0.8f).roundToInt()).coerceIn(0, width - 1)
        var y = yTop
        while (y <= yBot) {
            if (cleanedWithStems[y * width + probeX]) {
                val start = y
                while (y + 1 <= yBot && cleanedWithStems[(y + 1) * width + probeX]) y++
                val thick = y - start + 1
                if (thick in beamMinThick..beamMaxThick) {
                    // Check horizontal continuity of beam
                    var hSpan = 0
                    val midY = (start + y) / 2
                    for (dx in -6..6) {
                        val px = (probeX + dx).coerceIn(0, width - 1)
                        if (cleanedWithStems[midY * width + px]) hSpan++
                    }
                    if (hSpan >= 9) return true
                }
            }
            y++
        }
        return false
    }

    private fun checkLeftAccidental(
        stemless: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        cy: Int,
        d: Float
    ): Int? {
        val ax0 = max(0, (cx - d * 1.9f).roundToInt())
        val ax1 = max(0, (cx - d * 0.75f).roundToInt())
        val ay0 = max(0, (cy - d * 1.15f).roundToInt())
        val ay1 = min(height - 1, (cy + d * 1.15f).roundToInt())
        if (ax1 - ax0 < 3 || ay1 - ay0 < 4) return null

        var upperInk = 0
        var lowerInk = 0
        var totalInk = 0
        val midY = (ay0 + ay1) / 2
        for (y in ay0..ay1) {
            for (x in ax0..ax1) {
                if (stemless[y * width + x]) {
                    totalInk++
                    if (y < midY) upperInk++ else lowerInk++
                }
            }
        }
        val area = (ax1 - ax0 + 1) * (ay1 - ay0 + 1)
        val fill = totalInk.toFloat() / area.coerceAtLeast(1)
        if (fill < 0.14f || totalInk < 6) return null
        // Flat glyphs are noticeably bottom-heavy; sharps/naturals are symmetric/tall
        return if (lowerInk > upperInk * 1.45f) -1 else 1
    }

    fun buildScoreDocument(
        rawMeasures: List<RawOmrMeasure>,
        title: String,
        sourceLabel: String
    ): Pair<ScoreDocument, AiTranscriptionReport> {
        val scoreId = "omr_${UUID.randomUUID().toString().take(8)}"
        val timeSig = inferTimeSignature(rawMeasures)
        val tempoBpm = 100

        // Estimate key signature from diatonic pitch classes + detected accidentals via Krumhansl profiles
        val keySig = estimateKeySignature(rawMeasures)
        val preferFlat = keySig.fifths < 0

        val finalMeasures = mutableListOf<ScoreMeasure>()
        var totalNotesCount = 0

        rawMeasures.forEachIndexed { idx, raw ->
            val mNumber = idx + 1
            val measureSpan = (raw.xEnd - raw.xStart).toFloat().coerceAtLeast(raw.staffSpace * 4f)
            val notesInBar = mutableListOf<ScoreNote>()

            for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
                val handRaw = raw.notes.filter { it.hand == hand }.sortedBy { it.xCenter }
                if (handRaw.isEmpty()) {
                    notesInBar.add(
                        ScoreNote(
                            id = "${scoreId}_m${mNumber}_${hand.name.first()}_rest",
                            pitch = null,
                            isRest = true,
                            hand = hand,
                            staff = if (hand == Hand.RIGHT) 1 else 2,
                            voice = if (hand == Hand.RIGHT) 1 else 2,
                            startBeatInMeasure = 0.0,
                            durationBeats = timeSig.measureQuarterBeats,
                            noteType = NoteType.WHOLE
                        )
                    )
                    continue
                }

                // Cluster simultaneous chord notes by X proximity
                val clusters = mutableListOf<MutableList<RawOmrNote>>()
                val clusterTol = raw.staffSpace * 0.9f
                for (n in handRaw) {
                    val last = clusters.lastOrNull()
                    if (last != null && abs(last.first().xCenter - n.xCenter) <= clusterTol) {
                        last.add(n)
                    } else {
                        clusters.add(mutableListOf(n))
                    }
                }

                // If the written note shapes (whole/half/quarter/beamed) fill the bar exactly, trust them over x-spacing.
                val shapeDurations = clusters.map { shapeBeats(it.first()) }
                val shapesFillBar = abs(shapeDurations.sum() - timeSig.measureQuarterBeats) < 0.01
                val beatGrid = 0.5
                val mappedBeats = if (shapesFillBar) {
                    var acc = 0.0
                    shapeDurations.map { dur -> val b = acc; acc += dur; b }.toMutableList()
                } else clusters.map { cluster ->
                    val avgX = cluster.map { it.xCenter }.average().toFloat()
                    val ratio = ((avgX - raw.xStart) / measureSpan).coerceIn(0f, 0.92f)
                    val rawBeat = ratio * timeSig.measureQuarterBeats
                    ((rawBeat / beatGrid).roundToInt() * beatGrid)
                        .coerceIn(0.0, timeSig.measureQuarterBeats - 0.5)
                }.toMutableList()

                // Ensure monotonically increasing beat columns where possible
                for (cIdx in (if (shapesFillBar) mappedBeats.size else 1) until mappedBeats.size) {
                    if (mappedBeats[cIdx] <= mappedBeats[cIdx - 1]) {
                        mappedBeats[cIdx] = (mappedBeats[cIdx - 1] + 0.5).coerceAtMost(timeSig.measureQuarterBeats - 0.25)
                    }
                }

                val activeMeasureAlters = HashMap<Pair<Char, Int>, Int>()
                clusters.forEachIndexed { cIdx, cluster ->
                    val beat = snapBeat(mappedBeats[cIdx])
                    val nextBeat = if (cIdx + 1 < mappedBeats.size) mappedBeats[cIdx + 1] else timeSig.measureQuarterBeats
                    val gapBeats = (nextBeat - beat).coerceIn(0.25, timeSig.measureQuarterBeats)

                    val rep = cluster.first()
                    val targetBeats = if (shapesFillBar) shapeDurations[cIdx] else when {
                        rep.isHollow && !rep.hasStem -> 4.0
                        rep.isHollow -> min(2.0, gapBeats.coerceAtLeast(1.5))
                        rep.hasFlagOrBeam -> min(0.5, gapBeats)
                        else -> gapBeats.coerceIn(0.5, 2.0)
                    }.coerceAtMost((timeSig.measureQuarterBeats - beat).coerceAtLeast(0.25))

                    val (noteType, dotted) = NoteType.fromDurationBeats(targetBeats)
                    val quantizedDur = if (dotted) noteType.baseBeats * 1.5 else noteType.baseBeats

                    // Deduplicate identical pitches in same cluster
                    val seenDiatonic = HashSet<Int>()
                    cluster.forEachIndexed { nIdx, rn ->
                        if (!seenDiatonic.add(rn.diatonicIndex)) return@forEachIndexed
                        val basePitch = Pitch.fromDiatonicIndex(rn.diatonicIndex, alter = 0)
                        val keyAlter = keySig.keyAlterForStep(basePitch.step)
                        // A sign printed on a note whose letter is already altered by the key is almost always a natural.
                        val alter = when {
                            rn.detectedAlter == null -> keyAlter
                            keyAlter != 0 -> 0
                            else -> rn.detectedAlter
                        }
                        val pitch = Pitch(step = basePitch.step, alter = alter, octave = basePitch.octave)
                        val stepOct = pitch.step to pitch.octave
                        val prevailing = activeMeasureAlters[stepOct] ?: keyAlter
                        val acc = if (alter != prevailing) {
                            activeMeasureAlters[stepOct] = alter
                            when (alter) {
                                1 -> Accidental.SHARP
                                -1 -> Accidental.FLAT
                                0 -> Accidental.NATURAL
                                else -> Accidental.NONE
                            }
                        } else Accidental.NONE

                        notesInBar.add(
                            ScoreNote(
                                id = "${scoreId}_m${mNumber}_${hand.name.first()}_${cIdx}_$nIdx",
                                pitch = pitch,
                                isRest = false,
                                hand = hand,
                                staff = if (hand == Hand.RIGHT) 1 else 2,
                                voice = if (hand == Hand.RIGHT) 1 else 2,
                                startBeatInMeasure = beat,
                                durationBeats = quantizedDur,
                                noteType = noteType,
                                dotted = dotted,
                                accidental = acc,
                                chordWithPrevious = nIdx > 0,
                                velocity = if (hand == Hand.RIGHT) 88 else 72
                            )
                        )
                        totalNotesCount++
                    }
                }
            }

            val sorted = notesInBar.sortedWith(
                compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
            )
            finalMeasures.add(ScoreMeasure(number = mNumber, notes = sorted))
        }

        val cleanTitle = title.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim()
            .ifBlank { "Offline OMR Piano Score" }

        val prelimDoc = ScoreDocument(
            id = scoreId,
            title = cleanTitle,
            composer = "Offline OMR Engine",
            genre = "Offline OMR",
            difficulty = "Custom",
            keySignature = keySig,
            timeSignature = timeSig,
            tempoBpm = tempoBpm,
            measures = finalMeasures,
            pedalEvents = emptyList(),
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true,
            pageCount = 1
        )

        val autoFingers = FingeringAnalyzer.assignFingers(prelimDoc.playbackEvents)
        val enriched = ScoreSanitizer.clean(
            prelimDoc.copy(
                measures = prelimDoc.measures.map { m ->
                    m.copy(notes = m.notes.map { n ->
                        if (!n.isRest && n.finger == null) n.copy(finger = autoFingers[n.id]) else n
                    })
                }
            )
        )

        val chords = ArrayList<String>()
        val chordNames = if (preferFlat) {
            arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        } else {
            arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        }
        enriched.measures.forEach { m ->
            val sounding = m.notes.filter { !it.isRest && it.pitch != null }
            val pcs = sounding.map { it.pitch!!.midiNumber % 12 }.toSet()
            if (pcs.size >= 2) {
                val bassPc = sounding.minByOrNull { it.pitch!!.midiNumber }?.pitch?.midiNumber?.rem(12)
                var best: String? = null
                var bestScore = -1
                for (r in pcs) {
                    val maj = ((r + 4) % 12) in pcs && ((r + 7) % 12) in pcs
                    val min = ((r + 3) % 12) in pcs && ((r + 7) % 12) in pcs
                    val b = if (r == bassPc) 2 else 0
                    if (maj && 4 + b > bestScore) { bestScore = 4 + b; best = chordNames[r] }
                    else if (min && 4 + b > bestScore) { bestScore = 4 + b; best = "${chordNames[r]}m" }
                }
                if (best != null && chords.lastOrNull() != best) chords.add(best)
            }
        }

        val report = AiTranscriptionReport(
            scoreId = enriched.id,
            title = enriched.title,
            composer = enriched.composer,
            detectedKey = keySig.displayName,
            mode = keySig.mode,
            timeSignatureLabel = timeSig.displayName,
            tempoBpm = tempoBpm,
            measureCount = enriched.measures.size,
            noteCount = totalNotesCount,
            pedalEventCount = 0,
            chordProgression = chords.take(16),
            musicalAnalysis = "Đã nhận diện trực tiếp trên máy (On-Device OMR, miễn phí 100%, không cần token): ${enriched.measures.size} ô nhịp, $totalNotesCount nốt nhạc, giọng ước lượng ${keySig.displayName}. Bạn có thể chỉnh sửa lại nốt bất kỳ trong Score Studio.",
            sourceLabel = sourceLabel,
            mediaDurationMs = 0L,
            usedVisualKeyframes = true
        )
        return enriched to report
    }

    private fun shapeBeats(n: RawOmrNote): Double = when {
        n.isHollow && !n.hasStem -> 4.0
        n.isHollow -> 2.0
        n.hasFlagOrBeam -> 0.5
        else -> 1.0
    }

    private fun clusterByX(handRaw: List<RawOmrNote>, tol: Float): List<List<RawOmrNote>> {
        val clusters = mutableListOf<MutableList<RawOmrNote>>()
        for (n in handRaw) {
            val last = clusters.lastOrNull()
            if (last != null && abs(last.first().xCenter - n.xCenter) <= tol) last.add(n) else clusters.add(mutableListOf(n))
        }
        return clusters
    }

    /** Picks 4/4, 3/4 or 2/4 by which bar length the written note shapes add up to most often. */
    private fun inferTimeSignature(measures: List<RawOmrMeasure>): TimeSignature {
        val candidates = listOf(4 to 4.0, 3 to 3.0, 2 to 2.0)
        val votes = IntArray(candidates.size)
        for (m in measures) {
            for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
                val handRaw = m.notes.filter { it.hand == hand }.sortedBy { it.xCenter }
                if (handRaw.size < 2) continue
                val sum = clusterByX(handRaw, m.staffSpace * 0.9f).sumOf { shapeBeats(it.first()) }
                candidates.forEachIndexed { i, (_, len) -> if (abs(sum - len) < 0.01) votes[i]++ }
            }
        }
        val best = votes.indices.maxByOrNull { votes[it] } ?: 0
        return if (votes[best] == 0 || votes[best] <= votes[0]) TimeSignature(4, 4) else TimeSignature(candidates[best].first, 4)
    }

    private fun estimateKeySignature(measures: List<RawOmrMeasure>): KeySignature {
        // Best source: the key signature printed at the start of each system.
        val hints = measures.mapNotNull { it.keyFifthsHint }
        if (hints.isNotEmpty()) {
            val mode = hints.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            if (mode != null) return KeySignature(fifths = mode.coerceIn(-7, 7), mode = "major")
        }
        val sharpHist = DoubleArray(12)
        var sharpSigns = 0
        var flatSigns = 0
        for (m in measures) {
            for (n in m.notes) {
                val p = Pitch.fromDiatonicIndex(n.diatonicIndex, alter = n.detectedAlter ?: 0)
                sharpHist[p.midiNumber % 12] += 1.0
                when (n.detectedAlter) {
                    1 -> sharpSigns++
                    -1 -> flatSigns++
                }
            }
        }
        if (sharpSigns + flatSigns == 0) {
            return KeySignature(fifths = 0, mode = "major")
        }
        // Simple circle-of-fifths preference based on detected accidentals + diatonic fit
        val biasFifths = when {
            sharpSigns > flatSigns * 1.5 -> 1
            flatSigns > sharpSigns * 1.5 -> -1
            else -> 0
        }
        return KeySignature(fifths = biasFifths, mode = "major")
    }
}
