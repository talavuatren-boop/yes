package com.example

import com.example.audio.PlaybackState
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.midiNoteName
import com.example.ui.hands.Hand3DKinematics
import com.example.ui.hands.Hand3DSkeleton
import com.example.ui.hands.SmoothedHandPose
import com.example.ui.hands.Vec3
import com.example.ui.hands.updateSmoothedHandPose
import com.example.ui.performance3d.PerformanceAnimationEngine
import com.example.ui.performance3d.PerformanceSettings
import com.example.ui.piano.KeyRect
import com.example.ui.piano.PianoKeyboardGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PianoHandKinematicsCalibrationTest {

    private val fullKeys: List<KeyRect> = PianoKeyboardGeometry.buildKeys(21, 108)
    private val keyMap: Map<Int, KeyRect> = fullKeys.associateBy { it.midi }
    private val whiteKeyWorldW: Float =
        (fullKeys.first { !it.isBlack }.widthFraction * Hand3DKinematics.KEYBED_WIDTH)

    private fun ev(
        id: String,
        midi: Int,
        start: Double,
        dur: Double = 1.0,
        hand: Hand = Hand.RIGHT
    ): PlaybackNoteEvent = PlaybackNoteEvent(
        noteId = id,
        midiNumber = midi,
        startBeatGlobal = start,
        durationBeats = dur,
        hand = hand,
        velocity = 90,
        measureIndex = (start / 4.0).toInt(),
        pitchLabel = midiNoteName(midi)
    )

    private fun keyCenterWorldX(midi: Int): Float {
        val k = keyMap.getValue(midi)
        return Hand3DKinematics.normXToWorldX(k.xFraction + k.widthFraction * 0.5f)
    }

    private fun solveSettled(
        hand: Hand,
        pressedFingerToMidi: Map<Int, Int>,
        handSizeScale: Float = 1.0f,
        steps: Int = 28
    ): Hand3DSkeleton {
        val avgMidi = if (pressedFingerToMidi.isNotEmpty()) {
            pressedFingerToMidi.values.average().toFloat()
        } else {
            if (hand == Hand.LEFT) 50f else 69f
        }
        val pose = SmoothedHandPose(avgMidi)
        repeat(steps) {
            updateSmoothedHandPose(
                pose = pose,
                hand = hand,
                targetCenterMidi = avgMidi.toInt().coerceIn(21, 108),
                pressedFingerToMidi = pressedFingerToMidi,
                keyMap = keyMap,
                minMidi = 21,
                maxMidi = 108,
                dtSec = 0.033f,
                handSizeScale = handSizeScale
            )
        }
        return Hand3DKinematics.solveHandSkeleton(hand, pose, pressedFingerToMidi, fullKeys, keyMap, handSizeScale)
    }

    private fun assertNoNaN(v: Vec3, label: String) {
        assertFalse("$label.x is NaN", v.x.isNaN())
        assertFalse("$label.y is NaN", v.y.isNaN())
        assertFalse("$label.z is NaN", v.z.isNaN())
        assertTrue("$label.x is Inf", v.x.isFinite())
        assertTrue("$label.y is Inf", v.y.isFinite())
        assertTrue("$label.z is Inf", v.z.isFinite())
    }

    private fun assertSkeletonValid(s: Hand3DSkeleton) {
        assertNoNaN(s.wristCenter, "wrist")
        for (f in 1..5) {
            val ch = s.fingers.getValue(f)
            assertNoNaN(ch.mcp, "mcp$f")
            assertNoNaN(ch.pip, "pip$f")
            assertNoNaN(ch.dip, "dip$f")
            assertNoNaN(ch.tip, "tip$f")
            assertNoNaN(ch.targetTip, "targetTip$f")
        }
    }

    private fun phalanxSum(s: Hand3DSkeleton, finger: Int): Float {
        val c = s.fingers.getValue(finger)
        return (c.pip - c.mcp).length() + (c.dip - c.pip).length() + (c.tip - c.dip).length()
    }

    // 1. Consecutive C4–C5 notes stay compact and hit exact key centers
    @Test
    fun case01_consecutiveC4ToC5_compactSpanAndExactKeyCenter() {
        val notes = listOf(60, 62, 64, 65, 67, 69, 71, 72) // C4..C5
        val events = notes.mapIndexed { i, midi -> ev("c4c5_$i", midi, i * 0.5, 0.45, Hand.RIGHT) }
        val fingers = FingeringAnalyzer.assignFingers(events)
        val pose = SmoothedHandPose(60f)

        for (e in events) {
            val f = fingers.getValue(e.noteId)
            assertTrue("Finger must be 1..5", f in 1..5)
            val pressed = mapOf(f to e.midiNumber)
            repeat(20) {
                updateSmoothedHandPose(pose, Hand.RIGHT, e.midiNumber, pressed, keyMap, 21, 108, 0.03f, 1.0f)
            }
            val skel = Hand3DKinematics.solveHandSkeleton(Hand.RIGHT, pose, pressed, fullKeys, keyMap, 1.0f)
            assertSkeletonValid(skel)
            val tip = skel.fingers.getValue(f).tip
            val expectedX = keyCenterWorldX(e.midiNumber)
            assertTrue(
                "RH F$f on ${e.pitchLabel} missed key X: got=${tip.x} expected=$expectedX",
                abs(tip.x - expectedX) < 0.015f
            )
            assertTrue(
                "Hand splayed too wide (${skel.activeSpanWhiteKeys}k) on single note ${e.pitchLabel}",
                skel.activeSpanWhiteKeys <= 5.2f
            )
        }
    }

    // 2. Intervals 2nd..6th receive ergonomic fingers (never 1-4 for a 2nd!)
    @Test
    fun case02_intervals2ndTo6th_ergonomicFingering() {
        val tests = listOf(
            listOf(60, 62) to listOf(1, 2), // C4-D4 (2nd)
            listOf(60, 64) to listOf(1, 3), // C4-E4 (3rd)
            listOf(60, 65) to listOf(1, 4), // C4-F4 (4th)
            listOf(60, 67) to listOf(1, 5), // C4-G4 (5th)
            listOf(60, 69) to listOf(1, 5)  // C4-A4 (6th)
        )
        for ((pitches, expected) in tests) {
            val chord = pitches.mapIndexed { idx, m -> ev("iv_${pitches.first()}_${pitches.last()}_$idx", m, 0.0, 1.0, Hand.RIGHT) }
            val assigned = FingeringAnalyzer.assignFingers(chord)
            val got = chord.map { assigned.getValue(it.noteId) }
            assertEquals("Interval $pitches fingering mismatch", expected, got)
        }
    }

    // 3. Wide spans 8th..12th stay within anatomical cap & keep bone lengths constant
    @Test
    fun case03_wideSpans8thTo12th_capAndConstantBoneLengths() {
        val restSkel = solveSettled(Hand.RIGHT, mapOf(1 to 60), handSizeScale = 1.0f)
        val restBoneLens = (1..5).associateWith { phalanxSum(restSkel, it) }

        val intervals = listOf(
            60 to 72, // 8th (C4-C5)
            60 to 74, // 9th
            60 to 76, // 10th
            60 to 77, // 11th
            60 to 79  // 12th (C4-G5)
        )
        for ((lo, hi) in intervals) {
            val skel = solveSettled(Hand.RIGHT, mapOf(1 to lo, 5 to hi), handSizeScale = 1.0f)
            assertSkeletonValid(skel)
            assertTrue(
                "Span ${skel.activeSpanWhiteKeys} exceeded max ${skel.maxAllowedSpanWhiteKeys} on $lo..$hi",
                skel.activeSpanWhiteKeys <= skel.maxAllowedSpanWhiteKeys + 0.05f
            )
            for (f in 1..5) {
                val lenNow = phalanxSum(skel, f)
                val lenRest = restBoneLens.getValue(f)
                assertTrue(
                    "Bone stretching detected on F$f ($lo..$hi): $lenNow vs $lenRest",
                    abs(lenNow - lenRest) < 0.02f
                )
            }
        }
    }

    // 4. Triads & 4-note chords receive monotonic unique ergonomic fingers
    @Test
    fun case04_triadsAndFourNoteChords_uniqueMonotonicFingering() {
        val cluster = listOf(ev("cl0", 60, 0.0), ev("cl1", 62, 0.0), ev("cl2", 64, 0.0))
        val clusterF = FingeringAnalyzer.assignFingers(cluster).let { m -> cluster.map { m.getValue(it.noteId) } }
        assertEquals(listOf(1, 2, 3), clusterF)

        val triad = listOf(ev("tr0", 60, 0.0), ev("tr1", 64, 0.0), ev("tr2", 67, 0.0))
        val triadF = FingeringAnalyzer.assignFingers(triad).let { m -> triad.map { m.getValue(it.noteId) } }
        assertEquals(listOf(1, 3, 5), triadF)

        val seventh = listOf(ev("s0", 60, 0.0), ev("s1", 64, 0.0), ev("s2", 67, 0.0), ev("s3", 71, 0.0))
        val seventhF = FingeringAnalyzer.assignFingers(seventh).let { m -> seventh.map { m.getValue(it.noteId) } }
        assertEquals(4, seventhF.toSet().size)
        assertTrue("4-note chord fingers must be strictly ascending: $seventhF", seventhF.zipWithNext().all { (a, b) -> a < b })
    }

    // 5. Ascending & descending C-major scales assign valid 1..5 fingers
    @Test
    fun case05_ascendingAndDescendingCMajorScale() {
        val up = listOf(60, 62, 64, 65, 67, 69, 71, 72)
        val down = up.reversed().drop(1)
        val events = (up + down).mapIndexed { i, midi -> ev("sc_$i", midi, i * 0.25, 0.22, Hand.RIGHT) }
        val assigned = FingeringAnalyzer.assignFingers(events)
        assertEquals(events.size, assigned.size)
        for (e in events) {
            val f = assigned.getValue(e.noteId)
            assertTrue("Scale finger out of range: $f", f in 1..5)
        }
        // Adjacent repeated transitions should not collapse everything onto a single finger
        val used = assigned.values.toSet()
        assertTrue("Scale should utilize multiple fingers, got $used", used.size >= 4)
    }

    // 6. Fast arpeggios stay valid, compact, and reach keys cleanly
    @Test
    fun case06_fastArpeggio_reachesTargetsWithoutNaN() {
        val arp = listOf(60, 64, 67, 72, 67, 64, 60)
        val events = arp.mapIndexed { i, m -> ev("ar_$i", m, i * 0.125, 0.12, Hand.RIGHT) }
        val assigned = FingeringAnalyzer.assignFingers(events)
        val engine = PerformanceAnimationEngine()
        engine.setResolvedPerformance("arp", events)

        for (i in events.indices) {
            val e = events[i]
            val frame = engine.stepFrame(
                PlaybackState(isPlaying = true, totalBeats = 4.0),
                e.startBeatGlobal + 0.02,
                0.033f,
                PerformanceSettings(showCalibrationDebug = true)
            )
            assertSkeletonValid(frame.rightSkeleton)
            assertTrue("Expected calibration entry at beat ${e.startBeatGlobal}", frame.calibrationEntries.isNotEmpty())
            val f = assigned.getValue(e.noteId)
            val chain = frame.rightSkeleton.fingers.getValue(f)
            assertNoNaN(chain.tip, "arp_tip_$i")
        }
    }

    // 7. Close two-hand voicings (LH B3 / RH C4) preserve hand ordering & wrist separation
    @Test
    fun case07_closeTwoHandPlaying_lhB3RhC4() {
        val left = solveSettled(Hand.LEFT, mapOf(1 to 59))  // B3
        val right = solveSettled(Hand.RIGHT, mapOf(1 to 60)) // C4
        assertSkeletonValid(left)
        assertSkeletonValid(right)
        assertTrue("LH B3 wrist should stay left of RH C4 wrist", left.wristCenter.x < right.wristCenter.x)
        assertTrue("LH thumb X < RH thumb X", left.fingers.getValue(1).tip.x < right.fingers.getValue(1).tip.x)
    }

    // 8. Hand crossing (LH above RH pitch range) stays anatomically valid
    @Test
    fun case08_handCrossing_lhAboveRh() {
        val leftHigh = solveSettled(Hand.LEFT, mapOf(3 to 76)) // E5 with LH
        val rightLow = solveSettled(Hand.RIGHT, mapOf(3 to 52)) // E3 with RH
        assertSkeletonValid(leftHigh)
        assertSkeletonValid(rightLow)
        assertTrue("Crossed LH thumb/middle hits E5 key", abs(leftHigh.fingers.getValue(3).tip.x - keyCenterWorldX(76)) < 0.02f)
        assertTrue("Crossed RH middle hits E3 key", abs(rightLow.fingers.getValue(3).tip.x - keyCenterWorldX(52)) < 0.02f)
    }

    // 9. Large leap (C4 -> C6) relocates wrist X cleanly without stretching fingers
    @Test
    fun case09_largeLeap_c4ToC6_relocatesWrist() {
        val pose = SmoothedHandPose(60f)
        repeat(20) {
            updateSmoothedHandPose(pose, Hand.RIGHT, 60, mapOf(1 to 60), keyMap, 21, 108, 0.03f, 1.0f)
        }
        val before = Hand3DKinematics.solveHandSkeleton(Hand.RIGHT, pose, mapOf(1 to 60), fullKeys, keyMap, 1.0f)
        val beforeLen = phalanxSum(before, 1)

        repeat(40) {
            updateSmoothedHandPose(pose, Hand.RIGHT, 84, mapOf(5 to 84), keyMap, 21, 108, 0.033f, 1.0f)
        }
        val after = Hand3DKinematics.solveHandSkeleton(Hand.RIGHT, pose, mapOf(5 to 84), fullKeys, keyMap, 1.0f)
        val afterLen = phalanxSum(after, 1)

        assertTrue("Wrist must travel right for C4->C6 leap", after.wristCenter.x > before.wristCenter.x + 0.8f)
        assertTrue("Finger bone length must stay constant after leap", abs(afterLen - beforeLen) < 0.02f)
    }

    // 10. Extreme beyond-reach interval (14th C3-B4) clamps strictly to max span
    @Test
    fun case10_beyondReachInterval_clampsToMaxAnatomicalSpan() {
        val skelSmall = solveSettled(Hand.RIGHT, mapOf(1 to 48, 5 to 71), handSizeScale = 0.85f)
        val skelLarge = solveSettled(Hand.RIGHT, mapOf(1 to 48, 5 to 71), handSizeScale = 1.18f)
        assertSkeletonValid(skelSmall)
        assertSkeletonValid(skelLarge)

        assertTrue(
            "Small hand exceeded cap: ${skelSmall.activeSpanWhiteKeys} > ${skelSmall.maxAllowedSpanWhiteKeys}",
            skelSmall.activeSpanWhiteKeys <= skelSmall.maxAllowedSpanWhiteKeys + 0.05f
        )
        assertTrue(
            "Large hand exceeded cap: ${skelLarge.activeSpanWhiteKeys} > ${skelLarge.maxAllowedSpanWhiteKeys}",
            skelLarge.activeSpanWhiteKeys <= skelLarge.maxAllowedSpanWhiteKeys + 0.05f
        )
        assertTrue("Configurable hand size should scale max span", skelLarge.maxAllowedSpanWhiteKeys > skelSmall.maxAllowedSpanWhiteKeys)
        assertTrue("Span in world units matches whiteKeyWorldW scale", whiteKeyWorldW > 0.05f)
    }

    // Bonus calibration check: thumb on black key (C#4 / F#4) slides wrist forward & reaches Z cleanly
    @Test
    fun thumbOnBlackKey_slidesWristForwardAndReachesTarget() {
        val onWhite = solveSettled(Hand.RIGHT, mapOf(1 to 60)) // C4
        val onBlack = solveSettled(Hand.RIGHT, mapOf(1 to 61)) // C#4
        assertSkeletonValid(onWhite)
        assertSkeletonValid(onBlack)

        assertTrue("Wrist should slide forward (-Z) for thumb on black key", onBlack.wristCenter.z < onWhite.wristCenter.z - 0.10f)
        val thumb = onBlack.fingers.getValue(1)
        val errZ = abs(thumb.tip.z - thumb.targetTip.z)
        assertTrue("Thumb on C#4 missed target Z by $errZ", errZ < 0.02f)
        val errX = abs(thumb.tip.x - keyCenterWorldX(61))
        assertTrue("Thumb on C#4 missed target X by $errX", errX < 0.015f)
    }

    @Test
    fun blackKeyPress_ridesOnTopOfRaisedBlackKeyAndStaysInVisibleZone() {
        val whiteSkel = solveSettled(Hand.RIGHT, mapOf(2 to 60)) // C4 white
        val blackSingle = solveSettled(Hand.RIGHT, mapOf(3 to 66)) // F#4 black
        val blackChord = solveSettled(Hand.RIGHT, mapOf(1 to 61, 3 to 66, 5 to 70)) // C#4-F#4-A#4

        val depressedBlackTopY = Hand3DKinematics.BLACK_KEY_TOP_Y - Hand3DKinematics.BLACK_KEY_PRESS_DIP_Y
        val whiteTipY = whiteSkel.fingers.getValue(2).tip.y

        for ((label, skel, mapping) in listOf(
            Triple("F#4 single", blackSingle, mapOf(3 to 66)),
            Triple("F# maj chord", blackChord, mapOf(1 to 61, 3 to 66, 5 to 70))
        )) {
            assertSkeletonValid(skel)
            for ((f, midi) in mapping) {
                val ch = skel.fingers.getValue(f)
                assertTrue(
                    "$label F$f tip.y (${ch.tip.y}) sank below depressed black key top ($depressedBlackTopY)",
                    ch.tip.y >= depressedBlackTopY
                )
                assertTrue(
                    "$label F$f tip.y (${ch.tip.y}) floated too high above black key",
                    ch.tip.y <= Hand3DKinematics.BLACK_KEY_TOP_Y + ch.tipRadius
                )
                assertTrue(
                    "$label F$f on black key (${ch.tip.y}) should ride well above white key tip ($whiteTipY)",
                    ch.tip.y > whiteTipY + 0.055f
                )
                assertTrue(
                    "$label F$f tip.z (${ch.tip.z}) outside visible black-key range [${Hand3DKinematics.BLACK_KEY_Z_BACK}, ${Hand3DKinematics.BLACK_KEY_Z_FRONT}]",
                    ch.tip.z in (Hand3DKinematics.BLACK_KEY_Z_BACK + 0.04f)..(Hand3DKinematics.BLACK_KEY_Z_FRONT - 0.03f)
                )
                assertTrue(
                    "$label F$f missed black key X center",
                    abs(ch.tip.x - keyCenterWorldX(midi)) < 0.015f
                )
            }
        }
    }
}
