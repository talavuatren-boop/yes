package com.example.music

import com.example.music.model.*
import kotlin.math.roundToInt

/**
 * Shared post-processing for every transcription path (Gemini, offline OMR, audio DSP).
 * Removes the usual junk that makes an auto-transcribed score look wrong:
 *  - duplicate notes (same hand + pitch + onset)
 *  - notes that spill past the barline or start outside the bar
 *  - absurd chord stacks (more than 6 simultaneous notes in one hand)
 *  - whole-bar rests that coexist with real notes in the same hand
 */
object ScoreSanitizer {

    private const val MAX_NOTES_PER_ONSET = 6

    fun clean(doc: ScoreDocument): ScoreDocument {
        val cleanedMeasures = doc.measures.map { m ->
            val bar = (m.timeSignature ?: doc.timeSignature).measureQuarterBeats
            m.copy(notes = cleanMeasure(m.notes, bar))
        }
        return doc.copy(measures = cleanedMeasures)
    }

    private fun cleanMeasure(input: List<ScoreNote>, barBeats: Double): List<ScoreNote> {
        val maxStart = (barBeats - 0.125).coerceAtLeast(0.0)

        // 1. Clamp timing into the bar and re-derive the written note type if duration changed.
        val clamped = input.mapNotNull { n ->
            if (!n.isRest && n.pitch == null) return@mapNotNull null
            val start = n.startBeatInMeasure.coerceIn(0.0, maxStart)
            val maxDur = (barBeats - start).coerceAtLeast(0.125)
            if (n.durationBeats <= maxDur + 1e-6 && start == n.startBeatInMeasure) {
                n
            } else {
                val dur = n.durationBeats.coerceIn(0.125, maxDur)
                val (type, dotted) = NoteType.fromDurationBeats(dur)
                val q = if (dotted) type.baseBeats * 1.5 else type.baseBeats
                n.copy(
                    startBeatInMeasure = start,
                    durationBeats = q.coerceAtMost(maxDur),
                    noteType = type,
                    dotted = dotted
                )
            }
        }

        // 2. De-duplicate identical (hand, onset, pitch); keep the longest.
        val seen = HashMap<Triple<Hand, Int, Int>, ScoreNote>()
        val rests = ArrayList<ScoreNote>()
        for (n in clamped) {
            if (n.isRest) {
                rests.add(n)
                continue
            }
            val key = Triple(n.hand, (n.startBeatInMeasure * 48).roundToInt(), n.pitch!!.midiNumber)
            val prev = seen[key]
            if (prev == null || n.durationBeats > prev.durationBeats) seen[key] = n
        }
        val real = seen.values.toList()

        // 3. Cap chord size per hand / onset (keep outer voices + a few inner ones).
        val capped = ArrayList<ScoreNote>(real.size)
        real.groupBy { it.hand to (it.startBeatInMeasure * 48).roundToInt() }.values.forEach { group ->
            if (group.size <= MAX_NOTES_PER_ONSET) {
                capped.addAll(group)
            } else {
                val sorted = group.sortedBy { it.pitch!!.midiNumber }
                capped.addAll(sorted.take(2))
                capped.addAll(sorted.takeLast(MAX_NOTES_PER_ONSET - 2))
            }
        }

        // 4. A whole-bar rest next to real notes in the same hand is a leftover placeholder.
        val handsWithNotes = capped.map { it.hand }.toSet()
        val keptRests = rests.filter { r ->
            !(r.hand in handsWithNotes && r.startBeatInMeasure <= 0.0 && r.durationBeats >= barBeats - 1e-6)
        }

        return (capped + keptRests).sortedWith(
            compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
        )
    }
}
