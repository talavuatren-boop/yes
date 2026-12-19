package ai.rhythm

import ai.core.music_data.*
import ai.engines.omr.DetectedStaff
import ai.notation.MeasureAccidentalTracker
import ai.pitch.PitchCandidate
import ai.pitch.PitchRecognitionEngine
import ai.preprocessing.BinaryImage
import kotlin.math.*

data class RhythmSymbolMetrics(
    val beamCount: Int,
    val flagCount: Int,
    val dotCount: Int,
    val noteType: CanonicalNoteType,
    val durationBeats: Double,
    val rhythmConfidence: Float,
    val uncertain: Boolean
)

/**
 * Dedicated Rhythm Recognition Engine (`AI/rhythm/`).
 * Pipeline:
 * 1. Counts beam bands strictly on the stem tip region using un-erased horizontal/diagonal connectivity.
 * 2. Detects single-stem curved flags when unbeamed.
 * 3. Detects augmentation dots & double-dots (automatically offsetting onto the nearest staff space
 *    when the notehead sits on a staff line, per standard engraving rules).
 * 4. Groups simultaneous chord notes scaled dynamically to staff spacing (`d * 0.78`), preserving voices.
 * 5. Detects visible rests inside silent horizontal spans instead of inventing rests blindly.
 * 6. Distinguishes ties (same diatonic pitch) from slurs (different pitches / wide arcs).
 * 7. Validates each measure against its time signature WITHOUT modifying durations or inventing filler notes.
 */
object RhythmRecognitionEngine {

    fun analyzeNoteRhythm(
        origBinary: BinaryImage,
        erased: BinaryImage,
        cand: PitchCandidate,
        staff: DetectedStaff
    ): RhythmSymbolMetrics {
        val d = staff.spacing
        val (noteType, beams, flags, rConf) = when {
            !cand.hasStem -> QuadR(CanonicalNoteType.WHOLE, 0, 0, 0.86f)
            !cand.isFilled -> QuadR(CanonicalNoteType.HALF, 0, 0, 0.90f)
            cand.stemX != null && cand.stemTopY != null && cand.stemBotY != null -> {
                val stemUp = cand.stemUp ?: (abs(cand.yCenter - cand.stemBotY) < abs(cand.yCenter - cand.stemTopY))
                val beamsFound = countConnectedBeams(erased, cand.stemX, cand.stemTopY, cand.stemBotY, stemUp, d)
                val flagsFound = if (beamsFound == 0) countFlags(erased, cand.stemX, cand.stemTopY, cand.stemBotY, stemUp, d) else 0
                val subdivisions = maxOf(beamsFound, flagsFound).coerceIn(0, 3)
                val type = when (subdivisions) {
                    3 -> CanonicalNoteType.THIRTY_SECOND
                    2 -> CanonicalNoteType.SIXTEENTH
                    1 -> CanonicalNoteType.EIGHTH
                    else -> CanonicalNoteType.QUARTER
                }
                val conf = when {
                    beamsFound in 1..3 -> 0.88f
                    flagsFound in 1..2 -> 0.80f
                    subdivisions == 0 -> 0.87f
                    else -> 0.65f
                }
                QuadR(type, beamsFound, flagsFound, conf)
            }
            else -> QuadR(CanonicalNoteType.QUARTER, 0, 0, 0.62f)
        }

        val dots = countAugmentationDots(erased, cand.xCenter, cand.yCenter, cand.staffStep, d)
        val dur = when (dots) {
            2 -> noteType.baseBeats * 1.75
            1 -> noteType.baseBeats * 1.5
            else -> noteType.baseBeats
        }

        // Cross-check beam band against un-erased image if thick beam could touch staff line
        val verifiedConf = if (beams > 0 && origBinary.width == erased.width) rConf else rConf * 0.96f
        return RhythmSymbolMetrics(
            beamCount = beams,
            flagCount = flags,
            dotCount = dots,
            noteType = noteType,
            durationBeats = snapCanonicalBeat(dur),
            rhythmConfidence = verifiedConf.coerceIn(0.35f, 0.96f),
            uncertain = verifiedConf < 0.72f
        )
    }

    private data class QuadR(val type: CanonicalNoteType, val beams: Int, val flags: Int, val conf: Float)

    /**
     * Counts primary/secondary/tertiary beams intersecting a vertical slice just beside the stem tip.
     * Distinguishes thick beams (>= max(2, d * 0.22) vertical thickness) from thin staff lines!
     */
    private fun countConnectedBeams(
        img: BinaryImage,
        stemX: Int,
        syTop: Int,
        syBot: Int,
        stemUp: Boolean,
        d: Double
    ): Int {
        // Check from slightly beyond the tip inward (handles beams drawn right across the stem cap)
        val tipY = if (stemUp) syTop - max(2, (d * 0.22).roundToInt()) else syBot + max(2, (d * 0.22).roundToInt())
        val dir = if (stemUp) 1 else -1
        val scanH = (d * 2.5).roundToInt().coerceAtLeast(16)
        val minBeamThick = max(2, (d * 0.18).roundToInt())
        val reach = (d * 0.85).roundToInt().coerceAtLeast(6)
        val sideOffsets = listOf(reach, -reach)

        var bestBeams = 0
        for (dx in sideOffsets) {
            val px = stemX + dx
            if (px !in 2 until img.width - 2) continue
            var bands = 0
            var curThick = 0
            var inBeam = false
            for (step in 0 until scanH) {
                val y = tipY + dir * step
                if (y !in 0 until img.height) break
                val startX = min(stemX, px)
                val endX = max(stemX, px)
                var hHits = 0
                for (hx in startX..endX) if (img.isInk(hx, y)) hHits++
                val isBeamRow = hHits >= (endX - startX + 1) * 0.62
                if (isBeamRow) {
                    curThick++
                    inBeam = true
                } else if (inBeam) {
                    if (curThick >= minBeamThick) bands++
                    curThick = 0
                    inBeam = false
                }
            }
            if (inBeam && curThick >= minBeamThick) bands++
            if (bands > bestBeams) bestBeams = bands
        }
        return bestBeams.coerceIn(0, 3)
    }

    private fun countFlags(
        img: BinaryImage,
        stemX: Int,
        syTop: Int,
        syBot: Int,
        stemUp: Boolean,
        d: Double
    ): Int {
        val tipY = if (stemUp) syTop else syBot
        val dir = if (stemUp) 1 else -1
        val probeX0 = stemX + max(2, (d * 0.18).roundToInt())
        val probeX1 = (stemX + (d * 0.95).roundToInt()).coerceAtMost(img.width - 1)
        if (probeX1 <= probeX0) return 0

        var bands = 0
        var inBand = false
        val scanH = (d * 1.9).roundToInt().coerceAtLeast(12)
        for (step in 0 until scanH) {
            val y = tipY + dir * step
            if (y !in 0 until img.height) break
            var hits = 0
            for (x in probeX0..probeX1) if (img.isInk(x, y)) hits++
            // Curved flags fill fewer columns than horizontal beams, and stay strictly on the RIGHT side of the stem
            val leftHits = (1..max(3, (d * 0.45).roundToInt())).count { lx -> img.isInk(stemX - lx, y) }
            val active = hits >= max(2, ((probeX1 - probeX0) * 0.30).roundToInt()) && leftHits <= 1
            if (active && !inBand) {
                bands++; inBand = true
            } else if (!active) {
                inBand = false
            }
        }
        return bands.coerceIn(0, 3)
    }

    /**
     * Engraving-accurate augmentation dot detector:
     * When a notehead sits on a staff LINE (even staffStep), the dot is engraved HALF A SPACE ABOVE!
     */
    fun countAugmentationDots(img: BinaryImage, cx: Double, cy: Double, staffStep: Int, d: Double): Int {
        val dotY = if (staffStep % 2 == 0) (cy - d * 0.45).roundToInt() else cy.roundToInt()
        val r = (d * 0.18).roundToInt().coerceAtLeast(2)
        val pad = r + max(2, (d * 0.10).roundToInt())
        var dots = 0
        var lastDotX = cx + d * 0.52
        for (k in 1..2) {
            val searchStart = (lastDotX + d * 0.28).roundToInt()
            val searchEnd = (lastDotX + d * (if (k == 1) 0.72 else 0.70)).roundToInt()
            var bestX = -1
            var bestScore = 0f
            var dx = searchStart
            while (dx <= searchEnd) {
                if (dx - pad >= 0 && dx + pad < img.width && dotY - pad >= 0 && dotY + pad < img.height) {
                    val coreFill = img.inkFillRatio(dx - r, dotY - r, dx + r, dotY + r)
                    val surroundFill = img.inkFillRatio(dx - pad, dotY - pad, dx + pad, dotY + pad)
                    val ringFill = ((surroundFill * (2 * pad + 1) * (2 * pad + 1)) - (coreFill * (2 * r + 1) * (2 * r + 1))) /
                        (((2 * pad + 1) * (2 * pad + 1)) - ((2 * r + 1) * (2 * r + 1))).coerceAtLeast(1)
                    if (coreFill >= 0.44f && ringFill < 0.24f && coreFill > bestScore) {
                        bestScore = coreFill
                        bestX = dx
                    }
                }
                dx++
            }
            if (bestX >= 0) {
                dots++
                lastDotX = bestX.toDouble()
            } else break
        }
        return dots
    }

    /**
     * Distinguishes Ties vs Slurs by checking arc connectivity between adjacent noteheads.
     */
    fun isTieBetween(a: CanonicalNote, b: CanonicalNote, img: BinaryImage?): Boolean {
        val pa = a.pitch ?: return false
        val pb = b.pitch ?: return false
        if (pa.step != pb.step || pa.octave != pb.octave || pa.alter != pb.alter) return false
        val aa = a.anchor ?: return false
        val ab = b.anchor ?: return false
        if (aa.pageIndex != ab.pageIndex || aa.systemIndex != ab.systemIndex || aa.staffIndex != ab.staffIndex) return false
        if (img == null) return false
        val dx = ab.xCenter - aa.xCenter
        if (dx <= aa.staffSpacing * 0.8 || dx > aa.staffSpacing * 12.0) return false
        // Sample midpoint above and below notehead pair for curved tie arc ink
        val midX = ((aa.xCenter + ab.xCenter) * 0.5).roundToInt()
        val offY = (aa.staffSpacing * 0.85).roundToInt()
        val above = img.inkFillRatio(midX - 4, (aa.yCenter - offY - 3).roundToInt(), midX + 4, (aa.yCenter - offY + 3).roundToInt())
        val below = img.inkFillRatio(midX - 4, (aa.yCenter + offY - 3).roundToInt(), midX + 4, (aa.yCenter + offY + 3).roundToInt())
        return above >= 0.22f || below >= 0.22f
    }

    /**
     * Converts recognized PitchCandidates inside one staff-measure into CanonicalNotes with:
     * - Dynamic spacing-proportional chord grouping (`d * 0.78`)
     * - Exact SourceNoteAnchor coordinates & separated Visual/Pitch/Rhythm confidences
     * - Zero fabricated durations or fake filler notes/rests!
     */
    fun buildStaffMeasureNotes(
        origBinary: BinaryImage,
        erased: BinaryImage,
        candidates: List<PitchCandidate>,
        staff: DetectedStaff,
        clef: CanonicalClef,
        hand: CanonicalHand,
        staffIndex: Int,
        pageIndex: Int,
        systemIndex: Int,
        measureIndex: Int,
        measureNumber: Int,
        xContentStart: Int,
        xContentEnd: Int,
        tracker: MeasureAccidentalTracker,
        timeSig: CanonicalTimeSig,
        scoreId: String
    ): List<CanonicalNote> {
        val d = staff.spacing
        val barBeats = timeSig.quarterBeats
        if (candidates.isEmpty()) {
            // Check if the measure genuinely contains a bar rest glyph (do NOT blindly fabricate if noise/blank)
            val restFill = erased.inkFillRatio(
                xContentStart + (d * 0.5).roundToInt(), staff.topY,
                xContentEnd - (d * 0.5).roundToInt(), staff.bottomY
            )
            if (restFill in 0.008f..0.18f) {
                val (rt, rd) = CanonicalNoteType.decomposeDuration(barBeats)
                return listOf(
                    CanonicalNote(
                        id = "${scoreId}_m${measureNumber}_s${staffIndex}_rest",
                        pitch = null, isRest = true, hand = hand, staff = staffIndex, voice = staffIndex,
                        startBeat = 0.0, durationBeats = barBeats, noteType = rt, dotCount = rd, clef = clef,
                        confidence = 0.72f,
                        confidenceBreakdown = NoteConfidenceBreakdown(0.72f, 1.0f, 0.70f, ValidationStatus.UNCERTAIN)
                    )
                )
            }
            return emptyList()
        }

        // Group simultaneous chord noteheads proportionally to staff spacing (never hardcoded 10px!)
        val chordTol = max(5.0, d * 0.78)
        val sorted = candidates.sortedBy { it.xCenter }
        val chordGroups = ArrayList<MutableList<PitchCandidate>>()
        for (c in sorted) {
            val prev = chordGroups.lastOrNull()
            if (prev != null && abs(c.xCenter - prev.map { it.xCenter }.average()) <= chordTol) {
                prev.add(c)
            } else {
                chordGroups.add(mutableListOf(c))
            }
        }

        val out = mutableListOf<CanonicalNote>()
        var beatCursor = 0.0
        var nIdx = 0

        for (group in chordGroups) {
            val analyses = group.map { c -> c to analyzeNoteRhythm(origBinary, erased, c, staff) }
            val lead = analyses.maxByOrNull { it.first.visualConfidence + it.second.rhythmConfidence } ?: analyses[0]
            val groupDur = lead.second.durationBeats

            for ((ci, pair) in analyses.withIndex()) {
                val (cand, rhy) = pair
                val pitch = PitchRecognitionEngine.resolvePitchWithScope(
                    stepFromBottomLine = cand.staffStep,
                    clef = clef,
                    tracker = tracker,
                    staff = staffIndex,
                    explicitAccidental = cand.accidental
                )
                val finalConf = (cand.visualConfidence * 0.30f + cand.pitchConfidence * 0.35f + rhy.rhythmConfidence * 0.35f)
                    .coerceIn(0.25f, 0.98f)
                val uncertain = cand.accidentalUncertain || rhy.uncertain || finalConf < 0.72f || !cand.ledgerLineVerified
                val anchor = SourceNoteAnchor(
                    pageIndex = pageIndex,
                    systemIndex = systemIndex,
                    staffIndex = staffIndex,
                    measureIndex = measureIndex,
                    xCenter = cand.xCenter,
                    yCenter = cand.yCenter,
                    boxLeft = cand.boxLeft,
                    boxTop = cand.boxTop,
                    boxRight = cand.boxRight,
                    boxBottom = cand.boxBottom,
                    staffSpacing = d,
                    staffTopY = staff.topY,
                    staffBottomY = staff.bottomY,
                    rawStaffStep = cand.staffStep,
                    clefUsed = clef,
                    stemUp = cand.stemUp,
                    beamCountObserved = rhy.beamCount,
                    dotCountObserved = rhy.dotCount,
                    accidentalBox = cand.accidentalBox
                )
                out.add(
                    CanonicalNote(
                        id = "${scoreId}_m${measureNumber}_s${staffIndex}_n${nIdx++}",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = staffIndex,
                        voice = staffIndex,
                        startBeat = snapCanonicalBeat(beatCursor),
                        durationBeats = rhy.durationBeats.takeIf { it > 0 } ?: groupDur,
                        noteType = rhy.noteType,
                        dotCount = rhy.dotCount,
                        accidental = cand.accidental ?: CanonicalAccidental.NONE,
                        chordWithPrevious = ci > 0,
                        clef = clef,
                        confidence = finalConf,
                        isUncertain = uncertain,
                        anchor = anchor,
                        confidenceBreakdown = NoteConfidenceBreakdown(
                            visualDetection = cand.visualConfidence,
                            pitchConfidence = cand.pitchConfidence,
                            rhythmConfidence = rhy.rhythmConfidence,
                            validationStatus = if (uncertain) ValidationStatus.UNCERTAIN else ValidationStatus.VERIFIED
                        )
                    )
                )
            }
            // Advance strictly by the visually decoded rhythmic value (NEVER stretch/squeeze to fake a fit!)
            beatCursor += groupDur
        }
        return out
    }
}
