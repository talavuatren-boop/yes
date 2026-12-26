package com.example

import com.example.audio.PlaybackState
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.ui.hands.SmoothedHandPose
import com.example.ui.hands.updateSmoothedHandPose
import com.example.ui.performance3d.PerformanceAnimationEngine
import com.example.ui.performance3d.PerformanceSettings
import com.example.ui.performance3d.allocateChordFingers
import com.example.ui.piano.PianoKeyboardGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FingeringAndHandsTest {

    private fun note(
        id: String,
        midi: Int,
        beat: Double,
        hand: Hand = Hand.RIGHT,
        duration: Double = 0.5,
        finger: Int? = null
    ): PlaybackNoteEvent = PlaybackNoteEvent(
        noteId = id,
        midiNumber = midi,
        startBeatGlobal = beat,
        durationBeats = duration,
        hand = hand,
        velocity = 84,
        measureIndex = (beat / 4.0).toInt(),
        pitchLabel = "m$midi",
        finger = finger
    )

    @Test
    fun cMajorScaleAscendingRightHandUsesClassicThumbUnder() {
        val midis = listOf(60, 62, 64, 65, 67, 69, 71, 72)
        val events = midis.mapIndexed { idx, midi -> note("u$idx", midi, idx * 0.5, Hand.RIGHT) }
        val result = FingeringAnalyzer.assignFingers(events)
        val fingers = midis.indices.map { result["u$it"] ?: -1 }
        assertEquals(listOf(1, 2, 3, 1, 2, 3, 4, 5), fingers)
        for (i in 1 until fingers.size) {
            assertNotEquals("Stepwise motion should never reuse the same finger", fingers[i - 1], fingers[i])
        }
    }

    @Test
    fun cMajorScaleDescendingRightHandUsesClassicFingerOver() {
        val midis = listOf(72, 71, 69, 67, 65, 64, 62, 60)
        val events = midis.mapIndexed { idx, midi -> note("d$idx", midi, idx * 0.5, Hand.RIGHT) }
        val result = FingeringAnalyzer.assignFingers(events)
        val fingers = midis.indices.map { result["d$it"] ?: -1 }
        assertEquals(listOf(5, 4, 3, 2, 1, 3, 2, 1), fingers)
    }

    @Test
    fun blackKeyDyadsAvoidThumbOnBlackKey() {
        val rhDyad = listOf(note("b1", 61, 0.0, Hand.RIGHT), note("b2", 62, 0.0, Hand.RIGHT)) // C#4, D4
        val rhRes = FingeringAnalyzer.assignFingers(rhDyad)
        assertNotEquals("RH thumb must not be placed on C#4", 1, rhRes["b1"])
        assertEquals(listOf(2, 3), listOf(rhRes["b1"], rhRes["b2"]))

        val lhDyad = listOf(note("l1", 60, 0.0, Hand.LEFT), note("l2", 61, 0.0, Hand.LEFT)) // C4, C#4
        val lhRes = FingeringAnalyzer.assignFingers(lhDyad)
        assertNotEquals("LH thumb must not be placed on C#4", 1, lhRes["l2"])
        assertEquals(listOf(3, 2), listOf(lhRes["l1"], lhRes["l2"]))
    }

    @Test
    fun triadInversionsReturnNaturalMonotonicFingerings() {
        val rhRoot = listOf(note("r1", 60, 0.0), note("r2", 64, 0.0), note("r3", 67, 0.0)) // C-E-G
        val rhRootRes = FingeringAnalyzer.assignFingers(rhRoot)
        assertEquals(listOf(1, 3, 5), listOf(rhRootRes["r1"], rhRootRes["r2"], rhRootRes["r3"]))

        val rhFirstInv = listOf(note("f1", 64, 0.0), note("f2", 67, 0.0), note("f3", 72, 0.0)) // E-G-C
        val rhFirstRes = FingeringAnalyzer.assignFingers(rhFirstInv)
        assertEquals(listOf(1, 2, 5), listOf(rhFirstRes["f1"], rhFirstRes["f2"], rhFirstRes["f3"]))

        val lhSecondInv = listOf(
            note("s1", 55, 0.0, Hand.LEFT),
            note("s2", 60, 0.0, Hand.LEFT),
            note("s3", 64, 0.0, Hand.LEFT)
        ) // G-C-E
        val lhSecondRes = FingeringAnalyzer.assignFingers(lhSecondInv)
        assertEquals(listOf(5, 2, 1), listOf(lhSecondRes["s1"], lhSecondRes["s2"], lhSecondRes["s3"]))
    }

    @Test
    fun allocateChordFingersRejectsCrossedHintsAndPreservesMonotonicOrder() {
        val rhCrossed = listOf("C4" to 60, "E4" to 64, "G4" to 67)
        val rhHints = mapOf("C4" to 3, "E4" to 1, "G4" to 5) // crossed!
        val rhAlloc = allocateChordFingers(rhCrossed, { rhHints[it] }, Hand.RIGHT)
        val rhPairs = rhAlloc.entries.sortedBy { it.value.second }
        assertEquals(listOf(1, 3, 5), rhPairs.map { it.key })

        val lhCrossed = listOf("C3" to 48, "E3" to 52, "G3" to 55)
        val lhHints = mapOf("C3" to 1, "E3" to 5, "G3" to 3) // crossed!
        val lhAlloc = allocateChordFingers(lhCrossed, { lhHints[it] }, Hand.LEFT)
        val lhPairs = lhAlloc.entries.sortedBy { it.value.second }
        assertEquals(listOf(5, 3, 1), lhPairs.map { it.key })
    }

    @Test
    fun smoothedHandPoseStaysStationaryAcrossFiveFingerPosition() {
        val keys = PianoKeyboardGeometry.buildKeys(21, 108)
        val keyMap = keys.associateBy { it.midi }
        val whiteKeySpan = keyMap.values.first { !it.isBlack }.widthFraction
        val pose = SmoothedHandPose(initialCenterMidi = 64f)

        // Prime hand on E4 (finger 3)
        updateSmoothedHandPose(pose, Hand.RIGHT, 64, mapOf(3 to 64), keyMap, 21, 108, 0.016f)
        val initialCenter = pose.centerXNorm

        val sequence = listOf(1 to 60, 2 to 62, 3 to 64, 4 to 65, 5 to 67)
        var maxDriftWhiteKeys = 0f
        for ((finger, midi) in sequence) {
            repeat(6) {
                updateSmoothedHandPose(pose, Hand.RIGHT, midi, mapOf(finger to midi), keyMap, 21, 108, 0.016f)
                val driftKeys = abs(pose.centerXNorm - initialCenter) / whiteKeySpan
                if (driftKeys > maxDriftWhiteKeys) maxDriftWhiteKeys = driftKeys
            }
        }

        assertTrue(
            "Palm should remain steady inside C-D-E-F-G 5-finger frame, drifted $maxDriftWhiteKeys white keys",
            maxDriftWhiteKeys < 0.20f
        )
    }

    @Test
    fun performanceEngineAnimatesManualMidiKeys() {
        val engine = PerformanceAnimationEngine()
        val state = PlaybackState(manualMidiKeys = setOf(64))
        val settings = PerformanceSettings()
        val frame = engine.stepFrame(state, currentBeat = 0.0, dtSec = 0.032f, settings = settings)
        assertTrue("Manual key E4 should activate right hand press", frame.rightSkeleton.fingers.values.any { it.isPressed && it.pressFrac > 0.01f && it.targetMidi == 64 })
        assertTrue("Manual key E4 should depress piano key", frame.keyPressDepths[64] > 0.05f)
    }
}
