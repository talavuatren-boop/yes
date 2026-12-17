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
    val isBlackTarget: Boolean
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
    val fingers: Map<Int, FingerJointChain3D>
)

/**
 * Analytical 3D piano keybed geometry + 3-joint finger Inverse Kinematics solver.
 */
object Hand3DKinematics {

    const val KEYBED_WIDTH = 4.30f
    const val KEYBED_Z_BACK = -0.62f
    const val KEYBED_Z_FRONT = 0.56f
    const val BLACK_KEY_Z_BACK = -0.62f
    const val BLACK_KEY_Z_FRONT = 0.14f
    const val WHITE_KEY_TOP_Y = 0.0f
    const val BLACK_KEY_TOP_Y = 0.056f
    const val KEY_PRESS_DIP_Y = 0.044f

    fun normXToWorldX(xFraction: Float): Float = (xFraction - 0.5f) * KEYBED_WIDTH

    fun worldXToNormX(worldX: Float): Float = (worldX / KEYBED_WIDTH) + 0.5f

    /**
     * Computes full 3D anatomical hand skeleton and 3-joint IK finger positions over the keybed.
     */
    fun solveHandSkeleton(
        hand: Hand,
        pose: SmoothedHandPose,
        pressedFingerToMidi: Map<Int, Int>,
        keys: List<KeyRect>,
        keyMap: Map<Int, KeyRect>
    ): Hand3DSkeleton {
        val isLeft = hand == Hand.LEFT
        val mirror = if (isLeft) -1f else 1f
        val whiteKeyNormW = keys.firstOrNull { !it.isBlack }?.widthFraction ?: (1f / 28f)
        val whiteKeyWorldW = (whiteKeyNormW * KEYBED_WIDTH).coerceIn(0.082f, 0.22f)
        val handScale = (whiteKeyWorldW / 0.125f).coerceIn(0.76f, 1.38f)

        val centerWorldX = normXToWorldX(pose.centerXNorm)

        // Subtle natural wrist rotation & lateral pronation toward active chord center
        val activeTargets = (1..5).filter { pressedFingerToMidi.containsKey(it) }
        val avgDeltaNorm = if (activeTargets.isNotEmpty()) {
            activeTargets.map { pose.fingerTargetX[it] - pose.centerXNorm }.average().toFloat()
        } else {
            0f
        }
        val lateralLean = (avgDeltaNorm * KEYBED_WIDTH * 0.26f).coerceIn(-0.22f * handScale, 0.22f * handScale)
        val avgPress = (1..5).map { pose.fingerPress[it] }.average().toFloat()
        val wristDrop = avgPress * 0.028f * handScale

        val wristCenter = Vec3(
            x = centerWorldX + mirror * 0.045f * handScale - lateralLean * 0.30f,
            y = 0.215f * handScale - wristDrop,
            z = KEYBED_Z_FRONT + 0.26f * handScale
        )
        val forearmEnd = Vec3(
            x = wristCenter.x + mirror * 0.11f * handScale - lateralLean * 0.45f,
            y = wristCenter.y - 0.055f * handScale,
            z = wristCenter.z + 0.72f * handScale
        )

        // Roll tilt subtly lifts outer fingers during scales/arpeggios
        val rollTiltRad = ((avgDeltaNorm * 4.2f) + mirror * 0.06f).coerceIn(-0.28f, 0.28f)

        // Anatomical knuckle (MCP) offsets relative to wrist center
        val mcpOffsets = mapOf(
            1 to Vec3(-mirror * 0.225f * handScale, -0.022f * handScale, -0.155f * handScale),
            2 to Vec3(-mirror * 0.148f * handScale, +0.024f * handScale, -0.325f * handScale),
            3 to Vec3(-mirror * 0.030f * handScale, +0.034f * handScale, -0.345f * handScale),
            4 to Vec3(+mirror * 0.088f * handScale, +0.024f * handScale, -0.322f * handScale),
            5 to Vec3(+mirror * 0.200f * handScale, +0.008f * handScale, -0.282f * handScale)
        )

        // Phalanx segment lengths scaled per finger (cm-proportioned)
        val phalanxLengths = mapOf(
            1 to Triple(0.115f * handScale, 0.095f * handScale, 0.075f * handScale),
            2 to Triple(0.165f * handScale, 0.112f * handScale, 0.086f * handScale),
            3 to Triple(0.180f * handScale, 0.122f * handScale, 0.092f * handScale),
            4 to Triple(0.168f * handScale, 0.115f * handScale, 0.086f * handScale),
            5 to Triple(0.135f * handScale, 0.092f * handScale, 0.074f * handScale)
        )

        val fingerBaseR = 0.036f * handScale
        val fingers = LinkedHashMap<Int, FingerJointChain3D>(5)

        for (f in 1..5) {
            val press = pose.fingerPress[f].coerceIn(0f, 1f)
            val isPressed = pressedFingerToMidi.containsKey(f)
            val targetNormX = if (pose.fingerTargetX[f] > 0f) pose.fingerTargetX[f] else pose.centerXNorm
            val isBlack = pose.fingerTargetIsBlack[f]
            val targetWorldX = normXToWorldX(targetNormX)

            val mcp = wristCenter + (mcpOffsets[f] ?: Vec3(0f, 0f, -0.3f))

            val keySurfaceY = if (isBlack) BLACK_KEY_TOP_Y else WHITE_KEY_TOP_Y
            val struckY = keySurfaceY - KEY_PRESS_DIP_Y * 0.85f
            val hoverY = keySurfaceY + (0.095f + if (f == 1) -0.012f else 0.014f) * handScale
            val targetY = hoverY + (struckY - hoverY) * press

            val activeZ = when {
                f == 1 && isBlack -> -0.02f
                f == 1 -> 0.40f
                isBlack -> -0.14f
                f == 5 -> 0.31f
                else -> 0.24f
            }
            val targetZ = activeZ + (1f - press) * 0.03f
            val desiredTip = Vec3(targetWorldX, targetY, targetZ)

            val (l1, l2, l3) = phalanxLengths[f]!!
            val (pip, dip, tip) = solveThreeJointFingerIK(
                fingerNum = f,
                mcp = mcp,
                desiredTip = desiredTip,
                l1 = l1,
                l2 = l2,
                l3 = l3,
                press = press,
                mirrorSign = mirror,
                handScale = handScale
            )

            val radiusMul = when (f) {
                1 -> 1.15f
                3 -> 1.00f
                5 -> 0.84f
                else -> 0.94f
            }

            fingers[f] = FingerJointChain3D(
                fingerNumber = f,
                mcp = mcp,
                pip = pip,
                dip = dip,
                tip = tip,
                baseRadius = fingerBaseR * radiusMul,
                midRadius = fingerBaseR * radiusMul * 0.84f,
                tipRadius = fingerBaseR * radiusMul * 0.68f,
                pressFrac = press,
                isPressed = isPressed,
                isBlackTarget = isBlack
            )
        }

        return Hand3DSkeleton(
            hand = hand,
            centerXWorld = centerWorldX,
            wristCenter = wristCenter,
            forearmEnd = forearmEnd,
            palmRadiusX = 0.22f * handScale,
            palmThicknessY = 0.056f * handScale,
            palmLengthZ = 0.33f * handScale,
            rollTiltRad = rollTiltRad,
            fingers = fingers
        )
    }

    /**
     * Two-stage Law-of-Cosines Inverse Kinematics solving MCP -> PIP -> DIP -> Tip
     * with natural curved pianist dorsal arch and fingertip strike pitch.
     */
    private fun solveThreeJointFingerIK(
        fingerNum: Int,
        mcp: Vec3,
        desiredTip: Vec3,
        l1: Float,
        l2: Float,
        l3: Float,
        press: Float,
        mirrorSign: Float,
        handScale: Float
    ): Triple<Vec3, Vec3, Vec3> {
        val toTip = desiredTip - mcp
        val maxReach = (l1 + l2 + l3) * 0.975f
        val dist = toTip.length()
        val clampedTip = if (dist > maxReach && dist > 1e-4f) {
            mcp + toTip.normalized() * maxReach
        } else {
            desiredTip
        }

        // Distal joint (DIP) sits behind & slightly above fingertip along natural downward pianist strike angle
        val strikePitch = if (fingerNum == 1) 0.42f + 0.26f * press else 0.72f + 0.32f * press
        val lateralVec = Vec3(clampedTip.x - mcp.x, 0f, clampedTip.z - mcp.z)
        val horizDir = if (lateralVec.length() > 1e-4f) lateralVec.normalized() else Vec3(0f, 0f, -1f)

        val dipOffset = Vec3(
            x = -horizDir.x * cos(strikePitch) * l3 + if (fingerNum == 1) -mirrorSign * 0.012f * handScale else 0f,
            y = sin(strikePitch) * l3,
            z = -horizDir.z * cos(strikePitch) * l3
        )
        val dip = clampedTip + dipOffset

        // Solve 2-bone IK in the plane spanning (mcp -> dip) and dorsal UP normal
        val span = dip - mcp
        val d = span.length().coerceIn(0.05f * handScale, (l1 + l2) * 0.992f)
        val dir = span.normalized()

        // Dorsal up vector tilted slightly outward for thumb
        val worldUp = if (fingerNum == 1) {
            Vec3(-mirrorSign * 0.38f, 0.92f, 0f).normalized()
        } else {
            Vec3(0f, 1f, 0f)
        }
        val bendPlaneRight = dir.cross(worldUp)
        val dorsalUp = if (bendPlaneRight.length() > 1e-4f) {
            bendPlaneRight.cross(dir).normalized()
        } else {
            Vec3(0f, 1f, 0f)
        }

        val cosAngle = ((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-0.995f, 0.995f)
        val sinAngle = sqrt(max(0f, 1f - cosAngle * cosAngle))

        // PIP joint arches upward in dorsal direction
        val pip = mcp + (dir * (l1 * cosAngle)) + (dorsalUp * (l1 * sinAngle))
        return Triple(pip, dip, clampedTip)
    }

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
