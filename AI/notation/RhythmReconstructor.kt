package ai.notation

import ai.core.music_data.*
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Independent rhythm reconstruction engine:
 * - Decides straight-16th vs triplet grid from real onset residuals (never forces arbitrary tuplets).
 * - Preserves sustained durations beyond a single measure (up to 16 beats).
 * - Splits cross-barline notes cleanly into tied segments without reprinting accidentals on tieStop.
 * - Fills silent gaps per hand with exact rests so every measure sums accurately.
 * - Separates RH/LH dynamically using ergonomic centroid tracking rather than a rigid MIDI 60 split.
 */
object RhythmReconstructor {

    data class TimedMidiNote(
        val midi: Int,
        val startSec: Double,
        val endSec: Double,
        val velocity: Int = 82,
        val confidence: Float = 0.90f,
        val isUncertain: Boolean = false
    )

    fun quantizeAndBuildMeasures(
        notes: List<TimedMidiNote>,
        tempoBpm: Int,
        timeSig: CanonicalTimeSig,
        keySig: CanonicalKeySig,
        scoreId: String
    ): Pair<List<CanonicalMeasure>, Boolean> {
        if (notes.isEmpty()) return emptyList<CanonicalMeasure>() to false
        val sorted = notes.sortedBy { it.startSec }
        val beatsPerBar = timeSig.quarterBeats
        val beatsPerSec = tempoBpm.coerceAtLeast(30) / 60.0
        val firstSec = sorted.first().startSec

        // Align beat phase using median fractional onset offset so note-0 edge clamping cannot shift notes 1..N.
        val rawFirstBeats = sorted.map { (it.startSec - firstSec).coerceAtLeast(0.0) * beatsPerSec }
        val offsets = rawFirstBeats.drop(1).map { it - it.roundToInt() }.sorted()
        val medianPhase = if (offsets.size >= 3) offsets[offsets.size / 2].coerceIn(-0.32, 0.32) else 0.0
        val originSec = (firstSec + medianPhase / beatsPerSec).coerceAtLeast(0.0)

        val rawStarts = sorted.map { ((it.startSec - originSec).coerceAtLeast(0.0)) * beatsPerSec }
        val straightErr = rawStarts.map { abs(it - (it * 4.0).roundToInt() / 4.0) }.average()
        val tripletErr = rawStarts.map { abs(it - (it * 3.0).roundToInt() / 3.0) }.average()
        val tripletHits = rawStarts.count { b ->
            val rem = b - floor(b)
            abs(rem - (1.0 / 3.0)) < 0.07 || abs(rem - (2.0 / 3.0)) < 0.07
        }.toDouble() / rawStarts.size.coerceAtLeast(1)
        val useTriplets = tripletErr + 0.025 < straightErr && tripletHits >= 0.30

        val qNotes = sorted.map { n ->
            val sb = ((n.startSec - originSec).coerceAtLeast(0.0)) * beatsPerSec
            val db = ((n.endSec - n.startSec) * beatsPerSec).coerceIn(0.25, 16.0)
            val qs = if (useTriplets) snapCanonicalBeat((sb * 3.0).roundToInt() / 3.0).coerceAtLeast(0.0)
            else ((sb * 4.0).roundToInt() / 4.0).coerceAtLeast(0.0)
            val qd = if (useTriplets) snapCanonicalBeat((db * 3.0).roundToInt() / 3.0).coerceIn(1.0 / 3.0, 16.0)
            else ((db * 4.0).roundToInt() / 4.0).coerceIn(0.25, 16.0)
            Triple(n, qs, qd)
        }

        val hands = assignHands(qNotes)
        val maxEnd = qNotes.maxOf { it.second + it.third }.coerceAtLeast(beatsPerBar)
        val barCount = kotlin.math.ceil(maxEnd / beatsPerBar).toInt().coerceIn(1, 200)
        val buckets = Array(barCount) { mutableListOf<CanonicalNote>() }
        val trackers = Array(barCount) { MeasureAccidentalTracker(keySig) }
        val preferFlat = keySig.fifths < 0

        for ((idx, item) in qNotes.withIndex()) {
            val (raw, startGlobal, totalDur) = item
            val hand = hands[idx]
            val staff = if (hand == CanonicalHand.RIGHT) 1 else 2
            val voice = staff
            val pitch = CanonicalPitch.fromMidi(raw.midi, preferFlat)
            var cursor = startGlobal
            var rem = totalDur
            var firstSeg = true
            while (rem > 0.04) {
                val mIdx = (cursor / beatsPerBar).toInt()
                if (mIdx >= barCount) break
                val startInBar = snapCanonicalBeat(cursor - mIdx * beatsPerBar).coerceIn(0.0, (beatsPerBar - 0.125).coerceAtLeast(0.0))
                val space = (beatsPerBar - startInBar).coerceAtLeast(0.125)
                val segDur = snapCanonicalBeat(kotlin.math.min(rem, space))
                val willTie = (rem - segDur) > 0.04 && mIdx + 1 < barCount
                val (type, dots) = CanonicalNoteType.decomposeDuration(segDur)
                val acc = trackers[mIdx].resolvePrintedAccidental(staff, pitch, isTieContinuation = !firstSeg)
                buckets[mIdx].add(
                    CanonicalNote(
                        id = "${scoreId}_n${idx}_m$mIdx",
                        pitch = pitch,
                        isRest = false,
                        hand = hand,
                        staff = staff,
                        voice = voice,
                        startBeat = startInBar,
                        durationBeats = segDur,
                        noteType = type,
                        dotCount = dots,
                        accidental = acc,
                        tieStart = willTie,
                        tieStop = !firstSeg,
                        tupletActual = if (useTriplets) 3 else null,
                        tupletNormal = if (useTriplets) 2 else null,
                        velocity = raw.velocity.coerceIn(32, 127),
                        confidence = raw.confidence,
                        isUncertain = raw.isUncertain
                    )
                )
                cursor += segDur
                rem -= segDur
                firstSeg = false
            }
        }

        val measures = (0 until barCount).map { mIdx ->
            val filled = fillMissingRests(buckets[mIdx], beatsPerBar, scoreId, mIdx + 1)
                .distinctBy { Triple(it.hand, (it.startBeat * 12).roundToInt(), it.pitch?.midiNumber ?: -1) }
                .sortedWith(compareBy({ it.startBeat }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) }))
            CanonicalMeasure(number = mIdx + 1, notes = filled)
        }
        return measures to useTriplets
    }

    fun fillMissingRests(
        notes: List<CanonicalNote>,
        barBeats: Double,
        scoreId: String,
        measureNumber: Int
    ): List<CanonicalNote> {
        val out = notes.toMutableList()
        for (hand in listOf(CanonicalHand.RIGHT, CanonicalHand.LEFT)) {
            val staff = if (hand == CanonicalHand.RIGHT) 1 else 2
            val handNotes = out.filter { it.hand == hand && !it.isRest && !it.isGrace }
            if (handNotes.isEmpty()) {
                val (rt, rd) = CanonicalNoteType.decomposeDuration(barBeats)
                out.add(
                    CanonicalNote(
                        id = "${scoreId}_m${measureNumber}_s${staff}_rest",
                        pitch = null, isRest = true, hand = hand, staff = staff, voice = staff,
                        startBeat = 0.0, durationBeats = barBeats, noteType = rt, dotCount = rd
                    )
                )
            } else {
                val intervals = handNotes.map { it.startBeat to (it.startBeat + it.durationBeats) }.sortedBy { it.first }
                var cur = 0.0
                var gi = 0
                for ((s, e) in intervals) {
                    if (s > cur + 0.18) {
                        val gap = snapCanonicalBeat(s - cur)
                        if (gap >= 0.25) {
                            val (rt, rd) = CanonicalNoteType.decomposeDuration(gap)
                            out.add(
                                CanonicalNote(
                                    id = "${scoreId}_m${measureNumber}_s${staff}_g${gi++}",
                                    pitch = null, isRest = true, hand = hand, staff = staff, voice = staff,
                                    startBeat = snapCanonicalBeat(cur), durationBeats = gap, noteType = rt, dotCount = rd
                                )
                            )
                        }
                    }
                    if (e > cur) cur = e
                }
                if (barBeats > cur + 0.18) {
                    val tail = snapCanonicalBeat(barBeats - cur)
                    if (tail >= 0.25) {
                        val (rt, rd) = CanonicalNoteType.decomposeDuration(tail)
                        out.add(
                            CanonicalNote(
                                id = "${scoreId}_m${measureNumber}_s${staff}_tail",
                                pitch = null, isRest = true, hand = hand, staff = staff, voice = staff,
                                startBeat = snapCanonicalBeat(cur), durationBeats = tail, noteType = rt, dotCount = rd
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun assignHands(qNotes: List<Triple<TimedMidiNote, Double, Double>>): List<CanonicalHand> {
        val hands = MutableList(qNotes.size) { CanonicalHand.RIGHT }
        val clusters = qNotes.mapIndexed { i, it -> i to it }.groupBy { (it.second.second * 4.0).roundToInt() }.toSortedMap()
        var lhCenter = 48.0
        var rhCenter = 67.0
        for ((_, cluster) in clusters) {
            val sorted = cluster.sortedBy { it.second.first.midi }
            if (sorted.size == 1) {
                val (idx, item) = sorted[0]
                val m = item.first.midi
                val hand = when {
                    m <= 53 -> CanonicalHand.LEFT
                    m >= 64 -> CanonicalHand.RIGHT
                    abs(m - lhCenter) < abs(m - rhCenter) - 1.5 -> CanonicalHand.LEFT
                    else -> CanonicalHand.RIGHT
                }
                hands[idx] = hand
                if (hand == CanonicalHand.LEFT) lhCenter = lhCenter * 0.65 + m * 0.35
                else rhCenter = rhCenter * 0.65 + m * 0.35
            } else {
                var bestSplit = 0
                var bestCost = Double.POSITIVE_INFINITY
                for (split in 0..sorted.size) {
                    val ls = sorted.subList(0, split)
                    val rs = sorted.subList(split, sorted.size)
                    val lSpan = if (ls.size >= 2) ls.last().second.first.midi - ls.first().second.first.midi else 0
                    val rSpan = if (rs.size >= 2) rs.last().second.first.midi - rs.first().second.first.midi else 0
                    var cost = (if (lSpan > 13) (lSpan - 13) * 15.0 else 0.0) + (if (rSpan > 13) (rSpan - 13) * 15.0 else 0.0)
                    ls.forEach { cost += abs(it.second.first.midi - lhCenter) * 0.6 + if (it.second.first.midi > 64) (it.second.first.midi - 64) * 3.0 else 0.0 }
                    rs.forEach { cost += abs(it.second.first.midi - rhCenter) * 0.6 + if (it.second.first.midi < 55) (55 - it.second.first.midi) * 3.0 else 0.0 }
                    if (cost < bestCost) {
                        bestCost = cost
                        bestSplit = split
                    }
                }
                for (i in sorted.indices) {
                    val hand = if (i < bestSplit) CanonicalHand.LEFT else CanonicalHand.RIGHT
                    hands[sorted[i].first] = hand
                    val m = sorted[i].second.first.midi
                    if (hand == CanonicalHand.LEFT) lhCenter = lhCenter * 0.75 + m * 0.25
                    else rhCenter = rhCenter * 0.75 + m * 0.25
                }
            }
        }
        return hands
    }
}
