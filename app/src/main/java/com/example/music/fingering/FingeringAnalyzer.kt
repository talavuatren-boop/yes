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
                    val prevMidi = anchorMidiForGroup(prevChord, hand, ev.midiNumber)
                    val prevAnchorMidi = prevMidi
                    for (f in 0..4) {
                        if (fixedFinger != null && f + 1 != fixedFinger) continue
                        val uCost = unaryCost(ev.midiNumber, f + 1)
                        var bestCost = Float.POSITIVE_INFINITY
                        var bestPrev = -1
                        for (pf in 0..4) {
                            val prevCost = dp[step - 1][pf]
                            if (!prevCost.isFinite()) continue
                            val prevEdgeMidi = if (prevChord.size > 1) {
                                val prePrev = chordAssignments[step - 1]
                                if (prePrev != null) {
                                    // Find the chord note actually played by finger pf+1, or closest note to ev.midiNumber.
                                    val matchIdx = prePrev.indexOfFirst { it == pf + 1 }
                                    if (matchIdx >= 0) prevChord[matchIdx].midiNumber else prevAnchorMidi
                                } else prevAnchorMidi
                            } else {
                                prevMidi
                            }
                            val total = prevCost + transitionCost(hand, prevEdgeMidi, pf + 1, ev.midiNumber, f + 1) + uCost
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
            bestLast = 2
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

    private fun anchorMidiForGroup(
        group: List<PlaybackNoteEvent>,
        hand: Hand,
        targetMidi: Int? = null
    ): Int {
        if (group.size == 1) return group.first().midiNumber
        if (targetMidi != null) {
            return group.minByOrNull { abs(it.midiNumber - targetMidi) }?.midiNumber ?: group.first().midiNumber
        }
        return if (hand == Hand.RIGHT) group.last().midiNumber else group.first().midiNumber
    }

    private fun unaryCost(midi: Int, finger: Int): Float {
        var cost = 0f
        if (finger == 1 && isBlackMidiKey(midi)) cost += 3.8f
        if (finger == 5 && isBlackMidiKey(midi)) cost += 1.4f
        if (finger in 2..4) cost -= 0.02f
        return cost
    }

    private fun transitionCost(
        hand: Hand,
        prevMidi: Int,
        prevFinger: Int,
        curMidi: Int,
        curFinger: Int
    ): Float {
        // Compute exact physical white-key distance (1.0 = adjacent white key, 0.5 = half step into black key).
        val rawDw = whiteKeyPosition(curMidi) - whiteKeyPosition(prevMidi)
        val rawDp = curMidi - prevMidi
        // Mirror direction for Left Hand so finger 1=top, 5=bottom matches RH 1=bottom, 5=top symmetrically.
        val dw = if (hand == Hand.RIGHT) rawDw else -rawDw
        val dp = if (hand == Hand.RIGHT) rawDp else -rawDp
        val df = curFinger - prevFinger
        val curBlack = isBlackMidiKey(curMidi)
        val prevBlack = isBlackMidiKey(prevMidi)

        // Repeated pitch: mild preference to keep same finger on slow notes or alternate neighboring fingers
        if (dp == 0) {
            return when {
                df == 0 -> 0.25f
                abs(df) == 1 -> 0.35f
                else -> 1.1f + abs(df) * 0.35f
            }
        }

        // Large leap reset (>= octave or ~6 white keys): clean hand reposition onto natural edge finger
        if (abs(dw) >= 6.5f) {
            val naturalEdge = if (dw > 0f) {
                if (curFinger in 1..2) 0.35f else 2.2f
            } else {
                if (curFinger in 4..5) 0.35f else 2.2f
            }
            return 2.8f + abs(dw) * 0.14f + naturalEdge
        }

        // Ascending in RH / Descending in LH (dw > 0)
        if (dw > 0f) {
            if (df > 0) {
                // Exact natural hand span: ~1.0 white key per adjacent finger step (1-2-3-4-5 on C-D-E-F-G = 0 error!)
                val idealDw = df.toFloat()
                val err = abs(dw - idealDw)
                val maxComfortDw = when {
                    prevFinger == 1 && curFinger == 2 -> 2.8f
                    prevFinger == 1 -> df + 1.8f
                    prevFinger == 3 && curFinger == 4 -> 1.9f
                    prevFinger == 4 && curFinger == 5 -> 1.9f
                    else -> df + 1.2f
                }
                val overStretch = if (dw > maxComfortDw) (dw - maxComfortDw) * 2.8f else 0f
                val cramped = if (dw < df * 0.45f) (df * 0.45f - dw) * 1.4f else 0f
                val thumbBlackJump = if (prevFinger == 1 && curBlack) 0.35f else 0f
                return err * 0.55f + overStretch + cramped + thumbBlackJump
            }
            if (df == 0) {
                // Sliding the exact same finger onto a different key is clumsy unless leaping
                return 3.4f + dw * 1.2f
            }
            // Thumb-under crossing (prevFinger 2..4 -> curFinger 1), standard in all major/minor scales
            if (curFinger == 1 && prevFinger in 2..4 && dw <= 2.8f) {
                val comfort = when (prevFinger) {
                    3 -> 0.70f // Classic C-D-E(3)-F(1)
                    4 -> 1.05f // Used when black key pushes crossing past 3 (e.g. Bb(4)-C(1))
                    else -> 1.55f
                }
                val blackLandingPenalty = if (curBlack) 4.2f else 0f
                val blackPivotBonus = if (prevBlack && !curBlack) -0.25f else 0f
                return (comfort + abs(dw - 1.0f) * 0.55f + blackLandingPenalty + blackPivotBonus).coerceAtLeast(0.4f)
            }
            // Awkward non-thumb cross-over
            return 11.0f + dw * 1.8f + abs(df) * 1.4f
        }

        // Descending in RH / Ascending in LH (dw < 0)
        val absDw = -dw
        if (df < 0) {
            val absDf = -df
            val idealDw = absDf.toFloat()
            val err = abs(absDw - idealDw)
            val maxComfortDw = when {
                curFinger == 1 && prevFinger == 2 -> 2.8f
                curFinger == 1 -> absDf + 1.8f
                prevFinger == 4 && curFinger == 3 -> 1.9f
                prevFinger == 5 && curFinger == 4 -> 1.9f
                else -> absDf + 1.2f
            }
            val overStretch = if (absDw > maxComfortDw) (absDw - maxComfortDw) * 2.8f else 0f
            val cramped = if (absDw < absDf * 0.45f) (absDf * 0.45f - absDw) * 1.4f else 0f
            return err * 0.55f + overStretch + cramped
        }
        if (df == 0) {
            return 3.4f + absDw * 1.2f
        }
        // Finger-over thumb (prevFinger 1 -> curFinger 2..4), mirror of thumb-under
        if (prevFinger == 1 && curFinger in 2..4 && absDw <= 2.8f) {
            val comfort = when (curFinger) {
                3 -> 0.72f // Classic F(1)-E(3)-D-C
                4 -> 1.08f // Used when black key pushes crossing past 3 (e.g. C(1)-Bb(4))
                else -> 1.60f
            }
            val blackTakeoffPenalty = if (prevBlack) 3.5f else 0f
            return comfort + abs(absDw - 1.0f) * 0.55f + blackTakeoffPenalty
        }
        return 11.0f + absDw * 1.8f + abs(df) * 1.4f
    }

    private fun whiteKeyPosition(midi: Int): Float {
        val oct = midi / 12
        val pc = ((midi % 12) + 12) % 12
        val rel = when (pc) {
            0 -> 0.0f
            1 -> 0.5f
            2 -> 1.0f
            3 -> 1.5f
            4 -> 2.0f
            5 -> 3.0f
            6 -> 3.5f
            7 -> 4.0f
            8 -> 4.5f
            9 -> 5.0f
            10 -> 5.5f
            else -> 6.0f
        }
        return oct * 7f + rel
    }

    private fun assignChordFingers(sorted: List<PlaybackNoteEvent>, hand: Hand): IntArray {
        val count = sorted.size
        val lowMidi = sorted.first().midiNumber
        val highMidi = sorted.last().midiNumber
        val lowW = whiteKeyPosition(lowMidi)
        val highW = whiteKeyPosition(highMidi)
        val whiteSpan = (highW - lowW).coerceAtLeast(0.5f)
        val lowBlack = isBlackMidiKey(lowMidi)
        val highBlack = isBlackMidiKey(highMidi)

        val auto: IntArray = when {
            count == 2 -> {
                if (hand == Hand.RIGHT) {
                    when {
                        whiteSpan <= 1.2f -> if (lowBlack) intArrayOf(2, 3) else intArrayOf(1, 2)
                        whiteSpan <= 2.3f -> if (lowBlack && highBlack) intArrayOf(2, 4) else if (lowBlack) intArrayOf(2, 3) else intArrayOf(1, 3)
                        whiteSpan <= 3.3f -> if (lowBlack && !highBlack) intArrayOf(2, 5) else intArrayOf(1, 4)
                        whiteSpan <= 4.3f -> intArrayOf(1, 5)
                        else -> intArrayOf(1, 5)
                    }
                } else {
                    when {
                        whiteSpan <= 1.2f -> if (highBlack) intArrayOf(3, 2) else intArrayOf(2, 1)
                        whiteSpan <= 2.3f -> if (lowBlack && highBlack) intArrayOf(4, 2) else if (highBlack) intArrayOf(4, 2) else intArrayOf(3, 1)
                        whiteSpan <= 3.3f -> if (highBlack) intArrayOf(5, 2) else intArrayOf(4, 1)
                        else -> intArrayOf(5, 1)
                    }
                }
            }
            count == 3 -> {
                val midW = whiteKeyPosition(sorted[1].midiNumber)
                val gap1 = midW - lowW
                val gap2 = highW - midW
                if (hand == Hand.RIGHT) {
                    when {
                        whiteSpan <= 2.3f -> intArrayOf(1, 2, 3) // compact cluster e.g. C-D-E
                        whiteSpan <= 3.4f -> intArrayOf(1, 2, 4) // e.g. C-D-F or C-E-F
                        gap1 <= 2.1f && gap2 >= 2.8f -> intArrayOf(1, 2, 5) // 1st inversion triad e.g. E-G-C
                        gap2 <= 2.1f && gap1 >= 2.8f -> intArrayOf(1, 3, 5) // 2nd inversion e.g. G-C-E
                        else -> intArrayOf(1, 3, 5) // root-position triad e.g. C-E-G
                    }
                } else {
                    when {
                        whiteSpan <= 2.3f -> intArrayOf(3, 2, 1)
                        whiteSpan <= 3.4f -> intArrayOf(4, 2, 1)
                        gap1 >= 2.8f && gap2 <= 2.1f -> intArrayOf(5, 2, 1) // 2nd inversion e.g. G-C-E
                        gap1 <= 2.1f && gap2 >= 2.8f -> intArrayOf(5, 3, 1) // 1st inversion e.g. E-G-C
                        else -> intArrayOf(5, 3, 1)
                    }
                }
            }
            count == 4 -> {
                if (hand == Hand.RIGHT) {
                    if (whiteSpan <= 5.2f) intArrayOf(1, 2, 3, 4) else intArrayOf(1, 2, 3, 5)
                } else {
                    if (whiteSpan <= 5.2f) intArrayOf(4, 3, 2, 1) else intArrayOf(5, 3, 2, 1)
                }
            }
            else -> IntArray(count) { idx ->
                val norm = (whiteKeyPosition(sorted[idx].midiNumber) - lowW) / whiteSpan
                if (hand == Hand.RIGHT) {
                    (1 + (norm * 4f)).roundToInt().coerceIn(1, 5)
                } else {
                    (5 - (norm * 4f)).roundToInt().coerceIn(1, 5)
                }
            }
        }

        // Preserve explicit score finger numbers while guaranteeing uniqueness & natural order for <= 5 notes
        val out = IntArray(count) { idx ->
            sorted[idx].finger?.takeIf { it in 1..5 } ?: auto[idx]
        }
        if (count in 2..5) {
            val used = HashSet<Int>()
            for (i in 0 until count) {
                var f = out[i]
                if (!used.add(f)) {
                    val candidates = if (hand == Hand.RIGHT) (1..5).toList() else (5 downTo 1).toList()
                    f = candidates.firstOrNull { it !in used } ?: f
                    out[i] = f
                    used.add(f)
                }
            }
            // Keep strictly monotonic pitch→finger order for clean non-crossed chords
            out.sort()
            if (hand == Hand.LEFT) out.reverse()
        }
        return out
    }
}
