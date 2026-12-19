package ai.benchmarks

import ai.core.music_data.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Complete 11-Metric Ground-Truth Benchmark Report matching every required pitch & rhythm dimension.
 */
data class DetailedOmrMetrics(
    val name: String,
    val expectedMeasures: Int,
    val predictedMeasures: Int,
    val expectedNotes: Int,
    val predictedNotes: Int,
    val matchedNotes: Int,
    val pitchAccuracy: Double,
    val octaveAccuracy: Double,
    val accidentalAccuracy: Double,
    val durationAccuracy: Double,
    val restAccuracy: Double,
    val beatAccuracy: Double,
    val dotAccuracy: Double,
    val beamAccuracy: Double,
    val tupletAccuracy: Double,
    val chordAccuracy: Double,
    val measureAccuracy: Double
) {
    fun formatSummary(): String =
        "AI_DETAILED_$name | bars=$predictedMeasures/$expectedMeasures notes=$predictedNotes/$expectedNotes match=$matchedNotes " +
            "| pitch=${p(pitchAccuracy)} oct=${p(octaveAccuracy)} acc=${p(accidentalAccuracy)} " +
            "dur=${p(durationAccuracy)} rest=${p(restAccuracy)} beat=${p(beatAccuracy)} " +
            "dot=${p(dotAccuracy)} beam=${p(beamAccuracy)} tuplet=${p(tupletAccuracy)} " +
            "chord=${p(chordAccuracy)} measure=${p(measureAccuracy)}"

    private fun p(v: Double): String = String.format("%.1f%%", v)
}

object DetailedOmrBenchmark {

    fun evaluate(name: String, expected: CanonicalScore, predicted: CanonicalScore): DetailedOmrMetrics {
        val barCount = maxOf(expected.measures.size, 1)
        var expSound = 0; var predSound = 0; var matched = 0
        var pitchOk = 0; var octOk = 0; var accOk = 0
        var durOk = 0; var beatOk = 0
        var expDots = 0; var dotOk = 0
        var expBeamed = 0; var beamOk = 0
        var expTuplets = 0; var tupletOk = 0
        var expRests = 0; var restOk = 0
        var expChords = 0; var chordOk = 0
        var measureOk = 0

        for (mi in expected.measures.indices) {
            val em = expected.measures[mi]
            val pm = predicted.measures.getOrNull(mi)
            val eNotes = em.notes.filter { !it.isRest && it.pitch != null && !it.isGrace }
            val pNotes = pm?.notes?.filter { !it.isRest && it.pitch != null && !it.isGrace }.orEmpty()
            val eRests = em.notes.filter { it.isRest && !it.isGrace }
            val pRests = pm?.notes?.filter { it.isRest && !it.isGrace }.orEmpty()
            expSound += eNotes.size
            predSound += pNotes.size

            val used = BooleanArray(pNotes.size)
            var barAllOk = eNotes.size == pNotes.size && eRests.size == pRests.size && pm != null

            for (en in eNotes) {
                if (en.dotCount > 0) expDots++
                val isBeamed = en.noteType in setOf(CanonicalNoteType.EIGHTH, CanonicalNoteType.SIXTEENTH, CanonicalNoteType.THIRTY_SECOND)
                if (isBeamed) expBeamed++
                if (en.tupletActual != null) expTuplets++

                var bestIdx = -1
                var bestCost = Double.POSITIVE_INFINITY
                for (pi in pNotes.indices) {
                    if (used[pi]) continue
                    val pn = pNotes[pi]
                    val dt = abs(pn.startBeat - en.startBeat)
                    val dm = abs((pn.pitch?.midiNumber ?: 0) - (en.pitch?.midiNumber ?: 0))
                    val cost = dt * 3.0 + dm * 0.5
                    if (dt <= 0.55 && cost < bestCost) {
                        bestCost = cost
                        bestIdx = pi
                    }
                }
                if (bestIdx >= 0) {
                    used[bestIdx] = true
                    val pn = pNotes[bestIdx]
                    matched++
                    val samePitch = pn.pitch!!.step == en.pitch!!.step && pn.pitch.alter == en.pitch.alter
                    val sameOct = pn.pitch.octave == en.pitch.octave
                    val sameAcc = pn.pitch.alter == en.pitch.alter
                    val sameDur = abs(pn.durationBeats - en.durationBeats) <= 0.08
                    val sameBeat = abs(pn.startBeat - en.startBeat) <= 0.08
                    if (samePitch) pitchOk++
                    if (sameOct) octOk++
                    if (sameAcc) accOk++
                    if (sameDur) durOk++
                    if (sameBeat) beatOk++
                    if (en.dotCount > 0 && pn.dotCount == en.dotCount) dotOk++
                    if (isBeamed && pn.noteType == en.noteType) beamOk++
                    if (en.tupletActual != null && pn.tupletActual == en.tupletActual) tupletOk++
                    if (!(samePitch && sameOct && sameDur && sameBeat)) barAllOk = false
                } else {
                    barAllOk = false
                }
            }

            // Rest value evaluation inside the measure
            val usedR = BooleanArray(pRests.size)
            for (er in eRests) {
                expRests++
                val ri = pRests.indices.firstOrNull { !usedR[it] && abs(pRests[it].durationBeats - er.durationBeats) <= 0.12 && abs(pRests[it].startBeat - er.startBeat) <= 0.25 }
                if (ri != null) {
                    usedR[ri] = true
                    restOk++
                }
            }

            // Chord simultaneous pitch-set evaluation
            val eChordGroups = eNotes.groupBy { (it.startBeat * 8).roundToInt() to it.staff }.filterValues { it.size >= 2 }
            val pChordGroups = pNotes.groupBy { (it.startBeat * 8).roundToInt() to it.staff }.mapValues { (_, l) -> l.map { it.pitch!!.midiNumber }.toSet() }
            for ((k, list) in eChordGroups) {
                expChords++
                val eSet = list.map { it.pitch!!.midiNumber }.toSet()
                val pSet = pChordGroups[k]
                if (pSet != null && pSet == eSet) chordOk++
            }

            if (barAllOk) measureOk++
        }

        fun pct(n: Int, d: Int): Double = if (d <= 0) 100.0 else n * 100.0 / d
        return DetailedOmrMetrics(
            name = name,
            expectedMeasures = expected.measures.size,
            predictedMeasures = predicted.measures.size,
            expectedNotes = expSound,
            predictedNotes = predSound,
            matchedNotes = matched,
            pitchAccuracy = pct(pitchOk, expSound),
            octaveAccuracy = pct(octOk, expSound),
            accidentalAccuracy = pct(accOk, expSound),
            durationAccuracy = pct(durOk, expSound),
            restAccuracy = pct(restOk, expRests),
            beatAccuracy = pct(beatOk, expSound),
            dotAccuracy = pct(dotOk, expDots),
            beamAccuracy = pct(beamOk, expBeamed),
            tupletAccuracy = pct(tupletOk, expTuplets),
            chordAccuracy = pct(chordOk, expChords),
            measureAccuracy = pct(measureOk, barCount)
        )
    }
}
