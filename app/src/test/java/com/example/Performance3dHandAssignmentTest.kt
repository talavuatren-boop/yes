package com.example

import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.ui.performance3d.ContextAwareHandAssignmentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Performance3dHandAssignmentTest {

    private fun note(
        id: String,
        midi: Int,
        beat: Double,
        hand: Hand = Hand.RIGHT,
        duration: Double = 1.0
    ): PlaybackNoteEvent = PlaybackNoteEvent(
        noteId = id,
        midiNumber = midi,
        startBeatGlobal = beat,
        durationBeats = duration,
        hand = hand,
        velocity = 84,
        measureIndex = (beat / 4.0).toInt(),
        pitchLabel = "m$midi"
    )

    @Test
    fun compactLeftHandChordContainingC4StaysAllLeft() {
        val events = listOf(
            note("n1", 48, 0.0), // C3
            note("n2", 55, 0.0), // G3
            note("n3", 60, 0.0)  // C4 — must NOT split to RH at C4!
        )
        val result = ContextAwareHandAssignmentEngine.assignEvents(events, trustOriginalStaff = false)
        assertEquals(Hand.LEFT, result["n1"])
        assertEquals(Hand.LEFT, result["n2"])
        assertEquals(Hand.LEFT, result["n3"])
    }

    @Test
    fun compactRightHandChordContainingC4StaysAllRight() {
        val events = listOf(
            note("n1", 60, 0.0), // C4
            note("n2", 64, 0.0), // E4
            note("n3", 67, 0.0)  // G4
        )
        val result = ContextAwareHandAssignmentEngine.assignEvents(events, trustOriginalStaff = false)
        assertEquals(Hand.RIGHT, result["n1"])
        assertEquals(Hand.RIGHT, result["n2"])
        assertEquals(Hand.RIGHT, result["n3"])
    }

    @Test
    fun ascendingPassageCrossingC4MaintainsHandContinuity() {
        val midis = listOf(48, 52, 55, 60, 64, 67) // C3 -> G4
        val events = midis.mapIndexed { idx, midi -> note("a$idx", midi, idx * 0.5) }
        val result = ContextAwareHandAssignmentEngine.assignEvents(events, trustOriginalStaff = false)
        val assigned = midis.indices.map { result["a$it"] }
        assertTrue(
            "Expected continuous single-hand assignment for compact ascending arpeggio, got $assigned",
            assigned.distinct().size == 1
        )
    }

    @Test
    fun descendingPassageCrossingC4MaintainsHandContinuity() {
        val midis = listOf(79, 76, 72, 67, 64, 60) // G5 -> C4
        val events = midis.mapIndexed { idx, midi -> note("d$idx", midi, idx * 0.5) }
        val result = ContextAwareHandAssignmentEngine.assignEvents(events, trustOriginalStaff = false)
        val assigned = midis.indices.map { result["d$it"] }
        assertTrue(
            "Expected continuous single-hand assignment for descending passage, got $assigned",
            assigned.distinct().size == 1
        )
    }

    @Test
    fun wideChordSplitsAtLargestGapBetweenHands() {
        val events = listOf(
            note("l1", 36, 0.0), // C2
            note("l2", 43, 0.0), // G2
            note("r1", 76, 0.0), // E5
            note("r2", 79, 0.0)  // G5
        )
        val result = ContextAwareHandAssignmentEngine.assignEvents(events, trustOriginalStaff = false)
        assertEquals(Hand.LEFT, result["l1"])
        assertEquals(Hand.LEFT, result["l2"])
        assertEquals(Hand.RIGHT, result["r1"])
        assertEquals(Hand.RIGHT, result["r2"])
    }

    @Test
    fun manualOverrideTakesPriorityOverOriginalStaffAndAlgorithm() {
        val events = listOf(
            note("rh", 67, 0.0, hand = Hand.RIGHT),
            note("lh", 48, 0.0, hand = Hand.LEFT)
        )
        val result = ContextAwareHandAssignmentEngine.assignEvents(
            events = events,
            trustOriginalStaff = true,
            manualOverrides = mapOf("rh" to Hand.LEFT, "lh" to Hand.RIGHT)
        )
        assertEquals(Hand.LEFT, result["rh"])
        assertEquals(Hand.RIGHT, result["lh"])
    }
}
