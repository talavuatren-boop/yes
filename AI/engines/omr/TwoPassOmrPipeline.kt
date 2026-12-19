package ai.engines.omr

import ai.comparison.VisualComparisonEngine
import ai.comparison.VisualComparisonReport
import ai.comparison.VisualErrorType
import ai.core.music_data.*
import ai.core.validation.ScoreValidator
import ai.notation.MeasureAccidentalTracker
import ai.pitch.PitchRecognitionEngine
import ai.postprocessing.ScorePostProcessor
import ai.preprocessing.BinaryImage
import ai.preprocessing.GrayImage
import ai.preprocessing.ImagePreprocessor
import ai.rhythm.RhythmRecognitionEngine
import java.util.UUID
import kotlin.math.*

data class TwoPassOmrResult(
    val score: CanonicalScore,
    val systemsByPage: List<List<DetectedSystem>>,
    val barlinesBySystem: List<Pair<DetectedSystem, List<Int>>>,
    val pageBinaries: List<BinaryImage>,
    val pass1Report: VisualComparisonReport,
    val pass6Report: VisualComparisonReport,
    val correctionsApplied: Int,
    val ghostsRemoved: Int,
    val pitchSnapsCorrected: Int,
    val durationsCorrected: Int,
    val diagnostics: List<String>
)

/**
 * Full 6-Pass OMR Recognition, Visual Comparison & Self-Correction Pipeline:
 * - Pass 1: Initial Recognition (Deskew -> Staff Geometry -> Clef -> Key Sig -> Noteheads -> Rhythm -> Ties).
 * - Pass 2: Independent Verification via 2x bilinear high-resolution crops on uncertain/flagged note regions.
 * - Pass 3: Visual Comparison checking every recognized note against the original image.
 * - Pass 4: Error Classification (WRONG_PITCH, WRONG_OCTAVE, INCORRECT_ACCIDENTAL, WRONG_DURATION, GHOST_NOTE, etc.).
 * - Pass 5: Targeted Evidence-Backed Correction (never fabricates notes or blindly overwrites valid data).
 * - Pass 6: Final Visual + Structural + MusicXML Round-Trip Validation.
 */
object TwoPassOmrPipeline {

    fun execute(
        pages: List<Pair<GrayImage, Boolean>>, // (image, enableDeskew)
        title: String,
        sourceKind: CanonicalSourceKind,
        keySigHint: CanonicalKeySig? = null,
        timeSigHint: CanonicalTimeSig = CanonicalTimeSig(4, 4),
        scoreId: String = "ai_omr_${UUID.randomUUID().toString().take(8)}"
    ): TwoPassOmrResult {
        val diagnostics = mutableListOf<String>()
        val pageGrays = mutableListOf<GrayImage>()
        val pageBins = mutableListOf<BinaryImage>()
        val systemsByPage = mutableListOf<List<DetectedSystem>>()
        val barlinesBySystem = mutableListOf<Pair<DetectedSystem, List<Int>>>()
        val measures = mutableListOf<CanonicalMeasure>()

        var detectedGlobalKey: CanonicalKeySig? = keySigHint
        var globalMeasureNum = 1

        // ===== PASS 1: Initial Complete Recognition =====
        for ((pageIdx, entry) in pages.withIndex()) {
            val (img, enableDeskew) = entry
            val prep = ImagePreprocessor.process(img, enableDeskew = enableDeskew)
            val alignedGray = if (abs(prep.skewDegrees) >= 0.25) img else img
            pageGrays.add(alignedGray)
            pageBins.add(prep.binary)

            val systems = StaffAndSystemDetector.detectSystems(prep.binary, pageIdx)
            systemsByPage.add(systems)
            val allStaves = systems.flatMap { listOfNotNull(it.trebleStaff, it.bassStaff) }
            val erased = StaffAndSystemDetector.eraseStaffLines(prep.binary, allStaves)

            var pageBars = 0
            for (sys in systems) {
                val barXs = detectCleanBarlines(prep.binary, sys)
                barlinesBySystem.add(sys to barXs)
                val d = sys.trebleStaff.spacing
                val spans = if (barXs.size >= 2) {
                    barXs.zipWithNext().filter { (a, b) -> b - a >= (d * 2.4).toInt() }
                } else {
                    listOf(sys.xStart to sys.xEnd)
                }

                // Detect clef & key signature dynamically inside the system header (first bar margin)
                val headerLimitX = min(
                    spans.firstOrNull()?.second ?: sys.xEnd,
                    sys.xStart + (d * 9.5).roundToInt()
                )
                val rhClefRes = PitchRecognitionEngine.detectClef(erased, sys.trebleStaff, CanonicalClef.TREBLE)
                val rhKeyRes = PitchRecognitionEngine.detectKeySignature(erased, sys.trebleStaff, rhClefRes.clef, rhClefRes.xEnd, headerLimitX)

                val lhClefRes = sys.bassStaff?.let { PitchRecognitionEngine.detectClef(erased, it, CanonicalClef.BASS) }
                val lhKeyRes = if (sys.bassStaff != null && lhClefRes != null) {
                    PitchRecognitionEngine.detectKeySignature(erased, sys.bassStaff, lhClefRes.clef, lhClefRes.xEnd, headerLimitX)
                } else null

                // Only adopt detected key signature on the first system (or when strongly supported)
                val sysKey = when {
                    keySigHint != null -> keySigHint
                    rhKeyRes.symbolCount > 0 && lhKeyRes != null && rhKeyRes.keySig.fifths == lhKeyRes.keySig.fifths -> rhKeyRes.keySig
                    rhKeyRes.symbolCount > 0 && detectedGlobalKey == null -> rhKeyRes.keySig
                    detectedGlobalKey != null -> detectedGlobalKey!!
                    else -> rhKeyRes.keySig
                }
                if (detectedGlobalKey == null) detectedGlobalKey = sysKey

                // Advance header end strictly past clef + key signature + optional time signature glyph
                val keyEnd = if (keySigHint != null && keySigHint.fifths == 0) {
                    max(rhClefRes.xEnd, lhClefRes?.xEnd ?: rhClefRes.xEnd)
                } else {
                    max(rhKeyRes.xEnd, lhKeyRes?.xEnd ?: rhKeyRes.xEnd)
                }
                val afterKeyX = maxOf(
                    keyEnd,
                    sys.xStart + (d * (if (rhKeyRes.symbolCount > 0 && keySigHint?.fifths != 0) 3.1 else 2.0)).roundToInt()
                )
                val firstBarEnd = spans.firstOrNull()?.second ?: sys.xEnd
                val baseHeaderEndX = if (sys.index == 0) {
                    detectTimeSigEndX(erased, sys.trebleStaff, afterKeyX, min(firstBarEnd - (d * 1.4).roundToInt(), afterKeyX + (d * 2.8).roundToInt()))
                } else {
                    afterKeyX + (d * 0.25).roundToInt()
                }

                for ((bi, span) in spans.withIndex()) {
                    val (bx0, bx1) = span
                    val contentStart = if (bi == 0) min(bx1 - (d * 1.4).roundToInt(), max(bx0 + (d * 0.4).roundToInt(), baseHeaderEndX))
                    else bx0 + (d * 0.35).roundToInt()
                    val contentEnd = bx1 - (d * 0.28).roundToInt()

                    val tracker = MeasureAccidentalTracker(sysKey)
                    val notes = mutableListOf<CanonicalNote>()

                    val rhCands = PitchRecognitionEngine.detectNoteheadsInBar(prep.binary, erased, sys.trebleStaff, contentStart, contentEnd)
                    notes.addAll(
                        RhythmRecognitionEngine.buildStaffMeasureNotes(
                            origBinary = prep.binary, erased = erased, candidates = rhCands,
                            staff = sys.trebleStaff, clef = rhClefRes.clef, hand = CanonicalHand.RIGHT,
                            staffIndex = 1, pageIndex = pageIdx, systemIndex = sys.index,
                            measureIndex = globalMeasureNum - 1, measureNumber = globalMeasureNum,
                            xContentStart = contentStart, xContentEnd = contentEnd,
                            tracker = tracker, timeSig = timeSigHint, scoreId = scoreId
                        )
                    )

                    if (sys.bassStaff != null && lhClefRes != null) {
                        val lhCands = PitchRecognitionEngine.detectNoteheadsInBar(prep.binary, erased, sys.bassStaff, contentStart, contentEnd)
                        notes.addAll(
                            RhythmRecognitionEngine.buildStaffMeasureNotes(
                                origBinary = prep.binary, erased = erased, candidates = lhCands,
                                staff = sys.bassStaff, clef = lhClefRes.clef, hand = CanonicalHand.LEFT,
                                staffIndex = 2, pageIndex = pageIdx, systemIndex = sys.index,
                                measureIndex = globalMeasureNum - 1, measureNumber = globalMeasureNum,
                                xContentStart = contentStart, xContentEnd = contentEnd,
                                tracker = tracker, timeSig = timeSigHint, scoreId = scoreId
                            )
                        )
                    }

                    val openingClefs = if (measures.isEmpty()) {
                        buildMap {
                            put(1, rhClefRes.clef)
                            lhClefRes?.let { put(2, it.clef) }
                        }
                    } else emptyMap()
                    measures.add(
                        CanonicalMeasure(
                            number = globalMeasureNum++,
                            notes = notes.sortedWith(compareBy({ it.startBeat }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })),
                            keySignature = if (measures.isEmpty()) sysKey else null,
                            timeSignature = if (measures.isEmpty()) timeSigHint else null,
                            clefChanges = openingClefs,
                            pageIndex = pageIdx
                        )
                    )
                    pageBars++
                }
            }
            val barsPerSys = systems.map { sys ->
                val bx = barlinesBySystem.firstOrNull { it.first === sys }?.second.orEmpty()
                if (bx.size >= 2) bx.zipWithNext().count { (a, b) -> b - a >= (sys.trebleStaff.spacing * 2.4).toInt() } else 1
            }
            diagnostics.add(
                "Pass 1 Page ${pageIdx + 1}: ${img.width}x${img.height}, skew=${String.format("%.2f", prep.skewDegrees)}°, " +
                    "systems=${systems.size}, bars=$pageBars, barsPerSystem=$barsPerSys, key=${(detectedGlobalKey ?: CanonicalKeySig(0)).fifths}"
            )
        }

        val finalKey = detectedGlobalKey ?: CanonicalKeySig(0, "major")
        val pass1Raw = CanonicalScore(
            id = scoreId,
            title = title.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "OMR Score" },
            composer = "AI/ Two-Pass OMR",
            keySignature = finalKey,
            timeSignature = timeSigHint,
            tempoBpm = 100,
            measures = measures,
            sourceKind = sourceKind,
            sourceEngine = "AI/ Two-Pass Pitch+Rhythm OMR",
            sourceDetail = "${pages.size} page(s), key=${finalKey.fifths}/${finalKey.mode}",
            pageCount = pages.size.coerceAtLeast(1)
        )
        val pass1Score = ScorePostProcessor.normalize(pass1Raw, inferPedalsIfEmpty = false)

        // ===== PASS 3 & 4: Visual Comparison & Error Classification on Pass 1 =====
        val pass1Report = VisualComparisonEngine.compare(pass1Score, pageBins)
        diagnostics.add(
            "Pass 3/4 Initial Comparison: checked=${pass1Report.checkedNotes}, verified=${pass1Report.verifiedNotes}, " +
                "findings=${pass1Report.findings.size}, errors=${pass1Report.countByErrorType}"
        )

        // ===== PASS 2 & 5: Independent High-Res Crop Re-Verification & Targeted Self-Correction =====
        val findingsByNote = pass1Report.findings.filter { it.noteId != null }.groupBy { it.noteId!! }
        var ghostsRemoved = 0
        var pitchSnaps = 0
        var durCorrected = 0

        val correctedMeasures = pass1Score.measures.map { m ->
            val tracker = MeasureAccidentalTracker(finalKey)
            val kept = mutableListOf<CanonicalNote>()
            for (n in m.notes) {
                if (n.isRest || n.pitch == null || n.anchor == null) {
                    kept.add(n)
                    continue
                }
                val noteFindings = findingsByNote[n.id].orEmpty()
                if (noteFindings.isEmpty() && !n.isUncertain) {
                    kept.add(n)
                    continue
                }

                // Crop high-res 2x upsampled patch from ORIGINAL grayscale image
                val a = n.anchor
                val cropRes = verifyNoteWithHighResCrop(pageGrays.getOrNull(a.pageIndex), a)
                if (cropRes == null) {
                    kept.add(n)
                    continue
                }

                // Evidence-backed ghost removal (near-zero ink in 2x high-res original crop!)
                if (cropRes.ellipseFill < 0.21f && noteFindings.any { it.errorType == VisualErrorType.GHOST_NOTE }) {
                    ghostsRemoved++
                    continue
                }

                var updated = n
                // Evidence-backed duration hollow/filled fix
                val claimsHollow = n.noteType == CanonicalNoteType.WHOLE || n.noteType == CanonicalNoteType.HALF
                if (claimsHollow && cropRes.innerFill > 0.56f && cropRes.ellipseFill > 0.54f) {
                    val fixedType = if (a.beamCountObserved >= 2) CanonicalNoteType.SIXTEENTH
                    else if (a.beamCountObserved == 1) CanonicalNoteType.EIGHTH
                    else CanonicalNoteType.QUARTER
                    val dur = fixedType.baseBeats * (if (a.dotCountObserved == 1) 1.5 else if (a.dotCountObserved == 2) 1.75 else 1.0)
                    updated = updated.copy(
                        noteType = fixedType,
                        durationBeats = snapCanonicalBeat(dur),
                        confidenceBreakdown = updated.confidenceBreakdown?.copy(
                            rhythmConfidence = 0.74f,
                            validationStatus = ValidationStatus.CORRECTED_PASS2
                        )
                    )
                    durCorrected++
                } else if (!claimsHollow && cropRes.innerFill < 0.14f && cropRes.ellipseFill in 0.24f..0.52f) {
                    val fixedType = if (a.stemUp != null) CanonicalNoteType.HALF else CanonicalNoteType.WHOLE
                    val dur = fixedType.baseBeats * (if (a.dotCountObserved == 1) 1.5 else 1.0)
                    updated = updated.copy(
                        noteType = fixedType,
                        durationBeats = snapCanonicalBeat(dur),
                        confidenceBreakdown = updated.confidenceBreakdown?.copy(
                            rhythmConfidence = 0.74f,
                            validationStatus = ValidationStatus.CORRECTED_PASS2
                        )
                    )
                    durCorrected++
                }

                // Evidence-backed sub-pixel pitch snap fix
                val refinedStep = ((a.staffBottomY - cropRes.refinedYCenter) / (a.staffSpacing * 0.5)).roundToInt()
                if (refinedStep != a.rawStaffStep && abs(refinedStep - a.rawStaffStep) == 1) {
                    val snappedPitch = PitchRecognitionEngine.resolvePitchWithScope(
                        stepFromBottomLine = refinedStep,
                        clef = a.clefUsed,
                        tracker = tracker,
                        staff = n.staff,
                        explicitAccidental = if (n.accidental != CanonicalAccidental.NONE) n.accidental else null
                    )
                    updated = updated.copy(
                        pitch = snappedPitch,
                        anchor = a.copy(yCenter = cropRes.refinedYCenter, rawStaffStep = refinedStep),
                        confidenceBreakdown = updated.confidenceBreakdown?.copy(
                            pitchConfidence = 0.76f,
                            validationStatus = ValidationStatus.CORRECTED_PASS2
                        )
                    )
                    pitchSnaps++
                }
                kept.add(updated)
            }
            m.copy(notes = kept)
        }

        val totalFixes = ghostsRemoved + pitchSnaps + durCorrected
        val correctedScore = ScorePostProcessor.normalize(
            pass1Score.copy(measures = correctedMeasures),
            inferPedalsIfEmpty = false
        )

        // ===== PASS 6: Final Visual & Structural Validation =====
        val pass6Report = VisualComparisonEngine.compare(correctedScore, pageBins)
        val xmlVal = ScoreValidator.validate(correctedScore, checkXmlRoundtrip = true)
        diagnostics.add(
            "Pass 2/5 Self-Correction: ghostsRemoved=$ghostsRemoved, pitchSnaps=$pitchSnaps, durFixed=$durCorrected | " +
                "Pass 6 Final: checked=${pass6Report.checkedNotes}, verified=${pass6Report.verifiedNotes}, " +
                "avgVis=${pct(pass6Report.avgVisualConfidence)}, avgPitch=${pct(pass6Report.avgPitchConfidence)}, " +
                "avgRhythm=${pct(pass6Report.avgRhythmConfidence)}, timing=${xmlVal.validTimingMeasures}/${xmlVal.totalMeasures}, " +
                "xmlRoundtrip=${xmlVal.xmlRoundtripValid}"
        )

        return TwoPassOmrResult(
            score = correctedScore.copy(warnings = diagnostics),
            systemsByPage = systemsByPage,
            barlinesBySystem = barlinesBySystem,
            pageBinaries = pageBins,
            pass1Report = pass1Report,
            pass6Report = pass6Report,
            correctionsApplied = totalFixes,
            ghostsRemoved = ghostsRemoved,
            pitchSnapsCorrected = pitchSnaps,
            durationsCorrected = durCorrected,
            diagnostics = diagnostics
        )
    }

    private data class HighResCropCheck(
        val ellipseFill: Float,
        val innerFill: Float,
        val refinedYCenter: Double
    )

    /**
     * Pass 2 high-resolution 2x bilinear crop re-binarization centered on one note anchor.
     */
    private fun verifyNoteWithHighResCrop(gray: GrayImage?, a: SourceNoteAnchor): HighResCropCheck? {
        if (gray == null) return null
        val pad = max(8, (a.staffSpacing * 1.4).roundToInt())
        val x0 = (a.xCenter - pad).roundToInt().coerceAtLeast(0)
        val y0 = (a.yCenter - pad).roundToInt().coerceAtLeast(0)
        val x1 = (a.xCenter + pad).roundToInt().coerceAtMost(gray.width - 1)
        val y1 = (a.yCenter + pad).roundToInt().coerceAtMost(gray.height - 1)
        val cw = x1 - x0 + 1
        val ch = y1 - y0 + 1
        if (cw < 8 || ch < 8) return null

        // 2x bilinear upsampling into local high-res buffer
        val hw = cw * 2
        val hh = ch * 2
        val hiLuma = ByteArray(hw * hh)
        var sum = 0L
        for (hy in 0 until hh) {
            val sy = y0 + hy * 0.5
            val iy = floor(sy).toInt().coerceIn(0, gray.height - 2)
            val fy = sy - iy
            for (hx in 0 until hw) {
                val sx = x0 + hx * 0.5
                val ix = floor(sx).toInt().coerceIn(0, gray.width - 2)
                val fx = sx - ix
                val v = ((gray.getPixel(ix, iy) * (1 - fx) + gray.getPixel(ix + 1, iy) * fx) * (1 - fy) +
                    (gray.getPixel(ix, iy + 1) * (1 - fx) + gray.getPixel(ix + 1, iy + 1) * fx) * fy)
                    .roundToInt().coerceIn(0, 255)
                hiLuma[hy * hw + hx] = v.toByte()
                sum += v
            }
        }
        val mean = sum.toDouble() / (hw * hh)
        val thresh = min(mean * 0.84, 195.0)
        val hiInk = BooleanArray(hw * hh) { (hiLuma[it].toInt() and 0xFF) < thresh }
        val hiBin = BinaryImage(hw, hh, hiInk)

        val lcx = (a.xCenter - x0) * 2.0
        val lcy = (a.yCenter - y0) * 2.0
        val rx = a.staffSpacing * 1.04 // scaled 2x
        val ry = a.staffSpacing * 0.84
        val eFill = PitchRecognitionEngine.ellipseFill(hiBin, lcx, lcy, rx, ry)
        val iFill = PitchRecognitionEngine.ellipseFill(hiBin, lcx, lcy, rx * 0.42, ry * 0.42)

        // Sub-pixel vertical centroid in high-res notehead window
        var ys = 0.0; var cnt = 0
        for (hy in floor(lcy - ry).toInt().coerceAtLeast(0)..ceil(lcy + ry).toInt().coerceAtMost(hh - 1)) {
            for (hx in floor(lcx - rx).toInt().coerceAtLeast(0)..ceil(lcx + rx).toInt().coerceAtMost(hw - 1)) {
                if (hiBin.isInk(hx, hy)) { ys += hy; cnt++ }
            }
        }
        val refinedY = if (cnt >= 10) y0 + (ys / cnt) * 0.5 else a.yCenter
        return HighResCropCheck(eFill, iFill, refinedY)
    }

    /**
     * Strict barline detector rejecting stray double-barlines / thick system borders / brace stems.
     */
    private fun detectCleanBarlines(binary: BinaryImage, system: DetectedSystem): List<Int> {
        val y0 = system.topY
        val y1 = system.bottomY
        val totalH = (y1 - y0).coerceAtLeast(1)
        val bass = system.bassStaff
        val gapY0 = system.trebleStaff.bottomY + 3
        val gapY1 = (bass?.topY ?: system.trebleStaff.bottomY) - 3
        val hasRealGap = bass != null && gapY1 - gapY0 >= 8
        val xs = ArrayList<Int>()
        for (x in system.xStart..system.xEnd) {
            var inkH = 0
            for (y in y0..y1) {
                if (binary.isInk(x, y)) inkH++
            }
            if (inkH >= totalH * 0.86) {
                // Reject accidentally aligned RH+LH note stems: real grand-staff barlines are solid across the gap!
                if (hasRealGap) {
                    var gapInk = 0
                    val gapTot = gapY1 - gapY0 + 1
                    for (gy in gapY0..gapY1) if (binary.isInk(x, gy)) gapInk++
                    if (gapInk < gapTot * 0.90) continue
                }
                xs.add(x)
            }
        }
        // Merge thin/thick double barlines within 0.85 * spacing into one logical measure boundary!
        val clusterGap = max(6, (system.trebleStaff.spacing * 0.85).roundToInt())
        val merged = ArrayList<Int>()
        for (x in xs) {
            if (merged.isEmpty() || x - merged.last() > clusterGap) merged.add(x)
        }
        return merged
    }

    /**
     * Advances past a time signature numeral stack (two stacked glyphs filling BOTH upper and lower halves
     * of the staff directly after the key signature). Returns `afterKeyX + 0.25d` if no time signature exists.
     */
    private fun detectTimeSigEndX(erased: BinaryImage, staff: DetectedStaff, afterKeyX: Int, maxScanX: Int): Int {
        val d = staff.spacing
        val midY = (staff.topY + staff.bottomY) / 2
        if (maxScanX <= afterKeyX + (d * 0.4).roundToInt()) return afterKeyX + (d * 0.25).roundToInt()
        var tsStart = -1
        var tsEnd = -1
        var gap = 0
        for (x in afterKeyX..maxScanX) {
            val upFill = erased.inkFillRatio(x, staff.topY + 1, x, midY - 1)
            val loFill = erased.inkFillRatio(x, midY + 1, x, staff.bottomY - 1)
            val hasBothHalves = upFill >= 0.28f && loFill >= 0.28f
            if (hasBothHalves) {
                if (tsStart < 0) tsStart = x
                tsEnd = x
                gap = 0
            } else if (tsStart >= 0) {
                gap++
                if (gap > max(4, (d * 0.35).roundToInt())) break
            }
        }
        val tsWidth = if (tsStart >= 0) tsEnd - tsStart + 1 else 0
        // Valid stacked time signature is compact (0.6d .. 2.0d wide) and starts near the header
        return if (tsWidth in max(6, (d * 0.55).roundToInt())..(d * 2.1).roundToInt() && tsStart - afterKeyX <= (d * 1.4).roundToInt()) {
            tsEnd + (d * 0.25).roundToInt()
        } else {
            afterKeyX + (d * 0.25).roundToInt()
        }
    }

    private fun pct(v: Float): String = String.format("%.1f%%", v * 100f)
}
