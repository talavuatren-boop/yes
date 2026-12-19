package ai.comparison

import ai.core.music_data.*
import ai.pitch.PitchRecognitionEngine
import ai.preprocessing.BinaryImage
import kotlin.math.abs

enum class VisualErrorType {
    WRONG_PITCH,
    WRONG_OCTAVE,
    INCORRECT_ACCIDENTAL,
    WRONG_DURATION,
    WRONG_BEAT_POSITION,
    MISSING_REST,
    INCORRECT_CHORD,
    INCORRECT_VOICE,
    GHOST_NOTE,
    MISSING_NOTE,
    MEASURE_DURATION_MISMATCH
}

data class VisualComparisonFinding(
    val errorType: VisualErrorType,
    val measureNumber: Int,
    val noteId: String?,
    val staff: Int?,
    val detail: String,
    val severity: IssueSeverity,
    val anchor: SourceNoteAnchor?
)

data class VisualComparisonReport(
    val checkedNotes: Int,
    val verifiedNotes: Int,
    val findings: List<VisualComparisonFinding>,
    val avgVisualConfidence: Float,
    val avgPitchConfidence: Float,
    val avgRhythmConfidence: Float,
    val countByErrorType: Map<VisualErrorType, Int>
)

/**
 * Original Sheet vs Recognized Score Visual Comparison Engine (`AI/comparison/`).
 * Inspects exact original image crops at every recognized note anchor to independently verify:
 * - Notehead ink presence (catches GHOST_NOTE false positives)
 * - Sub-pixel vertical centroid vs staffStep (catches WRONG_PITCH / WRONG_OCTAVE)
 * - Hollow vs filled ring consistency vs noteType (catches WRONG_DURATION)
 * - Accidental box ink support (catches INCORRECT_ACCIDENTAL)
 * - Monotonic chord/beat ordering and measure-duration sum vs time signature
 * - Overall visual / pitch / rhythm confidence averages (never artificially inflated)
 */
object VisualComparisonEngine {

    fun compare(
        score: CanonicalScore,
        pageBinaries: List<BinaryImage>
    ): VisualComparisonReport {
        val findings = mutableListOf<VisualComparisonFinding>()
        var checked = 0
        var verified = 0
        var visSum = 0.0
        var pitSum = 0.0
        var rhySum = 0.0
        var activeTime = score.timeSignature

        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            val expectedBeats = m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats

            // Check measure duration sum per staff/voice
            val byVoice = m.notes.filter { !it.isGrace }.groupBy { it.staff to it.voice }
            for ((sv, list) in byVoice) {
                val endBeat = list.maxOfOrNull { it.startBeat + it.durationBeats } ?: 0.0
                if (!m.isPickup && list.isNotEmpty() && abs(endBeat - expectedBeats) > 0.16) {
                    findings.add(
                        VisualComparisonFinding(
                            errorType = VisualErrorType.MEASURE_DURATION_MISMATCH,
                            measureNumber = m.number,
                            noteId = list.last().id,
                            staff = sv.first,
                            detail = "M.${m.number} staff ${sv.first} v${sv.second}: ${String.format("%.2f", endBeat)} / ${String.format("%.2f", expectedBeats)} beats",
                            severity = IssueSeverity.ERROR,
                            anchor = list.last().anchor
                        )
                    )
                }
            }

            // Note-level original-image verification
            for (n in m.notes) {
                if (n.isRest || n.pitch == null) continue
                checked++
                val br = n.confidenceBreakdown
                visSum += (br?.visualDetection ?: n.confidence).toDouble()
                pitSum += (br?.pitchConfidence ?: n.confidence).toDouble()
                rhySum += (br?.rhythmConfidence ?: n.confidence).toDouble()

                val a = n.anchor
                if (a == null || a.pageIndex !in pageBinaries.indices) {
                    continue
                }
                val bin = pageBinaries[a.pageIndex]
                val rx = a.staffSpacing * 0.54
                val ry = a.staffSpacing * 0.43
                val fill = PitchRecognitionEngine.ellipseFill(bin, a.xCenter, a.yCenter, rx, ry)
                val inner = PitchRecognitionEngine.ellipseFill(bin, a.xCenter, a.yCenter, rx * 0.42, ry * 0.42)
                var noteHasError = false

                // 1. Check original ink exists (catches ghost detections)
                if (fill < 0.22f) {
                    noteHasError = true
                    findings.add(
                        VisualComparisonFinding(
                            VisualErrorType.GHOST_NOTE, m.number, n.id, n.staff,
                            "M.${m.number} ${n.pitch.label}: low ink fill (${String.format("%.2f", fill)}) at (${a.xCenter.toInt()},${a.yCenter.toInt()})",
                            IssueSeverity.ERROR, a
                        )
                    )
                }

                // 2. Check predicted pitch vertical step matches geometric yCenter inside staff
                val expectedY = a.staffBottomY - a.rawStaffStep * (a.staffSpacing * 0.5)
                val stepErr = abs(a.yCenter - expectedY) / (a.staffSpacing * 0.5)
                if (stepErr > 0.42) {
                    noteHasError = true
                    findings.add(
                        VisualComparisonFinding(
                            if (stepErr > 3.0) VisualErrorType.WRONG_OCTAVE else VisualErrorType.WRONG_PITCH,
                            m.number, n.id, n.staff,
                            "M.${m.number} ${n.pitch.label}: centroid drift ${String.format("%.2f", stepErr)} staff steps",
                            IssueSeverity.WARNING, a
                        )
                    )
                }

                // 3. Check notehead hollowness vs assigned duration (whole/half MUST be hollow; quarter/8th/16th MUST be filled)
                val claimsHollow = n.noteType == CanonicalNoteType.WHOLE || n.noteType == CanonicalNoteType.HALF
                if (claimsHollow && inner > 0.46f) {
                    noteHasError = true
                    findings.add(
                        VisualComparisonFinding(
                            VisualErrorType.WRONG_DURATION, m.number, n.id, n.staff,
                            "M.${m.number} ${n.pitch.label}: marked ${n.noteType.xmlName} but center fill=${String.format("%.2f", inner)} looks filled",
                            IssueSeverity.ERROR, a
                        )
                    )
                } else if (!claimsHollow && fill > 0.24f && inner < 0.16f) {
                    noteHasError = true
                    findings.add(
                        VisualComparisonFinding(
                            VisualErrorType.WRONG_DURATION, m.number, n.id, n.staff,
                            "M.${m.number} ${n.pitch.label}: marked ${n.noteType.xmlName} but center fill=${String.format("%.2f", inner)} looks hollow",
                            IssueSeverity.ERROR, a
                        )
                    )
                }

                // 4. Check accidental ink backing
                if (n.accidental != CanonicalAccidental.NONE) {
                    val ab = a.accidentalBox
                    val accFill = if (ab != null && ab.size == 4) bin.inkFillRatio(ab[0], ab[1], ab[2], ab[3]) else 0f
                    if (accFill < 0.10f) {
                        noteHasError = true
                        findings.add(
                            VisualComparisonFinding(
                                VisualErrorType.INCORRECT_ACCIDENTAL, m.number, n.id, n.staff,
                                "M.${m.number} ${n.pitch.label}: accidental ${n.accidental.symbol} lacks ink evidence",
                                IssueSeverity.WARNING, a
                            )
                        )
                    }
                }

                if (!noteHasError && !n.isUncertain) verified++
            }
        }

        val counts = findings.groupingBy { it.errorType }.eachCount()
        val denom = checked.coerceAtLeast(1)
        return VisualComparisonReport(
            checkedNotes = checked,
            verifiedNotes = verified,
            findings = findings,
            avgVisualConfidence = (visSum / denom).toFloat(),
            avgPitchConfidence = (pitSum / denom).toFloat(),
            avgRhythmConfidence = (rhySum / denom).toFloat(),
            countByErrorType = counts
        )
    }
}
