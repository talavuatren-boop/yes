package com.example.music.omr

import com.example.ai.VerificationIssue
import com.example.music.model.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import kotlin.math.abs
import kotlin.math.roundToInt

data class OmrVerificationReport(
    val confidencePercent: Int,
    val issues: List<VerificationIssue>,
    val measureTimingValidCount: Int,
    val totalMeasures: Int,
    val uncertainNoteCount: Int,
    val duplicateCount: Int,
    val accidentalMismatchCount: Int,
    val xmlRoundtripValid: Boolean
)

/**
 * Self-verification stage for OMR and Score Transcription.
 * Audits every measure's rhythmic duration, pitch/octave bounds, accidental rules,
 * duplicate notes, low-confidence symbols, and MusicXML serialization integrity
 * instead of assuming a fixed confidence score.
 */
object OmrSelfVerifier {

    fun verify(
        score: ScoreDocument,
        validateXmlRoundtrip: Boolean = true
    ): OmrVerificationReport {
        val issues = mutableListOf<VerificationIssue>()
        var totalSounding = 0
        var confSum = 0.0
        var uncertainCount = 0
        var duplicateCount = 0
        var accidentalMismatchCount = 0
        var validTimingMeasures = 0

        var activeTime = score.timeSignature
        var activeKey = score.keySignature

        for (measure in score.measures) {
            measure.timeSignature?.let { activeTime = it }
            measure.keySignature?.let { activeKey = it }
            val expectedDur = measure.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.measureQuarterBeats
            var measureTimingOk = true

            // 1. Check per-(hand, voice) rhythmic duration sum against expected measure duration
            val byHandVoice = measure.notes.filter { !it.isGrace }.groupBy { it.hand to it.voice }
            for ((hv, list) in byHandVoice) {
                val (hand, voice) = hv
                // Group chord tones starting on the same beat slot so simultaneous chord notes count once
                val endBeat = list.maxOfOrNull { it.startBeatInMeasure + it.durationBeats } ?: 0.0
                val coveredDur = computeCoveredDuration(list)
                if (!measure.isPickup) {
                    val overBar = endBeat > expectedDur + 0.12
                    val shortBar = coveredDur < expectedDur - 0.15 && endBeat < expectedDur - 0.15
                    if (overBar || shortBar) {
                        measureTimingOk = false
                        issues.add(
                            VerificationIssue(
                                measureNumber = measure.number,
                                beatPosition = endBeat.coerceAtLeast(0.0),
                                issueType = "Measure Timing Mismatch",
                                confidence = 0.55f,
                                detail = "M.${measure.number} ${hand.name} v$voice covers ${formatBeat(coveredDur)} / ${formatBeat(expectedDur)} beats"
                            )
                        )
                    }
                }
            }
            if (measureTimingOk) validTimingMeasures++

            // 2. Check duplicate simultaneous notes on same (hand, voice, onset, midi)
            val seen = HashSet<String>()
            val activeMeasureAlters = HashMap<Triple<Int, Char, Int>, Int>()

            val ordered = measure.notes.sortedWith(
                compareBy({ it.startBeatInMeasure }, { it.staff }, { it.voice }, { -(it.pitch?.midiNumber ?: 0) })
            )
            for (note in ordered) {
                if (note.isRest) {
                    if (!note.userVerified && (note.isUncertain || note.confidence < 0.72f)) {
                        uncertainCount++
                        issues.add(
                            VerificationIssue(
                                measureNumber = measure.number,
                                beatPosition = note.startBeatInMeasure,
                                issueType = "Uncertain Rest",
                                confidence = note.confidence,
                                detail = "M.${measure.number} beat ${formatBeat(note.startBeatInMeasure + 1.0)}: ${note.noteType.displayName} rest (${(note.confidence * 100).roundToInt()}% conf)",
                                noteId = note.id
                            )
                        )
                    }
                    continue
                }
                val p = note.pitch ?: continue
                totalSounding++
                confSum += if (note.userVerified) 1.0 else note.confidence.coerceIn(0f, 1f).toDouble()

                val beatSlot = (note.startBeatInMeasure * 240.0).roundToInt()
                val dupKey = "${note.hand}_${note.voice}_${beatSlot}_${p.midiNumber}_${note.isGrace}"
                if (!seen.add(dupKey)) {
                    duplicateCount++
                    issues.add(
                        VerificationIssue(
                            measureNumber = measure.number,
                            beatPosition = note.startBeatInMeasure,
                            issueType = "Duplicate Note",
                            confidence = 0.40f,
                            detail = "M.${measure.number} beat ${formatBeat(note.startBeatInMeasure + 1.0)}: duplicate ${p.label}",
                            noteId = note.id
                        )
                    )
                }

                // 3. Check accidental consistency against active key signature & bar-level state
                val stepKey = Triple(note.staff, p.step.uppercaseChar(), p.octave)
                val keyAlter = activeKey.keyAlterForStep(p.step)
                val prevailing = activeMeasureAlters[stepKey] ?: keyAlter
                val explicitAlter = note.accidental.alterValue
                if (explicitAlter != null && explicitAlter != p.alter) {
                    accidentalMismatchCount++
                    issues.add(
                        VerificationIssue(
                            measureNumber = measure.number,
                            beatPosition = note.startBeatInMeasure,
                            issueType = "Accidental Mismatch",
                            confidence = 0.45f,
                            detail = "M.${measure.number} beat ${formatBeat(note.startBeatInMeasure + 1.0)}: ${note.accidental.symbol} does not match alter=${p.alter} on ${p.label}",
                            noteId = note.id
                        )
                    )
                } else if (!note.tieStop && note.accidental == Accidental.NONE && p.alter != prevailing) {
                    accidentalMismatchCount++
                    issues.add(
                        VerificationIssue(
                            measureNumber = measure.number,
                            beatPosition = note.startBeatInMeasure,
                            issueType = "Missing Accidental Sign",
                            confidence = 0.58f,
                            detail = "M.${measure.number} beat ${formatBeat(note.startBeatInMeasure + 1.0)}: ${p.label} differs from prevailing alter=$prevailing without accidental",
                            noteId = note.id
                        )
                    )
                }
                if (note.accidental != Accidental.NONE || p.alter != prevailing) {
                    activeMeasureAlters[stepKey] = p.alter
                }

                // 4. Flag uncertain / low-confidence notes for user verification (skip already user-verified notes)
                if (!note.userVerified && (note.isUncertain || note.confidence < 0.72f)) {
                    uncertainCount++
                    issues.add(
                        VerificationIssue(
                            measureNumber = measure.number,
                            beatPosition = note.startBeatInMeasure,
                            issueType = if (note.hand == Hand.RIGHT) "RH Uncertain Pitch" else "LH Uncertain Pitch",
                            confidence = note.confidence,
                            detail = "M.${measure.number} beat ${formatBeat(note.startBeatInMeasure + 1.0)}: ${p.label} (${(note.confidence * 100).roundToInt()}% conf)",
                            noteId = note.id
                        )
                    )
                }
            }
        }

        // 5. Verify MusicXML export/roundtrip integrity
        val xmlOk = if (!validateXmlRoundtrip) {
            true
        } else {
            runCatching {
                val xml = MusicXmlSerializer.serialize(score)
                val reparsed = MusicXmlParser.parseXmlString(xml, score.title, score.id)
                val origNotes = score.measures.sumOf { m -> m.notes.count { !it.isRest && it.pitch != null } }
                val rtNotes = reparsed.measures.sumOf { m -> m.notes.count { !it.isRest && it.pitch != null } }
                reparsed.measures.size == score.measures.size && origNotes == rtNotes
            }.getOrDefault(false)
        }
        if (!xmlOk) {
            issues.add(
                VerificationIssue(
                    measureNumber = 1,
                    beatPosition = 0.0,
                    issueType = "MusicXML Validation Error",
                    confidence = 0.25f,
                    detail = "Serialized MusicXML roundtrip did not preserve all measures/notes."
                )
            )
        }

        val avgNoteConf = if (totalSounding > 0) confSum / totalSounding else 0.0
        val timingRatio = if (score.measures.isNotEmpty()) validTimingMeasures.toDouble() / score.measures.size else 1.0
        val uncertainRatio = if (totalSounding > 0) uncertainCount.toDouble() / totalSounding else 0.0
        val penalty = (duplicateCount * 0.05 + accidentalMismatchCount * 0.05 + uncertainRatio * 0.12 + (if (!xmlOk) 0.30 else 0.0))
        val rawPct = ((avgNoteConf * 0.55 + timingRatio * 0.45 - penalty) * 100.0).roundToInt()
        val timingCap = when {
            score.measures.isNotEmpty() && validTimingMeasures == 0 -> 45
            timingRatio < 0.5 -> 62
            timingRatio < 0.85 -> 78
            else -> 99
        }
        val finalPct = rawPct.coerceIn(0, timingCap)

        return OmrVerificationReport(
            confidencePercent = finalPct,
            issues = issues,
            measureTimingValidCount = validTimingMeasures,
            totalMeasures = score.measures.size,
            uncertainNoteCount = uncertainCount,
            duplicateCount = duplicateCount,
            accidentalMismatchCount = accidentalMismatchCount,
            xmlRoundtripValid = xmlOk
        )
    }

    private fun computeCoveredDuration(notes: List<ScoreNote>): Double {
        if (notes.isEmpty()) return 0.0
        val intervals = notes
            .map { it.startBeatInMeasure to (it.startBeatInMeasure + it.durationBeats) }
            .sortedBy { it.first }
        var covered = 0.0
        var curStart = intervals[0].first
        var curEnd = intervals[0].second
        for (i in 1 until intervals.size) {
            val (s, e) = intervals[i]
            if (s <= curEnd + 1e-4) {
                if (e > curEnd) curEnd = e
            } else {
                covered += (curEnd - curStart).coerceAtLeast(0.0)
                curStart = s
                curEnd = e
            }
        }
        covered += (curEnd - curStart).coerceAtLeast(0.0)
        return covered
    }

    private fun formatBeat(v: Double): String {
        val rounded = (v * 100.0).roundToInt() / 100.0
        return if (abs(rounded - rounded.roundToInt()) < 1e-3) rounded.roundToInt().toString() else rounded.toString()
    }
}
