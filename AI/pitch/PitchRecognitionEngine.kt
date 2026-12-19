package ai.pitch

import ai.core.music_data.*
import ai.engines.omr.DetectedStaff
import ai.notation.MeasureAccidentalTracker
import ai.preprocessing.BinaryImage
import kotlin.math.*

data class DetectedClefResult(
    val clef: CanonicalClef,
    val xEnd: Int,
    val confidence: Float,
    val uncertain: Boolean
)

data class DetectedKeySigResult(
    val keySig: CanonicalKeySig,
    val symbolCount: Int,
    val xEnd: Int,
    val confidence: Float,
    val uncertain: Boolean
)

data class PitchCandidate(
    val xCenter: Double,
    val yCenter: Double,
    val boxLeft: Int,
    val boxTop: Int,
    val boxRight: Int,
    val boxBottom: Int,
    val staffStep: Int,
    val isFilled: Boolean,
    val hasStem: Boolean,
    val stemX: Int?,
    val stemTopY: Int?,
    val stemBotY: Int?,
    val stemUp: Boolean?,
    val accidental: CanonicalAccidental?,
    val accidentalBox: IntArray?,
    val accidentalUncertain: Boolean,
    val ledgerLineVerified: Boolean,
    val visualConfidence: Float,
    val pitchConfidence: Float
)

/**
 * Dedicated Pitch Recognition Engine (`AI/pitch/`).
 * Pipeline:
 * 1. Exact staff-line geometry & sub-pixel staff step mapping.
 * 2. Clef recognition (Treble G vs Bass F glyph morphology).
 * 3. Key Signature recognition (sharp/flat symbols on canonical F-C-G-D-A-E-B / B-E-A-D-G-C-F order)
 *    with exact `headerEndX` so key-sig accidentals and time-sig numerals are never read as notes.
 * 4. Strict elliptical notehead detection with contrast-halo filtering (eliminating beams/slurs/text false positives)
 *    and sub-pixel ink centroid refinement.
 * 5. Ledger line verification for pitches outside the 5 staff lines.
 * 6. Accidental recognition (♯, ♭, ♮, 𝄪, 𝄫) + measure-level persistence & cancellation via MeasureAccidentalTracker.
 */
object PitchRecognitionEngine {

    private val TREBLE_SHARP_STEPS = intArrayOf(8, 5, 9, 6, 3, 7, 4) // F5, C5, G5, D5, A4, E5, B4
    private val BASS_SHARP_STEPS = intArrayOf(6, 3, 7, 4, 1, 5, 2)   // F3, C3, G3, D3, A2, E3, B2
    private val TREBLE_FLAT_STEPS = intArrayOf(4, 7, 3, 6, 2, 5, 1)  // B4, E5, A4, D5, G4, C5, F4
    private val BASS_FLAT_STEPS = intArrayOf(2, 5, 1, 4, 0, 3, -1)   // B2, E3, A2, D3, G2, C3, F2

    fun detectClef(erased: BinaryImage, staff: DetectedStaff, defaultClef: CanonicalClef): DetectedClefResult {
        val d = staff.spacing
        val x0 = staff.xStart + (d * 0.12).roundToInt()
        val x1 = (x0 + (d * 2.5).roundToInt()).coerceAtMost(staff.xEnd)
        val y0 = (staff.topY - d * 1.6).roundToInt().coerceAtLeast(0)
        val y1 = (staff.bottomY + d * 1.6).roundToInt().coerceAtMost(erased.height - 1)
        if (x1 <= x0 + 4 || y1 <= y0 + 10) {
            return DetectedClefResult(defaultClef, x1, 0.50f, true)
        }

        // Measure tight vertical extent of the clef glyph strictly above topY and below bottomY
        val aboveInk = erased.inkFillRatio(x0, y0, x1, staff.topY - max(1, (d * 0.15).roundToInt()))
        val belowInk = erased.inkFillRatio(x0, staff.bottomY + max(1, (d * 0.15).roundToInt()), x1, y1)
        val upperHalf = erased.inkFillRatio(x0, staff.topY, x1, (staff.topY + staff.bottomY) / 2)
        val lowerHalf = erased.inkFillRatio(x0, (staff.topY + staff.bottomY) / 2, x1, staff.bottomY)

        // Find tight horizontal span of the clef glyph
        var gx1 = x0
        for (x in x0..x1) {
            var col = 0
            for (y in y0..y1) if (erased.isInk(x, y)) col++
            if (col >= max(2, (d * 0.25).roundToInt())) gx1 = x
        }
        val clefEnd = (gx1 + (d * 0.30).roundToInt()).coerceIn(x0 + (d * 1.3).roundToInt(), x1)

        // Treble clef extends decisively BOTH above top line AND below bottom line with balanced body ink.
        // Bass clef sits inside the staff heavily weighted toward the upper half (no tail below bottom line).
        val hasTrebleTailAbove = aboveInk >= 0.08f
        val hasTrebleTailBelow = belowInk >= 0.08f
        val isTrebleShape = hasTrebleTailAbove && hasTrebleTailBelow
        val isBassShape = !hasTrebleTailBelow && (aboveInk < 0.06f) && (upperHalf >= lowerHalf * 1.25f)

        return when {
            isTrebleShape -> DetectedClefResult(CanonicalClef.TREBLE, clefEnd, 0.90f, false)
            isBassShape -> DetectedClefResult(CanonicalClef.BASS, clefEnd, 0.90f, false)
            // Grand-staff fallback strongly trusts defaultClef (top=TREBLE, bottom=BASS) instead of guessing wrong octave!
            else -> DetectedClefResult(defaultClef, clefEnd, 0.72f, false)
        }
    }

    /**
     * Scans right of clef for key signature sharps/flats occupying canonical staff steps.
     * Returns exact detected `fifths` (-7..+7) AND `xEnd` past the key signature so header glyphs
     * are never mistaken for notes.
     */
    fun detectKeySignature(
        erased: BinaryImage,
        staff: DetectedStaff,
        clef: CanonicalClef,
        clefEndX: Int,
        maxScanX: Int
    ): DetectedKeySigResult {
        val d = staff.spacing
        val scanEnd = min(maxScanX, clefEndX + (d * 6.8).roundToInt())
        if (scanEnd <= clefEndX + (d * 0.8).roundToInt()) {
            return DetectedKeySigResult(CanonicalKeySig(0, "major"), 0, clefEndX, 0.60f, true)
        }

        // Partition the header region into connected vertical columns representing accidental glyphs
        val colHasInk = BooleanArray((scanEnd - clefEndX + 1).coerceAtLeast(1))
        val yLo = (staff.topY - d * 1.2).roundToInt().coerceAtLeast(0)
        val yHi = (staff.bottomY + d * 1.2).roundToInt().coerceAtMost(erased.height - 1)
        for (x in clefEndX..scanEnd) {
            var hits = 0
            for (y in yLo..yHi) if (erased.isInk(x, y)) hits++
            colHasInk[x - clefEndX] = hits >= max(3, (d * 0.35).roundToInt())
        }

        val glyphSpans = mutableListOf<Pair<Int, Int>>()
        var x = 0
        while (x < colHasInk.size) {
            if (colHasInk[x]) {
                val s = x
                while (x + 1 < colHasInk.size && colHasInk[x + 1]) x++
                val gw = x - s + 1
                // Key-sig accidentals are narrow (0.35d .. 1.35d); time-sig numerals are wider/taller
                if (gw in max(3, (d * 0.30).roundToInt())..(d * 1.55).roundToInt()) {
                    glyphSpans.add((clefEndX + s) to (clefEndX + x))
                } else if (gw > (d * 1.55).roundToInt() && glyphSpans.isNotEmpty()) {
                    break // Reached time signature or first wide musical symbol
                }
            }
            x++
        }

        var sharpVotes = 0
        var flatVotes = 0
        var lastKeyX = clefEndX
        val sharpSteps = if (clef == CanonicalClef.BASS) BASS_SHARP_STEPS else TREBLE_SHARP_STEPS
        val flatSteps = if (clef == CanonicalClef.BASS) BASS_FLAT_STEPS else TREBLE_FLAT_STEPS

        for ((idx, span) in glyphSpans.take(7).withIndex()) {
            val (gx0, gx1) = span
            // Key signature symbols cluster after the clef; a wide gap between symbols means Beat 1 of Measure 1!
            val maxGapFromPrev = if (idx == 0) (d * 4.5).roundToInt() else (d * 2.4).roundToInt()
            if (gx0 - lastKeyX > maxGapFromPrev) break
            // Reject tall note stems (>= 3.15*d continuous vertical ink) — flat accidentals are shorter!
            var hasLongStem = false
            for (sx in gx0..gx1) {
                var run = 0; var maxRun = 0
                for (sy in yLo..yHi) {
                    if (erased.isInk(sx, sy)) { run++; if (run > maxRun) maxRun = run } else run = 0
                }
                if (maxRun >= (d * 3.15).roundToInt()) { hasLongStem = true; break }
            }
            if (hasLongStem) break
            // Find vertical centroid of this glyph inside staff range
            var sumY = 0.0
            var count = 0
            for (gy in yLo..yHi) {
                for (gx in gx0..gx1) {
                    if (erased.isInk(gx, gy)) {
                        sumY += gy
                        count++
                    }
                }
            }
            if (count < 8) continue
            val cy = sumY / count
            val step = staff.staffStepForY(cy)
            // Check shape (sharp vs flat) AND canonical vertical position match
            val (acc, _) = classifyAccidentalBox(erased, gx0, (cy - d * 1.35).roundToInt(), gx1, (cy + d * 1.35).roundToInt(), d)
            val fitsSharpPos = abs(step - sharpSteps[idx]) <= 1
            val fitsFlatPos = abs((step + 0.5).roundToInt() - flatSteps[idx]) <= 1 || abs(step - flatSteps[idx]) <= 1

            when {
                acc == CanonicalAccidental.FLAT && fitsFlatPos -> {
                    flatVotes++; lastKeyX = gx1
                }
                acc == CanonicalAccidental.SHARP && fitsSharpPos -> {
                    sharpVotes++; lastKeyX = gx1
                }
                // If glyph is unambiguously positioned on exact flat/sharp sequence and vertical span matches accidental size
                fitsFlatPos && sharpVotes == 0 && (erased.inkFillRatio(gx0, yLo, gx1, yHi) < 0.35f) -> {
                    flatVotes++; lastKeyX = gx1
                }
                fitsSharpPos && flatVotes == 0 && (erased.inkFillRatio(gx0, yLo, gx1, yHi) < 0.35f) -> {
                    sharpVotes++; lastKeyX = gx1
                }
                else -> break
            }
        }

        val (fifths, count, conf) = when {
            flatVotes > sharpVotes && flatVotes in 1..7 -> Triple(-flatVotes, flatVotes, (0.62f + flatVotes * 0.05f).coerceAtMost(0.92f))
            sharpVotes > flatVotes && sharpVotes in 1..7 -> Triple(sharpVotes, sharpVotes, (0.62f + sharpVotes * 0.05f).coerceAtMost(0.92f))
            else -> Triple(0, 0, 0.78f)
        }
        val finalXEnd = if (count == 0) clefEndX else (lastKeyX + (d * 0.35).roundToInt()).coerceAtMost(maxScanX)
        return DetectedKeySigResult(
            keySig = CanonicalKeySig(fifths, "major"),
            symbolCount = count,
            xEnd = finalXEnd,
            confidence = conf,
            uncertain = count > 0 && conf < 0.75f
        )
    }

    /**
     * Detects noteheads inside a single staff measure using strict stem-side geometry,
     * elliptical fill ratio, surrounding contrast-halo check, and sub-pixel centroid refinement.
     */
    fun detectNoteheadsInBar(
        origBinary: BinaryImage,
        erased: BinaryImage,
        staff: DetectedStaff,
        xStart: Int,
        xEnd: Int
    ): List<PitchCandidate> {
        if (xEnd <= xStart + 6) return emptyList()
        val d = staff.spacing
        val yLo = (staff.topY - d * 3.8).roundToInt().coerceAtLeast(0)
        val yHi = (staff.bottomY + d * 3.8).roundToInt().coerceAtMost(erased.height - 1)
        val headRx = (d * 0.56).coerceAtLeast(3.0)
        val headRy = (d * 0.44).coerceAtLeast(2.5)
        val minStemH = (d * 2.15).roundToInt().coerceAtLeast(14)
        val maxStemThick = (d * 0.32).roundToInt().coerceIn(2, 5)

        val candidates = ArrayList<PitchCandidate>()
        val usedCenters = ArrayList<Pair<Double, Double>>()

        // Pass A: Stem-anchored noteheads (quarter, half, eighth, 16th, chords)
        var x = xStart
        while (x <= xEnd) {
            val stem = findCleanVerticalStem(origBinary, erased, staff, x, yLo, yHi, minStemH, maxStemThick)
            if (stem != null) {
                val (syTop, syBot, stemCenterX) = stem
                val stemH = syBot - syTop
                // Probe candidate positions along the stem endpoints AND interior chord intervals
                val probeLeft = stemCenterX - headRx * 0.98
                val probeRight = stemCenterX + headRx * 0.98

                // Typical engraving: stem-up has head on LEFT at bottom; stem-down has head on RIGHT at top.
                // Chords can also place a second-interval head on the opposite side of the stem!
                val probes = listOf(
                    Triple(probeLeft, syBot.toDouble(), true),
                    Triple(probeRight, syTop.toDouble(), false),
                    Triple(probeRight, syBot.toDouble(), true),
                    Triple(probeLeft, syTop.toDouble(), false)
                )

                var foundOnStem = false
                for ((px, py, isUp) in probes) {
                    val refined = refineAndScoreNotehead(erased, px, py, headRx, headRy, d, staff) ?: continue
                    val (cx, cy, isFilled, visualConf) = refined
                    val isDup = usedCenters.any { (ux, uy) -> abs(ux - cx) < d * 0.48 && abs(uy - cy) < d * 0.62 }
                    if (!isDup) {
                        usedCenters.add(cx to cy)
                        foundOnStem = true
                        val step = staff.staffStepForY(cy)
                        val ledgerOk = verifyLedgerLines(origBinary, cx, cy, step, staff, d)
                        val (acc, accBox, accUnc) = detectAccidentalLeftOf(erased, cx, cy, d)
                        val stepDistErr = abs((staff.bottomY - cy) / (d * 0.5) - step)
                        val pitchConf = ((1.0 - stepDistErr * 0.55) * (if (ledgerOk) 1.0 else 0.72) * (if (accUnc) 0.76 else 1.0))
                            .toFloat().coerceIn(0.35f, 0.98f)
                        candidates.add(
                            PitchCandidate(
                                xCenter = cx,
                                yCenter = cy,
                                boxLeft = floor(cx - headRx * 1.15).toInt().coerceAtLeast(0),
                                boxTop = floor(cy - headRy * 1.25).toInt().coerceAtLeast(0),
                                boxRight = ceil(cx + headRx * 1.15).toInt().coerceAtMost(erased.width - 1),
                                boxBottom = ceil(cy + headRy * 1.25).toInt().coerceAtMost(erased.height - 1),
                                staffStep = step,
                                isFilled = isFilled,
                                hasStem = true,
                                stemX = stemCenterX,
                                stemTopY = syTop,
                                stemBotY = syBot,
                                stemUp = isUp,
                                accidental = acc,
                                accidentalBox = accBox,
                                accidentalUncertain = accUnc,
                                ledgerLineVerified = ledgerOk,
                                visualConfidence = visualConf,
                                pitchConfidence = pitchConf
                            )
                        )
                    }
                }

                // Also scan interior chord heads stacked along long stems (including thirds 1 staff space apart!)
                if (stemH >= d * 2.5) {
                    var iy = syTop + (d * 0.75).roundToInt()
                    val iyEnd = syBot - (d * 0.75).roundToInt()
                    while (iy <= iyEnd) {
                        for ((px, isUp) in listOf(probeLeft to true, probeRight to false)) {
                            val refined = refineAndScoreNotehead(erased, px, iy.toDouble(), headRx, headRy, d, staff) ?: continue
                            val (cx, cy, isFilled, visualConf) = refined
                            val isDup = usedCenters.any { (ux, uy) -> abs(ux - cx) < d * 0.50 && abs(uy - cy) < d * 0.62 }
                            if (!isDup) {
                                usedCenters.add(cx to cy)
                                foundOnStem = true
                                val step = staff.staffStepForY(cy)
                                val ledgerOk = verifyLedgerLines(origBinary, cx, cy, step, staff, d)
                                val (acc, accBox, accUnc) = detectAccidentalLeftOf(erased, cx, cy, d)
                                candidates.add(
                                    PitchCandidate(
                                        xCenter = cx, yCenter = cy,
                                        boxLeft = floor(cx - headRx * 1.15).toInt().coerceAtLeast(0),
                                        boxTop = floor(cy - headRy * 1.25).toInt().coerceAtLeast(0),
                                        boxRight = ceil(cx + headRx * 1.15).toInt().coerceAtMost(erased.width - 1),
                                        boxBottom = ceil(cy + headRy * 1.25).toInt().coerceAtMost(erased.height - 1),
                                        staffStep = step, isFilled = isFilled, hasStem = true,
                                        stemX = stemCenterX, stemTopY = syTop, stemBotY = syBot, stemUp = isUp,
                                        accidental = acc, accidentalBox = accBox, accidentalUncertain = accUnc,
                                        ledgerLineVerified = ledgerOk, visualConfidence = visualConf,
                                        pitchConfidence = ((if (ledgerOk) 0.90 else 0.68) * (if (accUnc) 0.78 else 1.0)).toFloat()
                                    )
                                )
                            }
                        }
                        iy += max(3, (d * 0.52).roundToInt())
                    }
                }
                x = stemCenterX + max(if (foundOnStem) (d * 0.48).roundToInt() else 3, maxStemThick + 1)
            } else {
                x++
            }
        }

        // Pass B: Stemless whole notes (strict hollow oval surrounded by clean background)
        val scanStepX = max(3, (d * 0.50).roundToInt())
        val scanStepY = max(2, (d * 0.50).roundToInt())
        var wx = xStart + (d * 0.9).roundToInt()
        while (wx <= xEnd - (d * 0.9).roundToInt()) {
            var wy = staff.topY - (d * 1.5).roundToInt()
            while (wy <= staff.bottomY + (d * 1.5).roundToInt()) {
                val near = usedCenters.any { (ux, uy) -> abs(ux - wx) < d * 1.05 && abs(uy - wy) < d * 1.05 }
                if (!near && wy in 3 until erased.height - 3) {
                    val fill = ellipseFill(erased, wx.toDouble(), wy.toDouble(), headRx * 1.15, headRy * 1.02)
                    val inner = ellipseFill(erased, wx.toDouble(), wy.toDouble(), headRx * 0.42, headRy * 0.42)
                    val halo = haloFill(erased, wx.toDouble(), wy.toDouble(), headRx * 1.15, headRy * 1.02, d * 0.45)
                    if (fill in 0.25f..0.48f && inner < 0.16f && halo < 0.12f) {
                        usedCenters.add(wx.toDouble() to wy.toDouble())
                        val step = staff.staffStepForY(wy.toDouble())
                        val ledgerOk = verifyLedgerLines(origBinary, wx.toDouble(), wy.toDouble(), step, staff, d)
                        val (acc, accBox, accUnc) = detectAccidentalLeftOf(erased, wx.toDouble(), wy.toDouble(), d)
                        candidates.add(
                            PitchCandidate(
                                xCenter = wx.toDouble(), yCenter = wy.toDouble(),
                                boxLeft = floor(wx - headRx * 1.25).toInt().coerceAtLeast(0),
                                boxTop = floor(wy - headRy * 1.2).toInt().coerceAtLeast(0),
                                boxRight = ceil(wx + headRx * 1.25).toInt().coerceAtMost(erased.width - 1),
                                boxBottom = ceil(wy + headRy * 1.2).toInt().coerceAtMost(erased.height - 1),
                                staffStep = step, isFilled = false, hasStem = false,
                                stemX = null, stemTopY = null, stemBotY = null, stemUp = null,
                                accidental = acc, accidentalBox = accBox, accidentalUncertain = accUnc,
                                ledgerLineVerified = ledgerOk, visualConfidence = 0.80f,
                                pitchConfidence = if (ledgerOk) 0.84f else 0.62f
                            )
                        )
                    }
                }
                wy += scanStepY
            }
            wx += scanStepX
        }

        return candidates.sortedBy { it.xCenter }
    }

    /**
     * Refines a candidate notehead center using dark-ink centroid weighting and validates
     * contrast against its upper/lower halo so beams, slurs, and text strokes are rejected.
     */
    private fun refineAndScoreNotehead(
        img: BinaryImage,
        px: Double,
        py: Double,
        rx: Double,
        ry: Double,
        d: Double,
        staff: DetectedStaff
    ): Quad? {
        val outerFill = ellipseFill(img, px, py, rx, ry)
        if (outerFill < 0.24f) return null
        val probeInner = ellipseFill(img, px, py, rx * 0.40, ry * 0.40)

        // Sub-pixel centroid refinement:
        // - For FILLED heads: centroid of dark ink (tight vertical factor 0.85 prevents touching chord drift).
        // - For HOLLOW heads: centroid of the WHITE interior hole so the attached dark stem never pulls cx off-center!
        val cx: Double
        val cy: Double
        if (probeInner < 0.24f) {
            val hx0 = floor(px - rx * 0.65).toInt().coerceAtLeast(0)
            val hx1 = ceil(px + rx * 0.65).toInt().coerceAtMost(img.width - 1)
            val hy0 = floor(py - ry * 0.65).toInt().coerceAtLeast(0)
            val hy1 = ceil(py + ry * 0.65).toInt().coerceAtMost(img.height - 1)
            var wsx = 0.0; var wsy = 0.0; var wcnt = 0
            for (y in hy0..hy1) {
                for (x in hx0..hx1) {
                    if (!img.isInk(x, y)) { wsx += x; wsy += y; wcnt++ }
                }
            }
            if (wcnt < max(6, (rx * ry * 0.25).roundToInt())) return null
            cx = wsx / wcnt
            cy = wsy / wcnt
        } else {
            val x0 = floor(px - rx * 1.05).toInt().coerceAtLeast(0)
            val x1 = ceil(px + rx * 1.05).toInt().coerceAtMost(img.width - 1)
            val y0 = floor(py - ry * 0.85).toInt().coerceAtLeast(0)
            val y1 = ceil(py + ry * 0.85).toInt().coerceAtMost(img.height - 1)
            var sx = 0.0; var sy = 0.0; var cnt = 0
            for (y in y0..y1) {
                for (x in x0..x1) {
                    if (img.isInk(x, y)) {
                        sx += x; sy += y; cnt++
                    }
                }
            }
            if (cnt < max(6, (rx * ry * 0.7).roundToInt())) return null
            cx = sx / cnt
            cy = sy / cnt
        }
        // Prevent drifting far away onto a beam or neighboring chord head
        if (abs(cx - px) > d * 0.55 || abs(cy - py) > d * 0.50) return null

        val refinedFill = ellipseFill(img, cx, cy, rx, ry)
        val innerFill = ellipseFill(img, cx, cy, rx * 0.42, ry * 0.42)
        val halo = haloFill(img, cx, cy, rx, ry, d * 0.42)

        // CRITICAL: Reject horizontal beams, beam corners, and slurs!
        val leftFlank = img.inkFillRatio(
            (cx - rx * 2.25).roundToInt(), (cy - ry * 0.55).roundToInt(),
            (cx - rx * 1.15).roundToInt(), (cy + ry * 0.55).roundToInt()
        )
        val rightFlank = img.inkFillRatio(
            (cx + rx * 1.15).roundToInt(), (cy - ry * 0.55).roundToInt(),
            (cx + rx * 2.25).roundToInt(), (cy + ry * 0.55).roundToInt()
        )
        // Far flanks extend well past any single or second-interval notehead (1.45*rx .. 2.75*rx)
        val farLeftFlank = img.inkFillRatio(
            (cx - rx * 2.75).roundToInt(), (cy - ry * 0.55).roundToInt(),
            (cx - rx * 1.45).roundToInt(), (cy + ry * 0.55).roundToInt()
        )
        val farRightFlank = img.inkFillRatio(
            (cx + rx * 1.45).roundToInt(), (cy - ry * 0.55).roundToInt(),
            (cx + rx * 2.75).roundToInt(), (cy + ry * 0.55).roundToInt()
        )
        val topBand = img.inkFillRatio((cx - rx * 0.55).roundToInt(), (cy - ry * 1.25).roundToInt(), (cx + rx * 0.55).roundToInt(), (cy - ry * 0.65).roundToInt())
        val botBand = img.inkFillRatio((cx - rx * 0.55).roundToInt(), (cy + ry * 0.65).roundToInt(), (cx + rx * 0.55).roundToInt(), (cy + ry * 1.25).roundToInt())

        // Bilateral continuous stroke (middle of a beam or slur)
        if ((leftFlank >= 0.34f && rightFlank >= 0.34f) || (max(leftFlank, rightFlank) >= 0.58f && min(leftFlank, rightFlank) >= 0.22f)) {
            return null
        }
        // Unilateral beam corner: beam extends far to ONE side with empty space above OR below (flat edge)
        if (max(farLeftFlank, farRightFlank) >= 0.36f && min(topBand, botBand) < 0.22f) {
            return null
        }
        // Beam end-corner slightly wider or resting flush at a horizontal row inside the ellipse
        if (max(leftFlank, rightFlank) >= 0.45f && topBand < 0.20f && botBand < 0.20f) {
            return null
        }
        // Thin curved slur arc passing horizontally through the ellipse
        if (leftFlank >= 0.16f && rightFlank >= 0.16f && topBand < 0.08f && botBand < 0.08f && refinedFill < 0.58f) {
            return null
        }

        // Filled noteheads must be solid across BOTH horizontal shoulders & vertical center
        // (rejects side-by-side double augmentation dots `••` and curved diagonal 16th flags!)
        val leftShoulder = img.inkFillRatio((cx - rx * 0.75).roundToInt(), (cy - ry * 0.40).roundToInt(), (cx - rx * 0.15).roundToInt(), (cy + ry * 0.40).roundToInt())
        val rightShoulder = img.inkFillRatio((cx + rx * 0.15).roundToInt(), (cy - ry * 0.40).roundToInt(), (cx + rx * 0.75).roundToInt(), (cy + ry * 0.40).roundToInt())
        val midVertical = img.inkFillRatio((cx - rx * 0.30).roundToInt(), (cy - ry * 0.72).roundToInt(), (cx + rx * 0.30).roundToInt(), (cy + ry * 0.72).roundToInt())
        val solidOval = leftShoulder >= 0.48f && rightShoulder >= 0.48f && midVertical >= 0.58f

        // Strict notehead separation: bold hollow ovals can have rim fill up to 0.78 while center stays white!
        // A genuine hollow notehead MUST have ink on ALL 4 sides (top, bottom, left, right) — never a white pocket under a beam!
        val rimTop = img.inkFillRatio((cx - rx * 0.45).roundToInt(), (cy - ry * 1.05).roundToInt(), (cx + rx * 0.45).roundToInt(), (cy - ry * 0.55).roundToInt())
        val rimBot = img.inkFillRatio((cx - rx * 0.45).roundToInt(), (cy + ry * 0.55).roundToInt(), (cx + rx * 0.45).roundToInt(), (cy + ry * 1.05).roundToInt())
        val rimLeft = img.inkFillRatio((cx - rx * 1.05).roundToInt(), (cy - ry * 0.45).roundToInt(), (cx - rx * 0.55).roundToInt(), (cy + ry * 0.45).roundToInt())
        val rimRight = img.inkFillRatio((cx + rx * 0.55).roundToInt(), (cy - ry * 0.45).roundToInt(), (cx + rx * 1.05).roundToInt(), (cy + ry * 0.45).roundToInt())
        val closedOval = rimTop >= 0.25f && rimBot >= 0.25f && rimLeft >= 0.22f && rimRight >= 0.22f

        val isFilled = refinedFill >= 0.56f && innerFill >= 0.52f && solidOval && halo < refinedFill * 0.64f
        val hollowContrast = refinedFill - innerFill
        val isHollow = closedOval && refinedFill in 0.24f..0.78f && innerFill < 0.24f && hollowContrast >= 0.16f &&
            (halo < 0.34f || (innerFill < 0.16f && hollowContrast >= 0.26f && halo < 0.52f))
        if (!isFilled && !isHollow) return null

        // Reject detections sitting too far outside plausible piano ledger bounds (> 9 ledger spaces)
        val step = staff.staffStepForY(cy)
        if (step < -12 || step > 20) return null

        val conf = when {
            isFilled && refinedFill >= 0.70f && halo < 0.22f -> 0.94f
            isFilled -> 0.85f
            isHollow && innerFill < 0.12f -> 0.89f
            else -> 0.76f
        }
        return Quad(cx, cy, isFilled, conf)
    }

    private data class Quad(val cx: Double, val cy: Double, val isFilled: Boolean, val conf: Float)

    private fun verifyLedgerLines(
        origBinary: BinaryImage,
        cx: Double,
        cy: Double,
        staffStep: Int,
        staff: DetectedStaff,
        d: Double
    ): Boolean {
        if (staffStep in -1..9) return true // Inside or directly touching the 5 staff lines
        val halfW = (d * 0.95).roundToInt().coerceAtLeast(6)
        val x0 = (cx - halfW).roundToInt().coerceAtLeast(0)
        val x1 = (cx + halfW).roundToInt().coerceAtMost(origBinary.width - 1)
        val targetSteps = if (staffStep > 9) {
            (10..staffStep step 2).toList()
        } else {
            (-2 downTo staffStep step 2).toList()
        }
        var verified = 0
        for (st in targetSteps) {
            val ly = staff.yForStaffStep(st).roundToInt()
            var hits = 0
            for (x in x0..x1) {
                if ((-1..1).any { dy -> origBinary.isInk(x, ly + dy) }) hits++
            }
            if (hits >= (x1 - x0) * 0.55) verified++
        }
        return verified >= max(1, targetSteps.size / 2)
    }

    fun detectAccidentalLeftOf(
        img: BinaryImage,
        cx: Double,
        cy: Double,
        d: Double
    ): Triple<CanonicalAccidental?, IntArray?, Boolean> {
        val x1 = (cx - d * 0.68).roundToInt()
        val x0 = (cx - d * 2.15).roundToInt()
        val y0 = (cy - d * 1.45).roundToInt()
        val y1 = (cy + d * 1.45).roundToInt()
        if (x1 <= x0 + 3 || y1 <= y0 + 6) return Triple(null, null, false)
        val fill = img.inkFillRatio(x0, y0, x1, y1)
        if (fill < 0.13f) return Triple(null, null, false)
        val (acc, unc) = classifyAccidentalBox(img, x0, y0, x1, y1, d)
        val box = if (acc != null || unc) intArrayOf(x0, y0, x1, y1) else null
        return Triple(acc, box, unc)
    }

    fun classifyAccidentalBox(
        img: BinaryImage,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        d: Double
    ): Pair<CanonicalAccidental?, Boolean> {
        val bw = (x1 - x0 + 1).coerceAtLeast(1)
        val bh = (y1 - y0 + 1).coerceAtLeast(1)
        val fill = img.inkFillRatio(x0, y0, x1, y1)
        if (fill < 0.12f) return null to false

        var vBars = 0
        var inBar = false
        for (x in x0..x1) {
            var colInk = 0
            for (y in y0..y1) if (img.isInk(x, y)) colInk++
            val isBar = colInk >= bh * 0.48
            if (isBar && !inBar) { vBars++; inBar = true } else if (!isBar) inBar = false
        }
        val midY = (y0 + y1) / 2
        val topFill = img.inkFillRatio(x0, y0, x1, midY)
        val botFill = img.inkFillRatio(x0, midY, x1, y1)
        val centerFill = img.inkFillRatio(x0 + bw / 4, y0 + bh / 4, x1 - bw / 4, y1 - bh / 4)

        return when {
            // Double sharp: compact x-shaped symmetric glyph
            vBars == 0 && bw in (d * 0.6).toInt()..(d * 1.1).toInt() && abs(topFill - botFill) < 0.08f && centerFill >= 0.45f ->
                CanonicalAccidental.DOUBLE_SHARP to false
            // Sharp / Natural: 2 vertical bars
            vBars >= 2 && abs(topFill - botFill) <= 0.15f -> {
                if (centerFill < 0.28f) CanonicalAccidental.NATURAL to false else CanonicalAccidental.SHARP to false
            }
            // Flat: 1 tall vertical stem on left + fuller lower belly
            vBars == 1 && botFill > topFill + 0.06f -> CanonicalAccidental.FLAT to false
            // Ambiguous symbol inside accidental slot -> never silently guess
            fill in 0.22f..0.62f -> null to true
            else -> null to false
        }
    }

    fun resolvePitchWithScope(
        stepFromBottomLine: Int,
        clef: CanonicalClef,
        tracker: MeasureAccidentalTracker,
        staff: Int,
        explicitAccidental: CanonicalAccidental?
    ): CanonicalPitch = MeasureAccidentalTracker.pitchForStaffStep(
        stepFromBottomLine = stepFromBottomLine,
        clef = clef,
        tracker = tracker,
        staff = staff,
        explicitAccidental = explicitAccidental
    )

    private fun findCleanVerticalStem(
        origBinary: BinaryImage,
        erased: BinaryImage,
        staff: DetectedStaff,
        x: Int,
        y0: Int,
        y1: Int,
        minLen: Int,
        maxThick: Int
    ): Triple<Int, Int, Int>? {
        val maxGap = max(3, (staff.spacing * 0.16).roundToInt())
        var bestLen = 0; var bestTop = -1; var bestBot = -1
        var curStart = -1; var gap = 0
        for (y in y0..y1) {
            // Bridge erased staff-line pixels when origBinary shows continuous stem ink crossing the line
            val onLine = staff.linesY.any { ly -> abs(y - ly) <= maxGap }
            val ink = erased.isInk(x, y) || (onLine && origBinary.isInk(x, y))
            if (ink) {
                if (curStart < 0) curStart = y
                gap = 0
                val len = y - curStart + 1
                if (len > bestLen) { bestLen = len; bestTop = curStart; bestBot = y }
            } else if (curStart >= 0) {
                gap++
                if (gap > 2) curStart = -1
            }
        }
        if (bestLen < minLen || bestTop < 0) return null
        // Measure horizontal thickness at stem midpoint (preferring a row NOT right on a staff line!)
        var midY = (bestTop + bestBot) / 2
        if (staff.linesY.any { ly -> abs(midY - ly) <= 2 }) {
            midY = (midY + max(4, (staff.spacing * 0.25).roundToInt())).coerceAtMost(bestBot - 1)
        }
        var lx = x; while (lx - 1 >= 0 && erased.isInk(lx - 1, midY) && x - lx <= maxThick + 2) lx--
        var rx = x; while (rx + 1 < erased.width && erased.isInk(rx + 1, midY) && rx - x <= maxThick + 2) rx++
        val thick = rx - lx + 1
        if (thick > maxThick) return null
        return Triple(bestTop, bestBot, (lx + rx) / 2)
    }

    fun ellipseFill(img: BinaryImage, cx: Double, cy: Double, rx: Double, ry: Double): Float {
        if (rx < 1.0 || ry < 1.0) return 0f
        var hit = 0; var tot = 0
        for (y in floor(cy - ry).toInt()..ceil(cy + ry).toInt()) {
            val ny = (y - cy) / ry
            for (x in floor(cx - rx).toInt()..ceil(cx + rx).toInt()) {
                val nx = (x - cx) / rx
                if (nx * nx + ny * ny <= 1.0) {
                    tot++
                    if (img.isInk(x, y)) hit++
                }
            }
        }
        return if (tot > 0) hit.toFloat() / tot else 0f
    }

    private fun haloFill(img: BinaryImage, cx: Double, cy: Double, rx: Double, ry: Double, pad: Double): Float {
        var hit = 0; var tot = 0
        val outRx = rx + pad
        val outRy = ry + pad
        for (y in floor(cy - outRy).toInt()..ceil(cy + outRy).toInt()) {
            val nyIn = (y - cy) / ry
            val nyOut = (y - cy) / outRy
            for (x in floor(cx - outRx).toInt()..ceil(cx + outRx).toInt()) {
                val nxIn = (x - cx) / rx
                val nxOut = (x - cx) / outRx
                if (nxOut * nxOut + nyOut * nyOut <= 1.0 && nxIn * nxIn + nyIn * nyIn > 1.25) {
                    tot++
                    if (img.isInk(x, y)) hit++
                }
            }
        }
        return if (tot > 0) hit.toFloat() / tot else 0f
    }
}
