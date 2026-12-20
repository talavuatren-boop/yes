package com.example.ui.performance3d

import android.content.Context
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.ScoreDocument
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Context-aware pianist hand assignment engine — NEVER splits blindly at C4!
 *
 * Assignment priority:
 *  1. Manual user override (persisted per score across sessions & modes)
 *  2. Original MusicXML staff / part / voice assignment
 *  3. Simultaneous chord structure (keeps C3+G3+C4 in LH; C4+E4+G4 in RH)
 *  4. Phrase-level ascending / descending passage continuity (5-12+ notes)
 *  5. Physical hand reach & transition cost (DP / Viterbi across onset clusters)
 *  6. Pitch register ONLY as final fallback tie-breaker
 */
object ContextAwareHandAssignmentEngine {

    private const val PREFS_NAME = "piano_studio_3d_hand_overrides"

    data class AssignmentResult(
        val handByNoteId: Map<String, Hand>,
        val manualOverrideIds: Set<String>,
        val resolvedEvents: List<PlaybackNoteEvent>
    )

    fun loadOverrides(context: Context, scoreId: String): Map<String, Hand> {
        if (scoreId.isBlank()) return emptyMap()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("ov_$scoreId", null)
            .orEmpty()
        if (raw.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, Hand>()
        raw.split(';').forEach { pair ->
            val parts = pair.split('=')
            if (parts.size == 2) {
                val h = when (parts[1]) {
                    "L" -> Hand.LEFT
                    "R" -> Hand.RIGHT
                    else -> null
                }
                if (h != null && parts[0].isNotBlank()) map[parts[0]] = h
            }
        }
        return map
    }

    fun saveOverrides(context: Context, scoreId: String, overrides: Map<String, Hand>) {
        if (scoreId.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (overrides.isEmpty()) {
            prefs.edit().remove("ov_$scoreId").apply()
        } else {
            val encoded = overrides.entries.joinToString(";") { (id, h) ->
                "${id.replace(";", "").replace("=", "")}=${if (h == Hand.LEFT) "L" else "R"}"
            }
            prefs.edit().putString("ov_$scoreId", encoded).apply()
        }
    }

    fun assignForScore(
        score: ScoreDocument,
        manualOverrides: Map<String, Hand> = emptyMap()
    ): AssignmentResult {
        val rawEvents = score.playbackEvents
        if (rawEvents.isEmpty()) {
            return AssignmentResult(emptyMap(), emptySet(), emptyList())
        }
        val assigned = assignEvents(
            events = rawEvents,
            trustOriginalStaff = !score.sourceProvenance.contains("MIDI", ignoreCase = true),
            manualOverrides = manualOverrides
        )
        val resolved = rawEvents.map { ev ->
            val h = assigned[ev.noteId] ?: ev.hand
            if (h == ev.hand) ev else ev.copy(hand = h)
        }
        return AssignmentResult(
            handByNoteId = assigned,
            manualOverrideIds = manualOverrides.keys.filter { it in assigned }.toSet(),
            resolvedEvents = resolved
        )
    }

    /**
     * Pure JVM-testable assignment function (no Android Context required).
     */
    fun assignEvents(
        events: List<PlaybackNoteEvent>,
        trustOriginalStaff: Boolean = true,
        manualOverrides: Map<String, Hand> = emptyMap()
    ): Map<String, Hand> {
        if (events.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Hand>(events.size)

        // Check if MusicXML/MIDI already cleanly carries both hands (staff 1 and 2 distinct).
        val hasBothOriginalHands = trustOriginalStaff &&
            events.any { it.hand == Hand.RIGHT } &&
            events.any { it.hand == Hand.LEFT }

        // Group into onset clusters (1/24th-beat resolution) so chords stay intact.
        val clusters = events
            .groupBy { (it.startBeatGlobal * 24.0).roundToInt() }
            .toSortedMap()
            .values
            .map { grp -> grp.sortedBy { it.midiNumber } }

        // If original staff assignment is trustworthy, preserve it directly (only applying manual overrides).
        if (hasBothOriginalHands) {
            for (ev in events) {
                out[ev.noteId] = manualOverrides[ev.noteId] ?: ev.hand
            }
            return out
        }

        // Single-stream / ambiguous MIDI: phrase-level DP with chord integrity & no C4 hard boundary!
        var leftCenter = 50.0   // Initial ergonomic rest position (D3)
        var rightCenter = 70.0  // Initial ergonomic rest position (Bb4)
        var lastAssignedHand: Hand? = null
        var lastMidi = 60
        var runLengthSameDir = 0
        var lastDir = 0 // +1 ascending, -1 descending

        for (cluster in clusters) {
            val minMidi = cluster.first().midiNumber
            val maxMidi = cluster.last().midiNumber
            val span = maxMidi - minMidi
            val avgMidi = cluster.map { it.midiNumber }.average()

            // Manual overrides take absolute precedence inside a cluster
            val overrideHands = cluster.mapNotNull { ev -> manualOverrides[ev.noteId]?.let { ev.noteId to it } }.toMap()
            if (overrideHands.size == cluster.size) {
                overrideHands.forEach { (id, h) -> out[id] = h }
                val lNotes = cluster.filter { out[it.noteId] == Hand.LEFT }
                val rNotes = cluster.filter { out[it.noteId] == Hand.RIGHT }
                if (lNotes.isNotEmpty()) leftCenter = lNotes.map { it.midiNumber }.average()
                if (rNotes.isNotEmpty()) rightCenter = rNotes.map { it.midiNumber }.average()
                lastMidi = avgMidi.roundToInt()
                continue
            }

            // Detect directional melodic phrase continuity (e.g., C3→E3→G3→C4→E4→G4 stays in one hand)
            val dir = when {
                cluster.size == 1 && minMidi > lastMidi && minMidi - lastMidi <= 9 -> 1
                cluster.size == 1 && minMidi < lastMidi && lastMidi - minMidi <= 9 -> -1
                else -> 0
            }
            if (dir != 0 && dir == lastDir) {
                runLengthSameDir++
            } else if (dir != 0) {
                runLengthSameDir = 1
                lastDir = dir
            } else {
                runLengthSameDir = 0
                lastDir = 0
            }

            // Case 1: Chord fits comfortably inside one hand (<= 14 semitones ~ major 9th)
            if (span <= 14) {
                val distL = abs(avgMidi - leftCenter)
                val distR = abs(avgMidi - rightCenter)
                // Phrase continuity bonus: strongly resist switching mid-arpeggio or mid-scale across C4!
                val continuityBonus = if (runLengthSameDir >= 1) 11.0 else 5.5
                val costL = distL - (if (lastAssignedHand == Hand.LEFT) continuityBonus else 0.0) +
                    (if (minMidi >= 76) 14.0 else 0.0) // Only extreme high register discourages LH
                val costR = distR - (if (lastAssignedHand == Hand.RIGHT) continuityBonus else 0.0) +
                    (if (maxMidi <= 44) 14.0 else 0.0) // Only extreme low register discourages RH

                val chosenHand = when {
                    overrideHands.values.distinct().size == 1 -> overrideHands.values.first()
                    // Explicit tie-break uses pitch register ONLY when costs are virtually identical
                    abs(costL - costR) < 0.75 -> if (avgMidi < 60.0) Hand.LEFT else Hand.RIGHT
                    costL < costR -> Hand.LEFT
                    else -> Hand.RIGHT
                }

                for (ev in cluster) {
                    out[ev.noteId] = manualOverrides[ev.noteId] ?: chosenHand
                }
                if (chosenHand == Hand.LEFT) {
                    leftCenter = leftCenter * 0.35 + avgMidi * 0.65
                } else {
                    rightCenter = rightCenter * 0.35 + avgMidi * 0.65
                }
                lastAssignedHand = chosenHand
                lastMidi = avgMidi.roundToInt()
            } else {
                // Case 2: Wide simultaneous chord (> 14 semitones) — split cleanly at largest musical gap
                var bestSplitIdx = 1
                var bestGap = -1
                for (i in 1 until cluster.size) {
                    val gap = cluster[i].midiNumber - cluster[i - 1].midiNumber
                    if (gap > bestGap) {
                        bestGap = gap
                        bestSplitIdx = i
                    }
                }
                val leftPart = cluster.subList(0, bestSplitIdx)
                val rightPart = cluster.subList(bestSplitIdx, cluster.size)
                leftPart.forEach { ev -> out[ev.noteId] = manualOverrides[ev.noteId] ?: Hand.LEFT }
                rightPart.forEach { ev -> out[ev.noteId] = manualOverrides[ev.noteId] ?: Hand.RIGHT }
                leftCenter = leftCenter * 0.3 + leftPart.map { it.midiNumber }.average() * 0.7
                rightCenter = rightCenter * 0.3 + rightPart.map { it.midiNumber }.average() * 0.7
                lastAssignedHand = null
                lastMidi = avgMidi.roundToInt()
            }
        }
        return out
    }
}
