package com.example.ui.performance3d

import com.example.audio.PlaybackState
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.midiNoteName
import com.example.ui.hands.Hand3DKinematics
import com.example.ui.hands.Hand3DSkeleton
import com.example.ui.hands.HandCalibrationDebugEntry
import com.example.ui.hands.SmoothedHandPose
import com.example.ui.hands.Vec3
import com.example.ui.hands.lerpVec3
import com.example.ui.hands.updateSmoothedHandPose
import com.example.ui.piano.KeyRect
import com.example.ui.piano.KeyboardRangePreset
import com.example.ui.piano.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class BodyKinematicsState(
    val pelvis: Vec3,
    val spineMid: Vec3,
    val neckBase: Vec3,
    val headCenter: Vec3,
    val headYawRad: Float,
    val headPitchRad: Float,
    val leftShoulder: Vec3,
    val rightShoulder: Vec3,
    val leftElbow: Vec3,
    val rightElbow: Vec3,
    val leftHip: Vec3,
    val rightHip: Vec3,
    val leftKnee: Vec3,
    val rightKnee: Vec3,
    val leftAnkle: Vec3,
    val rightAnkle: Vec3,
    val leftToe: Vec3,
    val rightToe: Vec3,
    val sustainPedalPress: Float,
    val sostenutoPedalPress: Float,
    val softPedalPress: Float,
    val torsoLeanX: Float,
    val torsoLeanZ: Float
)

data class FallingNoteVisual(
    val midi: Int,
    val hand: Hand,
    val beatsUntilHit: Float,
    val durationBeats: Float,
    val velocity: Int
)

data class PerformanceFrameState(
    val instrument: PianoInstrumentType,
    val keys: List<KeyRect>,
    val keyPressDepths: FloatArray, // indexed by midi 0..127
    val activeMidiHands: Map<Int, Hand>,
    val fallingNotes: List<FallingNoteVisual>,
    val leftSkeleton: Hand3DSkeleton,
    val rightSkeleton: Hand3DSkeleton,
    val body: BodyKinematicsState,
    val currentBeat: Double,
    val audiencePhase: Float = 0f,
    val applauseIntensity: Float = 0f,
    val calibrationEntries: List<HandCalibrationDebugEntry> = emptyList()
)

/**
 * Full-body MIDI-driven pianist animation engine synchronized strictly to PlaybackEngine's clock.
 * Computes 88-key press states, 3-pedal foot IK, 2-bone arm/elbow IK, subtle breathing/sway,
 * head gaze tracking, and delegates 10-finger articulated IK to Hand3DKinematics.
 */
class PerformanceAnimationEngine {

    val fullKeys: List<KeyRect> = PianoKeyboardGeometry.buildKeys(21, 108)
    private val keyMap: Map<Int, KeyRect> = fullKeys.associateBy { it.midi }

    private val leftPose = SmoothedHandPose(initialCenterMidi = 50f)
    private val rightPose = SmoothedHandPose(initialCenterMidi = 69f)
    private val keyDepths = FloatArray(128)
    private var sustainSmooth = 0f
    private var sostenutoSmooth = 0f
    private var softSmooth = 0f
    private var torsoLeanXSmooth = 0f
    private var headYawSmooth = 0f
    private var breathPhase = 0f
    private var audiencePhase = 0f
    private var applauseSmooth = 0f
    private var cachedScoreId: String? = null
    private var cachedEvents: List<PlaybackNoteEvent> = emptyList()
    private var cachedFingers: Map<String, Int> = emptyMap()
    private var lastFrameBeat = -1.0

    fun setResolvedPerformance(scoreId: String?, events: List<PlaybackNoteEvent>) {
        cachedScoreId = scoreId
        cachedEvents = events
        cachedFingers = if (events.isNotEmpty()) FingeringAnalyzer.assignFingers(events) else emptyMap()
        lastFrameBeat = -1.0
    }

    fun stepFrame(
        playbackState: PlaybackState,
        currentBeat: Double,
        dtSec: Float,
        settings: PerformanceSettings
    ): PerformanceFrameState {
        val dt = dtSec.coerceIn(0.004f, 0.05f)
        val isSeekJump = lastFrameBeat >= 0.0 && kotlin.math.abs(currentBeat - lastFrameBeat) > 1.5
        lastFrameBeat = currentBeat

        val animScale = settings.animationIntensity.coerceIn(0.2f, 1.5f)
        val bodyScale = settings.bodyMovementIntensity.coerceIn(0f, 1.5f)
        val transposeTotal = playbackState.transposeSemitones + playbackState.octaveShift * 12

        // Collect active sounding events strictly from the synchronized beat clock!
        val activeMidiHands = HashMap<Int, Hand>(16)
        val leftPressedByFinger = HashMap<Int, Int>(5)
        val rightPressedByFinger = HashMap<Int, Int>(5)
        val leftActiveEventByFinger = HashMap<Int, PlaybackNoteEvent>(5)
        val rightActiveEventByFinger = HashMap<Int, PlaybackNoteEvent>(5)
        val activeByMidi = BooleanArray(128)
        val lookaheadBeats = 6.0
        val fallingNotes = ArrayList<FallingNoteVisual>(48)

        val activeLeftEvents = ArrayList<Pair<PlaybackNoteEvent, Int>>(5)
        val activeRightEvents = ArrayList<Pair<PlaybackNoteEvent, Int>>(5)

        for (ev in cachedEvents) {
            val noteEnd = ev.startBeatGlobal + ev.durationBeats
            if (currentBeat >= ev.startBeatGlobal && currentBeat < noteEnd) {
                val soundedMidi = (ev.midiNumber + transposeTotal).coerceIn(21, 108)
                activeByMidi[soundedMidi] = true
                activeMidiHands[soundedMidi] = ev.hand
                if (ev.hand == Hand.LEFT) {
                    activeLeftEvents.add(ev to soundedMidi)
                } else {
                    activeRightEvents.add(ev to soundedMidi)
                }
            }
            if (noteEnd > currentBeat && ev.startBeatGlobal <= currentBeat + lookaheadBeats) {
                val soundedMidi = (ev.midiNumber + transposeTotal).coerceIn(21, 108)
                fallingNotes.add(
                    FallingNoteVisual(
                        midi = soundedMidi,
                        hand = ev.hand,
                        beatsUntilHit = (ev.startBeatGlobal - currentBeat).toFloat(),
                        durationBeats = ev.durationBeats.toFloat().coerceAtLeast(0.12f),
                        velocity = ev.velocity.coerceIn(20, 127)
                    )
                )
            }
        }

        // Collision-free chord finger assignment so no simultaneous note is ever dropped.
        val leftAlloc = allocateChordFingers(
            notes = activeLeftEvents,
            fingerHints = { ev -> (cachedFingers[ev.noteId] ?: playbackState.activeFingers[ev.noteId]) },
            hand = Hand.LEFT
        )
        for ((finger, pair) in leftAlloc) {
            leftPressedByFinger[finger] = pair.second
            leftActiveEventByFinger[finger] = pair.first
        }
        val rightAlloc = allocateChordFingers(
            notes = activeRightEvents,
            fingerHints = { ev -> (cachedFingers[ev.noteId] ?: playbackState.activeFingers[ev.noteId]) },
            hand = Hand.RIGHT
        )
        for ((finger, pair) in rightAlloc) {
            rightPressedByFinger[finger] = pair.second
            rightActiveEventByFinger[finger] = pair.first
        }
        // Include live manual key presses (touch / USB MIDI)
        for (m in playbackState.manualMidiKeys) {
            val cm = m.coerceIn(21, 108)
            activeByMidi[cm] = true
            activeMidiHands.putIfAbsent(cm, if (cm < 60) Hand.LEFT else Hand.RIGHT)
        }

        // Smooth physical key travel depth (fast attack ~18ms, natural damper release ~70ms)
        for (m in 21..108) {
            val target = if (activeByMidi[m]) 1f else 0f
            val k = if (isSeekJump) 1f else (if (target > keyDepths[m]) (dt * 28f) else (dt * 14f)).coerceIn(0f, 1f)
            keyDepths[m] += (target - keyDepths[m]) * k
        }

        // Compute context-aware palm center targets from active notes or nearest upcoming note
        val leftCenterMidi = resolveTargetCenterMidi(leftPressedByFinger, Hand.LEFT, currentBeat, transposeTotal, fallback = 50)
        val rightCenterMidi = resolveTargetCenterMidi(rightPressedByFinger, Hand.RIGHT, currentBeat, transposeTotal, fallback = 69)

        val poseDt = if (isSeekJump) 0.14f else dt * animScale
        val handScale = settings.handSizeScale.coerceIn(0.85f, 1.32f)
        updateSmoothedHandPose(
            pose = leftPose,
            hand = Hand.LEFT,
            targetCenterMidi = leftCenterMidi,
            pressedFingerToMidi = leftPressedByFinger,
            keyMap = keyMap,
            minMidi = 21,
            maxMidi = 108,
            dtSec = poseDt,
            handSizeScale = handScale
        )
        updateSmoothedHandPose(
            pose = rightPose,
            hand = Hand.RIGHT,
            targetCenterMidi = rightCenterMidi,
            pressedFingerToMidi = rightPressedByFinger,
            keyMap = keyMap,
            minMidi = 21,
            maxMidi = 108,
            dtSec = poseDt,
            handSizeScale = handScale
        )

        val leftSkel = Hand3DKinematics.solveHandSkeleton(Hand.LEFT, leftPose, leftPressedByFinger, fullKeys, keyMap, handScale)
        val rightSkel = Hand3DKinematics.solveHandSkeleton(Hand.RIGHT, rightPose, rightPressedByFinger, fullKeys, keyMap, handScale)

        val calibrationEntries = if (settings.showCalibrationDebug) {
            buildList(10) {
                for ((finger, midi) in leftPressedByFinger.entries.sortedBy { it.key }) {
                    val chain = leftSkel.fingers[finger] ?: continue
                    val err = (chain.tip - chain.targetTip).length()
                    val ev = leftActiveEventByFinger[finger]
                    add(
                        HandCalibrationDebugEntry(
                            hand = Hand.LEFT,
                            finger = finger,
                            midi = midi,
                            keyName = midiNoteName(midi),
                            targetPos = chain.targetTip,
                            actualTip = chain.tip,
                            errorWorldUnits = err,
                            spanWhiteKeys = leftSkel.activeSpanWhiteKeys,
                            wristPos = leftSkel.wristCenter,
                            onsetBeat = ev?.startBeatGlobal ?: currentBeat,
                            releaseBeat = ev?.let { it.startBeatGlobal + it.durationBeats } ?: currentBeat,
                            confidence = (1f - err / 0.08f).coerceIn(0f, 1f)
                        )
                    )
                }
                for ((finger, midi) in rightPressedByFinger.entries.sortedBy { it.key }) {
                    val chain = rightSkel.fingers[finger] ?: continue
                    val err = (chain.tip - chain.targetTip).length()
                    val ev = rightActiveEventByFinger[finger]
                    add(
                        HandCalibrationDebugEntry(
                            hand = Hand.RIGHT,
                            finger = finger,
                            midi = midi,
                            keyName = midiNoteName(midi),
                            targetPos = chain.targetTip,
                            actualTip = chain.tip,
                            errorWorldUnits = err,
                            spanWhiteKeys = rightSkel.activeSpanWhiteKeys,
                            wristPos = rightSkel.wristCenter,
                            onsetBeat = ev?.startBeatGlobal ?: currentBeat,
                            releaseBeat = ev?.let { it.startBeatGlobal + it.durationBeats } ?: currentBeat,
                            confidence = (1f - err / 0.08f).coerceIn(0f, 1f)
                        )
                    )
                }
            }
        } else {
            emptyList()
        }

        // Smooth pedals (only animate when MIDI CC64/66/67 or manual pedal active!)
        val pedalLerp = (dt * 14f).coerceIn(0f, 1f)
        sustainSmooth += ((if (playbackState.sustainPedal) 1f else 0f) - sustainSmooth) * pedalLerp
        sostenutoSmooth += ((if (playbackState.sostenutoPedal) 1f else 0f) - sostenutoSmooth) * pedalLerp
        softSmooth += ((if (playbackState.softPedal) 1f else 0f) - softSmooth) * pedalLerp

        // Natural upper-body tracking + breathing (never exaggerated dancing)
        val isGrand = settings.instrument == PianoInstrumentType.GRAND_PIANO
        val benchZ = if (isGrand) 1.72f else 1.70f
        val benchY = -0.34f
        val activeCentroidX = (leftSkel.wristCenter.x + rightSkel.wristCenter.x) * 0.5f
        val targetLeanX = (activeCentroidX * 0.20f * bodyScale).coerceIn(-0.30f, 0.30f)
        torsoLeanXSmooth += (targetLeanX - torsoLeanXSmooth) * (dt * 4.5f).coerceIn(0f, 1f)
        val targetHeadYaw = (activeCentroidX * 0.16f * bodyScale).coerceIn(-0.32f, 0.32f)
        headYawSmooth += (targetHeadYaw - headYawSmooth) * (dt * 5.0f).coerceIn(0f, 1f)

        if (playbackState.isPlaying) {
            breathPhase = (breathPhase + dt * 1.9f) % (2f * PI.toFloat())
        }
        audiencePhase = (audiencePhase + dt * 1.15f) % (2f * PI.toFloat())
        val totalBeats = playbackState.totalBeats.coerceAtLeast(0.0)
        val atPerformanceEnd = totalBeats > 2.0 && currentBeat >= totalBeats - 0.18 && !playbackState.isPlaying
        val applauseTarget = if (settings.audienceCheerActive || (settings.audienceApplauseEnabled && atPerformanceEnd)) 1f else 0f
        applauseSmooth += (applauseTarget - applauseSmooth) * (dt * 4.2f).coerceIn(0f, 1f)
        val phraseSway = if (playbackState.isPlaying) sin(breathPhase * 0.65f) * 0.030f * bodyScale else 0f
        val breathLift = sin(breathPhase) * 0.012f * bodyScale
        val leanForwardZ = (0.16f + (if (playbackState.isPlaying) 0.04f else 0f)) * bodyScale.coerceAtLeast(0.3f)

        val pelvis = Vec3(torsoLeanXSmooth * 0.28f, benchY + 0.14f, benchZ)
        val spineMid = Vec3(torsoLeanXSmooth * 0.62f + phraseSway * 0.45f, benchY + 0.72f + breathLift * 0.5f, benchZ - leanForwardZ * 0.58f)
        val neckBase = Vec3(torsoLeanXSmooth + phraseSway, benchY + 1.26f + breathLift, benchZ - leanForwardZ * 1.0f)
        val headCenter = Vec3(neckBase.x + phraseSway * 0.22f, neckBase.y + 0.34f, neckBase.z - 0.05f)

        val shoulderHalfW = 0.50f * settings.character.shoulderScale
        val leftShoulder = Vec3(neckBase.x - shoulderHalfW, neckBase.y - 0.08f, neckBase.z + 0.03f)
        val rightShoulder = Vec3(neckBase.x + shoulderHalfW, neckBase.y - 0.08f, neckBase.z + 0.03f)

        // Two-bone analytic arm IK keeping elbows comfortably beside ribs (no zombie straight-out reach!)
        val leftElbow = solveElbowIk(
            shoulder = leftShoulder,
            wrist = leftSkel.wristCenter,
            upperLen = 0.74f,
            lowerLen = 0.74f,
            poleDir = Vec3(-0.62f, -0.76f, 0.22f).normalized()
        )
        val rightElbow = solveElbowIk(
            shoulder = rightShoulder,
            wrist = rightSkel.wristCenter,
            upperLen = 0.74f,
            lowerLen = 0.74f,
            poleDir = Vec3(0.62f, -0.76f, 0.22f).normalized()
        )

        // Seated legs + feet grounded solidly right over the sustain & soft pedals
        val leftHip = pelvis + Vec3(-0.24f, -0.02f, -0.06f)
        val rightHip = pelvis + Vec3(0.24f, -0.02f, -0.06f)
        val leftKnee = Vec3(-0.30f, -0.28f, benchZ - 0.86f)
        val rightKnee = Vec3(0.28f, -0.28f, benchZ - 0.86f)
        val pedalBaseY = -1.24f
        val pedalZ = if (isGrand) 0.04f else 0.06f

        val leftAnkle = Vec3(-0.26f, pedalBaseY + 0.11f - softSmooth * 0.025f, pedalZ + 0.56f)
        val rightAnkle = Vec3(0.24f, pedalBaseY + 0.11f - sustainSmooth * 0.025f, pedalZ + 0.56f)
        val leftToe = Vec3(-0.22f, pedalBaseY + 0.055f - softSmooth * 0.06f, pedalZ - 0.04f)
        val rightToe = Vec3(0.20f, pedalBaseY + 0.055f - sustainSmooth * 0.06f, pedalZ - 0.04f)

        return PerformanceFrameState(
            instrument = settings.instrument,
            keys = fullKeys,
            keyPressDepths = keyDepths.copyOf(),
            activeMidiHands = activeMidiHands,
            fallingNotes = fallingNotes,
            leftSkeleton = leftSkel,
            rightSkeleton = rightSkel,
            body = BodyKinematicsState(
                pelvis = pelvis,
                spineMid = spineMid,
                neckBase = neckBase,
                headCenter = headCenter,
                headYawRad = headYawSmooth,
                headPitchRad = 0.24f + sin(breathPhase * 0.5f) * 0.025f * bodyScale,
                leftShoulder = leftShoulder,
                rightShoulder = rightShoulder,
                leftElbow = leftElbow,
                rightElbow = rightElbow,
                leftHip = leftHip,
                rightHip = rightHip,
                leftKnee = leftKnee,
                rightKnee = rightKnee,
                leftAnkle = leftAnkle,
                rightAnkle = rightAnkle,
                leftToe = leftToe,
                rightToe = rightToe,
                sustainPedalPress = sustainSmooth,
                sostenutoPedalPress = sostenutoSmooth,
                softPedalPress = softSmooth,
                torsoLeanX = torsoLeanXSmooth,
                torsoLeanZ = leanForwardZ
            ),
            currentBeat = currentBeat,
            audiencePhase = audiencePhase,
            applauseIntensity = applauseSmooth,
            calibrationEntries = calibrationEntries
        )
    }

    /**
     * Exact two-bone law-of-cosines IK solver placing the elbow naturally along poleDir.
     */
    private fun solveElbowIk(
        shoulder: Vec3,
        wrist: Vec3,
        upperLen: Float,
        lowerLen: Float,
        poleDir: Vec3
    ): Vec3 {
        val diff = wrist - shoulder
        val rawDist = diff.length().coerceAtLeast(0.05f)
        val maxReach = (upperLen + lowerLen) * 0.985f
        val d = rawDist.coerceIn(0.18f, maxReach)
        val dir = diff.normalized()
        val cosAngle = ((upperLen * upperLen + d * d - lowerLen * lowerLen) / (2f * upperLen * d))
            .coerceIn(-1f, 1f)
        val sinAngle = sqrt((1f - cosAngle * cosAngle).coerceAtLeast(0f))
        // Orthogonalize pole direction relative to shoulder->wrist axis
        val proj = dir * poleDir.dot(dir)
        val perp = (poleDir - proj).let {
            if (it.length() < 1e-4f) Vec3(0f, -1f, 0f) else it.normalized()
        }
        return shoulder + dir * (cosAngle * upperLen) + perp * (sinAngle * upperLen)
    }

    private fun resolveTargetCenterMidi(
        pressedFingerToMidi: Map<Int, Int>,
        hand: Hand,
        currentBeat: Double,
        transposeTotal: Int,
        fallback: Int
    ): Int {
        if (pressedFingerToMidi.isNotEmpty()) {
            return pressedFingerToMidi.values.average().toInt().coerceIn(21, 108)
        }
        val upcoming = cachedEvents.firstOrNull {
            it.hand == hand && it.startBeatGlobal >= currentBeat && it.startBeatGlobal <= currentBeat + 4.0
        }
        return if (upcoming != null) {
            (upcoming.midiNumber + transposeTotal).coerceIn(21, 108)
        } else {
            fallback
        }
    }
}

/**
 * Deterministic collision-free chord finger allocation for a single hand.
 * Sorts simultaneous sounding notes low-to-high pitch so fingers never cross or get dropped
 * when the fingering analyzer assigns the same finger index to two notes in a chord.
 * Returns a map from unique finger number (1..5) to the assigned item.
 */
internal fun <T> allocateChordFingers(
    notes: List<Pair<T, Int>>,
    fingerHints: (T) -> Int?,
    hand: Hand
): Map<Int, Pair<T, Int>> {
    if (notes.isEmpty()) return emptyMap()
    val sorted = notes.sortedBy { it.second }.take(5)
    val result = LinkedHashMap<Int, Pair<T, Int>>(sorted.size)
    if (sorted.size == 1) {
        val item = sorted[0]
        val hint = (fingerHints(item.first) ?: 3).coerceIn(1, 5)
        result[hint] = item
        return result
    }

    // Try honoring non-colliding fingering hints first.
    val used = BooleanArray(6)
    val unmatched = ArrayList<Pair<T, Int>>()
    for (item in sorted) {
        val hint = fingerHints(item.first)?.coerceIn(1, 5)
        if (hint != null && !used[hint]) {
            used[hint] = true
            result[hint] = item
        } else {
            unmatched.add(item)
        }
    }
    if (unmatched.isEmpty()) return result

    // Check anatomical ordering consistency: if hints crossed or collided, assign clean ordered spread.
    val orderedFingers = if (hand == Hand.LEFT) {
        when (sorted.size) {
            2 -> listOf(5, 1)
            3 -> listOf(5, 3, 1)
            4 -> listOf(5, 3, 2, 1)
            else -> listOf(5, 4, 3, 2, 1)
        }
    } else {
        when (sorted.size) {
            2 -> listOf(1, 5)
            3 -> listOf(1, 3, 5)
            4 -> listOf(1, 2, 3, 5)
            else -> listOf(1, 2, 3, 4, 5)
        }
    }

    val freePool = (1..5).filter { !used[it] }
    val needFallback = unmatched.isNotEmpty() && freePool.size < unmatched.size
    if (needFallback) {
        result.clear()
        for (i in sorted.indices) {
            result[orderedFingers[i]] = sorted[i]
        }
        return result
    }

    // Prefer nearest available finger following natural low-to-high pitch progression.
    val sortedPool = if (hand == Hand.LEFT) freePool.sortedDescending() else freePool.sorted()
    unmatched.forEachIndexed { i, item ->
        result[sortedPool[i]] = item
    }
    return result
}

