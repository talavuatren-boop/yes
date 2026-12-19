package ai.postprocessing

import ai.core.music_data.*
import kotlin.math.abs

/**
 * Independent score post-processor ensuring canonical ordering, deduplication,
 * proper chordWithPrevious flags, and basic harmonic-change sustain pedal inference.
 */
object ScorePostProcessor {

    fun normalize(score: CanonicalScore, inferPedalsIfEmpty: Boolean = true): CanonicalScore {
        val cleanedMeasures = score.measures.map { m ->
            val ordered = m.notes.sortedWith(
                compareBy({ it.startBeat }, { it.staff }, { it.voice }, { if (it.isRest) 1 else 0 }, { -(it.pitch?.midiNumber ?: 0) })
            )
            // Deduplicate identical sounding pitches on the same (staff, voice, onset, isGrace)
            val seen = HashSet<String>()
            val deduped = ordered.filter { n ->
                if (n.isRest) return@filter true
                val key = "${n.staff}_${n.voice}_${(n.startBeat * 240).toInt()}_${n.pitch?.midiNumber}_${n.isGrace}"
                seen.add(key)
            }
            // Mark chordWithPrevious accurately inside each (staff, voice, onset)
            val lastOnsetByVoice = HashMap<Pair<Int, Int>, Double>()
            val chordFixed = deduped.map { n ->
                if (n.isRest || n.isGrace) {
                    n.copy(chordWithPrevious = false)
                } else {
                    val vk = n.staff to n.voice
                    val prevOnset = lastOnsetByVoice[vk]
                    val isChord = prevOnset != null && abs(prevOnset - n.startBeat) < 1e-3
                    lastOnsetByVoice[vk] = n.startBeat
                    n.copy(chordWithPrevious = isChord)
                }
            }
            m.copy(notes = chordFixed)
        }
        val pedals = if (inferPedalsIfEmpty && score.pedalEvents.isEmpty()) {
            inferSustainPedals(cleanedMeasures, score.timeSignature)
        } else {
            score.pedalEvents
        }
        return score.copy(measures = cleanedMeasures, pedalEvents = pedals)
    }

    private fun inferSustainPedals(
        measures: List<CanonicalMeasure>,
        initialTime: CanonicalTimeSig
    ): List<CanonicalPedalEvent> {
        val out = mutableListOf<CanonicalPedalEvent>()
        var cursor = 0.0
        var activeTime = initialTime
        for (m in measures) {
            m.timeSignature?.let { activeTime = it }
            val barBeats = m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
            val sounding = m.notes.filter { !it.isRest && it.pitch != null }
            if (sounding.any { it.hand == CanonicalHand.LEFT } || sounding.size >= 3) {
                out.add(CanonicalPedalEvent(cursor, isDown = true))
                out.add(CanonicalPedalEvent((cursor + barBeats - 0.125).coerceAtLeast(cursor + 0.5), isDown = false))
            }
            cursor += barBeats
        }
        return out
    }
}
