package com.example.ui.hands

import com.example.music.model.Hand
import com.example.ui.piano.KeyRect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val l = length().coerceAtLeast(1e-5f)
        return Vec3(x / l, y / l, z / l)
    }
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
}

fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 {
    val c = t.coerceIn(0f, 1f)
    return Vec3(
        a.x + (b.x - a.x) * c,
        a.y + (b.y - a.y) * c,
        a.z + (b.z - a.z) * c
    )
}

data class FingerJointChain3D(
    val fingerNumber: Int,
    val mcp: Vec3,
    val pip: Vec3,
    val dip: Vec3,
    val tip: Vec3,
    val baseRadius: Float,
    val midRadius: Float,
    val tipRadius: Float,
    val pressFrac: Float,
    val isPressed: Boolean,
    val isBlackTarget: Boolean,
    val targetTip: Vec3 = tip,
    val targetMidi: Int = -1
)

data class HandCalibrationDebugEntry(
    val hand: Hand,
    val finger: Int,
    val midi: Int,
    val keyName: String,
    val targetPos: Vec3,
    val actualTip: Vec3,
    val errorWorldUnits: Float,
    val spanWhiteKeys: Float,
    val wristPos: Vec3,
    val onsetBeat: Double,
    val releaseBeat: Double,
    val confidence: Float
)

data class Hand3DSkeleton(
    val hand: Hand,
    val centerXWorld: Float,
    val wristCenter: Vec3,
    val forearmEnd: Vec3,
    val palmRadiusX: Float,
    val palmThicknessY: Float,
    val palmLengthZ: Float,
    val rollTiltRad: Float,
    val fingers: Map<Int, FingerJointChain3D>,
    val activeSpanWhiteKeys: Float = 0f,
    val maxAllowedSpanWhiteKeys: Float = 10.8f
)

/**
 * Analytical 3D piano keybed geometry + 3-joint finger Inverse Kinematics solver.
 */
object Hand3DKinematics {

    const val KEYBED_WIDTH = 4.30f
    const val KEYBED_Z_BACK = 0.00f
    const val KEYBED_Z_FRONT = 0.56f
    const val BLACK_KEY_Z_BACK = 0.00f
    const val BLACK_KEY_Z_FRONT = 0.34f
    const val WHITE_KEY_TOP_Y = 0.0f
    const val BLACK_KEY_TOP_Y = 0.078f
    const val KEY_PRESS_DIP_Y = 0.048f
    const val BLACK_KEY_PRESS_DIP_Y = 0.038f

    fun normXToWorldX(xFraction: Float): Float = (xFraction - 0.5f) * KEYBED_WIDTH

    fun worldXToNormX(worldX: Float): Float = (worldX / KEYBED_WIDTH) + 0.5f

    const val MAX_SPAN_WHITE_KEYS_BASE = 11.2f // ~11th–12th maximum anatomical adult span

    /**
     * Computes full 3D anatomical hand skeleton and 3-joint IK finger positions over the keybed.
     * Enforces constant bone lengths (never stretches fingers), shifts wrist X/Z dynamically for
     * black keys and wide intervals, and tracks calibration accuracy relative to real key centers.
     */
    fun solveHandSkeleton(
        hand: Hand,
        pose: SmoothedHandPose,
        pressedFingerToMidi: Map<Int, Int>,
        keys: List<KeyRect>,
        keyMap: Map<Int, KeyRect>,
        handSizeScale: Float = 1.12f
    ): Hand3DSkeleton {
        val isLeft = hand == Hand.LEFT
        val mirror = if (isLeft) -1f else 1f
        val safeUserScale = handSizeScale.coerceIn(0.85f, 1.32f)
        val whiteKeyNormW = keys.firstOrNull { !it.isBlack }?.widthFraction ?: (1f / 52f)
        val whiteKeyWorldW = (whiteKeyNormW * KEYBED_WIDTH).coerceIn(0.078f, 0.22f)
        // Proportional anatomical scale keeping palm/fingers consistent with real grand piano key widths
        val baseKeyScale = (whiteKeyWorldW / 0.082f).coerceIn(1.02f, 1.44f)
        val handScale = baseKeyScale * safeUserScale

        val centerWorldX = normXToWorldX(pose.centerXNorm)

        // Smoothly damped wrist lateral pronation, drop, roll tilt & forward black-key slide
        val avgDeltaNorm = pose.smoothAvgDeltaNorm
        val lateralLean = (avgDeltaNorm * KEYBED_WIDTH * 0.20f).coerceIn(-0.16f * handScale, 0.16f * handScale)
        val avgPress = pose.smoothAvgPress
        val wristDrop = avgPress * 0.014f * handScale
        val forwardZ = pose.wristForwardZ.coerceIn(0f, 0.26f)

        val blackArchLiftY = (forwardZ / 0.18f).coerceIn(0f, 1f) * 0.038f * handScale
        val wristCenter = Vec3(
            x = centerWorldX + mirror * 0.012f * handScale - lateralLean * 0.18f,
            y = 0.106f * handScale + blackArchLiftY - wristDrop,
            z = KEYBED_Z_FRONT + 0.14f * handScale - forwardZ
        )
        val forearmEnd = Vec3(
            x = wristCenter.x + mirror * 0.042f * handScale - lateralLean * 0.24f,
            y = wristCenter.y - 0.012f * handScale,
            z = wristCenter.z + 0.42f * handScale
        )

        val rollTiltRad = ((avgDeltaNorm * 2.4f) + mirror * 0.02f).coerceIn(-0.18f, 0.18f)

        // Tight anatomical knuckle (MCP) offsets relative to wrist center (matches real adult hand width ~3.2 white keys)
        val mcpOffsets = mapOf(
            1 to Vec3(-mirror * 0.086f * handScale, -0.008f * handScale, -0.086f * handScale),
            2 to Vec3(-mirror * 0.080f * handScale, +0.014f * handScale, -0.214f * handScale),
            3 to Vec3(-mirror * 0.022f * handScale, +0.018f * handScale, -0.232f * handScale),
            4 to Vec3(+mirror * 0.032f * handScale, +0.014f * handScale, -0.218f * handScale),
            5 to Vec3(+mirror * 0.084f * handScale, +0.008f * handScale, -0.194f * handScale)
        )

        // Reach-verified constant phalanx lengths covering both white and black keybeds without bone stretching
        val phalanxLengths = mapOf(
            1 to Triple(0.118f * handScale, 0.092f * handScale, 0.072f * handScale), // 0.282 * s
            2 to Triple(0.142f * handScale, 0.098f * handScale, 0.072f * handScale), // 0.312 * s
            3 to Triple(0.158f * handScale, 0.106f * handScale, 0.078f * handScale), // 0.342 * s
            4 to Triple(0.144f * handScale, 0.098f * handScale, 0.072f * handScale), // 0.314 * s
            5 to Triple(0.120f * handScale, 0.082f * handScale, 0.064f * handScale)  // 0.266 * s
        )

        val fingerBaseR = 0.0235f * handScale
        val fingers = LinkedHashMap<Int, FingerJointChain3D>(5)

        var minTipX = Float.MAX_VALUE
        var maxTipX = -Float.MAX_VALUE

        for (f in 1..5) {
            val press = pose.fingerPress[f].coerceIn(0f, 1f)
            val pressedMidi = pressedFingerToMidi[f]
            val isPressed = pressedMidi != null
            val targetNormX = if (pose.fingerTargetX[f] > 0f) pose.fingerTargetX[f] else pose.centerXNorm
            val isBlack = pose.fingerTargetIsBlack[f]
            val blackBlend = pose.fingerBlackBlend[f].coerceIn(0f, 1f)
            val exactKeyRect = pressedMidi?.let { keyMap[it] }
            val targetWorldX = if (exactKeyRect != null) {
                normXToWorldX(exactKeyRect.xFraction + exactKeyRect.widthFraction * 0.5f)
            } else {
                normXToWorldX(targetNormX)
            }

            val mcp = wristCenter + (mcpOffsets[f] ?: Vec3(0f, 0f, -0.22f))

            val radiusMul = when (f) {
                1 -> 1.12f
                3 -> 1.02f
                5 -> 0.84f
                else -> 0.96f
            }
            val tipR = fingerBaseR * radiusMul * 0.70f

            // Exact contact heights accounting for tip pad radius so pressed fingertips ride cleanly ON TOP of keys!
            val whiteKeyDepressedTopY = WHITE_KEY_TOP_Y - KEY_PRESS_DIP_Y * 0.90f
            val blackKeyDepressedTopY = BLACK_KEY_TOP_Y - BLACK_KEY_PRESS_DIP_Y * 0.90f
            val keySurfaceRestY = WHITE_KEY_TOP_Y + (BLACK_KEY_TOP_Y - WHITE_KEY_TOP_Y) * blackBlend
            val keySurfacePressedY = whiteKeyDepressedTopY + (blackKeyDepressedTopY - whiteKeyDepressedTopY) * blackBlend
            val struckY = keySurfacePressedY + tipR * 0.92f
            val hoverY = keySurfaceRestY + (0.042f + if (f == 1) -0.005f else 0.006f) * handScale
            val targetY = (hoverY + (struckY - hoverY) * press).coerceAtLeast(keySurfacePressedY + tipR * 0.90f)

            val whiteActiveZ = when (f) {
                1 -> 0.44f
                2 -> 0.34f
                3 -> 0.31f
                4 -> 0.34f
                else -> 0.39f
            }
            val blackActiveZ = when (f) {
                1 -> 0.25f
                3 -> 0.17f
                5 -> 0.22f
                else -> 0.19f
            }
            val activeZ = whiteActiveZ + (blackActiveZ - whiteActiveZ) * blackBlend
            val targetZ = activeZ + (1f - press) * 0.016f
            val desiredTip = Vec3(targetWorldX, targetY, targetZ)

            val (l1, l2, l3) = phalanxLengths[f]!!
            val (pip, dip, tip) = solveCurvedPianistFingerIK(
                fingerNum = f,
                mcp = mcp,
                desiredTip = desiredTip,
                l1 = l1,
                l2 = l2,
                l3 = l3,
                mirrorSign = mirror
            )

            minTipX = min(minTipX, tip.x)
            maxTipX = max(maxTipX, tip.x)

            fingers[f] = FingerJointChain3D(
                fingerNumber = f,
                mcp = mcp,
                pip = pip,
                dip = dip,
                tip = tip,
                baseRadius = fingerBaseR * radiusMul,
                midRadius = fingerBaseR * radiusMul * 0.84f,
                tipRadius = tipR,
                pressFrac = press,
                isPressed = isPressed,
                isBlackTarget = isBlack,
                targetTip = desiredTip,
                targetMidi = pressedMidi ?: -1
            )
        }

        val spanKeys = if (maxTipX >= minTipX) ((maxTipX - minTipX) / whiteKeyWorldW).coerceAtLeast(0f) else 0f

        return Hand3DSkeleton(
            hand = hand,
            centerXWorld = centerWorldX,
            wristCenter = wristCenter,
            forearmEnd = forearmEnd,
            palmRadiusX = 0.148f * handScale,
            palmThicknessY = 0.042f * handScale,
            palmLengthZ = 0.235f * handScale,
            rollTiltRad = rollTiltRad,
            fingers = fingers,
            activeSpanWhiteKeys = spanKeys,
            maxAllowedSpanWhiteKeys = MAX_SPAN_WHITE_KEYS_BASE * safeUserScale
        )
    }

    /**
     * Curves a 3-bone finger chain gently so its fingertip reaches [desiredTip] with a
     * relaxed, natural human pianist posture (soft knuckle slope, gentle fingertip contact).
     */
    private fun solveCurvedPianistFingerIK(
        fingerNum: Int,
        mcp: Vec3,
        desiredTip: Vec3,
        l1: Float,
        l2: Float,
        l3: Float,
        mirrorSign: Float
    ): Triple<Vec3, Vec3, Vec3> {
        val toTip = desiredTip - mcp
        val rawDist = toTip.length().coerceAtLeast(1e-4f)
        val totalLen = l1 + l2 + l3
        val maxReach = totalLen * 0.99f
        val dist = min(rawDist, maxReach)
        val dir = toTip / rawDist
        val clampedTip = mcp + dir * dist

        val upIn = if (fingerNum == 1) {
            Vec3(-mirrorSign * 0.42f, 0.91f, 0f).normalized()
        } else {
            Vec3(0f, 1f, 0f)
        }
        val uRaw = upIn - dir * upIn.dot(dir)
        val u = if (uRaw.length() > 1e-4f) uRaw.normalized() else Vec3(0f, 1f, 0f)

        val pat = if (fingerNum == 1) {
            floatArrayOf(0.24f, -0.16f, -0.38f)
        } else {
            floatArrayOf(0.36f, -0.22f, -0.52f)
        }
        val len = floatArrayOf(l1, l2, l3)

        fun eval2D(c: Float): Array<FloatArray> {
            val p = Array(4) { FloatArray(2) }
            for (i in 0..2) {
                val a = c * pat[i]
                p[i + 1][0] = p[i][0] + len[i] * cos(a)
                p[i + 1][1] = p[i][1] + len[i] * sin(a)
            }
            return p
        }

        var lo = 0.02f
        var hi = 3.80f
        repeat(24) {
            val mid = (lo + hi) * 0.5f
            val e = eval2D(mid)[3]
            if (hypot(e[0].toDouble(), e[1].toDouble()).toFloat() > dist) lo = mid else hi = mid
        }
        val pts = eval2D((lo + hi) * 0.5f)
        val theta = -atan2(pts[3][1], pts[3][0])
        val cosT = cos(theta)
        val sinT = sin(theta)

        fun toWorld(pt: FloatArray): Vec3 {
            val x = cosT * pt[0] - sinT * pt[1]
            val y = sinT * pt[0] + cosT * pt[1]
            return mcp + dir * x + u * y
        }

        val solvedTip = if (rawDist > maxReach) clampedTip else toWorld(pts[3])
        return Triple(toWorld(pts[1]), toWorld(pts[2]), solvedTip)
    }

    private operator fun Vec3.div(s: Float) = Vec3(x / s, y / s, z / s)

    /**
     * Intersects a ray with an infinite horizontal plane `y = planeY` and returns the hit point if t > 0.
     */
    fun intersectRayWithPlaneY(
        rayOrigin: Vec3,
        rayDir: Vec3,
        planeY: Float
    ): Vec3? {
        if (abs(rayDir.y) < 1e-5f) return null
        val t = (planeY - rayOrigin.y) / rayDir.y
        if (t <= 0f) return null
        return rayOrigin + rayDir * t
    }
}
