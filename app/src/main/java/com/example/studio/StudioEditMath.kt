package com.example.studio

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pure, unit-testable editing math for Piano Roll notes, Arrangement clips,
 * and multi-touch keyboard pointer tracking.
 */
object StudioEditMath {
    const val MIN_NOTE_BEATS_FREE = 0.0625
    const val MIN_CLIP_BEATS = 0.5

    /**
     * Snaps a beat position to the nearest grid boundary below or equal when [snapEnabled] is true.
     */
    fun snapBeatFloor(beat: Double, gridBeats: Double, snapEnabled: Boolean): Double {
        val clamped = beat.coerceAtLeast(0.0)
        if (!snapEnabled || gridBeats <= 0.0) return clamped
        return (floor(clamped / gridBeats + 0.0001) * gridBeats).coerceAtLeast(0.0)
    }

    /**
     * Snaps a beat position to the nearest grid boundary when [snapEnabled] is true.
     */
    fun snapBeatNearest(beat: Double, gridBeats: Double, snapEnabled: Boolean): Double {
        val clamped = beat.coerceAtLeast(0.0)
        if (!snapEnabled || gridBeats <= 0.0) return clamped
        return ((clamped / gridBeats).roundToInt() * gridBeats).coerceAtLeast(0.0)
    }

    /**
     * Resizes a MIDI note's right edge while keeping [StudioMidiNote.startBeat] fixed.
     */
    fun resizeNoteRight(
        note: StudioMidiNote,
        targetEndBeat: Double,
        gridBeats: Double,
        snapEnabled: Boolean
    ): StudioMidiNote {
        val minDur = if (snapEnabled && gridBeats > 0.0) gridBeats else MIN_NOTE_BEATS_FREE
        val rawDur = (targetEndBeat - note.startBeat).coerceAtLeast(minDur)
        val newDur = if (snapEnabled && gridBeats > 0.0) {
            ((rawDur / gridBeats).roundToInt() * gridBeats).coerceAtLeast(gridBeats)
        } else {
            rawDur
        }
        return note.copy(durationBeats = newDur)
    }

    /**
     * Resizes a MIDI note's left edge while keeping its end beat (`startBeat + durationBeats`) fixed.
     */
    fun resizeNoteLeft(
        note: StudioMidiNote,
        targetStartBeat: Double,
        gridBeats: Double,
        snapEnabled: Boolean
    ): StudioMidiNote {
        val endBeat = note.startBeat + note.durationBeats
        val minDur = if (snapEnabled && gridBeats > 0.0) gridBeats else MIN_NOTE_BEATS_FREE
        val maxStart = (endBeat - minDur).coerceAtLeast(0.0)
        val snappedStart = snapBeatNearest(targetStartBeat, gridBeats, snapEnabled).coerceIn(0.0, maxStart)
        val newDur = (endBeat - snappedStart).coerceAtLeast(minDur)
        return note.copy(startBeat = snappedStart, durationBeats = newDur)
    }

    /**
     * Moves a MIDI note while preserving duration and clamping pitch to `[minMidi, maxMidi]`.
     */
    fun moveNote(
        note: StudioMidiNote,
        targetStartBeat: Double,
        targetMidi: Int,
        minMidi: Int,
        maxMidi: Int,
        gridBeats: Double,
        snapEnabled: Boolean
    ): StudioMidiNote {
        val newStart = snapBeatNearest(targetStartBeat, gridBeats, snapEnabled)
        val newMidi = targetMidi.coerceIn(minMidi, maxMidi)
        return note.copy(startBeat = newStart, midi = newMidi)
    }

    /**
     * Resizes an arrangement clip's right edge WITHOUT altering internal MIDI note durations.
     */
    fun resizeClipRight(
        clip: StudioClip,
        targetEndBeat: Double,
        snapBeats: Double = 0.5
    ): StudioClip {
        val rawLen = (targetEndBeat - clip.startBeat).coerceAtLeast(MIN_CLIP_BEATS)
        val newLen = if (snapBeats > 0.0) {
            ((rawLen / snapBeats).roundToInt() * snapBeats).coerceAtLeast(MIN_CLIP_BEATS)
        } else {
            rawLen
        }
        return clip.copy(lengthBeats = newLen)
    }

    /**
     * Resizes an arrangement clip's left edge while preserving the global start time of internal notes
     * (without changing internal note durations).
     */
    fun resizeClipLeft(
        clip: StudioClip,
        targetStartBeat: Double,
        snapBeats: Double = 0.5
    ): StudioClip {
        val endBeat = clip.startBeat + clip.lengthBeats
        val maxStart = (endBeat - MIN_CLIP_BEATS).coerceAtLeast(0.0)
        val newStart = if (snapBeats > 0.0) {
            ((targetStartBeat / snapBeats).roundToInt() * snapBeats).coerceIn(0.0, maxStart)
        } else {
            targetStartBeat.coerceIn(0.0, maxStart)
        }
        val delta = newStart - clip.startBeat
        val newLen = (endBeat - newStart).coerceAtLeast(MIN_CLIP_BEATS)
        val shiftedNotes = clip.notes.map { n ->
            n.copy(startBeat = n.startBeat - delta)
        }
        return clip.copy(startBeat = newStart, lengthBeats = newLen, notes = shiftedNotes)
    }

    /**
     * Moves an arrangement clip to a snapped beat position without altering length or notes.
     */
    fun moveClip(
        clip: StudioClip,
        targetStartBeat: Double,
        snapBeats: Double = 0.5
    ): StudioClip {
        val newStart = if (snapBeats > 0.0) {
            ((targetStartBeat.coerceAtLeast(0.0) / snapBeats).roundToInt() * snapBeats).coerceAtLeast(0.0)
        } else {
            targetStartBeat.coerceAtLeast(0.0)
        }
        return clip.copy(startBeat = newStart)
    }
}

/**
 * Pure multi-touch pointer-to-MIDI tracker ensuring:
 * - Each finger/pointer ID tracks its own note independently.
 * - Releasing one pointer never releases a MIDI note still held by another pointer.
 * - Sliding a finger from key A to key B releases A (if unheld) and triggers B (if unheld).
 * - Canceled/missing pointers are cleanly released to prevent stuck notes.
 */
class KeyboardPointerTracker<P> {
    private val pointerToMidi = LinkedHashMap<P, Int>()

    val activePointers: Map<P, Int> get() = pointerToMidi

    fun onPointerPressed(
        pointerId: P,
        midi: Int?,
        onNoteOn: (Int) -> Unit,
        onNoteOff: (Int) -> Unit
    ) {
        val oldMidi = pointerToMidi[pointerId]
        if (midi == oldMidi) return
        if (oldMidi != null) {
            pointerToMidi.remove(pointerId)
            if (oldMidi !in pointerToMidi.values) {
                onNoteOff(oldMidi)
            }
        }
        if (midi != null) {
            val alreadyHeld = midi in pointerToMidi.values
            pointerToMidi[pointerId] = midi
            if (!alreadyHeld) {
                onNoteOn(midi)
            }
        }
    }

    fun onPointerReleased(
        pointerId: P,
        onNoteOff: (Int) -> Unit
    ) {
        val oldMidi = pointerToMidi.remove(pointerId) ?: return
        if (oldMidi !in pointerToMidi.values) {
            onNoteOff(oldMidi)
        }
    }

    fun retainOnlyActive(
        activeIds: Set<P>,
        onNoteOff: (Int) -> Unit
    ) {
        val stale = pointerToMidi.keys.filter { it !in activeIds }
        for (pid in stale) {
            onPointerReleased(pid, onNoteOff)
        }
    }

    fun releaseAll(onNoteOff: (Int) -> Unit) {
        val remaining = pointerToMidi.values.distinct()
        pointerToMidi.clear()
        remaining.forEach(onNoteOff)
    }
}
