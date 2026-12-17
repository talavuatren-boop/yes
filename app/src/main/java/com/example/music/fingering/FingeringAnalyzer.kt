package com.example.music.fingering

import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.ScoreDocument
import com.example.music.model.isBlackMidiKey
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ergonomic Conservatory-Grade Piano Fingering AI (Viterbi Dynamic Programming Solver).
 *
 * Assigns fingers 1 (thumb) through 5 (pinky) independently for Right Hand and Left Hand
 * by minimizing cumulative biomechanical transition costs across the entire phrase:
 *  - Natural 5-finger hand-span mapping & stretch penalties
 *  - Smooth thumb-under (3->1, 4->1) and finger-over (1->3, 1->4) scale/arpeggio crossings
 *  - Black-key thumb & pinky avoidance
 *  - Repeated-note finger rotation & multi-note chord voicing spread
 */
object FingeringAnalyzer {

    fun assignFingers(events: List<PlaybackNoteEvent>): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        assignForHand(events.filter { it.hand == Hand.RIGHT }, Hand.RIGHT, result)
        assignForHand(events.filter { it.hand == Hand.LEFT }, Hand.LEFT, result)
        return result
    }

    fun applyAiFingeringToScore(
        score: ScoreDocument,
        overwriteExisting: Boolean = true
    ): ScoreDocument {
        val sourceEvents = if (overwriteExisting) {
            score.playbackEvents.map { it.copy(finger = null) }
        } else {
            score.playbackEvents
        }
        val assigned = assignFingers(sourceEvents)
        return score.copy(
            measures = score.measures.map { m ->
                m.copy(
                    notes = m.notes.map { n ->
                        if (n.isRest || n.pitch == null) {
                            n
                        } else if (overwriteExisting || n.finger == null) {
                            val f = assigned[n.id] ?: n.finger
                            n.copy(finger = f)
                        } else {
                            n
                        }
                    }
                )
            }
        )
    }

    private fun assignForHand(
        handEvents: List<PlaybackNoteEvent>,
        hand: Hand,
        out: MutableMap<String, Int>
    ) {
        if (handEvents.isEmpty()) return
        val groups = handEvents
            .groupBy { (it.startBeatGlobal * 24.0).roundToInt() }
            .toSortedMap()
            .values
            .map { group -> group.sortedBy { it.midiNumber } }

        val nSteps = groups.size
        val dp = Array(nSteps) { FloatArray(5) { Float.POSITIVE_INFINITY } }
        val back = Array(nSteps) { IntArray(5) { -1 } }
        val chordAssignments = arrayOfNulls<IntArray>(nSteps)

        for (step in 0 until nSteps) {
            val chord = groups[step]
            if (chord.size > 1) {
                val assigned = assignChordFingers(chord, hand)
                chordAssignments[step] = assigned
                val anchorIdx = if (hand == Hand.RIGHT) chord.lastIndex else 0
                val anchorFinger = assigned[anchorIdx] - 1
                val anchorMidi = chord[anchorIdx].midiNumber

                if (step == 0) {
                    dp[0][anchorFinger] = 0f
                } else {
                    val prevAnchorMidi = anchorMidiForGroup(groups[step - 1], hand)
                    var bestPrevCost = Float.POSITIVE_INFINITY
                    var bestPrevF = 2
                    for (pf in 0..4) {
                        val prevCost = dp[step - 1][pf]
                        if (!prevCost.isFinite()) continue
                        val c = prevCost + transitionCost(hand, prevAnchorMidi, pf + 1, anchorMidi, anchorFinger + 1) * 0.5f
                        if (c < bestPrevCost) {
                            bestPrevCost = c
                            bestPrevF = pf
                        }
                    }
                    dp[step][anchorFinger] = bestPrevCost
                    back[step][anchorFinger] = bestPrevF
                }
            } else {
                val ev = chord.first()
                val fixedFinger = ev.finger?.takeIf { it in 1..5 }
                if (step == 0) {
                    for (f in 0..4) {
                        if (fixedFinger != null && f + 1 != fixedFinger) continue
                        val startBias = if (hand == Hand.RIGHT) {
                            abs((f + 1) - 2) * 0.15f
                        } else {
                            abs((f + 1) - 4) * 0.15f
                        }
                        dp[0][f] = unaryCost(ev.midiNumber, f + 1) + startBias
                    }
                } else {
                    val prevChord = groups[step - 1]
                    val prevMidi = anchorMidiForGroup(prevChord, hand)
                    for (f in 0..4) {
                        if (fixedFinger != null && f + 1 != fixedFinger) continue
                        val uCost = unaryCost(ev.midiNumber, f + 1)
                        var bestCost = Float.POSITIVE_INFINITY
                        var bestPrev = -1
                        for (pf in 0..4) {
                            val prevCost = dp[step - 1][pf]
                            if (!prevCost.isFinite()) continue
                            val total = prevCost + transitionCost(hand, prevMidi, pf + 1, ev.midiNumber, f + 1) + uCost
                            if (total < bestCost) {
                                bestCost = total
                                bestPrev = pf
                            }
                        }
                        dp[step][f] = bestCost
                        back[step][f] = bestPrev
                    }
                }
            }
        }

        // Backtrack optimal path
        val chosenAnchor = IntArray(nSteps)
        var bestLast = 0
        var bestLastCost = Float.POSITIVE_INFINITY
        for (f in 0..4) {
            if (dp[nSteps - 1][f] < bestLastCost) {
                bestLastCost = dp[nSteps - 1][f]
                bestLast = f
            }
        }
        if (!bestLastCost.isFinite()) {
            bestLast = if (hand == Hand.RIGHT) 2 else 2
        }

        var curF = bestLast
        for (step in (nSteps - 1) downTo 0) {
            chosenAnchor[step] = curF + 1
            val prev = back[step][curF]
            curF = if (prev in 0..4) prev else curF
        }

        for (step in 0 until nSteps) {
            val chord = groups[step]
            val preChord = chordAssignments[step]
            if (preChord != null) {
                chord.forEachIndexed { idx, ev ->
                    out[ev.noteId] = ev.finger?.takeIf { it in 1..5 } ?: preChord[idx]
                }
            } else {
                val ev = chord.first()
                out[ev.noteId] = ev.finger?.takeIf { it in 1..5 } ?: chosenAnchor[step]
            }
        }
    }

    private fun anchorMidiForGroup(group: List<PlaybackNoteEvent>, hand: Hand): Int {
        return if (group.size == 1) {
            group.first().midiNumber
        } else if (hand == Hand.RIGHT) {
            group.last().midiNumber
        } else {
            group.first().midiNumber
        }
    }

    private fun unaryCost(midi: Int, finger: Int): Float {
        var cost = 0f
        if (finger == 1 && isBlackMidiKey(midi)) cost += 3.8f
        if (finger == 5 && isBlackMidiKey(midi)) cost += 1.4f
        if (finger in 2..4) cost -= 0.1f
        return cost
    }

    private fun transitionCost(
        hand: Hand,
        prevMidi: Int,
        prevFinger: Int,
        curMidi: Int,
        curFinger: Int
    ): Float {
        val rawDp = curMidi - prevMidi
        // Mirror pitch direction for Left Hand so finger 1=top, 5=bottom behaves symmetrically to RH 1=bottom, 5=top
        val dp = if (hand == Hand.RIGHT) rawDp else -rawDp
        val df = curFinger - prevFinger

        // Repeated pitch
        if (dp == 0) {
            return when {
                df == 0 -> 0.45f
                abs(df) == 1 -> 0.18f
                else -> 0.75f + abs(df) * 0.25f
            }
        }

        // Large leap reset: allow ergonomic hand relocation
        if (abs(dp) >= 10) {
            val naturalEdge = if (dp > 0) {
                if (curFinger in 1..2) 0.5f else 1.8f
            } else {
                if (curFinger in 4..5) 0.5f else 1.8f
            }
            return 2.6f + abs(dp) * 0.08f + naturalEdge
        }

        // Ascending in RH / Descending in LH (dp > 0)
        if (dp > 0) {
            if (df > 0) {
                val idealDp = df * 1.85f
                val stretchErr = abs(dp - idealDp)
                val overStretch = if (dp > df * 3 + 2) (dp - (df * 3 + 2)) * 1.6f else 0f
                return stretchErr * 0.42f + overStretch
            }
            if (df == 0) {
                return 2.4f + dp * 0.55f
            }
            // Thumb-under crossing (prevFinger 2..4 -> curFinger 1)
            if (curFinger == 1 && prevFinger in 2..4 && dp <= 5) {
                val comfort = when (prevFinger) {
                    3 -> 1.05f
                    4 -> 1.25f
                    else -> 1.55f
                }
                val blackPenalty = if (isBlackMidiKey(curMidi)) 2.5f else 0f
                return comfort + dp * 0.15f + blackPenalty
            }
            // Awkward non-thumb cross-over
            return 9.5f + dp * 1.1f + abs(df) * 1.2f
        }

        // Descending in RH / Ascending in LH (dp < 0)
        val absDp = -dp
        if (df < 0) {
            val absDf = -df
            val idealDp = absDf * 1.85f
            val stretchErr = abs(absDp - idealDp)
            val overStretch = if (absDp > absDf * 3 + 2) (absDp - (absDf * 3 + 2)) * 1.6f else 0f
            return stretchErr * 0.42f + overStretch
        }
        if (df == 0) {
            return 2.4f + absDp * 0.55f
        }
        // Finger-over thumb (prevFinger 1 -> curFinger 2..4)
        if (prevFinger == 1 && curFinger in 2..4 && absDp <= 5) {
            val comfort = when (curFinger) {
                3 -> 1.05f
                4 -> 1.25f
                else -> 1.55f
            }
            return comfort + absDp * 0.15f
        }
        return 9.5f + absDp * 1.1f + abs(df) * 1.2f
    }

    private fun assignChordFingers(sorted: List<PlaybackNoteEvent>, hand: Hand): IntArray {
        val count = sorted.size
        val lowest = sorted.first().midiNumber
        val highest = sorted.last().midiNumber
        val span = (highest - lowest).coerceAtLeast(1)

        return IntArray(count) { idx ->
            val ev = sorted[idx]
            val fixed = ev.finger?.takeIf { it in 1..5 }
            if (fixed != null) return@IntArray fixed

            val norm = (ev.midiNumber - lowest).toFloat() / span.toFloat()
            if (hand == Hand.RIGHT) {
                when {
                    idx == 0 -> if (count <= 3 && isBlackMidiKey(ev.midiNumber) && span <= 6) 2 else 1
                    idx == sorted.lastIndex -> if (span >= 8 || count >= 4) 5 else 4.coerceAtLeast(1 + count - 1).coerceAtMost(5)
                    else -> (1 + (norm * 4f)).roundToInt().coerceIn(2, 4)
                }
            } else {
                when {
                    idx == 0 -> 5
                    idx == sorted.lastIndex -> if (count <= 3 && isBlackMidiKey(ev.midiNumber) && span <= 6) 2 else 1
                    else -> (5 - (norm * 4f)).roundToInt().coerceIn(2, 4)
                }
            }
        }
    }
}
