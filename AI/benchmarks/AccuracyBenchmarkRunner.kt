package ai.benchmarks

import ai.core.music_data.CanonicalNote
import ai.core.music_data.CanonicalScore
import kotlin.math.abs
import kotlin.math.roundToInt

data class ScoreAccuracyMetrics(
    val scoreName: String,
    val expectedNotes: Int,
    val predictedNotes: Int,
    val matchedNotes: Int,
    val missingNotes: Int,
    val extraNotes: Int,
    val duplicatePredicted: Int,
    val noteRecallPercent: Double,
    val notePrecisionPercent: Double,
    val noteF1Percent: Double,
    val pitchAccuracyPercent: Double,
    val octaveAccuracyPercent: Double,
    val rhythmAccuracyPercent: Double,
    val accidentalAccuracyPercent: Double,
    val restAccuracyPercent: Double,
    val chordAccuracyPercent: Double,
    val completeScoreAccuracyPercent: Double
) {
    fun formatLine(prefix: String = "AI_BENCHMARK_"): String =
        "$prefix$scoreName | exp=$expectedNotes pred=$predictedNotes match=$matchedNotes miss=$missingNotes extra=$extraNotes dup=$duplicatePredicted " +
            "| noteF1=${pct(noteF1Percent)} pitch=${pct(pitchAccuracyPercent)} oct=${pct(octaveAccuracyPercent)} " +
            "rhythm=${pct(rhythmAccuracyPercent)} acc=${pct(accidentalAccuracyPercent)} rest=${pct(restAccuracyPercent)} " +
            "chord=${pct(chordAccuracyPercent)} complete=${pct(completeScoreAccuracyPercent)}"

    private fun pct(v: Double): String = String.format("%.1f%%", v)
}

/**
 * Independent ground-truth accuracy evaluator measuring separate dimensions:
 * note F1, pitch-class accuracy, octave accuracy, rhythm/duration accuracy,
 * accidental accuracy, rest coverage accuracy, chord grouping accuracy,
 * and complete-score exact accuracy. Never fabricates or inflates metrics.
 */
object AccuracyBenchmarkRunner {

    private data class FlatNote(
        val globalBeat: Double,
        val midi: Int,
        val pitchClass: Int,
        val octave: Int,
        val alter: Int,
        val durationBeats: Double,
        val staff: Int,
        val note: CanonicalNote
    )

    fun evaluate(scoreName: String, expected: CanonicalScore, predicted: CanonicalScore, beatTol: Double = 0.35): ScoreAccuracyMetrics {
        val expNotes = flattenSounding(expected)
        val predNotes = flattenSounding(predicted)
        val usedPred = BooleanArray(predNotes.size)

        var matched = 0
        var pitchOk = 0
        var octaveOk = 0
        var rhythmOk = 0
        var accOk = 0

        for (e in expNotes) {
            // Find best unused predicted note inside timing tolerance
            var bestIdx = -1
            var bestCost = Double.POSITIVE_INFINITY
            for (i in predNotes.indices) {
                if (usedPred[i]) continue
                val p = predNotes[i]
                val dt = abs(p.globalBeat - e.globalBeat)
                if (dt > beatTol) continue
                val midiDiff = abs(p.midi - e.midi)
                val cost = dt * 4.0 + midiDiff * 0.65
                if (cost < bestCost) {
                    bestCost = cost
                    bestIdx = i
                }
            }
            if (bestIdx >= 0) {
                usedPred[bestIdx] = true
                val p = predNotes[bestIdx]
                matched++
                if (p.pitchClass == e.pitchClass) pitchOk++
                if (p.octave == e.octave) octaveOk++
                if (abs(p.durationBeats - e.durationBeats) <= 0.28) rhythmOk++
                if (p.alter == e.alter) accOk++
            }
        }

        val missing = (expNotes.size - matched).coerceAtLeast(0)
        val extra = (predNotes.size - matched).coerceAtLeast(0)
        val dupPredicted = predNotes.size - predNotes.distinctBy {
            Triple(it.staff, (it.globalBeat * 24).roundToInt(), it.midi)
        }.size

        val recall = if (expNotes.isNotEmpty()) matched * 100.0 / expNotes.size else if (predNotes.isEmpty()) 100.0 else 0.0
        val precision = if (predNotes.isNotEmpty()) matched * 100.0 / predNotes.size else if (expNotes.isEmpty()) 100.0 else 0.0
        val f1 = if (recall + precision > 0.0) 2.0 * recall * precision / (recall + precision) else 0.0

        val pitchPct = if (expNotes.isNotEmpty()) pitchOk * 100.0 / expNotes.size else 100.0
        val octPct = if (expNotes.isNotEmpty()) octaveOk * 100.0 / expNotes.size else 100.0
        val rhythmPct = if (expNotes.isNotEmpty()) rhythmOk * 100.0 / expNotes.size else 100.0
        val accPct = if (expNotes.isNotEmpty()) accOk * 100.0 / expNotes.size else 100.0

        // Rest measure-presence accuracy
        val expRestBars = expected.measures.mapIndexed { idx, m -> idx to m.notes.count { it.isRest } }.toMap()
        val predRestBars = predicted.measures.mapIndexed { idx, m -> idx to m.notes.count { it.isRest } }.toMap()
        val restTotal = expected.measures.size.coerceAtLeast(1)
        val restOkBars = expected.measures.indices.count { idx ->
            val eHas = (expRestBars[idx] ?: 0) > 0
            val pHas = (predRestBars[idx] ?: 0) > 0
            eHas == pHas
        }
        val restPct = restOkBars * 100.0 / restTotal

        // Chord-onset pitch-set accuracy (onsets with >= 2 simultaneous pitches)
        val expChords = expNotes.groupBy { (it.globalBeat * 8).roundToInt() }.filterValues { it.size >= 2 }
        val predChords = predNotes.groupBy { (it.globalBeat * 8).roundToInt() }.mapValues { (_, list) -> list.map { it.midi }.toSet() }
        val chordPct = if (expChords.isEmpty()) 100.0 else {
            val hits = expChords.count { (slot, list) ->
                val eSet = list.map { it.midi }.toSet()
                val pSet = predChords[slot] ?: predChords[slot - 1] ?: predChords[slot + 1]
                pSet != null && pSet == eSet
            }
            hits * 100.0 / expChords.size
        }

        // Complete score accuracy: exact 100% only if every measure, note, pitch, octave, accidental, and duration matches
        val exactMatch = missing == 0 && extra == 0 && dupPredicted == 0 &&
            pitchOk == expNotes.size && octaveOk == expNotes.size &&
            rhythmOk == expNotes.size && accOk == expNotes.size &&
            expected.measures.size == predicted.measures.size
        val completePct = if (exactMatch) 100.0 else {
            // Honest composite harmonic metric capped below 100% unless exactMatch is true
            ((f1 * 0.30 + pitchPct * 0.25 + octPct * 0.15 + rhythmPct * 0.15 + accPct * 0.10 + restPct * 0.05)).coerceAtMost(99.9)
        }

        return ScoreAccuracyMetrics(
            scoreName = scoreName,
            expectedNotes = expNotes.size,
            predictedNotes = predNotes.size,
            matchedNotes = matched,
            missingNotes = missing,
            extraNotes = extra,
            duplicatePredicted = dupPredicted,
            noteRecallPercent = recall,
            notePrecisionPercent = precision,
            noteF1Percent = f1,
            pitchAccuracyPercent = pitchPct,
            octaveAccuracyPercent = octPct,
            rhythmAccuracyPercent = rhythmPct,
            accidentalAccuracyPercent = accPct,
            restAccuracyPercent = restPct,
            chordAccuracyPercent = chordPct,
            completeScoreAccuracyPercent = completePct
        )
    }

    private fun flattenSounding(score: CanonicalScore): List<FlatNote> {
        val out = mutableListOf<FlatNote>()
        var cursor = 0.0
        var activeTime = score.timeSignature
        for (m in score.measures) {
            m.timeSignature?.let { activeTime = it }
            for (n in m.notes) {
                if (!n.isRest && n.pitch != null && !n.isGrace) {
                    val p = n.pitch
                    out.add(
                        FlatNote(
                            globalBeat = cursor + n.startBeat,
                            midi = p.midiNumber,
                            pitchClass = ((p.midiNumber % 12) + 12) % 12,
                            octave = p.octave,
                            alter = p.alter,
                            durationBeats = n.durationBeats,
                            staff = n.staff,
                            note = n
                        )
                    )
                }
            }
            cursor += m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
        }
        return out.sortedWith(compareBy({ it.globalBeat }, { it.midi }))
    }
}
