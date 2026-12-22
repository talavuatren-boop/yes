package com.example.ui.hands

import com.example.music.model.Hand
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural high-resolution rigged polygonal 3D human hand mesh builder & skinning animator.
 *
 * Replaces blob/capsule raymarching with watertight anatomical triangle geometry:
 * - Sculpted flattened-arch palm with thenar thumb muscle, hypothenar edge & hollow underside
 * - Slender oval wrist and natural forearm with tailored sleeve region
 * - 5 individually lofted anatomical fingers & thumb with joint contours, soft fingertip pads,
 *   and baked dorsal fingernail masks
 * - Smooth joint-blended skeletal skinning driven directly by [Hand3DSkeleton]
 *
 * Vertex layout (interleaved floats, stride = 10 floats / 40 bytes):
 *   [0..2] position (x, y, z)
 *   [3..5] smooth outward normal (nx, ny, nz)
 *   [6]    nailMask (0..1 dorsal fingernail plate)
 *   [7]    jointBlush (0..1 knuckles & fingertip capillary tint)
 *   [8]    sleeveMask (0 = bare skin/glove, 1 = sleeve/cuff)
 *   [9]    ambientOcclusion (0.55..1.0 palmar/interdigital AO)
 */
class AnatomicalHandMeshBuffer(val hand: Hand) {

    companion object {
        const val FLOATS_PER_VERTEX = 10
        private const val PALM_RINGS = 20
        private const val PALM_RADIAL = 28
        private const val FINGER_RINGS = 21
        private const val FINGER_RADIAL = 16
        private const val FINGER_CAP_RINGS = 4
    }

    val vertexCount: Int
    val vertexData: FloatArray
    val indices: ShortArray
    val indexCount: Int

    // Palm ring base offset and per-finger vertex range for fast normal recomputation
    private val palmVertCount: Int
    private val fingerVertStart = IntArray(5)
    private val fingerRingCount = FINGER_RINGS + FINGER_CAP_RINGS

    init {
        val idxList = ArrayList<Short>(14_000)

        // 1. Palm + Wrist + Forearm open tube + closed distal knuckle dome + closed proximal cap
        var vCursor = 0
        palmVertCount = PALM_RINGS * PALM_RADIAL + 2 // +1 distal center, +1 proximal center
        val palmDistalApex = PALM_RINGS * PALM_RADIAL
        val palmProximalApex = palmDistalApex + 1
        vCursor += palmVertCount

        // Quad grid along palm stations
        for (r in 0 until PALM_RINGS - 1) {
            for (s in 0 until PALM_RADIAL) {
                val sNext = (s + 1) % PALM_RADIAL
                val a = r * PALM_RADIAL + s
                val b = r * PALM_RADIAL + sNext
                val c = (r + 1) * PALM_RADIAL + s
                val d = (r + 1) * PALM_RADIAL + sNext
                emitTri(idxList, a, c, b)
                emitTri(idxList, b, c, d)
            }
        }
        // Close distal knuckle cap
        val lastPalmRing = (PALM_RINGS - 1) * PALM_RADIAL
        for (s in 0 until PALM_RADIAL) {
            val sNext = (s + 1) % PALM_RADIAL
            emitTri(idxList, lastPalmRing + s, palmDistalApex, lastPalmRing + sNext)
        }
        // Close proximal forearm cap
        for (s in 0 until PALM_RADIAL) {
            val sNext = (s + 1) % PALM_RADIAL
            emitTri(idxList, sNext, palmProximalApex, s)
        }

        // 2. 5 Fingers (closed socket cap -> 21 lofted rings -> 4 fingertip dome rings -> tip apex)
        for (f in 0 until 5) {
            fingerVertStart[f] = vCursor
            val baseIdx = vCursor
            val totalRings = fingerRingCount
            val socketApex = baseIdx + totalRings * FINGER_RADIAL
            val tipApex = socketApex + 1
            vCursor += totalRings * FINGER_RADIAL + 2

            for (r in 0 until totalRings - 1) {
                for (s in 0 until FINGER_RADIAL) {
                    val sNext = (s + 1) % FINGER_RADIAL
                    val a = baseIdx + r * FINGER_RADIAL + s
                    val b = baseIdx + r * FINGER_RADIAL + sNext
                    val c = baseIdx + (r + 1) * FINGER_RADIAL + s
                    val d = baseIdx + (r + 1) * FINGER_RADIAL + sNext
                    emitTri(idxList, a, c, b)
                    emitTri(idxList, b, c, d)
                }
            }
            // Close base inside palm socket
            for (s in 0 until FINGER_RADIAL) {
                val sNext = (s + 1) % FINGER_RADIAL
                emitTri(idxList, baseIdx + sNext, socketApex, baseIdx + s)
            }
            // Close fingertip apex
            val tipRing = baseIdx + (totalRings - 1) * FINGER_RADIAL
            for (s in 0 until FINGER_RADIAL) {
                val sNext = (s + 1) % FINGER_RADIAL
                emitTri(idxList, tipRing + s, tipApex, tipRing + sNext)
            }
        }

        vertexCount = vCursor
        vertexData = FloatArray(vertexCount * FLOATS_PER_VERTEX)
        indices = idxList.toShortArray()
        indexCount = indices.size
    }

    private fun emitTri(list: ArrayList<Short>, a: Int, b: Int, c: Int) {
        if (hand == Hand.LEFT) {
            list.add(a.toShort())
            list.add(c.toShort())
            list.add(b.toShort())
        } else {
            list.add(a.toShort())
            list.add(b.toShort())
            list.add(c.toShort())
        }
    }

    /**
     * Skins and poses the entire anatomical 3D hand directly from [skeleton] in < 0.25 ms.
     *
     * When [externalSleeve] is true (e.g. full-body pianist with real 3D jacket sleeve & hollow cuff),
     * no painted black sleeve cap is baked into the mesh and the short wrist stub aims strictly along
     * [overrideForearmDir] (toward the real elbow) so it tucks cleanly inside the 3D cuff without forking.
     */
    fun updateFromSkeleton(
        skeleton: Hand3DSkeleton,
        skin: HandSkinPreset,
        externalSleeve: Boolean = false,
        overrideForearmDir: Vec3? = null
    ) {
        val isLeft = skeleton.hand == Hand.LEFT
        val mirror = if (isLeft) -1f else 1f
        val s = skeleton.palmRadiusX / 0.205f

        val wrist = skeleton.wristCenter
        val rawForearmVec = skeleton.forearmEnd - wrist
        val rawForearmLen = rawForearmVec.length()
        val forearmAxis = overrideForearmDir?.normalized() ?: rawForearmVec.normalized()
        val effectiveForearmLen = if (externalSleeve) 0.17f * s else rawForearmLen
        val idxMcp = skeleton.fingers[2]?.mcp ?: (wrist + Vec3(-mirror * 0.09f * s, 0.015f * s, -0.25f * s))
        val midMcp = skeleton.fingers[3]?.mcp ?: (wrist + Vec3(-mirror * 0.026f * s, 0.018f * s, -0.27f * s))
        val pinkyMcp = skeleton.fingers[5]?.mcp ?: (wrist + Vec3(mirror * 0.094f * s, 0.008f * s, -0.22f * s))

        // Orthonormal palm coordinate frame (forward = toward keys, rightLat = thumb->pinky for RH / mirrored for LH)
        val palmForward = (midMcp - wrist).normalized()
        val worldUp = Vec3(0f, 1f, 0f)
        val baseLat = palmForward.cross(worldUp).normalized() * mirror
        val baseUp = (baseLat.cross(palmForward) * mirror).normalized()

        val cosRoll = cos(skeleton.rollTiltRad.toDouble()).toFloat()
        val sinRoll = sin(skeleton.rollTiltRad.toDouble()).toFloat()
        val palmLat = (baseLat * cosRoll + baseUp * sinRoll).normalized()
        val palmUp = (baseUp * cosRoll - baseLat * sinRoll).normalized()

        val sleeveStartU = when {
            externalSleeve -> -1f
            skin.santaCuff || skin.noirCuff -> 0.22f
            else -> 0.08f
        }
        val palmWidthScale = ((pinkyMcp - idxMcp).length() / (0.195f * s)).coerceIn(0.85f, 1.32f)
        val palmLen = (midMcp - wrist).length()

        // 1. Build Wrist Stub (or Forearm when standalone) -> Palm -> Knuckle Arch
        val palmCenterLine = Array(PALM_RINGS) { r ->
            val u = r.toFloat() / (PALM_RINGS - 1) // 0 = proximal wrist/forearm end, 0.32 = wrist, 1.0 = knuckle cap
            when {
                u < 0.32f -> {
                    val fFrac = (0.32f - u) / 0.32f // 1 at far end, 0 at wrist
                    val distBack = fFrac * effectiveForearmLen
                    wrist + forearmAxis * distBack
                }
                else -> {
                    val pFrac = (u - 0.32f) / 0.68f // 0 at wrist -> 1 at knuckle edge
                    val archLift = sin(pFrac * PI).toFloat() * 0.008f * s
                    wrist + palmForward * (palmLen * pFrac * 0.99f) + palmUp * archLift
                }
            }
        }

        for (r in 0 until PALM_RINGS) {
            val u = r.toFloat() / (PALM_RINGS - 1)
            val center = palmCenterLine[r]
            val pFrac = ((u - 0.32f) / 0.68f).coerceIn(0f, 1f)
            val isSleeve = if (u <= sleeveStartU) 1f else 0f

            // Anatomical width & thickness along wrist -> mid-palm -> knuckles
            val (halfW, topH, botH, centerLatOff) = when {
                u < 0.32f -> {
                    val fFrac = (0.32f - u) / 0.32f
                    if (externalSleeve) {
                        // Slim oval bare wrist tapering slightly inside the 3D hollow shirt cuff (zero protruding flare)
                        val w = (0.084f - 0.008f * fFrac) * s
                        val h = (0.055f - 0.004f * fFrac) * s
                        floatArrayOf(w, h, h, 0f)
                    } else {
                        val sleeveFlare = if (isSleeve > 0.5f && skin.santaCuff) 1.36f else if (isSleeve > 0.5f) 1.16f else 1.0f
                        val w = (0.088f + 0.032f * fFrac) * s * sleeveFlare
                        val h = (0.056f + 0.022f * fFrac) * s * sleeveFlare
                        floatArrayOf(w, h, h, 0f)
                    }
                }
                else -> {
                    // Smooth taper from wrist (0.088) to knuckle row (0.145 * palmWidthScale), rounded at cap (pFrac > 0.88)
                    val endCapTaper = if (pFrac > 0.88f) {
                        val ct = (pFrac - 0.88f) / 0.12f
                        sqrt(max(0.04f, 1f - ct * ct * 0.88f))
                    } else {
                        1f
                    }
                    // Extra thumb-side fullness around thenar eminence (pFrac ~ 0.15..0.55)
                    val thenarBulge = sin(minOf(1f, pFrac / 0.68f) * PI).toFloat().coerceAtLeast(0f) * 0.028f * s
                    val w = ((0.090f + 0.056f * smoothstep(0.0f, 0.84f, pFrac)) * palmWidthScale + thenarBulge * 0.45f) * s * endCapTaper
                    val top = (0.054f - 0.008f * pFrac) * s * endCapTaper
                    val bot = (0.050f - 0.012f * pFrac) * s * endCapTaper
                    floatArrayOf(w, top, bot, -thenarBulge * 0.35f)
                }
            }

            val ringBlush = smoothstep(0.75f, 1.0f, pFrac) * 0.35f
            val ringAo = if (pFrac > 0.82f) 0.88f else 0.96f

            for (k in 0 until PALM_RADIAL) {
                val theta = (2.0 * PI * k / PALM_RADIAL).toFloat()
                val cosT = cos(theta)
                val sinT = sin(theta)

                // Flatten rectangular-oval palm profile (squircle-like cross section instead of round tube)
                val rxSign = if (cosT >= 0f) 1f else -1f
                val rySign = if (sinT >= 0f) 1f else -1f
                val sqCos = rxSign * abs(cosT).toDouble().pow(0.78).toFloat()
                val sqSin = rySign * abs(sinT).toDouble().pow(0.82).toFloat()

                // Dorsal transverse arch (edges taper slightly down, knuckles softly sculpted)
                val knuckleWave = if (pFrac > 0.65f && sinT > 0.25f) {
                    val mWave = cos((cosT * 2.15f * PI).toDouble()).toFloat() * 0.5f + 0.5f
                    mWave * 0.007f * s * smoothstep(0.65f, 0.92f, pFrac) * sinT
                } else {
                    0f
                }

                // Subtle palmar concavity in mid-palm, fuller thenar pad on thumb (-lat) side
                val palmHollow = if (pFrac in 0.22f..0.78f && sinT < -0.2f) {
                    val centerWeight = (1f - cosT * cosT).coerceAtLeast(0f)
                    val thenarSide = (-cosT).coerceIn(0f, 1f) * smoothstep(0.10f, 0.38f, pFrac) * (1f - smoothstep(0.45f, 0.75f, pFrac))
                    (-0.014f * centerWeight + 0.018f * thenarSide) * s * (-sinT)
                } else {
                    0f
                }

                // Recess the distal palm edge gracefully on both pinky (+lat) and index/thumb (-lat) sides
                // so the knuckle web follows the natural oblique MCP curve without protruding
                val knuckleRecessZ = if (pFrac > 0.50f) {
                    val pinkyRecess = cosT.coerceAtLeast(0f).let { it * it } * 0.056f
                    val thumbSideRecess = (-cosT).coerceAtLeast(0f).let { it * it } * 0.030f
                    -(pinkyRecess + thumbSideRecess) * s * smoothstep(0.50f, 1.0f, pFrac)
                } else {
                    0f
                }

                val hY = (if (sinT >= 0f) topH else botH) * sqSin + knuckleWave - palmHollow
                val wX = halfW * sqCos + centerLatOff
                val pos = center + palmLat * wX + palmUp * hY + palmForward * knuckleRecessZ

                val vi = r * PALM_RADIAL + k
                writeVertex(
                    index = vi,
                    pos = pos,
                    nailMask = 0f,
                    jointBlush = ringBlush * if (sinT > 0f) 1f else 0.2f,
                    sleeveMask = isSleeve,
                    ao = ringAo * (if (sinT < -0.3f) 0.78f else 1.0f)
                )
            }
        }

        // Palm cap apexes
        val distalCapPos = palmCenterLine[PALM_RINGS - 1] + palmForward * (0.004f * s)
        writeVertex(PALM_RINGS * PALM_RADIAL, distalCapPos, 0f, 0.2f, 0f, 0.85f)
        val proxCapPos = palmCenterLine[0] + forearmAxis * (if (externalSleeve) 0.004f * s else 0.02f * s)
        writeVertex(PALM_RINGS * PALM_RADIAL + 1, proxCapPos, 0f, 0f, if (externalSleeve) 0f else 1f, 0.75f)

        // 2. Build 5 Anatomical Fingers & Thumb
        for (f in 0 until 5) {
            val ch = skeleton.fingers[f + 1] ?: continue
            buildFingerGeometry(
                fingerIndex = f,
                chain = ch,
                palmUp = palmUp,
                palmLat = palmLat,
                mirror = mirror,
                handScale = s,
                baseVertexIdx = fingerVertStart[f]
            )
        }

        // 3. Recompute crisp area-weighted smooth vertex normals across all triangles
        recomputeSmoothNormals()
    }

    private fun buildFingerGeometry(
        fingerIndex: Int,
        chain: FingerJointChain3D,
        palmUp: Vec3,
        palmLat: Vec3,
        mirror: Float,
        handScale: Float,
        baseVertexIdx: Int
    ) {
        val isThumb = fingerIndex == 0
        val mcp = chain.mcp
        val pip = chain.pip
        val dip = chain.dip
        val tip = chain.tip

        // Extend slightly back into MCP socket (-0.12 of proximal bone) so fingers blend invisibly with palm
        val rootDir = (pip - mcp).normalized()
        val socketStart = mcp - rootDir * (0.032f * handScale)

        // Anatomical dorsal reference rotated ~52° outward for thumb so thumbnail & pad orient realistically
        val dorsalRef = if (isThumb) {
            (palmUp * 0.62f - palmLat * 0.78f).normalized()
        } else {
            palmUp
        }

        // Control spine along finger: t in [0..1] maps [socketStart -> mcp -> pip -> dip -> tip]
        val pts = arrayOf(socketStart, mcp, pip, dip, tip)
        val uMarks = floatArrayOf(0.00f, 0.12f, 0.48f, 0.77f, 1.00f)

        fun evalSpine(u: Float): Vec3 {
            // Piece-wise Catmull-Rom / quadratic joint-rounded evaluation
            return when {
                u <= uMarks[1] -> lerpVec3(pts[0], pts[1], u / uMarks[1])
                u <= uMarks[2] -> {
                    val t = (u - uMarks[1]) / (uMarks[2] - uMarks[1])
                    evalRoundedJoint(pts[0], pts[1], pts[2], pts[3], t)
                }
                u <= uMarks[3] -> {
                    val t = (u - uMarks[2]) / (uMarks[3] - uMarks[2])
                    evalRoundedJoint(pts[1], pts[2], pts[3], pts[4], t)
                }
                else -> {
                    val t = (u - uMarks[3]) / (1.0f - uMarks[3])
                    evalRoundedJoint(pts[2], pts[3], pts[4], pts[4] + (pts[4] - pts[3]) * 0.5f, t)
                }
            }
        }

        fun evalRadius(u: Float): Float {
            val baseR = chain.baseRadius
            val midR = chain.midRadius
            val tipR = chain.tipRadius
            val raw = when {
                u < uMarks[1] -> baseR * (1.16f - 0.16f * (u / uMarks[1])) // flared root collar
                u < uMarks[2] -> lerp(baseR, midR, (u - uMarks[1]) / (uMarks[2] - uMarks[1]))
                u < uMarks[3] -> lerp(midR, tipR * 1.06f, (u - uMarks[2]) / (uMarks[3] - uMarks[2]))
                else -> lerp(tipR * 1.06f, tipR * 0.90f, (u - uMarks[3]) / (1.0f - uMarks[3]))
            }
            // Subtle anatomical joint flare at PIP (uMarks[2]) & DIP (uMarks[3])
            val pipBump = kotlin.math.exp(-((u - uMarks[2]) * (u - uMarks[2]) / 0.0045f).toDouble()).toFloat() * 0.065f
            val dipBump = kotlin.math.exp(-((u - uMarks[3]) * (u - uMarks[3]) / 0.0038f).toDouble()).toFloat() * 0.045f
            return raw * (1f + pipBump + dipBump)
        }

        val totalBodyRings = FINGER_RINGS
        val totalAllRings = totalBodyRings + FINGER_CAP_RINGS
        var lastForward = (pip - socketStart).normalized()

        for (r in 0 until totalAllRings) {
            val isCap = r >= totalBodyRings
            val u = if (!isCap) {
                r.toFloat() / (totalBodyRings - 1) * 0.94f // stop slightly before tip apex to leave smooth rounded dome
            } else {
                0.94f + 0.06f * ((r - totalBodyRings + 1).toFloat() / (FINGER_CAP_RINGS + 1))
            }

            val center = evalSpine(u)
            val nextPt = evalSpine((u + 0.015f).coerceAtMost(1.0f))
            val prevPt = evalSpine((u - 0.015f).coerceAtLeast(0.0f))
            val tang = (nextPt - prevPt)
            val fwd = if (tang.length() > 1e-5f) tang.normalized() else lastForward
            lastForward = fwd

            val up = (dorsalRef - fwd * dorsalRef.dot(fwd)).let {
                if (it.length() > 1e-4f) it.normalized() else Vec3(0f, 1f, 0f)
            }
            val side = (fwd.cross(up) * mirror).normalized()

            val baseRad = evalRadius(u)
            val capScale = if (isCap) {
                val capT = (r - totalBodyRings + 1).toFloat() / (FINGER_CAP_RINGS + 1)
                sqrt(max(0.05f, 1f - capT * capT))
            } else {
                1f
            }

            val tipProximity = smoothstep(0.76f, 0.98f, u)
            val pipProximity = kotlin.math.exp(-((u - uMarks[2]) * (u - uMarks[2]) / 0.006f).toDouble()).toFloat()
            val mcpProximity = kotlin.math.exp(-((u - uMarks[1]) * (u - uMarks[1]) / 0.008f).toDouble()).toFloat()

            for (k in 0 until FINGER_RADIAL) {
                val theta = (2.0 * PI * k / FINGER_RADIAL).toFloat()
                val cosT = cos(theta)
                val sinT = sin(theta)

                // Anatomical oval cross-section: slightly wider laterally, gentle pad fullness underneath
                val padFactor = if (sinT < 0f && u > 0.72f) 1.08f else 0.91f
                val radX = baseRad * 1.04f * capScale
                val radY = baseRad * padFactor * capScale
                val pos = center + side * (radX * cosT) + up * (radY * sinT)

                // Crisp dorsal oval fingernail plate mask on distal phalanx
                val nailU = ((u - 0.81f) / 0.14f)
                val nailSide = cosT / 0.56f
                val nailPlate = if (sinT > 0.30f && nailU in -0.1f..1.1f) {
                    val ell = sqrt(nailSide * nailSide + ((nailU - 0.5f) * 2.0f).let { it * it })
                    (1f - smoothstep(0.78f, 1.0f, ell)) * smoothstep(0.28f, 0.55f, sinT)
                } else {
                    0f
                }

                val blush = maxOf(tipProximity * 0.65f, maxOf(pipProximity * 0.45f, mcpProximity * 0.35f)) *
                    (if (sinT > -0.2f) 1f else 0.35f)
                val ao = if (u < 0.14f) 0.76f else if (sinT < -0.35f) 0.84f else 1.0f

                val vi = baseVertexIdx + r * FINGER_RADIAL + k
                writeVertex(vi, pos, nailPlate, blush, 0f, ao)
            }
        }

        // Socket base apex & fingertip dome apex
        val socketApex = baseVertexIdx + totalAllRings * FINGER_RADIAL
        val tipApex = socketApex + 1
        writeVertex(socketApex, socketStart - rootDir * (0.01f * handScale), 0f, 0f, 0f, 0.70f)
        val tipDir = (tip - dip).normalized()
        writeVertex(tipApex, tip + tipDir * (chain.tipRadius * 0.18f), 0f, 0.55f, 0f, 0.92f)
    }

    /**
     * Smooth Catmull-Rom spline segment between p1 and p2 using neighbor control points p0 and p3.
     */
    private fun evalRoundedJoint(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val t2 = t * t
        val t3 = t2 * t
        return Vec3(
            0.5f * ((2f * p1.x) + (-p0.x + p2.x) * t + (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 + (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3),
            0.5f * ((2f * p1.y) + (-p0.y + p2.y) * t + (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 + (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3),
            0.5f * ((2f * p1.z) + (-p0.z + p2.z) * t + (2f * p0.z - 5f * p1.z + 4f * p2.z - p3.z) * t2 + (-p0.z + 3f * p1.z - 3f * p2.z + p3.z) * t3)
        )
    }

    private fun writeVertex(
        index: Int,
        pos: Vec3,
        nailMask: Float,
        jointBlush: Float,
        sleeveMask: Float,
        ao: Float
    ) {
        val off = index * FLOATS_PER_VERTEX
        vertexData[off] = pos.x
        vertexData[off + 1] = pos.y
        vertexData[off + 2] = pos.z
        vertexData[off + 3] = 0f
        vertexData[off + 4] = 1f
        vertexData[off + 5] = 0f
        vertexData[off + 6] = nailMask
        vertexData[off + 7] = jointBlush
        vertexData[off + 8] = sleeveMask
        vertexData[off + 9] = ao
    }

    private fun recomputeSmoothNormals() {
        for (v in 0 until vertexCount) {
            val off = v * FLOATS_PER_VERTEX
            vertexData[off + 3] = 0f
            vertexData[off + 4] = 0f
            vertexData[off + 5] = 0f
        }
        var i = 0
        while (i < indices.size) {
            val ia = (indices[i].toInt() and 0xFFFF) * FLOATS_PER_VERTEX
            val ib = (indices[i + 1].toInt() and 0xFFFF) * FLOATS_PER_VERTEX
            val ic = (indices[i + 2].toInt() and 0xFFFF) * FLOATS_PER_VERTEX

            val ax = vertexData[ia]; val ay = vertexData[ia + 1]; val az = vertexData[ia + 2]
            val e1x = vertexData[ib] - ax; val e1y = vertexData[ib + 1] - ay; val e1z = vertexData[ib + 2] - az
            val e2x = vertexData[ic] - ax; val e2y = vertexData[ic + 1] - ay; val e2z = vertexData[ic + 2] - az

            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x

            vertexData[ia + 3] += nx; vertexData[ia + 4] += ny; vertexData[ia + 5] += nz
            vertexData[ib + 3] += nx; vertexData[ib + 4] += ny; vertexData[ib + 5] += nz
            vertexData[ic + 3] += nx; vertexData[ic + 4] += ny; vertexData[ic + 5] += nz
            i += 3
        }
        for (v in 0 until vertexCount) {
            val off = v * FLOATS_PER_VERTEX
            val nx = vertexData[off + 3]
            val ny = vertexData[off + 4]
            val nz = vertexData[off + 5]
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            vertexData[off + 3] = nx / len
            vertexData[off + 4] = ny / len
            vertexData[off + 5] = nz / len
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t.coerceIn(0f, 1f)
}
