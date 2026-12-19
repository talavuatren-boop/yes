package com.example.music

import com.example.music.model.*
import kotlin.math.roundToInt

/**
 * Shared post-processing for every transcription path (Studio Neural-DSP, Vision OMR, Fingering AI).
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
            val bar = (m.actualDurationBeats?.takeIf { it > 0.05 } ?: (m.timeSignature ?: doc.timeSignature).measureQuarterBeats)
            m.copy(notes = cleanMeasure(m.notes, bar))
        }
        return doc.copy(measures = cleanedMeasures)
    }

    private fun cleanMeasure(input: List<ScoreNote>, barBeats: Double): List<ScoreNote> {
        val maxStart = (barBeats - 1.0 / 32.0).coerceAtLeast(0.0)

        // 1. Clamp timing into the bar and re-derive written note type only if duration had to be shortened.
        val clamped = input.mapNotNull { n ->
            if (!n.isRest && n.pitch == null) return@mapNotNull null
            val start = n.startBeatInMeasure.coerceIn(0.0, maxStart)
            if (n.isGrace) {
                return@mapNotNull if (start == n.startBeatInMeasure) n else n.copy(startBeatInMeasure = start)
            }
            val maxDur = (barBeats - start).coerceAtLeast(1.0 / 16.0)
            if (n.durationBeats <= maxDur + 1e-4 && start == n.startBeatInMeasure) {
                n
            } else {
                val dur = n.durationBeats.coerceIn(1.0 / 16.0, maxDur)
                val (type, dotCount) = NoteType.fromDurationWithDots(dur)
                val q = if (n.tupletActual != null && n.tupletNormal != null && n.tupletActual > 0 && n.tupletNormal > 0) {
                    dur
                } else {
                    NoteType.exactDurationFor(type, dotCount)
                }
                val finalDots = if (n.tupletActual != null) n.effectiveDotCount else dotCount
                n.copy(
                    startBeatInMeasure = start,
                    durationBeats = q.coerceAtMost(maxDur),
                    noteType = if (n.tupletActual != null) n.noteType else type,
                    dotted = finalDots > 0,
                    dotCount = finalDots
                )
            }
        }

        // 2. De-duplicate identical (hand, voice, onset, pitch, isGrace); keep the longest/highest-confidence.
        data class NoteKey(val hand: Hand, val voice: Int, val beatSlot: Int, val midi: Int, val grace: Boolean)
        val seen = HashMap<NoteKey, ScoreNote>()
        val rests = ArrayList<ScoreNote>()
        for (n in clamped) {
            if (n.isRest) {
                rests.add(n)
                continue
            }
            val key = NoteKey(n.hand, n.voice, (n.startBeatInMeasure * 240).roundToInt(), n.pitch!!.midiNumber, n.isGrace)
            val prev = seen[key]
            if (prev == null || n.durationBeats > prev.durationBeats || (n.durationBeats == prev.durationBeats && n.confidence > prev.confidence)) {
                seen[key] = n
            }
        }
        val real = seen.values.toList()

        // 3. Cap chord size per hand / voice / onset (keep outer voices + inner tones).
        val capped = ArrayList<ScoreNote>(real.size)
        real.groupBy { Triple(it.hand, it.voice, (it.startBeatInMeasure * 240).roundToInt()) }.values.forEach { group ->
            if (group.size <= MAX_NOTES_PER_ONSET) {
                capped.addAll(group)
            } else {
                val sorted = group.sortedBy { it.pitch!!.midiNumber }
                capped.addAll(sorted.take(2))
                capped.addAll(sorted.takeLast(MAX_NOTES_PER_ONSET - 2))
            }
        }

        // 4. Remove only whole-bar placeholder rests that coexist with real notes in the same hand.
        val handsWithNotes = capped.map { it.hand }.toSet()
        val keptRests = rests.filter { r ->
            !(r.hand in handsWithNotes && r.startBeatInMeasure <= 1e-4 && r.durationBeats >= barBeats - 1e-3)
        }

        return (capped + keptRests).sortedWith(
            compareBy({ it.startBeatInMeasure }, { it.staff }, { it.voice }, { -(it.pitch?.midiNumber ?: 0) })
        )
    }
}
