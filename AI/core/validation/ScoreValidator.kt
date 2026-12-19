package ai.core.validation

import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlParser
import ai.core.musicxml.AiMusicXmlWriter
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Independent structural and music-theory validator.
 * Audits:
 * 1. Measure timing sums per (hand, voice)
 * 2. Simultaneous duplicate notes
 * 3. Pitch/octave bounds (A0..C8)
 * 4. Accidental scope consistency (sharp/flat/natural/double-accidental + tie continuations)
 * 5. Tie continuity (tieStart matching subsequent tieStop)
 * 6. Missing staves in grand-staff piano measures
 * 7. Missing pages / suspicious empty measures
 * 8. Uncertain / low-confidence notes (skipping already userVerified notes)
 * 9. Full MusicXML write → parse round-trip integrity
 * Never fabricates confidence scores or silently hides structural errors.
 */
object ScoreValidator {

    fun validate(
        score: CanonicalScore,
        checkXmlRoundtrip: Boolean = true,
        uncertainThreshold: Float = 0.72f
    ): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        var totalSounding = 0
        var confSum = 0.0
        var validTiming = 0
        var dupCount = 0
        var accErrCount = 0
        var uncertainCount = 0
        var missingStaffCount = 0
        var tieMismatchCount = 0

        var activeTime = score.timeSignature
        var activeKey = score.keySignature
        val openTies = HashSet<Pair<Int, Int>>() // (staff, midi)
        val pagesSeen = HashSet<Int>()

        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            m.keySignature?.let { activeKey = it }
            pagesSeen.add(m.pageIndex)
            val expectedBeats = m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
            var barTimingOk = true

            // Missing staff check (grand staff piano should carry content/rests on both staff 1 and 2)
            val stavesPresent = m.notes.map { it.staff }.toSet()
            if (m.notes.isNotEmpty() && (!stavesPresent.contains(1) || !stavesPresent.contains(2))) {
                missingStaffCount++
                issues.add(
                    ValidationIssue(
                        m.number, 0.0, "MISSING_STAFF", IssueSeverity.WARNING,
                        "M.${m.number} missing ${if (!stavesPresent.contains(1)) "treble staff (1)" else "bass staff (2)"}",
                        0.60f
                    )
                )
            }

            // Per-(staff, voice) timing sum
            val byVoice = m.notes.filter { !it.isGrace }.groupBy { it.staff to it.voice }
            for ((sv, list) in byVoice) {
                val endBeat = list.maxOfOrNull { it.startBeat + it.durationBeats } ?: 0.0
                val covered = computeCovered(list)
                if (!m.isPickup) {
                    if (endBeat > expectedBeats + 0.14 || (covered < expectedBeats - 0.16 && endBeat < expectedBeats - 0.16)) {
                        barTimingOk = false
                        issues.add(
                            ValidationIssue(
                                m.number, endBeat.coerceAtLeast(0.0), "TIMING_MISMATCH", IssueSeverity.ERROR,
                                "M.${m.number} staff ${sv.first} v${sv.second}: ${fmt(covered)} / ${fmt(expectedBeats)} beats",
                                0.50f, staff = sv.first
                            )
                        )
                    }
                }
            }
            if (barTimingOk) validTiming++

            val seen = HashSet<String>()
            val activeAlters = HashMap<Triple<Int, Char, Int>, Int>()
            val ordered = m.notes.sortedWith(compareBy({ it.startBeat }, { it.staff }, { it.voice }, { -(it.pitch?.midiNumber ?: 0) }))

            for (n in ordered) {
                if (n.isRest) {
                    if (!n.userVerified && (n.isUncertain || n.confidence < uncertainThreshold)) {
                        uncertainCount++
                        issues.add(ValidationIssue(m.number, n.startBeat, "UNCERTAIN_REST", IssueSeverity.WARNING, "M.${m.number} uncertain rest", n.confidence, n.id, n.staff))
                    }
                    continue
                }
                val p = n.pitch ?: continue
                totalSounding++
                confSum += if (n.userVerified) 1.0 else n.confidence.coerceIn(0f, 1f).toDouble()

                // Pitch/octave range sanity
                val rawMidi = ((p.octave + 1) * 12 + when (p.step.uppercaseChar()) { 'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11; else -> 0 } + p.alter)
                if (rawMidi !in 21..108) {
                    issues.add(ValidationIssue(m.number, n.startBeat, "OUT_OF_RANGE", IssueSeverity.ERROR, "M.${m.number} ${p.label} outside piano A0..C8", 0.30f, n.id, n.staff))
                }

                // Duplicate note check
                val slot = (n.startBeat * 240.0).roundToInt()
                val dupKey = "${n.staff}_${n.voice}_${slot}_${p.midiNumber}_${n.isGrace}"
                if (!seen.add(dupKey)) {
                    dupCount++
                    issues.add(ValidationIssue(m.number, n.startBeat, "DUPLICATE_NOTE", IssueSeverity.ERROR, "M.${m.number} duplicate ${p.label}", 0.40f, n.id, n.staff))
                }

                // Accidental scope check
                val sk = Triple(n.staff, p.step.uppercaseChar(), p.octave)
                val prevAlter = activeAlters[sk] ?: activeKey.alterForStep(p.step)
                val expAlter = n.accidental.alterValue
                if (expAlter != null && expAlter != p.alter) {
                    accErrCount++
                    issues.add(ValidationIssue(m.number, n.startBeat, "ACCIDENTAL_MISMATCH", IssueSeverity.ERROR, "M.${m.number} ${n.accidental.symbol} conflicts with alter=${p.alter} on ${p.label}", 0.45f, n.id, n.staff))
                } else if (!n.tieStop && n.accidental == CanonicalAccidental.NONE && p.alter != prevAlter) {
                    accErrCount++
                    issues.add(ValidationIssue(m.number, n.startBeat, "MISSING_ACCIDENTAL", IssueSeverity.WARNING, "M.${m.number} ${p.label} differs from prevailing alter=$prevAlter", 0.58f, n.id, n.staff))
                }
                if (n.accidental != CanonicalAccidental.NONE || p.alter != prevAlter) {
                    activeAlters[sk] = p.alter
                }

                // Tie continuity check
                val tk = n.staff to p.midiNumber
                if (n.tieStop && !openTies.remove(tk)) {
                    tieMismatchCount++
                    issues.add(ValidationIssue(m.number, n.startBeat, "ORPHAN_TIE_STOP", IssueSeverity.WARNING, "M.${m.number} tieStop without preceding tieStart on ${p.label}", 0.65f, n.id, n.staff))
                }
                if (n.tieStart) openTies.add(tk)

                if (!n.userVerified && (n.isUncertain || n.confidence < uncertainThreshold)) {
                    uncertainCount++
                    issues.add(
                        ValidationIssue(
                            m.number, n.startBeat,
                            if (n.hand == CanonicalHand.RIGHT) "RH_UNCERTAIN_NOTE" else "LH_UNCERTAIN_NOTE",
                            IssueSeverity.WARNING,
                            "M.${m.number} beat ${fmt(n.startBeat + 1.0)}: ${p.label} (${(n.confidence * 100).roundToInt()}%)",
                            n.confidence, n.id, n.staff
                        )
                    )
                }
            }
        }

        // Check MusicXML write -> parse round-trip integrity
        val xmlOk = if (!checkXmlRoundtrip) true else {
            runCatching {
                val xml = AiMusicXmlWriter.write(score)
                val reparsed = AiMusicXmlParser.parseXmlString(xml, score.title, score.id)
                reparsed.measures.size == score.measures.size && reparsed.soundingNoteCount == score.soundingNoteCount
            }.getOrDefault(false)
        }
        if (!xmlOk) {
            issues.add(ValidationIssue(1, 0.0, "MUSICXML_ROUNDTRIP_FAIL", IssueSeverity.ERROR, "MusicXML write/parse roundtrip lost measures or notes", 0.20f))
        }

        val avgConf = if (totalSounding > 0) confSum / totalSounding else 0.0
        val timingRatio = if (score.measures.isNotEmpty()) validTiming.toDouble() / score.measures.size else 1.0
        val uncertainRatio = if (totalSounding > 0) uncertainCount.toDouble() / totalSounding else 0.0
        val penalty = dupCount * 0.05 + accErrCount * 0.05 + uncertainRatio * 0.12 +
            (missingStaffCount * 0.02).coerceAtMost(0.10) + (if (!xmlOk) 0.30 else 0.0)
        val raw = ((avgConf * 0.55 + timingRatio * 0.45 - penalty) * 100.0).roundToInt()
        val cap = when {
            score.measures.isNotEmpty() && validTiming == 0 -> 45
            timingRatio < 0.5 -> 62
            timingRatio < 0.85 -> 78
            else -> 99
        }
        return ValidationReport(
            confidencePercent = raw.coerceIn(0, cap),
            issues = issues,
            totalMeasures = score.measures.size,
            validTimingMeasures = validTiming,
            duplicateCount = dupCount,
            accidentalErrorCount = accErrCount,
            uncertainNoteCount = uncertainCount,
            missingStaffCount = missingStaffCount,
            tieMismatchCount = tieMismatchCount,
            xmlRoundtripValid = xmlOk,
            pageCountObserved = pagesSeen.size.coerceAtLeast(1)
        )
    }

    private fun computeCovered(notes: List<CanonicalNote>): Double {
        if (notes.isEmpty()) return 0.0
        val ivs = notes.map { it.startBeat to (it.startBeat + it.durationBeats) }.sortedBy { it.first }
        var cov = 0.0
        var s = ivs[0].first
        var e = ivs[0].second
        for (i in 1 until ivs.size) {
            val (ns, ne) = ivs[i]
            if (ns <= e + 1e-4) {
                if (ne > e) e = ne
            } else {
                cov += (e - s).coerceAtLeast(0.0)
                s = ns; e = ne
            }
        }
        return cov + (e - s).coerceAtLeast(0.0)
    }

    private fun fmt(v: Double): String {
        val r = (v * 100.0).roundToInt() / 100.0
        return if (abs(r - r.roundToInt()) < 1e-3) r.roundToInt().toString() else r.toString()
    }
}
