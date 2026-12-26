package com.example.ui.hands

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.audio.HandPlaybackMode
import com.example.music.model.Hand
import com.example.music.model.MeasureTimeline
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.midiNoteName
import com.example.ui.piano.KeyRect
import com.example.ui.theme.AppGuiMode
import com.example.ui.theme.FallingNotePalette
import com.example.ui.theme.LuxuryNoirPalette
import com.example.ui.theme.StudioMonoFont
import kotlin.math.*

enum class HandViewMode(val label: String) {
    MODE_3D("3D Stage"),
    MODE_2D("2D Top")
}

/**
 * Hand styles selectable in Settings (all rendered with the unified anatomical overhead engine;
 * the legacy photo cutout rig has been retired).
 */
enum class HandSkinPreset(
    val label: String,
    val subtitle: String,
    val alpha: Float,
    val highlightColor: Color,
    val midColor: Color,
    val shadowColor: Color,
    val nailColor: Color,
    val outlineColor: Color,
    val outlineWidth: Float,
    val showNails: Boolean,
    val santaCuff: Boolean = false,
    val noirCuff: Boolean = false,
    val concertCuff: Boolean = false,
    val is3DSculpted: Boolean = false
) {
    STUDIO_3D(
        label = "3D Studio",
        subtitle = "Mặc định · Tay người 3D chân thực",
        alpha = 1f,
        highlightColor = Color(0xFFFDE6D4),
        midColor = Color(0xFFE7BA9B),
        shadowColor = Color(0xFFB57C5D),
        nailColor = Color(0xFFFFF3EC),
        outlineColor = Color(0xFF6B4634).copy(alpha = 0.25f),
        outlineWidth = 0.9f,
        showNails = true,
        concertCuff = true,
        is3DSculpted = true
    ),
    NOEL_FESTIVE(
        label = "Noel Festive",
        subtitle = "Găng trắng, lông cừu & áo đỏ",
        alpha = 1f,
        highlightColor = Color(0xFFFFFFFF),
        midColor = Color(0xFFF3F4F9),
        shadowColor = Color(0xFFD2D6E6),
        nailColor = Color.Transparent,
        outlineColor = Color(0xFF23202A),
        outlineWidth = 1.85f,
        showNails = false,
        santaCuff = true,
        is3DSculpted = false
    ),
    NOIR_SILK(
        label = "Noir Silk",
        subtitle = "Găng lụa đen & viền vàng",
        alpha = 1f,
        highlightColor = Color(0xFF3E4456),
        midColor = Color(0xFF1F232E),
        shadowColor = Color(0xFF0D0F15),
        nailColor = Color.Transparent,
        outlineColor = Color(0xFF565E73).copy(alpha = 0.85f),
        outlineWidth = 1.3f,
        showNails = false,
        noirCuff = true,
        is3DSculpted = true
    ),
    CRYSTAL_3D(
        label = "Crystal 3D",
        subtitle = "Thạch anh trong suốt 3D",
        alpha = 0.78f,
        highlightColor = Color(0xFFF7FAFF),
        midColor = Color(0xFFBDCAE0),
        shadowColor = Color(0xFF6A7D9E),
        nailColor = Color(0xFFFFFFFF),
        outlineColor = Color(0xFFE4EEFF).copy(alpha = 0.65f),
        outlineWidth = 1.25f,
        showNails = true,
        concertCuff = true,
        is3DSculpted = true
    )
}

class SmoothedHandPose(initialCenterMidi: Float) {
    var centerXNorm: Float = 0.5f
    var wristForwardZ: Float = 0f
    var activeSpanWhiteKeys: Float = 3.2f
    var initialized: Boolean = false
    val fingerPress = FloatArray(6) // 1..5
    val fingerTargetX = FloatArray(6)
    val fingerTargetMidi = IntArray(6) { -1 }
    val fingerTargetIsBlack = BooleanArray(6)
    val fingerBlackBlend = FloatArray(6) // smooth 0..1 transition between white & black keys
    var smoothAvgDeltaNorm: Float = 0f
    var smoothAvgPress: Float = 0f
    var fallbackCenterMidi: Float = initialCenterMidi
}

private class StageProjection(
    val width: Float,
    val height: Float,
    val viewMode: HandViewMode,
    cameraPitchDeg: Float,
    val showWaterfall: Boolean = true
) {
    val tiltNorm: Float = if (viewMode == HandViewMode.MODE_2D) {
        1.0f
    } else {
        cameraPitchDeg.coerceIn(26f, 82f) / 82f
    }
    private val perspStrength: Float = if (viewMode == HandViewMode.MODE_3D) {
        (0.24f * (1.12f - tiltNorm * 0.65f)).coerceIn(0.08f, 0.24f)
    } else {
        0f
    }
    val topY: Float = if (showWaterfall) {
        height * (0.43f - 0.13f * tiltNorm)
    } else {
        height * (0.28f - 0.17f * tiltNorm)
    }
    val frontY: Float = if (showWaterfall) {
        height * (0.78f - 0.05f * tiltNorm)
    } else {
        height * (0.64f - 0.04f * tiltNorm)
    }
    val elevPx: Float = height * (0.22f * (1f - 0.60f * tiltNorm) + 0.04f)
    val usableWidth: Float = width * 0.96f

    fun scaleAtZ(depthZ: Float): Float {
        return (1f - perspStrength * (1f - depthZ)).coerceIn(0.65f, 1.35f)
    }

    fun project(xNorm: Float, depthZ: Float, heightY: Float): Offset {
        val s = scaleAtZ(depthZ)
        val sx = width * 0.5f + (xNorm - 0.5f) * usableWidth * s
        val sy = topY + (frontY - topY) * depthZ - heightY * elevPx
        return Offset(sx, sy)
    }

    fun feltHorizonY(): Float = topY - 0.008f * elevPx

    fun waterfallPoint(xNorm: Float, tFrac: Float): Offset {
        val clampedT = tFrac.coerceIn(0f, 1.05f)
        val feltY = feltHorizonY()
        val y = feltY * (1f - clampedT)
        val baseScale = scaleAtZ(0f)
        val topScale = if (viewMode == HandViewMode.MODE_3D) (baseScale * 0.80f) else baseScale
        val s = lerp(baseScale, topScale, clampedT)
        val sx = width * 0.5f + (xNorm - 0.5f) * usableWidth * s
        return Offset(sx, y)
    }

    fun unprojectKeyPlane(sx: Float, sy: Float): Pair<Float, Float>? {
        val keyHeight = (frontY - topY).coerceAtLeast(1f)
        val depthZ = (sy - topY) / keyHeight
        if (depthZ < -0.05f || depthZ > 1.08f) return null
        val s = scaleAtZ(depthZ)
        val xNorm = 0.5f + (sx - width * 0.5f) / (usableWidth * s)
        if (xNorm < 0f || xNorm > 1f) return null
        return xNorm to depthZ
    }
}

fun hitTestPerspectiveKeyboard(
    keys: List<KeyRect>,
    sx: Float,
    sy: Float,
    width: Float,
    height: Float,
    viewMode: HandViewMode,
    cameraPitchDeg: Float,
    showWaterfall: Boolean = true
): Int? {
    if (width <= 0f || height <= 0f) return null
    val proj = StageProjection(width, height, viewMode, cameraPitchDeg, showWaterfall)
    val hit = proj.unprojectKeyPlane(sx, sy) ?: return null
    val (xNorm, depthZ) = hit
    if (depthZ <= 0.64f) {
        val black = keys.firstOrNull {
            it.isBlack && xNorm >= it.xFraction && xNorm <= (it.xFraction + it.widthFraction)
        }
        if (black != null) return black.midi
    }
    return keys.firstOrNull {
        !it.isBlack && xNorm >= it.xFraction && xNorm <= (it.xFraction + it.widthFraction)
    }?.midi
}

fun updateSmoothedHandPose(
    pose: SmoothedHandPose,
    hand: Hand,
    targetCenterMidi: Int,
    pressedFingerToMidi: Map<Int, Int>,
    keyMap: Map<Int, KeyRect>,
    minMidi: Int,
    maxMidi: Int,
    dtSec: Float,
    handSizeScale: Float = 1.0f,
    upcomingFingerHint: Int? = null
) {
    val safeHandScale = handSizeScale.coerceIn(0.85f, 1.18f)
    val whiteKeySpan = keyMap.values.firstOrNull { !it.isBlack }?.widthFraction ?: (1f / 52f)
    val fingerOrder = if (hand == Hand.LEFT) listOf(5, 4, 3, 2, 1) else listOf(1, 2, 3, 4, 5)

    // True natural 5-finger spacing (~1.0 white key per adjacent finger around middle finger 3).
    // Previously ±1.76/±0.82 caused the palm to yank sideways on every single note in a C-D-E-F-G passage!
    val compactOffsets = if (hand == Hand.LEFT) {
        floatArrayOf(-1.95f, -0.98f, 0.0f, +0.98f, +1.98f)
    } else {
        floatArrayOf(-1.98f, -0.98f, 0.0f, +0.98f, +1.95f)
    }
    fun baseOffsetForFinger(f: Int): Float = compactOffsets[fingerOrder.indexOf(f)] * safeHandScale

    // Measure actual pressed note span (in white keys) to adapt inactive finger tuck & wrist center
    val pressedKeyXs = pressedFingerToMidi.mapNotNull { (f, midi) ->
        keyMap[midi.coerceIn(minMidi, maxMidi)]?.let { rect -> f to (rect.xFraction + rect.widthFraction * 0.5f) }
    }
    val measuredSpanKeys = if (pressedKeyXs.size >= 2) {
        val xs = pressedKeyXs.map { it.second }
        ((xs.max() - xs.min()) / whiteKeySpan).coerceAtLeast(0.5f)
    } else {
        0f
    }

    // Strict maximum anatomical span capped around an 11th–12th (10.8 white keys * handSizeScale)
    val maxSpanWhiteKeys = 10.8f * safeHandScale
    val restCompactness = when {
        pressedKeyXs.size >= 2 && measuredSpanKeys <= 2.2f -> 0.90f // tight C-D-E close position
        pressedKeyXs.size >= 2 && measuredSpanKeys <= 4.3f -> 1.00f // exact natural 5-finger C-D-E-F-G span
        pressedKeyXs.size >= 2 && measuredSpanKeys >= 5.5f -> (measuredSpanKeys / 4.2f).coerceIn(1.0f, 1.7f)
        else -> 1.00f // keep stationary 5-finger geometry rock-steady on single notes!
    }

    // Anchor wrist X smoothly using the active finger(s), or anticipate the upcoming finger so
    // releasing a note never snaps the palm onto finger 3 before thumb/pinky hits!
    val anchorKey = keyMap[targetCenterMidi.coerceIn(minMidi, maxMidi)]
        ?: keyMap[(minMidi + maxMidi) / 2]
        ?: return
    val anchorKeyX = anchorKey.xFraction + anchorKey.widthFraction * 0.5f
    val fallbackCenterX = if (upcomingFingerHint != null && upcomingFingerHint in 1..5) {
        (anchorKeyX - baseOffsetForFinger(upcomingFingerHint) * whiteKeySpan).coerceIn(0.03f, 0.97f)
    } else {
        anchorKeyX
    }
    val rawTargetCenterX = if (pressedKeyXs.isNotEmpty()) {
        val impliedCenters = pressedKeyXs.map { (f, kx) ->
            kx - baseOffsetForFinger(f) * restCompactness * whiteKeySpan
        }
        impliedCenters.average().toFloat().coerceIn(0.03f, 0.97f)
    } else {
        fallbackCenterX
    }

    // Subtle deadzone on single-note passages prevents micro wrist wobbling inside a 5-finger frame.
    val driftKeys = abs(rawTargetCenterX - pose.centerXNorm) / whiteKeySpan
    val targetCenterX = if (pose.initialized && pressedKeyXs.size <= 1 && driftKeys < 0.35f) {
        pose.centerXNorm
    } else {
        rawTargetCenterX
    }

    // Calm, pianistic arm glide (~7–9 Hz) + crisp fingertip aim (~20 Hz)
    val moveAlpha = (1f - exp(-8.5 * dtSec)).toFloat().coerceIn(0.05f, 1f)
    val fingerSlideAlpha = (1f - exp(-22.0 * dtSec)).toFloat().coerceIn(0.12f, 1f)
    val fingerHoverAlpha = (1f - exp(-12.5 * dtSec)).toFloat().coerceIn(0.07f, 1f)
    val blackKeyBlendAlpha = (1f - exp(-15.0 * dtSec)).toFloat().coerceIn(0.08f, 1f)

    if (!pose.initialized) {
        pose.centerXNorm = rawTargetCenterX
        pose.initialized = true
    } else {
        pose.centerXNorm += (targetCenterX - pose.centerXNorm) * moveAlpha
    }

    // Smooth forward wrist slide into the keybed whenever black keys (especially thumb on black!) are active
    val anyBlackActive = pressedFingerToMidi.any { (_, midi) -> keyMap[midi]?.isBlack == true }
    val thumbOnBlack = pressedFingerToMidi[1]?.let { keyMap[it]?.isBlack == true } ?: false
    val targetForwardZ = when {
        thumbOnBlack -> 0.18f
        anyBlackActive -> 0.12f
        else -> 0.0f
    }
    pose.wristForwardZ += (targetForwardZ - pose.wristForwardZ) * blackKeyBlendAlpha

    val pressAlpha = (1f - exp(-26.0 * dtSec)).toFloat().coerceIn(0.16f, 1f)
    val releaseAlpha = (1f - exp(-14.0 * dtSec)).toFloat().coerceIn(0.08f, 1f)

    var deltaAccum = 0f
    var activeCount = 0
    var pressAccum = 0f
    var minFinalX = Float.MAX_VALUE
    var maxFinalX = -Float.MAX_VALUE

    // Enforce maximum allowable spread around wrist center (11th–12th max anatomical reach)
    val halfMaxNorm = (maxSpanWhiteKeys * 0.5f) * whiteKeySpan

    fingerOrder.forEachIndexed { idx, f ->
        val restOffset = compactOffsets[idx] * safeHandScale * restCompactness * whiteKeySpan
        val restX = (pose.centerXNorm + restOffset).coerceIn(0.02f, 0.98f)
        val pressedMidi = pressedFingerToMidi[f]
        val keyRect = if (pressedMidi != null) keyMap[pressedMidi.coerceIn(minMidi, maxMidi)] else null

        val rawDesiredX = if (keyRect != null) keyRect.xFraction + keyRect.widthFraction * 0.5f else restX
        // Never stretch individual fingertips past the character's anatomical max span (11th–12th)
        val desiredX = rawDesiredX.coerceIn(pose.centerXNorm - halfMaxNorm, pose.centerXNorm + halfMaxNorm)
        val desiredPress = if (keyRect != null) 1f else 0f
        val desiredBlack = if (keyRect?.isBlack == true) 1f else 0f

        if (pose.fingerTargetX[f] == 0f) {
            pose.fingerTargetX[f] = desiredX
            pose.fingerBlackBlend[f] = desiredBlack
        } else {
            val xAlpha = if (keyRect != null) fingerSlideAlpha else fingerHoverAlpha
            pose.fingerTargetX[f] += (desiredX - pose.fingerTargetX[f]) * xAlpha
            pose.fingerBlackBlend[f] += (desiredBlack - pose.fingerBlackBlend[f]) * blackKeyBlendAlpha
        }
        pose.fingerTargetMidi[f] = pressedMidi ?: -1
        pose.fingerTargetIsBlack[f] = keyRect?.isBlack ?: false
        val pAlpha = if (desiredPress > pose.fingerPress[f]) pressAlpha else releaseAlpha
        pose.fingerPress[f] += (desiredPress - pose.fingerPress[f]) * pAlpha
        pressAccum += pose.fingerPress[f]

        minFinalX = min(minFinalX, pose.fingerTargetX[f])
        maxFinalX = max(maxFinalX, pose.fingerTargetX[f])
        if (keyRect != null) {
            deltaAccum += pose.fingerTargetX[f] - pose.centerXNorm
            activeCount++
        }
    }

    pose.activeSpanWhiteKeys = if (maxFinalX >= minFinalX) {
        ((maxFinalX - minFinalX) / whiteKeySpan).coerceAtLeast(0f)
    } else {
        0f
    }
    val targetAvgDelta = if (activeCount > 0) deltaAccum / activeCount else 0f
    pose.smoothAvgDeltaNorm += (targetAvgDelta - pose.smoothAvgDeltaNorm) * moveAlpha
    pose.smoothAvgPress += ((pressAccum / 5f) - pose.smoothAvgPress) * moveAlpha
}

fun DrawScope.drawRealisticPianoAndHandsStage(
    keys: List<KeyRect>,
    keyMap: Map<Int, KeyRect>,
    activeMidiHands: Map<Int, Hand>,
    manualMidiKeys: Set<Int>,
    nextLeftMidis: Set<Int>,
    nextRightMidis: Set<Int>,
    leftPose: SmoothedHandPose,
    rightPose: SmoothedHandPose,
    leftFingerMidis: Map<Int, Int>,
    rightFingerMidis: Map<Int, Int>,
    viewMode: HandViewMode,
    cameraPitchDeg: Float,
    skinPreset: HandSkinPreset,
    showFingerNumbers: Boolean,
    showKeyNames: Boolean,
    textMeasurer: TextMeasurer,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    showWaterfall: Boolean = true,
    waterfallEvents: List<PlaybackNoteEvent> = emptyList(),
    measureTimelines: List<MeasureTimeline> = emptyList(),
    currentBeat: Double = 0.0,
    waterfallSpeed: Float = 1.0f,
    handMode: HandPlaybackMode = HandPlaybackMode.BOTH,
    transposeOffset: Int = 0,
    sustainPedalDown: Boolean = false
) {
    val w = size.width
    val h = size.height
    if (w <= 24f || h <= 24f) return

    val proj = StageProjection(w, h, viewMode, cameraPitchDeg, showWaterfall)
    val palette = if (guiMode == AppGuiMode.FALLING_NOTE) FallingNotePalette else LuxuryNoirPalette
    val isFallingNoteMode = guiMode == AppGuiMode.FALLING_NOTE

    // 1. Stage Backdrop (Obsidian Noir in GUI 1 vs Snowy Porcelain Paper in GUI 2)
    drawRect(
        brush = Brush.verticalGradient(
            listOf(palette.stageBgTop, palette.stageBgMid, palette.stageBgBot)
        )
    )

    // 2. Fallboard & Felt Horizon
    drawPianoFallboard(proj, sustainPedalDown, isFallingNoteMode)

    // 3. Perspective Falling Notes Stage
    if (showWaterfall) {
        drawPerspectiveWaterfallStage(
            proj = proj,
            keys = keys,
            keyMap = keyMap,
            events = waterfallEvents,
            measureTimelines = measureTimelines,
            nowBeat = currentBeat,
            waterfallSpeed = waterfallSpeed,
            handMode = handMode,
            transposeOffset = transposeOffset,
            sustainPedalDown = sustainPedalDown,
            isFallingNoteMode = isFallingNoteMode,
            textMeasurer = textMeasurer
        )
    }

    // 4. Perspective 3D Keybed
    drawPerspectiveKeyboard(
        proj = proj,
        keys = keys,
        activeMidiHands = activeMidiHands,
        manualMidiKeys = manualMidiKeys,
        nextLeftMidis = nextLeftMidis,
        nextRightMidis = nextRightMidis,
        showKeyNames = showKeyNames,
        isFallingNoteMode = isFallingNoteMode,
        textMeasurer = textMeasurer
    )

    // 5. New Sculpted / Noel Articulated Overhead Hands (No legacy photo sprite!)
    val whiteKeyNormW = keys.firstOrNull { !it.isBlack }?.widthFraction ?: (1f / 28f)
    if (handMode != HandPlaybackMode.RIGHT_ONLY) {
        drawArticulatedConcertHand(
            proj = proj,
            hand = Hand.LEFT,
            pose = leftPose,
            pressedFingerToMidi = leftFingerMidis,
            whiteKeyNormW = whiteKeyNormW,
            skin = skinPreset,
            accent = palette.leftHand,
            accentHighlight = palette.leftHandHighlight,
            showFingerNumbers = showFingerNumbers,
            isFallingNoteMode = isFallingNoteMode,
            textMeasurer = textMeasurer
        )
    }
    if (handMode != HandPlaybackMode.LEFT_ONLY) {
        drawArticulatedConcertHand(
            proj = proj,
            hand = Hand.RIGHT,
            pose = rightPose,
            pressedFingerToMidi = rightFingerMidis,
            whiteKeyNormW = whiteKeyNormW,
            skin = skinPreset,
            accent = palette.rightHand,
            accentHighlight = palette.rightHandHighlight,
            showFingerNumbers = showFingerNumbers,
            isFallingNoteMode = isFallingNoteMode,
            textMeasurer = textMeasurer
        )
    }

    // 6. Gentle Bottom Edge Framing
    val vigH = (h * 0.08f).coerceIn(10f, 28f)
    val edgeColor = if (isFallingNoteMode) Color(0xFFEDF0F6).copy(alpha = 0.55f) else Color(0xFF050608).copy(alpha = 0.85f)
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, edgeColor),
            startY = h - vigH,
            endY = h
        ),
        topLeft = Offset(0f, h - vigH),
        size = Size(w, vigH)
    )
}

private fun DrawScope.drawPerspectiveWaterfallStage(
    proj: StageProjection,
    keys: List<KeyRect>,
    keyMap: Map<Int, KeyRect>,
    events: List<PlaybackNoteEvent>,
    measureTimelines: List<MeasureTimeline>,
    nowBeat: Double,
    waterfallSpeed: Float,
    handMode: HandPlaybackMode,
    transposeOffset: Int,
    sustainPedalDown: Boolean,
    isFallingNoteMode: Boolean,
    textMeasurer: TextMeasurer
) {
    val feltY = proj.feltHorizonY()
    if (feltY <= 18f || size.width <= 24f) return

    val lookaheadBeats = (6.8 / waterfallSpeed.coerceIn(0.5f, 2.0f))

    val skyTL = proj.waterfallPoint(0f, 1f)
    val skyTR = proj.waterfallPoint(1f, 1f)
    val skyBR = proj.waterfallPoint(1f, 0f)
    val skyBL = proj.waterfallPoint(0f, 0f)
    val skyPath = Path().apply {
        moveTo(skyTL.x, skyTL.y)
        lineTo(skyTR.x, skyTR.y)
        lineTo(skyBR.x, skyBR.y)
        lineTo(skyBL.x, skyBL.y)
        close()
    }
    drawPath(
        path = skyPath,
        brush = Brush.verticalGradient(
            colors = if (isFallingNoteMode) {
                listOf(Color(0xFFF5F7FB), Color(0xFFFFFFFF))
            } else {
                listOf(Color(0xFF040507), Color(0xFF0A0C10).copy(alpha = 0.94f))
            },
            startY = 0f,
            endY = feltY
        )
    )

    // Key channels & Octave C perspective guide lines (clean faint dashed/solid diagonal rays in GUI 2)
    keys.forEach { key ->
        if (key.isBlack) {
            if (!isFallingNoteMode) {
                val tl = proj.waterfallPoint(key.xFraction, 1f)
                val tr = proj.waterfallPoint(key.xFraction + key.widthFraction, 1f)
                val br = proj.waterfallPoint(key.xFraction + key.widthFraction, 0f)
                val bl = proj.waterfallPoint(key.xFraction, 0f)
                val lane = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(lane, color = Color(0xFF020305).copy(alpha = 0.45f))
            }
        } else if (key.midi % 12 == 0) {
            val topPt = proj.waterfallPoint(key.xFraction, 1f)
            val botPt = proj.waterfallPoint(key.xFraction, 0f)
            val isC4 = key.midi == 60
            drawLine(
                color = when {
                    isFallingNoteMode && isC4 -> Color(0xFF9EA6B8).copy(alpha = 0.55f)
                    isFallingNoteMode -> Color(0xFFC5CCD9).copy(alpha = 0.45f)
                    isC4 -> LuxuryNoirPalette.secondary.copy(alpha = 0.30f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
                start = topPt,
                end = botPt,
                strokeWidth = if (isC4) 1.35f else 0.85f
            )
        }
    }

    // Measure grid lines
    measureTimelines.forEach { tl ->
        val mEnd = tl.startBeatGlobal + tl.durationBeats
        if (mEnd < nowBeat - 0.4 || tl.startBeatGlobal > nowBeat + lookaheadBeats + 0.4) return@forEach

        val t = ((tl.startBeatGlobal - nowBeat) / lookaheadBeats).toFloat()
        if (t in 0.01f..0.98f) {
            val lPt = proj.waterfallPoint(0f, t)
            val rPt = proj.waterfallPoint(1f, t)
            drawLine(
                color = if (isFallingNoteMode) Color(0xFFDCE1EC) else Color.White.copy(alpha = 0.09f),
                start = lPt,
                end = rPt,
                strokeWidth = 0.9f
            )
            val labelX = (lPt.x + 6f).coerceIn(0f, (size.width - 30f).coerceAtLeast(0f))
            val labelY = (lPt.y - 12f).coerceIn(2f, (feltY - 14f).coerceAtLeast(2f))
            if (size.width > 56f && feltY > 24f) {
                drawText(
                    textMeasurer = textMeasurer,
                    text = "M.${tl.measureNumber}",
                    style = TextStyle(
                        fontFamily = StudioMonoFont,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isFallingNoteMode) Color(0xFF7D8596) else Color.White.copy(alpha = 0.36f)
                    ),
                    topLeft = Offset(labelX, labelY)
                )
            }
        }
    }

    // Notes: Stacked Pitch-Labeled Ink Capsules (GUI 2) OR Luxury Satin Beams (GUI 1)
    val capsuleInk = Color(0xFF20222A)
    val emeraldAccent = Color(0xFF1F9A55)
    val crimsonAccent = Color(0xFFCF3445)

    for (ev in events) {
        val allowed = when (handMode) {
            HandPlaybackMode.BOTH -> true
            HandPlaybackMode.RIGHT_ONLY -> ev.hand == Hand.RIGHT
            HandPlaybackMode.LEFT_ONLY -> ev.hand == Hand.LEFT
        }
        if (!allowed) continue

        val evEnd = ev.startBeatGlobal + ev.durationBeats
        if (evEnd < nowBeat || ev.startBeatGlobal > nowBeat + lookaheadBeats) continue

        val shiftedMidi = (ev.midiNumber + transposeOffset).coerceIn(21, 108)
        val keyRect = keyMap[shiftedMidi] ?: continue

        val tBot = ((ev.startBeatGlobal - nowBeat) / lookaheadBeats).toFloat().coerceIn(0f, 1f)
        val tTop = ((evEnd - nowBeat) / lookaheadBeats).toFloat().coerceIn(0f, 1f)
        if (tTop <= tBot && tBot >= 1f) continue

        val padNorm = keyRect.widthFraction * if (keyRect.isBlack) 0.08f else 0.10f
        val xLNorm = keyRect.xFraction + padNorm
        val xRNorm = keyRect.xFraction + keyRect.widthFraction - padNorm
        val effTopT = max(tTop, tBot + 0.042f).coerceAtMost(1f)

        val pTL = proj.waterfallPoint(xLNorm, effTopT)
        val pTR = proj.waterfallPoint(xRNorm, effTopT)
        val pBL = proj.waterfallPoint(xLNorm, tBot)
        val pBR = proj.waterfallPoint(xRNorm, tBot)
        val isStriking = ev.startBeatGlobal <= nowBeat && evEnd > nowBeat

        if (isFallingNoteMode) {
            // GUI 2: Stacked White Ink-Outlined Capsules with Pitch Letters + Festive Confetti Bursts!
            val noteColor = if (ev.hand == Hand.RIGHT) crimsonAccent else emeraldAccent
            val noteLetter = pitchLetterOnly(shiftedMidi)

            val spanPx = (pBL.y - pTL.y).coerceAtLeast(12f)
            val sliceStep = 14f
            val sliceCount = (spanPx / sliceStep).roundToInt().coerceIn(1, 14)

            // Subtle keybed contact line on strike (no flashing confetti bursts)

            // Draw from top slice down to bottom slice so slices overlap cleanly forward like stacked coins/pills
            for (s in sliceCount - 1 downTo 0) {
                val fracBot = s.toFloat() / sliceCount
                val fracTop = ((s + 1f) / sliceCount).coerceAtMost(1f)
                val t0 = lerp(tBot, effTopT, fracBot)
                val sliceCenterY = proj.waterfallPoint((xLNorm + xRNorm) * 0.5f, t0).y
                val halfW = ((proj.waterfallPoint(xRNorm, t0).x - proj.waterfallPoint(xLNorm, t0).x) * 0.54f).coerceAtLeast(7f)
                val sliceH = (halfW * 0.72f).coerceIn(11f, 19f)
                val cx = proj.waterfallPoint((xLNorm + xRNorm) * 0.5f, t0).x

                val topY = (sliceCenterY - sliceH).coerceAtLeast(0f)
                val corner = CornerRadius(sliceH * 0.44f, sliceH * 0.44f)

                // Crisp ink drop-shadow lip
                drawRoundRect(
                    color = Color(0xFFD5DBE6),
                    topLeft = Offset(cx - halfW, topY + 2f),
                    size = Size(halfW * 2f, sliceH),
                    cornerRadius = corner
                )
                // Bright white marshmallow capsule
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(cx - halfW, topY),
                    size = Size(halfW * 2f, sliceH),
                    cornerRadius = corner
                )
                // Top festive accent rim on the topmost slice (or striking slice)
                if (s == sliceCount - 1 || (isStriking && s == 0)) {
                    drawRoundRect(
                        color = noteColor.copy(alpha = 0.85f),
                        topLeft = Offset(cx - halfW + 1.5f, topY + 1.2f),
                        size = Size((halfW * 2f - 3f).coerceAtLeast(2f), 3.4f),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                }
                // Crisp dark ink border
                drawRoundRect(
                    color = if (isStriking && s == 0) noteColor else capsuleInk,
                    topLeft = Offset(cx - halfW, topY),
                    size = Size(halfW * 2f, sliceH),
                    cornerRadius = corner,
                    style = Stroke(width = if (isStriking && s == 0) 2.0f else 1.5f)
                )

                // Draw pitch letter inside capsule
                if (halfW * 2f >= 13f && topY in 2f..(feltY - sliceH * 0.5f)) {
                    val fontSp = (halfW * 0.52f).coerceIn(6.5f, 10.5f).sp
                    val lx = (cx - (if (noteLetter.length > 1) 5.5f else 3.5f)).coerceIn(0f, (size.width - 14f).coerceAtLeast(0f))
                    val ly = (topY + sliceH * 0.12f).coerceIn(0f, (size.height - 14f).coerceAtLeast(0f))
                    drawText(
                        textMeasurer = textMeasurer,
                        text = noteLetter,
                        style = TextStyle(
                            fontFamily = StudioMonoFont,
                            fontSize = fontSp,
                            fontWeight = FontWeight.ExtraBold,
                            color = noteColor
                        ),
                        topLeft = Offset(lx, ly)
                    )
                }
            }
        } else {
            // GUI 1: Luxury Satin Champagne Gold (RH) & Pearl Platinum Silver (LH) Beams
            val baseColor = if (ev.hand == Hand.RIGHT) LuxuryNoirPalette.rightHand else LuxuryNoirPalette.leftHand
            val highlightColor = if (ev.hand == Hand.RIGHT) LuxuryNoirPalette.rightHandHighlight else LuxuryNoirPalette.leftHandHighlight
            val deepShade = if (ev.hand == Hand.RIGHT) LuxuryNoirPalette.rightHandDeep else LuxuryNoirPalette.leftHandDeep

            if (isStriking) {
                val hitCenter = Offset((pBL.x + pBR.x) * 0.5f, pBL.y)
                val glowR = ((pBR.x - pBL.x) * 1.15f).coerceAtLeast(10f)
                drawCircle(
                    color = highlightColor.copy(alpha = 0.20f),
                    radius = glowR,
                    center = hitCenter
                )
            }

            val notePath = Path().apply {
                val topMidX = (pTL.x + pTR.x) * 0.5f
                val botMidX = (pBL.x + pBR.x) * 0.5f
                val rT = ((pTR.x - pTL.x) * 0.28f).coerceIn(2.5f, 7f)
                val rB = ((pBR.x - pBL.x) * 0.28f).coerceIn(2.5f, 7f)
                moveTo(pTL.x, pTL.y + rT)
                quadraticTo(pTL.x, pTL.y, (pTL.x + rT).coerceAtMost(topMidX), pTL.y)
                lineTo((pTR.x - rT).coerceAtLeast(topMidX), pTR.y)
                quadraticTo(pTR.x, pTR.y, pTR.x, pTR.y + rT)
                lineTo(pBR.x, (pBR.y - rB).coerceAtLeast(pTR.y + rT))
                quadraticTo(pBR.x, pBR.y, (pBR.x - rB).coerceAtLeast(botMidX), pBR.y)
                lineTo((pBL.x + rB).coerceAtMost(botMidX), pBL.y)
                quadraticTo(pBL.x, pBL.y, pBL.x, (pBL.y - rB).coerceAtLeast(pTL.y + rT))
                close()
            }

            drawPath(
                path = notePath,
                brush = Brush.verticalGradient(
                    colors = if (isStriking) {
                        listOf(highlightColor, Color.White.copy(alpha = 0.90f), highlightColor)
                    } else {
                        listOf(deepShade, baseColor, highlightColor.copy(alpha = 0.95f))
                    },
                    startY = pTL.y,
                    endY = pBL.y
                )
            )
            drawPath(
                path = notePath,
                color = highlightColor.copy(alpha = if (isStriking) 0.98f else 0.58f),
                style = Stroke(width = if (isStriking) 1.5f else 0.9f)
            )
            drawLine(
                color = (if (isStriking) Color.White else highlightColor).copy(alpha = 0.95f),
                start = Offset(pBL.x + 2f, pBL.y),
                end = Offset(pBR.x - 2f, pBR.y),
                strokeWidth = if (isStriking) 3.0f else 1.8f,
                cap = StrokeCap.Round
            )
        }
    }

    if (sustainPedalDown) {
        val shH = (feltY * 0.14f).coerceIn(8f, 18f)
        val glow = if (isFallingNoteMode) Color(0xFF1F9A55).copy(alpha = 0.16f) else LuxuryNoirPalette.secondary.copy(alpha = 0.28f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, glow),
                startY = feltY - shH,
                endY = feltY
            ),
            topLeft = Offset(skyBL.x, feltY - shH),
            size = Size((skyBR.x - skyBL.x).coerceAtLeast(1f), shH)
        )
    }
}

private fun DrawScope.drawFestiveStrikeConfetti(
    center: Offset,
    primaryColor: Color,
    seed: Int
) {
    val confettiColors = listOf(
        primaryColor,
        Color(0xFF229453),
        Color(0xFFD93545),
        Color(0xFFE5B842),
        Color.White
    )
    // Soft radial aura
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(primaryColor.copy(alpha = 0.28f), Color.Transparent),
            center = center,
            radius = 22f
        ),
        radius = 22f,
        center = center
    )
    for (i in 0 until 8) {
        val angle = ((seed * 37 + i * 45) % 360) * Math.PI / 180.0
        val dist = 7f + ((seed + i * 11) % 14)
        val pt = Offset(
            center.x + (cos(angle) * dist).toFloat(),
            center.y - abs((sin(angle) * dist * 0.85).toFloat()) - 2f
        )
        val c = confettiColors[(seed + i) % confettiColors.size]
        val s = 2.4f + (i % 2) * 1.1f
        drawRect(
            color = c,
            topLeft = Offset(pt.x - s * 0.5f, pt.y - s * 0.5f),
            size = Size(s, s)
        )
        drawRect(
            color = Color(0xFF1F222A).copy(alpha = 0.65f),
            topLeft = Offset(pt.x - s * 0.5f, pt.y - s * 0.5f),
            size = Size(s, s),
            style = Stroke(width = 0.7f)
        )
    }
}

/**
 * Unified anatomical overhead pianist hand renderer (3D Studio, Noel Festive, Noir Silk, Crystal 3D).
 * Models natural dorsal palm contour, 3 metacarpal tendon/glove lines, joint creases, nails/gloves,
 * realistic keybed cast shadows, and tailored sleeves/cuffs.
 */
private fun DrawScope.drawArticulatedConcertHand(
    proj: StageProjection,
    hand: Hand,
    pose: SmoothedHandPose,
    pressedFingerToMidi: Map<Int, Int>,
    whiteKeyNormW: Float,
    skin: HandSkinPreset,
    accent: Color,
    accentHighlight: Color,
    showFingerNumbers: Boolean,
    isFallingNoteMode: Boolean,
    textMeasurer: TextMeasurer
) {
    if (proj.width <= 24f || proj.height <= 24f) return
    val isLeft = hand == Hand.LEFT
    val mirrorSign = if (isLeft) -1f else 1f
    val cx = pose.centerXNorm

    val pLeftKey = proj.project(cx - whiteKeyNormW * 2.1f, 0.98f, 0.08f)
    val pRightKey = proj.project(cx + whiteKeyNormW * 2.1f, 0.98f, 0.08f)
    val palmSpanPx = abs(pRightKey.x - pLeftKey.x).coerceIn(50f, proj.width * 0.34f)
    val baseFingerW = (palmSpanPx * 0.205f).coerceIn(9.5f, 23f)

    // Subtle organic wrist tilt toward active fingers
    val activeTargets = (1..5).filter { pressedFingerToMidi.containsKey(it) }
    val avgTargetOffset = if (activeTargets.isNotEmpty()) {
        activeTargets.map { pose.fingerTargetX[it] - cx }.average().toFloat()
    } else {
        0f
    }
    val lateralLean = (avgTargetOffset * 0.35f).coerceIn(-whiteKeyNormW * 0.7f, whiteKeyNormW * 0.7f)

    val wristCenter = proj.project(cx + mirrorSign * whiteKeyNormW * 0.16f - lateralLean * 0.25f, 1.42f, 0.10f)
    val forearmEnd = proj.project(cx + mirrorSign * whiteKeyNormW * 0.24f - lateralLean * 0.45f, 1.90f, 0.07f)
    val palmCenter = proj.project(cx, 1.17f, 0.155f)

    val mcpCoords = mapOf(
        1 to (cx - mirrorSign * whiteKeyNormW * 1.46f to 1.24f),
        2 to (cx - mirrorSign * whiteKeyNormW * 1.06f to 1.03f),
        3 to (cx - mirrorSign * whiteKeyNormW * 0.24f to 1.00f),
        4 to (cx + mirrorSign * whiteKeyNormW * 0.56f to 1.03f),
        5 to (cx + mirrorSign * whiteKeyNormW * 1.36f to 1.08f)
    )
    val mcpScreen = mcpCoords.mapValues { (f, normPair) ->
        val hY = when (f) {
            1 -> 0.115f
            3 -> 0.178f
            2, 4 -> 0.166f
            else -> 0.146f
        }
        proj.project(normPair.first, normPair.second, hY)
    }

    val wristHalfW = palmSpanPx * 0.37f
    val forearmHalfW = palmSpanPx * 0.32f

    // 1. Ambient Hand Shadow on Keybed
    val shadowOffset = Offset(5f * mirrorSign, if (isFallingNoteMode) 7f else 11f)
    val shadowAlpha = if (isFallingNoteMode) 0.16f else 0.30f
    val shadowPalmPath = buildSmoothPalmPath(
        forearmEnd = forearmEnd + shadowOffset,
        wristCenter = wristCenter + shadowOffset,
        mcp2 = (mcpScreen[2] ?: palmCenter) + shadowOffset,
        mcp5 = (mcpScreen[5] ?: palmCenter) + shadowOffset,
        thumbBase = (mcpScreen[1] ?: palmCenter) + shadowOffset,
        wristHalfW = wristHalfW,
        forearmHalfW = forearmHalfW,
        mirrorSign = mirrorSign
    )
    drawPath(shadowPalmPath, color = Color.Black.copy(alpha = shadowAlpha * skin.alpha))

    fun drawFinger(fingerNum: Int, shadowOnly: Boolean) {
        val knuckle = mcpScreen[fingerNum] ?: return
        val press = pose.fingerPress[fingerNum].coerceIn(0f, 1f)
        val isPressed = pressedFingerToMidi.containsKey(fingerNum)
        val targetXNorm = if (pose.fingerTargetX[fingerNum] > 0f) pose.fingerTargetX[fingerNum] else cx
        val isBlack = pose.fingerTargetIsBlack[fingerNum]

        val activeDepthZ = when {
            fingerNum == 1 && isBlack -> 0.56f
            fingerNum == 1 -> 0.88f
            isBlack -> 0.45f
            fingerNum == 5 -> 0.82f
            else -> 0.74f
        }
        val hoverDepthZ = activeDepthZ + 0.03f
        val targetZ = lerp(hoverDepthZ, activeDepthZ, press)
        val targetY = lerp(0.088f, if (isBlack) 0.024f else -0.022f, press)
        val keyTarget = proj.project(targetXNorm, targetZ, targetY)

        val reachWeight = 0.52f + 0.48f * press
        val tipPos = Offset(
            lerp(knuckle.x + (keyTarget.x - knuckle.x) * 0.72f, keyTarget.x, reachWeight),
            lerp(knuckle.y - (knuckle.y - keyTarget.y) * 0.78f, keyTarget.y, reachWeight)
        )

        val archLift = (palmSpanPx * (0.145f - 0.055f * press)).coerceIn(5f, 18f)
        val midPos = Offset(
            lerp(knuckle.x, tipPos.x, 0.47f),
            lerp(knuckle.y, tipPos.y, 0.43f) - archLift
        )

        val fingerThickness = baseFingerW * when (fingerNum) {
            1 -> 1.14f
            3 -> 1.00f
            5 -> 0.84f
            else -> 0.94f
        }

        if (shadowOnly) {
            val lift = 3.5f + (1f - press) * 9f
            val sOff = Offset(lift * 0.48f * mirrorSign, lift)
            val sPath = Path().apply {
                moveTo(knuckle.x + sOff.x, knuckle.y + sOff.y)
                quadraticTo(midPos.x + sOff.x, midPos.y + sOff.y, tipPos.x + sOff.x, tipPos.y + sOff.y)
            }
            drawPath(
                path = sPath,
                color = Color.Black.copy(alpha = (shadowAlpha - 0.06f * press) * skin.alpha),
                style = Stroke(width = fingerThickness * 0.90f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            return
        }

        val fingerPath = buildTaperedFingerPath(
            base = knuckle,
            mid = midPos,
            tip = tipPos,
            baseRadius = fingerThickness * 0.54f,
            tipRadius = fingerThickness * 0.40f
        )

        val bodyBrush = Brush.linearGradient(
            colors = listOf(
                skin.highlightColor.copy(alpha = skin.alpha),
                skin.midColor.copy(alpha = skin.alpha),
                skin.shadowColor.copy(alpha = skin.alpha)
            ),
            start = midPos - Offset(fingerThickness * 0.50f, fingerThickness * 0.45f),
            end = tipPos + Offset(fingerThickness * 0.50f, fingerThickness * 0.45f)
        )
        drawPath(path = fingerPath, brush = bodyBrush)

        // 3D cylindrical specular highlight along dorsal ridge
        if (skin.is3DSculpted) {
            val ridgeOff = fingerThickness * 0.14f
            val ridgePath = Path().apply {
                moveTo(lerp(knuckle.x, midPos.x, 0.25f) - ridgeOff, lerp(knuckle.y, midPos.y, 0.25f))
                quadraticTo(
                    midPos.x - ridgeOff, midPos.y,
                    lerp(midPos.x, tipPos.x, 0.78f) - ridgeOff * 0.7f, lerp(midPos.y, tipPos.y, 0.78f)
                )
            }
            drawPath(
                path = ridgePath,
                color = Color.White.copy(alpha = if (skin == HandSkinPreset.NOIR_SILK) 0.20f else 0.34f * skin.alpha),
                style = Stroke(width = fingerThickness * 0.22f, cap = StrokeCap.Round)
            )
        }

        // Crisp anatomical outline (strong dark ink on Noel Festive, refined contour on 3D Studio / Noir)
        drawPath(
            path = fingerPath,
            color = skin.outlineColor,
            style = Stroke(width = skin.outlineWidth, join = StrokeJoin.Round, cap = StrokeCap.Round)
        )

        // Subtle joint crease arc at proximal / middle knuckle (matches screenshot's expressive creases!)
        val dirVec = tipPos - midPos
        val dLen = hypot(dirVec.x.toDouble(), dirVec.y.toDouble()).toFloat().coerceAtLeast(1f)
        val perp = Offset(-dirVec.y / dLen, dirVec.x / dLen)
        val creaseCenter = Offset(lerp(midPos.x, tipPos.x, 0.36f), lerp(midPos.y, tipPos.y, 0.36f))
        val creaseHalf = fingerThickness * 0.24f
        drawLine(
            color = skin.outlineColor.copy(alpha = if (skin.santaCuff) 0.65f else 0.30f),
            start = creaseCenter - perp * creaseHalf,
            end = creaseCenter + perp * creaseHalf,
            strokeWidth = if (skin.santaCuff) 1.35f else 0.95f,
            cap = StrokeCap.Round
        )

        // Manicured fingernail for 3D Studio & Crystal 3D
        if (skin.showNails) {
            val nailPos = Offset(
                lerp(midPos.x, tipPos.x, 0.88f),
                lerp(midPos.y, tipPos.y, 0.88f)
            )
            val nailR = (fingerThickness * 0.21f).coerceIn(2.2f, 5.5f)
            drawOval(
                color = skin.nailColor.copy(alpha = 0.82f * skin.alpha),
                topLeft = Offset(nailPos.x - nailR * 0.9f, nailPos.y - nailR * 0.7f),
                size = Size(nailR * 1.8f, nailR * 1.4f)
            )
        }

        // Key-strike bloom at fingertip
        if (isPressed) {
            val bloomR = (palmSpanPx * 0.20f).coerceIn(11f, 22f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.55f), accent.copy(alpha = 0.44f), Color.Transparent),
                    center = tipPos,
                    radius = bloomR
                ),
                radius = bloomR,
                center = tipPos
            )
        }

        // Clean 1–5 finger badge
        if (showFingerNumbers || isPressed) {
            val badgePos = Offset(
                lerp(knuckle.x, tipPos.x, 0.56f),
                lerp(knuckle.y, tipPos.y, 0.56f) - archLift * 0.45f
            )
            val r = (palmSpanPx * 0.088f).coerceIn(6.5f, 10.5f)
            drawCircle(
                color = if (isPressed) accent else Color(0xCC11141C),
                radius = r,
                center = badgePos
            )
            drawCircle(
                color = if (isPressed) Color.White.copy(alpha = 0.90f) else accentHighlight.copy(alpha = 0.75f),
                radius = r,
                center = badgePos,
                style = Stroke(width = 1.0f)
            )
            if (showFingerNumbers && size.width >= 24f && size.height >= 24f) {
                val tx = badgePos.x - 3.0f
                val ty = badgePos.y - 5.6f
                if (tx in 0f..(size.width - 14f) && ty in 0f..(size.height - 14f)) {
                    drawText(
                        textMeasurer = textMeasurer,
                        text = "$fingerNum",
                        style = TextStyle(
                            fontFamily = StudioMonoFont,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPressed && !isFallingNoteMode) LuxuryNoirPalette.bg else Color.White
                        ),
                        topLeft = Offset(tx, ty)
                    )
                }
            }
        }
    }

    // 2. Thumb beneath palm edge
    drawFinger(1, shadowOnly = true)
    drawFinger(1, shadowOnly = false)

    // 3. Sculpted Dorsal Palm
    val mcp2 = mcpScreen[2] ?: palmCenter
    val mcp5 = mcpScreen[5] ?: palmCenter
    val palmPath = buildSmoothPalmPath(
        forearmEnd = forearmEnd,
        wristCenter = wristCenter,
        mcp2 = mcp2,
        mcp5 = mcp5,
        thumbBase = mcpScreen[1] ?: palmCenter,
        wristHalfW = wristHalfW,
        forearmHalfW = forearmHalfW,
        mirrorSign = mirrorSign
    )

    val palmBrush = Brush.radialGradient(
        colors = listOf(
            skin.highlightColor.copy(alpha = skin.alpha),
            skin.midColor.copy(alpha = skin.alpha),
            skin.shadowColor.copy(alpha = skin.alpha)
        ),
        center = palmCenter - Offset(mirrorSign * palmSpanPx * 0.14f, palmSpanPx * 0.10f),
        radius = (palmSpanPx * 1.15f).coerceAtLeast(36f)
    )
    drawPath(path = palmPath, brush = palmBrush)
    drawPath(
        path = palmPath,
        color = skin.outlineColor,
        style = Stroke(width = skin.outlineWidth, join = StrokeJoin.Round)
    )

    // Soft 3D dorsal highlight + 3 subtle metacarpal lines (like the screenshot!)
    if (skin.is3DSculpted) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (skin == HandSkinPreset.NOIR_SILK) 0.12f else 0.28f * skin.alpha),
                    Color.Transparent
                ),
                center = palmCenter - Offset(mirrorSign * palmSpanPx * 0.12f, palmSpanPx * 0.10f),
                radius = (palmSpanPx * 0.50f).coerceAtLeast(12f)
            ),
            radius = (palmSpanPx * 0.50f).coerceAtLeast(12f),
            center = palmCenter - Offset(mirrorSign * palmSpanPx * 0.12f, palmSpanPx * 0.10f)
        )
    }

    // 3 Dorsal Tendon / Glove Seam Lines radiating gently from wrist toward knuckles 2, 3, 4
    val dorsalAlpha = if (skin.santaCuff) 0.58f else if (skin == HandSkinPreset.NOIR_SILK) 0.45f else 0.18f
    val m2 = mcpScreen[2] ?: palmCenter
    val m3 = mcpScreen[3] ?: palmCenter
    val m4 = mcpScreen[4] ?: palmCenter
    listOf(m2, m3, m4).forEachIndexed { idx, kn ->
        val startPt = Offset(
            lerp(wristCenter.x, kn.x, 0.34f) + mirrorSign * (idx - 1) * palmSpanPx * 0.04f,
            lerp(wristCenter.y, kn.y, 0.32f)
        )
        val endPt = Offset(
            lerp(wristCenter.x, kn.x, 0.68f),
            lerp(wristCenter.y, kn.y, 0.68f)
        )
        drawLine(
            color = skin.outlineColor.copy(alpha = dorsalAlpha),
            start = startPt,
            end = endPt,
            strokeWidth = if (skin.santaCuff) 1.5f else 1.1f,
            cap = StrokeCap.Round
        )
    }

    // 4. Tailored Cuff / Santa Fur + Holly + Bell / Noir Champagne Cuff
    when {
        skin.santaCuff -> drawSantaCuffAndSleeve(wristCenter, forearmEnd, palmSpanPx, mirrorSign)
        skin.noirCuff -> drawTailoredConcertCuff(
            wristCenter = wristCenter,
            forearmEnd = forearmEnd,
            palmSpanPx = palmSpanPx,
            sleeveColors = listOf(Color(0xFF1A1D25), Color(0xFF0C0E13), Color(0xFF050608)),
            trimColor = Color(0xFFDEC186),
            buttonColor = Color(0xFFF9E5B4)
        )
        skin.concertCuff -> drawTailoredConcertCuff(
            wristCenter = wristCenter,
            forearmEnd = forearmEnd,
            palmSpanPx = palmSpanPx,
            sleeveColors = listOf(Color(0xFF232732), Color(0xFF12151C), Color(0xFF080A0E)),
            trimColor = Color(0xFFBFC6D4).copy(alpha = 0.72f),
            buttonColor = Color(0xFFDEC186)
        )
    }

    // 5. Fingers 2..5 seamlessly seated on knuckles
    for (f in 2..5) drawFinger(f, shadowOnly = true)
    for (f in 2..5) drawFinger(f, shadowOnly = false)
}

/**
 * Tailored luxury obsidian/champagne concert sleeve cuff for 3D Studio, Noir Silk & Crystal 3D hands.
 */
private fun DrawScope.drawTailoredConcertCuff(
    wristCenter: Offset,
    forearmEnd: Offset,
    palmSpanPx: Float,
    sleeveColors: List<Color>,
    trimColor: Color,
    buttonColor: Color
) {
    val dir = forearmEnd - wristCenter
    val len = hypot(dir.x.toDouble(), dir.y.toDouble()).toFloat().coerceAtLeast(1f)
    val u = Offset(dir.x / len, dir.y / len)
    val n = Offset(-u.y, u.x)

    val cuffCenter = wristCenter + u * (palmSpanPx * 0.14f)
    val cuffHalfW = palmSpanPx * 0.44f
    val sleeveEnd = cuffCenter + u * (len * 2.5f + palmSpanPx * 2.0f)

    val sleeve = Path().apply {
        moveTo(cuffCenter.x - n.x * cuffHalfW, cuffCenter.y - n.y * cuffHalfW)
        lineTo(cuffCenter.x + n.x * cuffHalfW, cuffCenter.y + n.y * cuffHalfW)
        lineTo(sleeveEnd.x + n.x * cuffHalfW * 1.25f, sleeveEnd.y + n.y * cuffHalfW * 1.25f)
        lineTo(sleeveEnd.x - n.x * cuffHalfW * 1.25f, sleeveEnd.y - n.y * cuffHalfW * 1.25f)
        close()
    }
    drawPath(
        path = sleeve,
        brush = Brush.linearGradient(
            colors = sleeveColors,
            start = cuffCenter - n * cuffHalfW,
            end = cuffCenter + n * cuffHalfW
        )
    )
    // Satin trim band
    drawLine(
        color = trimColor,
        start = cuffCenter - n * cuffHalfW,
        end = cuffCenter + n * cuffHalfW,
        strokeWidth = (palmSpanPx * 0.055f).coerceIn(2.2f, 4.5f),
        cap = StrokeCap.Round
    )
    // Subtle metallic cufflink dot
    val stud = cuffCenter + u * (palmSpanPx * 0.15f) + n * (cuffHalfW * 0.42f)
    val studR = (palmSpanPx * 0.055f).coerceIn(2.5f, 4.8f)
    drawCircle(color = buttonColor, radius = studR, center = stud)
}

/**
 * Red Santa sleeve with two-tier fluffy white fur cuff, golden jingle-bell button,
 * and serrated holly leaves + triple crimson berries matching the reference screenshot!
 */
private fun DrawScope.drawSantaCuffAndSleeve(
    wristCenter: Offset,
    forearmEnd: Offset,
    palmSpanPx: Float,
    mirrorSign: Float
) {
    val dir = forearmEnd - wristCenter
    val len = hypot(dir.x.toDouble(), dir.y.toDouble()).toFloat().coerceAtLeast(1f)
    val u = Offset(dir.x / len, dir.y / len)
    val n = Offset(-u.y, u.x)

    val cuffCenter = wristCenter + u * (palmSpanPx * 0.12f)
    val cuffHalfW = palmSpanPx * 0.54f
    val cuffThick = palmSpanPx * 0.31f
    val sleeveHalfW = cuffHalfW * 0.88f
    val sleeveEnd = cuffCenter + u * (len * 2.5f + palmSpanPx * 2.2f)
    val ink = Color(0xFF23202A)

    // Crimson Santa Coat Sleeve
    val sleeve = Path().apply {
        moveTo(cuffCenter.x - n.x * sleeveHalfW, cuffCenter.y - n.y * sleeveHalfW)
        lineTo(cuffCenter.x + n.x * sleeveHalfW, cuffCenter.y + n.y * sleeveHalfW)
        lineTo(sleeveEnd.x + n.x * sleeveHalfW * 1.28f, sleeveEnd.y + n.y * sleeveHalfW * 1.28f)
        lineTo(sleeveEnd.x - n.x * sleeveHalfW * 1.28f, sleeveEnd.y - n.y * sleeveHalfW * 1.28f)
        close()
    }
    drawPath(
        path = sleeve,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFFE03347), Color(0xFFC41B30), Color(0xFF8C0D1D)),
            start = cuffCenter - n * sleeveHalfW,
            end = cuffCenter + n * sleeveHalfW
        )
    )
    drawPath(path = sleeve, color = ink, style = Stroke(width = 1.8f, join = StrokeJoin.Round))

    // Fabric fold creases on coat sleeve
    for (i in -1..1) {
        val a = cuffCenter + n * (sleeveHalfW * 0.42f * i) + u * (cuffThick * 0.9f)
        val b = cuffCenter + n * (sleeveHalfW * 0.56f * i) + u * (palmSpanPx * 1.35f)
        drawLine(
            color = Color(0xFF6A0816).copy(alpha = 0.42f),
            start = a,
            end = b,
            strokeWidth = (palmSpanPx * 0.036f).coerceAtLeast(1.4f),
            cap = StrokeCap.Round
        )
    }

    // Two-tier fluffy white fur cuff with ink outline & soft lavender-cool inner shadow
    val bumps = 8
    val furCenters = mutableListOf<Pair<Offset, Float>>()
    for (row in 0..1) {
        for (i in 0 until bumps) {
            val t = (i / (bumps - 1f)) * 2f - 1f
            val rowShift = if (row == 0) 0f else 0.45f / bumps
            val c = cuffCenter + n * ((t + rowShift) * cuffHalfW * 0.92f) +
                u * (cuffThick * (if (row == 0) -0.10f else 0.36f))
            val r = cuffThick * (if (row == 0) 0.56f else 0.50f)
            furCenters.add(c to r)
        }
    }
    // Ink silhouette pass behind fur puffs
    furCenters.forEach { (c, r) ->
        drawCircle(color = ink, radius = r + 1.7f, center = c)
    }
    // Fluffy fur puffs fill pass
    furCenters.forEach { (c, r) ->
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, Color(0xFFF2F3F9), Color(0xFFD2D7E8)),
                center = c - Offset(r * 0.22f, r * 0.28f),
                radius = r * 1.25f
            ),
            radius = r,
            center = c
        )
    }

    // Golden spherical jingle-bell button on the fur cuff (with crisp ink outline + cross slit)
    val btn = cuffCenter + u * (cuffThick * 0.36f)
    val btnR = (cuffThick * 0.34f).coerceIn(5.5f, 12f)
    drawCircle(color = ink, radius = btnR + 1.5f, center = btn)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0xFFFFF2B2), Color(0xFFE7BC42), Color(0xFFB3861B)),
            center = btn - Offset(btnR * 0.28f, btnR * 0.28f),
            radius = btnR * 1.35f
        ),
        radius = btnR,
        center = btn
    )
    drawLine(
        color = Color(0xFF5D4208),
        start = btn - Offset(btnR * 0.55f, 0f),
        end = btn + Offset(btnR * 0.55f, 0f),
        strokeWidth = 1.2f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0xFF5D4208),
        start = btn - Offset(0f, btnR * 0.45f),
        end = btn + Offset(0f, btnR * 0.45f),
        strokeWidth = 1.2f,
        cap = StrokeCap.Round
    )

    // Holly leaves & triple red berries perched on top edge of fur cuff (matches left hand in screenshot!)
    val hollyPos = cuffCenter - u * (cuffThick * 0.42f) - n * (cuffHalfW * 0.14f * mirrorSign)
    val leafLen = (palmSpanPx * 0.34f).coerceIn(14f, 34f)
    val leafW = leafLen * 0.38f

    listOf(-1f, 1f).forEach { side ->
        val dirVec = n * side
        val tip = hollyPos + dirVec * leafLen - u * (leafW * 0.18f)
        val mid1 = hollyPos + dirVec * (leafLen * 0.45f) - u * (leafW * 0.72f)
        val mid2 = hollyPos + dirVec * (leafLen * 0.45f) + u * (leafW * 0.46f)
        val leafPath = Path().apply {
            moveTo(hollyPos.x, hollyPos.y)
            quadraticTo(mid1.x, mid1.y, tip.x, tip.y)
            quadraticTo(mid2.x, mid2.y, hollyPos.x, hollyPos.y)
            close()
        }
        drawPath(
            path = leafPath,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF39A85F), Color(0xFF1D7A3F)),
                start = hollyPos,
                end = tip
            )
        )
        drawPath(path = leafPath, color = ink, style = Stroke(width = 1.35f, join = StrokeJoin.Round))
    }

    val berryR = (cuffThick * 0.16f).coerceIn(2.6f, 5.8f)
    val berries = listOf(
        hollyPos - n * (berryR * 0.85f) + u * (berryR * 0.2f),
        hollyPos + n * (berryR * 0.85f) + u * (berryR * 0.2f),
        hollyPos - u * (berryR * 0.75f)
    )
    berries.forEach { bCenter ->
        drawCircle(color = ink, radius = berryR + 1.2f, center = bCenter)
        drawCircle(color = Color(0xFFD92638), radius = berryR, center = bCenter)
        drawCircle(color = Color(0xFFFF8C96), radius = berryR * 0.34f, center = bCenter - Offset(berryR * 0.28f, berryR * 0.28f))
    }
}

private fun buildSmoothPalmPath(
    forearmEnd: Offset,
    wristCenter: Offset,
    mcp2: Offset,
    mcp5: Offset,
    thumbBase: Offset,
    wristHalfW: Float,
    forearmHalfW: Float,
    mirrorSign: Float
): Path {
    val innerWrist = Offset(wristCenter.x - mirrorSign * wristHalfW, wristCenter.y)
    val outerWrist = Offset(wristCenter.x + mirrorSign * wristHalfW, wristCenter.y)
    val innerForearm = Offset(forearmEnd.x - mirrorSign * forearmHalfW, forearmEnd.y)
    val outerForearm = Offset(forearmEnd.x + mirrorSign * forearmHalfW, forearmEnd.y)

    val mcpMid = Offset(
        (mcp2.x + mcp5.x) * 0.5f,
        min(mcp2.y, mcp5.y) - 6f
    )
    val outerPalmEdge = Offset(
        mcp5.x + mirrorSign * 7f,
        lerp(mcp5.y, outerWrist.y, 0.38f)
    )
    val innerThumbWeb = Offset(
        lerp(thumbBase.x, mcp2.x, 0.45f),
        lerp(thumbBase.y, mcp2.y, 0.52f)
    )

    return Path().apply {
        moveTo(innerForearm.x, innerForearm.y)
        lineTo(innerWrist.x, innerWrist.y)
        quadraticTo(
            lerp(innerWrist.x, thumbBase.x, 0.72f),
            lerp(innerWrist.y, thumbBase.y, 0.55f),
            thumbBase.x,
            thumbBase.y
        )
        quadraticTo(innerThumbWeb.x, innerThumbWeb.y, mcp2.x, mcp2.y)
        quadraticTo(mcpMid.x, mcpMid.y, mcp5.x, mcp5.y)
        quadraticTo(outerPalmEdge.x, outerPalmEdge.y, outerWrist.x, outerWrist.y)
        lineTo(outerForearm.x, outerForearm.y)
        close()
    }
}

private fun buildTaperedFingerPath(
    base: Offset,
    mid: Offset,
    tip: Offset,
    baseRadius: Float,
    tipRadius: Float
): Path {
    val d1 = mid - base
    val len1 = hypot(d1.x.toDouble(), d1.y.toDouble()).toFloat().coerceAtLeast(1f)
    val n1 = Offset(-d1.y / len1, d1.x / len1)

    val d2 = tip - mid
    val len2 = hypot(d2.x.toDouble(), d2.y.toDouble()).toFloat().coerceAtLeast(1f)
    val n2 = Offset(-d2.y / len2, d2.x / len2)

    val midN = Offset((n1.x + n2.x) * 0.5f, (n1.y + n2.y) * 0.5f)
    val midNLen = hypot(midN.x.toDouble(), midN.y.toDouble()).toFloat().coerceAtLeast(0.01f)
    val nMid = Offset(midN.x / midNLen, midN.y / midNLen)
    val midRadius = (baseRadius + tipRadius) * 0.52f

    val dirTip = Offset(d2.x / len2, d2.y / len2)
    val tipCap = tip + dirTip * (tipRadius * 0.95f)

    val bL = base - n1 * baseRadius
    val bR = base + n1 * baseRadius
    val mL = mid - nMid * midRadius
    val mR = mid + nMid * midRadius
    val tL = tip - n2 * tipRadius
    val tR = tip + n2 * tipRadius

    return Path().apply {
        moveTo(bL.x, bL.y)
        quadraticTo(mL.x, mL.y, tL.x, tL.y)
        quadraticTo(tipCap.x - n2.x * tipRadius * 0.45f, tipCap.y - n2.y * tipRadius * 0.45f, tipCap.x, tipCap.y)
        quadraticTo(tipCap.x + n2.x * tipRadius * 0.45f, tipCap.y + n2.y * tipRadius * 0.45f, tR.x, tR.y)
        quadraticTo(mR.x, mR.y, bR.x, bR.y)
        quadraticTo(base.x - (d1.x / len1) * baseRadius * 0.4f, base.y - (d1.y / len1) * baseRadius * 0.4f, bL.x, bL.y)
        close()
    }
}

private fun DrawScope.drawPianoFallboard(
    proj: StageProjection,
    sustainPedalDown: Boolean,
    isFallingNoteMode: Boolean
) {
    val tl = proj.project(0f, -0.26f, 0.12f)
    val tr = proj.project(1f, -0.26f, 0.12f)
    val bl = proj.project(0f, 0.0f, 0.015f)
    val br = proj.project(1f, 0.0f, 0.015f)

    val fallboardPath = Path().apply {
        moveTo(tl.x, tl.y)
        lineTo(tr.x, tr.y)
        lineTo(br.x, br.y)
        lineTo(bl.x, bl.y)
        close()
    }
    if (isFallingNoteMode) {
        drawPath(
            path = fallboardPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFEDF0F6), Color(0xFFDCE1EB)),
                startY = tl.y,
                endY = bl.y
            )
        )
        drawLine(
            color = Color(0xFF22252E),
            start = bl,
            end = br,
            strokeWidth = 2.0f
        )
    } else {
        drawPath(
            path = fallboardPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF07080A), Color(0xFF14161D), Color(0xFF08090C)),
                startY = tl.y,
                endY = bl.y
            )
        )
        val trimL = proj.project(0.015f, -0.04f, 0.042f)
        val trimR = proj.project(0.985f, -0.04f, 0.042f)
        drawLine(
            color = LuxuryNoirPalette.secondary.copy(alpha = if (sustainPedalDown) 0.90f else 0.50f),
            start = trimL,
            end = trimR,
            strokeWidth = if (sustainPedalDown) 2.2f else 1.4f
        )

        val feltBackL = proj.project(0f, -0.014f, 0.01f)
        val feltBackR = proj.project(1f, -0.014f, 0.01f)
        val feltFrontL = proj.project(0f, 0.014f, 0f)
        val feltFrontR = proj.project(1f, 0.014f, 0f)
        val feltPath = Path().apply {
            moveTo(feltBackL.x, feltBackL.y)
            lineTo(feltBackR.x, feltBackR.y)
            lineTo(feltFrontR.x, feltFrontR.y)
            lineTo(feltFrontL.x, feltFrontL.y)
            close()
        }
        drawPath(
            feltPath,
            color = if (sustainPedalDown) Color(0xFF961D2C) else Color(0xFF6B1520)
        )
    }
}

private fun DrawScope.drawPerspectiveKeyboard(
    proj: StageProjection,
    keys: List<KeyRect>,
    activeMidiHands: Map<Int, Hand>,
    manualMidiKeys: Set<Int>,
    nextLeftMidis: Set<Int>,
    nextRightMidis: Set<Int>,
    showKeyNames: Boolean,
    isFallingNoteMode: Boolean,
    textMeasurer: TextMeasurer
) {
    val palette = if (isFallingNoteMode) FallingNotePalette else LuxuryNoirPalette

    keys.filter { !it.isBlack }.forEach { key ->
        val hand = activeMidiHands[key.midi]
        val isManual = key.midi in manualMidiKeys
        val isPressed = hand != null || isManual
        val drop = if (isPressed) -0.044f else 0f

        val x0 = key.xFraction + key.widthFraction * 0.022f
        val x1 = key.xFraction + key.widthFraction * 0.978f

        val topL = proj.project(x0, 0.01f, drop)
        val topR = proj.project(x1, 0.01f, drop)
        val frontL = proj.project(x0, 1.0f, drop)
        val frontR = proj.project(x1, 1.0f, drop)

        val topColorStart = when {
            hand == Hand.RIGHT || isManual -> if (isFallingNoteMode) Color(0xFFFFD9DE) else Color(0xFFFFF2CE)
            hand == Hand.LEFT -> if (isFallingNoteMode) Color(0xFFD3F3E0) else Color(0xFFEDF1F8)
            else -> if (isFallingNoteMode) Color(0xFFF6F8FC) else Color(0xFFEBE8DF)
        }
        val topColorEnd = when {
            hand == Hand.RIGHT || isManual -> palette.rightHand
            hand == Hand.LEFT -> palette.leftHand
            else -> if (isFallingNoteMode) Color.White else Color(0xFFFDFCF9)
        }

        val keyFace = Path().apply {
            moveTo(topL.x, topL.y)
            lineTo(topR.x, topR.y)
            lineTo(frontR.x, frontR.y)
            lineTo(frontL.x, frontL.y)
            close()
        }
        drawPath(
            path = keyFace,
            brush = Brush.verticalGradient(
                colors = listOf(topColorStart, topColorEnd),
                startY = topL.y,
                endY = frontL.y
            )
        )
        drawPath(
            keyFace,
            color = if (isFallingNoteMode) Color(0xFF1F222A) else Color(0xFF20232C),
            style = Stroke(width = if (isFallingNoteMode) 1.3f else 0.95f)
        )

        val lipHeight = if (isPressed) 0.032f else 0.068f
        val lipBotL = proj.project(x0, 1.0f, drop - lipHeight)
        val lipBotR = proj.project(x1, 1.0f, drop - lipHeight)
        val lipPath = Path().apply {
            moveTo(frontL.x, frontL.y)
            lineTo(frontR.x, frontR.y)
            lineTo(lipBotR.x, lipBotR.y)
            lineTo(lipBotL.x, lipBotL.y)
            close()
        }
        drawPath(
            path = lipPath,
            color = when {
                hand == Hand.RIGHT || isManual -> palette.rightHandDeep
                hand == Hand.LEFT -> palette.leftHandDeep
                else -> if (isFallingNoteMode) Color(0xFFD8DEE9) else Color(0xFFC9C4B8)
            }
        )
        drawPath(
            lipPath,
            color = if (isFallingNoteMode) Color(0xFF1F222A) else Color(0xFF1E212B),
            style = Stroke(width = if (isFallingNoteMode) 1.2f else 0.8f)
        )

        val isNextR = key.midi in nextRightMidis
        val isNextL = key.midi in nextLeftMidis
        if ((isNextR || isNextL) && !isPressed) {
            val glowColor = if (isNextR) palette.rightHand else palette.leftHand
            val c = proj.project((x0 + x1) * 0.5f, 0.85f, 0.002f)
            drawCircle(color = glowColor.copy(alpha = 0.28f), radius = 8.5f, center = c)
            drawCircle(color = glowColor, radius = 4.0f, center = c)
        }

        if (showKeyNames && key.midi % 12 == 0 && size.width >= 28f && size.height >= 28f) {
            val labelPos = proj.project((x0 + x1) * 0.5f, 0.91f, drop)
            val keyPx = abs(frontR.x - frontL.x)
            val lx = (labelPos.x - 8f).coerceIn(0f, (size.width - 18f).coerceAtLeast(0f))
            val ly = (labelPos.y - 10f).coerceIn(0f, (size.height - 14f).coerceAtLeast(0f))
            if (keyPx >= 14f) {
                drawText(
                    textMeasurer = textMeasurer,
                    text = midiNoteName(key.midi),
                    style = TextStyle(
                        fontFamily = StudioMonoFont,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPressed) Color.White else Color(0xFF5D6372)
                    ),
                    topLeft = Offset(lx, ly)
                )
            }
        }
    }

    keys.filter { it.isBlack }.forEach { key ->
        val hand = activeMidiHands[key.midi]
        val isManual = key.midi in manualMidiKeys
        val isPressed = hand != null || isManual
        val topH = if (isPressed) 0.015f else 0.052f
        val x0 = key.xFraction
        val x1 = key.xFraction + key.widthFraction
        val inset = key.widthFraction * 0.14f

        val baseBL = proj.project(x0, 0.01f, 0f)
        val baseBR = proj.project(x1, 0.01f, 0f)
        val baseFL = proj.project(x0, 0.62f, 0f)
        val baseFR = proj.project(x1, 0.62f, 0f)
        val basePath = Path().apply {
            moveTo(baseBL.x, baseBL.y)
            lineTo(baseBR.x, baseBR.y)
            lineTo(baseFR.x, baseFR.y)
            lineTo(baseFL.x, baseFL.y)
            close()
        }
        drawPath(basePath, color = Color(0xFF0A0B0F))

        val topBL = proj.project(x0 + inset, 0.01f, topH)
        val topBR = proj.project(x1 - inset, 0.01f, topH)
        val topFL = proj.project(x0 + inset, 0.57f, topH)
        val topFR = proj.project(x1 - inset, 0.57f, topH)

        val bevelPath = Path().apply {
            moveTo(topFL.x, topFL.y)
            lineTo(topFR.x, topFR.y)
            lineTo(baseFR.x, baseFR.y)
            lineTo(baseFL.x, baseFL.y)
            close()
        }
        drawPath(
            path = bevelPath,
            color = when {
                hand == Hand.RIGHT || isManual -> palette.rightHandDeep
                hand == Hand.LEFT -> palette.leftHandDeep
                else -> Color(0xFF181B23)
            }
        )

        val topPath = Path().apply {
            moveTo(topBL.x, topBL.y)
            lineTo(topBR.x, topBR.y)
            lineTo(topFR.x, topFR.y)
            lineTo(topFL.x, topFL.y)
            close()
        }
        val topFill = when {
            hand == Hand.RIGHT || isManual -> Brush.verticalGradient(listOf(palette.rightHandHighlight, palette.rightHand))
            hand == Hand.LEFT -> Brush.verticalGradient(listOf(palette.leftHandHighlight, palette.leftHand))
            else -> Brush.verticalGradient(listOf(Color(0xFF2D313D), Color(0xFF12141A)))
        }
        drawPath(path = topPath, brush = topFill)
        drawPath(
            path = topPath,
            color = Color.White.copy(alpha = if (isPressed) 0.40f else 0.16f),
            style = Stroke(width = 0.85f)
        )

        val isNextR = key.midi in nextRightMidis
        val isNextL = key.midi in nextLeftMidis
        if ((isNextR || isNextL) && !isPressed) {
            val glowColor = if (isNextR) palette.rightHand else palette.leftHand
            val c = proj.project((x0 + x1) * 0.5f, 0.45f, topH + 0.004f)
            drawCircle(color = glowColor.copy(alpha = 0.32f), radius = 7.5f, center = c)
            drawCircle(color = glowColor, radius = 3.5f, center = c)
        }
    }
}

private fun pitchLetterOnly(midi: Int): String {
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return names[midi.coerceIn(0, 127) % 12]
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
