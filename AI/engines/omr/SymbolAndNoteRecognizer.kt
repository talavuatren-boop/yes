package ai.engines.omr

import ai.core.music_data.*
import ai.notation.MeasureAccidentalTracker
import ai.preprocessing.BinaryImage
import kotlin.math.*

data class RawDetectedSymbol(
    val xCenter: Double,
    val yCenter: Double,
    val staffStep: Int,
    val isFilled: Boolean,
    val hasStem: Boolean,
    val beamCount: Int,
    val dotCount: Int,
    val accidental: CanonicalAccidental?,
    val accidentalUncertain: Boolean,
    val confidence: Float
)

data class RawOmrBar(
    val pageIndex: Int,
    val systemIndex: Int,
    val barIndexInSystem: Int,
    val xStart: Int,
    val xEnd: Int,
    val rhSymbols: List<RawDetectedSymbol>,
    val lhSymbols: List<RawDetectedSymbol>,
    val usedFallbackSlice: Boolean
)

/**
 * Independent symbol, barline, notehead, stem, beam/flag, dot, and accidental recognizer.
 * Operates on staff-erased binary ink images using exact geometric ratios proportional to staff spacing `d`.
 */
object SymbolAndNoteRecognizer {

    fun extractBarsFromSystem(
        origBinary: BinaryImage,
        erasedBinary: BinaryImage,
        system: DetectedSystem
    ): List<RawOmrBar> {
        val barXs = detectBarlines(origBinary, system)
        val fallback = barXs.size < 2
        val spans = if (!fallback) {
            barXs.zipWithNext().filter { (a, b) -> b - a >= (system.trebleStaff.spacing * 2.2).toInt() }
        } else {
            // Do not silently fabricate equal-width fake measures when barlines are unclear
            listOf(system.xStart to system.xEnd)
        }
        val d = system.trebleStaff.spacing
        val headerPad = if (system.index == 0) (d * 4.5).roundToInt() else (d * 3.0).roundToInt()

        return spans.mapIndexed { bi, (x0, x1) ->
            val contentStart = if (bi == 0) min(x1 - (d * 1.5).roundToInt(), x0 + headerPad) else x0 + (d * 0.4).roundToInt()
            val rh = detectNotesInStaffBar(erasedBinary, system.trebleStaff, contentStart, x1 - (d * 0.3).roundToInt())
            val lh = system.bassStaff?.let { bs ->
                detectNotesInStaffBar(erasedBinary, bs, contentStart, x1 - (d * 0.3).roundToInt())
            }.orEmpty()
            RawOmrBar(
                pageIndex = system.pageIndex,
                systemIndex = system.index,
                barIndexInSystem = bi,
                xStart = x0,
                xEnd = x1,
                rhSymbols = rh,
                lhSymbols = lh,
                usedFallbackSlice = fallback
            )
        }
    }

    private fun detectBarlines(binary: BinaryImage, system: DetectedSystem): List<Int> {
        val y0 = system.topY
        val y1 = system.bottomY
        val totalH = (y1 - y0).coerceAtLeast(1)
        val xs = ArrayList<Int>()
        for (x in system.xStart..system.xEnd) {
            var inkH = 0
            for (y in y0..y1) {
                if (binary.isInk(x, y)) inkH++
            }
            if (inkH >= totalH * 0.88) {
                xs.add(x)
            }
        }
        // Cluster adjacent x columns (double barlines / thick final barline stay distinct if > spacing * 0.4)
        val clusterGap = max(4, (system.trebleStaff.spacing * 0.35).roundToInt())
        val merged = ArrayList<Int>()
        for (x in xs) {
            if (merged.isEmpty() || x - merged.last() > clusterGap) merged.add(x)
        }
        return merged
    }

    private fun detectNotesInStaffBar(
        erased: BinaryImage,
        staff: DetectedStaff,
        xStart: Int,
        xEnd: Int
    ): List<RawDetectedSymbol> {
        if (xEnd <= xStart + 6) return emptyList()
        val d = staff.spacing
        val yLo = (staff.topY - d * 3.5).roundToInt().coerceAtLeast(0)
        val yHi = (staff.bottomY + d * 3.5).roundToInt().coerceAtMost(erased.height - 1)
        val headW = (d * 1.15).roundToInt().coerceAtLeast(6)
        val headH = (d * 0.90).roundToInt().coerceAtLeast(5)
        val minStemH = (d * 2.2).roundToInt().coerceAtLeast(14)

        val candidates = ArrayList<RawDetectedSymbol>()
        val usedCenters = ArrayList<Pair<Double, Double>>()

        // 1. Stem-anchored notehead search (reliable for quarter, half, eighth, 16th, chords)
        var x = xStart
        while (x <= xEnd) {
            val stemRun = findLongestVerticalRun(erased, x, yLo, yHi)
            if (stemRun != null && (stemRun.second - stemRun.first) >= minStemH) {
                val (syTop, syBot) = stemRun
                // Probe both sides of the stem at top and bottom endpoints for elliptical noteheads
                val headOffsets = listOf(
                    (x - headW * 0.55) to syBot.toDouble(),
                    (x + headW * 0.55) to syBot.toDouble(),
                    (x - headW * 0.55) to syTop.toDouble(),
                    (x + headW * 0.55) to syTop.toDouble()
                )
                for ((cx, cy) in headOffsets) {
                    val fill = measureEllipticalFill(erased, cx, cy, headW * 0.48, headH * 0.48)
                    val isFilled = fill >= 0.54f
                    val isHollow = fill in 0.24f..0.53f && hasHollowRing(erased, cx, cy, headW * 0.46, headH * 0.46)
                    if (isFilled || isHollow) {
                        val isDup = usedCenters.any { (ux, uy) -> abs(ux - cx) < d * 0.55 && abs(uy - cy) < d * 0.55 }
                        if (!isDup) {
                            usedCenters.add(cx to cy)
                            val beamCount = if (isFilled) countBeamsOrFlags(erased, x, syTop, syBot, cy, d) else 0
                            val dots = countAugmentationDots(erased, cx, cy, d)
                            val (acc, accUnc) = detectLeftAccidental(erased, cx, cy, d)
                            val conf = when {
                                accUnc -> 0.62f
                                isFilled && fill >= 0.66f -> 0.92f
                                isHollow -> 0.86f
                                else -> 0.78f
                            }
                            candidates.add(
                                RawDetectedSymbol(
                                    xCenter = cx,
                                    yCenter = cy,
                                    staffStep = staff.staffStepForY(cy),
                                    isFilled = isFilled,
                                    hasStem = true,
                                    beamCount = beamCount,
                                    dotCount = dots,
                                    accidental = acc,
                                    accidentalUncertain = accUnc,
                                    confidence = conf
                                )
                            )
                        }
                    }
                }
                x += max(2, (d * 0.28).roundToInt())
            } else {
                x++
            }
        }

        // 2. Scan for stemless whole notes (hollow ovals centered in the measure)
        val scanStep = max(2, (d * 0.45).roundToInt())
        var wx = xStart + headW
        while (wx <= xEnd - headW) {
            var wy = staff.topY - (d * 1.5).roundToInt()
            while (wy <= staff.bottomY + (d * 1.5).roundToInt()) {
                val nearExisting = usedCenters.any { (ux, uy) -> abs(ux - wx) < d * 0.85 && abs(uy - wy) < d * 0.85 }
                if (!nearExisting && wy in 2 until erased.height - 2) {
                    val fill = measureEllipticalFill(erased, wx.toDouble(), wy.toDouble(), headW * 0.56, headH * 0.48)
                    if (fill in 0.22f..0.46f && hasHollowRing(erased, wx.toDouble(), wy.toDouble(), headW * 0.55, headH * 0.46)) {
                        usedCenters.add(wx.toDouble() to wy.toDouble())
                        val (acc, accUnc) = detectLeftAccidental(erased, wx.toDouble(), wy.toDouble(), d)
                        candidates.add(
                            RawDetectedSymbol(
                                xCenter = wx.toDouble(),
                                yCenter = wy.toDouble(),
                                staffStep = staff.staffStepForY(wy.toDouble()),
                                isFilled = false,
                                hasStem = false,
                                beamCount = 0,
                                dotCount = countAugmentationDots(erased, wx.toDouble(), wy.toDouble(), d),
                                accidental = acc,
                                accidentalUncertain = accUnc,
                                confidence = if (accUnc) 0.64f else 0.84f
                            )
                        )
                    }
                }
                wy += max(2, (d * 0.5).roundToInt())
            }
            wx += scanStep
        }

        return candidates.sortedBy { it.xCenter }
    }

    private fun findLongestVerticalRun(img: BinaryImage, x: Int, y0: Int, y1: Int): Pair<Int, Int>? {
        var bestLen = 0
        var bestStart = -1
        var bestEnd = -1
        var curStart = -1
        var gap = 0
        for (y in y0..y1) {
            if (img.isInk(x, y)) {
                if (curStart < 0) curStart = y
                gap = 0
                val len = y - curStart + 1
                if (len > bestLen) {
                    bestLen = len
                    bestStart = curStart
                    bestEnd = y
                }
            } else if (curStart >= 0) {
                gap++
                if (gap > 2) curStart = -1
            }
        }
        return if (bestStart >= 0 && bestEnd > bestStart) bestStart to bestEnd else null
    }

    private fun measureEllipticalFill(img: BinaryImage, cx: Double, cy: Double, rx: Double, ry: Double): Float {
        if (rx < 1.0 || ry < 1.0) return 0f
        var hit = 0
        var tot = 0
        val x0 = floor(cx - rx).toInt()
        val x1 = ceil(cx + rx).toInt()
        val y0 = floor(cy - ry).toInt()
        val y1 = ceil(cy + ry).toInt()
        for (y in y0..y1) {
            val ny = (y - cy) / ry
            for (x in x0..x1) {
                val nx = (x - cx) / rx
                if (nx * nx + ny * ny <= 1.0) {
                    tot++
                    if (img.isInk(x, y)) hit++
                }
            }
        }
        return if (tot > 0) hit.toFloat() / tot else 0f
    }

    private fun hasHollowRing(img: BinaryImage, cx: Double, cy: Double, rx: Double, ry: Double): Boolean {
        val innerFill = measureEllipticalFill(img, cx, cy, rx * 0.42, ry * 0.42)
        val outerFill = measureEllipticalFill(img, cx, cy, rx, ry)
        return innerFill < 0.25f && outerFill > innerFill + 0.14f
    }

    private fun countBeamsOrFlags(img: BinaryImage, stemX: Int, syTop: Int, syBot: Int, headY: Double, d: Double): Int {
        val stemUp = abs(headY - syBot) < abs(headY - syTop)
        val tipY = if (stemUp) syTop else syBot
        val dir = if (stemUp) 1 else -1
        val scanLen = (d * 1.4).roundToInt().coerceAtLeast(10)
        var beams = 0
        var inBand = false
        for (step in 0 until scanLen) {
            val y = tipY + dir * step
            val leftHits = (1..(d * 0.7).roundToInt().coerceAtLeast(4)).count { dx -> img.isInk(stemX - dx, y) }
            val rightHits = (1..(d * 0.7).roundToInt().coerceAtLeast(4)).count { dx -> img.isInk(stemX + dx, y) }
            val active = max(leftHits, rightHits) >= max(3, (d * 0.42).roundToInt())
            if (active && !inBand) {
                beams++
                inBand = true
            } else if (!active) {
                inBand = false
            }
        }
        return beams.coerceIn(0, 3)
    }

    private fun countAugmentationDots(img: BinaryImage, cx: Double, cy: Double, d: Double): Int {
        var dots = 0
        val r = (d * 0.20).roundToInt().coerceAtLeast(2)
        for (k in 1..2) {
            val dx = (cx + d * (0.95 + (k - 1) * 0.60)).roundToInt()
            val dy = cy.roundToInt()
            val fill = img.inkFillRatio(dx - r, dy - r, dx + r, dy + r)
            if (fill >= 0.45f && img.inkFillRatio(dx - r * 2, dy - r * 2, dx + r * 2, dy + r * 2) < 0.42f) {
                dots++
            } else break
        }
        return dots
    }

    /**
     * Classifies left-of-notehead accidental glyphs (♯, ♭, ♮) by vertical bar / crossbar geometry.
     * Flags genuinely ambiguous symbols as uncertain instead of guessing silently.
     */
    private fun detectLeftAccidental(img: BinaryImage, cx: Double, cy: Double, d: Double): Pair<CanonicalAccidental?, Boolean> {
        val x1 = (cx - d * 0.65).roundToInt()
        val x0 = (cx - d * 2.05).roundToInt()
        val y0 = (cy - d * 1.45).roundToInt()
        val y1 = (cy + d * 1.45).roundToInt()
        if (x1 <= x0 + 3 || y1 <= y0 + 6) return null to false
        val fill = img.inkFillRatio(x0, y0, x1, y1)
        if (fill < 0.14f) return null to false

        val bw = (x1 - x0 + 1).coerceAtLeast(1)
        val bh = (y1 - y0 + 1).coerceAtLeast(1)
        // Count strong vertical stems inside bounding box
        var vBars = 0
        var inBar = false
        for (x in x0..x1) {
            var colInk = 0
            for (y in y0..y1) if (img.isInk(x, y)) colInk++
            val isBar = colInk >= bh * 0.52
            if (isBar && !inBar) { vBars++; inBar = true } else if (!isBar) inBar = false
        }
        // Check ink above vs below vertical center (flat is tall top stem + bottom belly; sharp is symmetric)
        val midY = (y0 + y1) / 2
        val topFill = img.inkFillRatio(x0, y0, x1, midY)
        val botFill = img.inkFillRatio(x0, midY, x1, y1)

        return when {
            vBars >= 2 && abs(topFill - botFill) <= 0.14f -> {
                val centerFill = img.inkFillRatio(x0 + bw / 4, y0 + bh / 4, x1 - bw / 4, y1 - bh / 4)
                if (centerFill < 0.28f) CanonicalAccidental.NATURAL to false else CanonicalAccidental.SHARP to false
            }
            vBars == 1 && botFill > topFill + 0.08f -> CanonicalAccidental.FLAT to false
            fill in 0.22f..0.60f -> null to true // Ambiguous accidental glyph -> flag uncertain honestly
            else -> null to false
        }
    }

    fun convertBarsToMeasures(
        bars: List<RawOmrBar>,
        keySig: CanonicalKeySig,
        timeSig: CanonicalTimeSig,
        scoreId: String
    ): List<CanonicalMeasure> {
        var globalMeasureNum = 1
        val measures = mutableListOf<CanonicalMeasure>()
        for (bar in bars) {
            val tracker = MeasureAccidentalTracker(keySig)
            val notes = mutableListOf<CanonicalNote>()
            notes.addAll(convertStaffSymbols(bar.rhSymbols, CanonicalHand.RIGHT, 1, CanonicalClef.TREBLE, tracker, timeSig, scoreId, globalMeasureNum))
            notes.addAll(convertStaffSymbols(bar.lhSymbols, CanonicalHand.LEFT, 2, CanonicalClef.BASS, tracker, timeSig, scoreId, globalMeasureNum))
            measures.add(
                CanonicalMeasure(
                    number = globalMeasureNum++,
                    notes = notes.sortedWith(compareBy({ it.startBeat }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })),
                    pageIndex = bar.pageIndex
                )
            )
        }
        return measures
    }

    private fun convertStaffSymbols(
        symbols: List<RawDetectedSymbol>,
        hand: CanonicalHand,
        staff: Int,
        clef: CanonicalClef,
        tracker: MeasureAccidentalTracker,
        timeSig: CanonicalTimeSig,
        scoreId: String,
        measureNumber: Int
    ): List<CanonicalNote> {
        val barBeats = timeSig.quarterBeats
        if (symbols.isEmpty()) {
            val (rt, rd) = CanonicalNoteType.decomposeDuration(barBeats)
            return listOf(
                CanonicalNote(
                    id = "${scoreId}_m${measureNumber}_s${staff}_rest",
                    pitch = null, isRest = true, hand = hand, staff = staff, voice = staff,
                    startBeat = 0.0, durationBeats = barBeats, noteType = rt, dotCount = rd, clef = clef
                )
            )
        }
        // Group near-simultaneous x centers into chords
        val groups = ArrayList<MutableList<RawDetectedSymbol>>()
        for (s in symbols) {
            val last = groups.lastOrNull()
            if (last != null && abs(s.xCenter - last[0].xCenter) <= 10.0) {
                last.add(s)
            } else {
                groups.add(mutableListOf(s))
            }
        }
        val out = mutableListOf<CanonicalNote>()
        var cursor = 0.0
        var nIdx = 0
        for (chord in groups) {
            val lead = chord.maxByOrNull { it.confidence } ?: chord[0]
            val baseType = when {
                !lead.hasStem -> CanonicalNoteType.WHOLE
                !lead.isFilled -> CanonicalNoteType.HALF
                lead.beamCount >= 3 -> CanonicalNoteType.THIRTY_SECOND
                lead.beamCount == 2 -> CanonicalNoteType.SIXTEENTH
                lead.beamCount == 1 -> CanonicalNoteType.EIGHTH
                else -> CanonicalNoteType.QUARTER
            }
            val dots = lead.dotCount.coerceIn(0, 2)
            val dur = when (dots) {
                2 -> baseType.baseBeats * 1.75
                1 -> baseType.baseBeats * 1.5
                else -> baseType.baseBeats
            }
            for ((ci, sym) in chord.withIndex()) {
                val pitch = MeasureAccidentalTracker.pitchForStaffStep(
                    stepFromBottomLine = sym.staffStep,
                    clef = clef,
                    tracker = tracker,
                    staff = staff,
                    explicitAccidental = sym.accidental
                )
                val printedAcc = sym.accidental ?: CanonicalAccidental.NONE
                out.add(
                    CanonicalNote(
                        id = "${scoreId}_m${measureNumber}_s${staff}_n${nIdx++}",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = staff,
                        voice = staff,
                        startBeat = snapCanonicalBeat(cursor),
                        durationBeats = snapCanonicalBeat(dur),
                        noteType = baseType,
                        dotCount = dots,
                        accidental = printedAcc,
                        chordWithPrevious = ci > 0,
                        clef = clef,
                        confidence = sym.confidence,
                        isUncertain = sym.accidentalUncertain || sym.confidence < 0.72f
                    )
                )
            }
            cursor += dur
        }
        return out
    }
}
