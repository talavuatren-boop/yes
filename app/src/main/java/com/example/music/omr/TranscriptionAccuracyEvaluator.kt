package com.example.music.omr

import com.example.music.model.Hand
import com.example.music.model.ScoreDocument
import com.example.music.model.ScoreNote
import kotlin.math.abs
import kotlin.math.roundToInt

data class TranscriptionAccuracyMetrics(
    val formatLabel: String,
    val scoreTitle: String,
    val expectedNoteCount: Int,
    val candidateNoteCount: Int,
    val matchedNoteCount: Int,
    val pitchCorrectCount: Int,
    val octaveCorrectCount: Int,
    val rhythmCorrectCount: Int,
    val accidentalCorrectCount: Int,
    val completeEventCorrectCount: Int,
    val expectedRestCount: Int,
    val restCorrectCount: Int,
    val expectedChordCount: Int,
    val chordCorrectCount: Int,
    val duplicateCount: Int,
    val missingCount: Int,
    val extraCount: Int
) {
    val pitchAccuracyPct: Double get() = pct(pitchCorrectCount, expectedNoteCount)
    val octaveAccuracyPct: Double get() = pct(octaveCorrectCount, expectedNoteCount)
    val rhythmAccuracyPct: Double get() = pct(rhythmCorrectCount, expectedNoteCount)
    val accidentalAccuracyPct: Double get() = pct(accidentalCorrectCount, expectedNoteCount)
    val completeEventAccuracyPct: Double get() = pct(completeEventCorrectCount, expectedNoteCount)
    val restAccuracyPct: Double get() = if (expectedRestCount == 0) 100.0 else pct(restCorrectCount, expectedRestCount)
    val chordAccuracyPct: Double get() = if (expectedChordCount == 0) 100.0 else pct(chordCorrectCount, expectedChordCount)

    fun toSummaryLine(): String = String.format(
        "[%s] %s | exp=%d cand=%d matched=%d dup=%d miss=%d extra=%d | " +
            "pitch=%.2f%% octave=%.2f%% rhythm=%.2f%% acc=%.2f%% rest=%.2f%% chord=%.2f%% complete=%.2f%%",
        formatLabel,
        scoreTitle,
        expectedNoteCount,
        candidateNoteCount,
        matchedNoteCount,
        duplicateCount,
        missingCount,
        extraCount,
        pitchAccuracyPct,
        octaveAccuracyPct,
        rhythmAccuracyPct,
        accidentalAccuracyPct,
        restAccuracyPct,
        chordAccuracyPct,
        completeEventAccuracyPct
    )

    private fun pct(num: Int, den: Int): Double =
        if (den <= 0) 100.0 else (num * 100.0) / den
}

/**
 * Independent ground-truth accuracy evaluator for MusicXML/MXL, PDF, Image, MIDI, Audio, and Video transcriptions.
 * Measures pitch-class, octave, rhythm (onset + duration), accidental, rest, chord, and complete-event
 * accuracy separately — never conflating metrics or hiding missing/extra/duplicate events.
 */
object TranscriptionAccuracyEvaluator {

    private data class FlatNote(
        val globalBeat: Double,
        val durationBeats: Double,
        val hand: Hand,
        val midi: Int,
        val pitchClass: Int,
        val octave: Int,
        val alter: Int,
        val isRest: Boolean,
        val tieStop: Boolean,
        val measureNumber: Int
    )

    fun evaluate(
        groundTruth: ScoreDocument,
        candidate: ScoreDocument,
        formatLabel: String,
        onsetToleranceBeats: Double = 0.14,
        durationToleranceBeats: Double = 0.18,
        mergeTiedNotes: Boolean = false
    ): TranscriptionAccuracyMetrics {
        val expNotesAll = flattenSoundingNotes(groundTruth, mergeTiedNotes)
        val candNotesAll = flattenSoundingNotes(candidate, mergeTiedNotes)

        val expRests = flattenRests(groundTruth)
        val candRests = flattenRests(candidate)

        // Count duplicate simultaneous identical MIDI pitches inside candidate (same onset slot + MIDI)
        val dupSeen = HashSet<String>()
        var duplicateCount = 0
        for (cn in candNotesAll) {
            val slot = (cn.globalBeat * 12.0).roundToInt()
            val key = "${slot}_${cn.midi}_${cn.hand}"
            if (!dupSeen.add(key)) {
                duplicateCount++
            }
        }

        // Greedy best-cost one-to-one bipartite matching sorted by globalBeat, preferring exact MIDI + onset match
        val usedCand = BooleanArray(candNotesAll.size)
        var matched = 0
        var pitchOk = 0
        var octaveOk = 0
        var rhythmOk = 0
        var accOk = 0
        var completeOk = 0

        for (en in expNotesAll) {
            var bestIdx = -1
            var bestScore = Double.POSITIVE_INFINITY
            for (ci in candNotesAll.indices) {
                if (usedCand[ci]) continue
                val cn = candNotesAll[ci]
                val onsetDiff = abs(en.globalBeat - cn.globalBeat)
                if (onsetDiff > onsetToleranceBeats + 0.35) continue
                val midiDiff = abs(en.midi - cn.midi)
                val durDiff = abs(en.durationBeats - cn.durationBeats)
                val score = when {
                    midiDiff == 0 && onsetDiff <= onsetToleranceBeats -> onsetDiff * 2.0 + durDiff * 0.5
                    midiDiff == 0 -> 1.5 + onsetDiff * 4.0 + durDiff * 0.5
                    en.pitchClass == cn.pitchClass && onsetDiff <= onsetToleranceBeats -> 3.0 + midiDiff * 0.25 + onsetDiff * 2.0
                    onsetDiff <= onsetToleranceBeats -> 6.0 + midiDiff * 0.4 + onsetDiff * 3.0
                    else -> continue
                }
                if (score < bestScore) {
                    bestScore = score
                    bestIdx = ci
                }
            }
            if (bestIdx >= 0) {
                usedCand[bestIdx] = true
                val cn = candNotesAll[bestIdx]
                matched++
                val isPitchClassMatch = en.pitchClass == cn.pitchClass
                val isOctaveMatch = en.octave == cn.octave && isPitchClassMatch
                val isRhythmMatch = abs(en.globalBeat - cn.globalBeat) <= onsetToleranceBeats &&
                    abs(en.durationBeats - cn.durationBeats) <= durationToleranceBeats
                val isAccMatch = en.alter == cn.alter && isPitchClassMatch
                if (isPitchClassMatch) pitchOk++
                if (isOctaveMatch) octaveOk++
                if (isRhythmMatch) rhythmOk++
                if (isAccMatch) accOk++
                if (isPitchClassMatch && isOctaveMatch && isRhythmMatch && isAccMatch) {
                    completeOk++
                }
            }
        }

        val missing = (expNotesAll.size - matched).coerceAtLeast(0)
        val extra = (candNotesAll.size - matched).coerceAtLeast(0)

        // Evaluate rests independently
        val usedRest = BooleanArray(candRests.size)
        var restOk = 0
        for (er in expRests) {
            var bestIdx = -1
            var bestDiff = Double.POSITIVE_INFINITY
            for (ci in candRests.indices) {
                if (usedRest[ci]) continue
                val cr = candRests[ci]
                val onsetDiff = abs(er.globalBeat - cr.globalBeat)
                val durDiff = abs(er.durationBeats - cr.durationBeats)
                if (onsetDiff <= onsetToleranceBeats && durDiff <= durationToleranceBeats && onsetDiff + durDiff < bestDiff) {
                    bestDiff = onsetDiff + durDiff
                    bestIdx = ci
                }
            }
            if (bestIdx >= 0) {
                usedRest[bestIdx] = true
                restOk++
            }
        }

        // Evaluate simultaneous chords (>= 2 notes starting together)
        val expChords = expNotesAll.groupBy { (it.globalBeat * 8.0).roundToInt() }.filterValues { it.size >= 2 }
        val candChords = candNotesAll.groupBy { (it.globalBeat * 8.0).roundToInt() }
        var chordOk = 0
        for ((slot, eChord) in expChords) {
            val eMidis = eChord.map { it.midi }.toSet()
            val found = ((slot - 1)..(slot + 1)).any { s ->
                val cMidis = candChords[s]?.map { it.midi }?.toSet() ?: emptySet()
                cMidis == eMidis
            }
            if (found) chordOk++
        }

        return TranscriptionAccuracyMetrics(
            formatLabel = formatLabel,
            scoreTitle = groundTruth.title,
            expectedNoteCount = expNotesAll.size,
            candidateNoteCount = candNotesAll.size,
            matchedNoteCount = matched,
            pitchCorrectCount = pitchOk,
            octaveCorrectCount = octaveOk,
            rhythmCorrectCount = rhythmOk,
            accidentalCorrectCount = accOk,
            completeEventCorrectCount = completeOk,
            expectedRestCount = expRests.size,
            restCorrectCount = restOk,
            expectedChordCount = expChords.size,
            chordCorrectCount = chordOk,
            duplicateCount = duplicateCount,
            missingCount = missing,
            extraCount = extra
        )
    }

    private fun flattenSoundingNotes(score: ScoreDocument, mergeTied: Boolean): List<FlatNote> {
        val out = mutableListOf<FlatNote>()
        var cursorBeat = 0.0
        var activeTime = score.timeSignature
        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            val barDur = (m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.measureQuarterBeats).coerceAtLeast(0.25)
            for (n in m.notes) {
                if (n.isRest || n.isGrace || n.pitch == null) continue
                val p = n.pitch
                if (mergeTied && n.tieStop) {
                    val prevIdx = out.indexOfLast {
                        it.midi == p.midiNumber &&
                            it.hand == n.hand &&
                            abs((it.globalBeat + it.durationBeats) - (cursorBeat + n.startBeatInMeasure)) <= 0.12
                    }
                    if (prevIdx >= 0) {
                        val prev = out[prevIdx]
                        out[prevIdx] = prev.copy(durationBeats = prev.durationBeats + n.durationBeats)
                        continue
                    }
                }
                out.add(
                    FlatNote(
                        globalBeat = cursorBeat + n.startBeatInMeasure,
                        durationBeats = n.durationBeats,
                        hand = n.hand,
                        midi = p.midiNumber,
                        pitchClass = ((p.midiNumber % 12) + 12) % 12,
                        octave = p.octave,
                        alter = p.alter,
                        isRest = false,
                        tieStop = n.tieStop,
                        measureNumber = m.number
                    )
                )
            }
            cursorBeat += barDur
        }
        return out.sortedWith(compareBy({ it.globalBeat }, { it.midi }))
    }

    private fun flattenRests(score: ScoreDocument): List<FlatNote> {
        val out = mutableListOf<FlatNote>()
        var cursorBeat = 0.0
        var activeTime = score.timeSignature
        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            val barDur = (m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.measureQuarterBeats).coerceAtLeast(0.25)
            for (n in m.notes) {
                if (!n.isRest || n.isGrace) continue
                out.add(
                    FlatNote(
                        globalBeat = cursorBeat + n.startBeatInMeasure,
                        durationBeats = n.durationBeats,
                        hand = n.hand,
                        midi = -1,
                        pitchClass = -1,
                        octave = -1,
                        alter = 0,
                        isRest = true,
                        tieStop = false,
                        measureNumber = m.number
                    )
                )
            }
            cursorBeat += barDur
        }
        return out.sortedBy { it.globalBeat }
    }
}
