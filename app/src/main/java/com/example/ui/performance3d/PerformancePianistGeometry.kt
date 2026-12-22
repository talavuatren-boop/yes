package com.example.ui.performance3d

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin watertight 3D mesh builders for sculpted multi-strand hair,
 * genuine 3D layered clothing (standing collars, curved beveled lapels, dress-shirt bib,
 * hollow sleeve/shirt cuffs, sculpted bow tie & slim tie, flowing pleated seated gown skirt).
 *
 * Every mesh strictly enforces outward-facing counter-clockwise (CCW) triangle winding
 * matching GL_CULL_FACE(GL_BACK) + GL_CCW.
 */
internal object PerformancePianistGeometry {

    /**
     * Sculpted curved 3D hair strand/lock with almond-ridge cross-section so lighting catches
     * distinct hair volume instead of painted textures or bare spheres.
     * Local Y runs from 0.0 (root) down to -1.0 (tapered tip), arching outward toward +Z.
     */
    fun buildHairLockMesh(stacks: Int = 12, slices: Int = 10): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = root, 1 = tapered tip
            val y = -t
            // Graceful natural arch away from scalp then slight tuck near tip
            val zArch = sin(t * PI.toFloat()) * 0.22f - t * t * 0.08f
            val widthX = when {
                t < 0.18f -> 0.72f + (t / 0.18f) * 0.28f
                else -> (1f - ((t - 0.18f) / 0.82f).let { it * it * 0.88f })
            }.coerceAtLeast(0.08f)
            val depthZ = when {
                t < 0.20f -> 0.42f + (t / 0.20f) * 0.18f
                else -> 0.60f * (1f - ((t - 0.20f) / 0.80f).let { it * it * 0.86f })
            }.coerceAtLeast(0.06f)

            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                // Gentle central strand ridge on +Z outer surface
                val ridge = if (s > 0f) s * s * 0.22f * depthZ else 0f
                rawPts[st][sl * 3] = c * widthX
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = zArch + s * depthZ + ridge
            }
        }
        return buildClosedGrid(rawPts, stacks, slices, capTop = true, capBottom = true)
    }

    /**
     * Cranium-hugging base hair shell covering crown, temples, and nape so zero bald scalp peeks
     * between layered 3D locks. Local forward faces -Z (toward the piano keyboard).
     */
    fun buildHairCapMesh(stacks: Int = 18, slices: Int = 28): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            // Stop at y0 = -0.58 near nape while gently receding over front face/forehead (-Z)
            val v = st.toFloat() / stacks
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val cx = cos(theta)
                val cz = sin(theta) // -1 = face front, +1 = back of skull
                // Back/sides dip low to nape; front stays high above eyebrows (hairline arc)
                val frontMask = (-cz).coerceIn(0f, 1f)
                val maxPhi = PI.toFloat() * (0.70f - frontMask * 0.28f)
                val phi = v * maxPhi
                val y0 = cos(phi)
                val r0 = sin(phi)

                val dirX = r0 * cx
                val dirZ = r0 * cz
                // Match buildSculptedHead proportions (~1.05x larger with subtle crown fullness)
                val pad = 1.05f + (1f - v) * 0.045f + (cz.coerceAtLeast(0f)) * 0.04f
                val x = dirX * 0.90f * pad
                val y = y0 * 1.13f * pad
                val z = dirZ * 0.98f * pad
                rawPts[st][sl * 3] = x
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = z
            }
        }
        return buildClosedGrid(rawPts, stacks, slices, capTop = false, capBottom = true)
    }

    /**
     * Watertight thick-walled hollow cylinder tube (real fabric lip thickness at both ends!)
     * centered at origin along Y in [-0.5, +0.5], outer radius = 1.0, inner radius = [innerRatio].
     */
    fun buildHollowCuffMesh(innerRatio: Float = 0.78f, segments: Int = 28): SimpleMeshData {
        val verts = ArrayList<Float>(segments * 16 * 6)
        val idxs = ArrayList<Short>(segments * 24)

        fun pushQuad(
            p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
            n0: FloatArray, n1: FloatArray, n2: FloatArray, n3: FloatArray
        ) {
            val base = verts.size / 6
            verts.add(p0[0]); verts.add(p0[1]); verts.add(p0[2]); verts.add(n0[0]); verts.add(n0[1]); verts.add(n0[2])
            verts.add(p1[0]); verts.add(p1[1]); verts.add(p1[2]); verts.add(n1[0]); verts.add(n1[1]); verts.add(n1[2])
            verts.add(p2[0]); verts.add(p2[1]); verts.add(p2[2]); verts.add(n2[0]); verts.add(n2[1]); verts.add(n2[2])
            verts.add(p3[0]); verts.add(p3[1]); verts.add(p3[2]); verts.add(n3[0]); verts.add(n3[1]); verts.add(n3[2])
            idxs.add(base.toShort()); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())
        }

        val upN = floatArrayOf(0f, 1f, 0f)
        val dnN = floatArrayOf(0f, -1f, 0f)

        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * 2f * PI.toFloat()
            val a1 = ((i + 1).toFloat() / segments) * 2f * PI.toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)

            val ob0 = floatArrayOf(c0, -0.5f, s0)
            val ob1 = floatArrayOf(c1, -0.5f, s1)
            val ot0 = floatArrayOf(c0, 0.5f, s0)
            val ot1 = floatArrayOf(c1, 0.5f, s1)
            val ib0 = floatArrayOf(c0 * innerRatio, -0.5f, s0 * innerRatio)
            val ib1 = floatArrayOf(c1 * innerRatio, -0.5f, s1 * innerRatio)
            val it0 = floatArrayOf(c0 * innerRatio, 0.5f, s0 * innerRatio)
            val it1 = floatArrayOf(c1 * innerRatio, 0.5f, s1 * innerRatio)

            val on0 = floatArrayOf(c0, 0f, s0); val on1 = floatArrayOf(c1, 0f, s1)
            val in0 = floatArrayOf(-c0, 0f, -s0); val in1 = floatArrayOf(-c1, 0f, -s1)

            // Outer wall (CCW outward: ot0 -> ot1 -> ob1 -> ob0? Wait: CW in XZ advancing i -> a0 to a1,
            // (ot0 - ob0) x (ob1 - ob0) = (0,1,0) x (-s,0,c) = (c,0,s) outward => (ob0, ot0, ot1, ob1))
            pushQuad(ob0, ot0, ot1, ob1, on0, on0, on1, on1)
            // Inner wall (inward normal)
            pushQuad(ib0, ib1, it1, it0, in0, in1, in1, in0)
            // Top rim (+Y normal)
            pushQuad(it0, it1, ot1, ot0, upN, upN, upN, upN)
            // Bottom rim (-Y normal)
            pushQuad(ob0, ob1, ib1, ib0, dnN, dnN, dnN, dnN)
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Curved open-front standing collar band wrapping around the back (+Z) and sides of the neck,
     * leaving the front (-Z) gracefully open with real 3D fabric thickness.
     */
    fun buildOpenCollarMesh(
        arcDeg: Float = 264f,
        innerRatio: Float = 0.78f,
        frontDip: Float = 0.16f,
        segments: Int = 24
    ): SimpleMeshData {
        val verts = ArrayList<Float>(segments * 16 * 6)
        val idxs = ArrayList<Short>(segments * 24)
        val halfArc = (arcDeg * 0.5f) * PI.toFloat() / 180f
        // Center angle at +Z (theta = PI/2) so front throat (-Z, -PI/2) stays cleanly open!
        val startA = PI.toFloat() * 0.5f - halfArc
        val endA = PI.toFloat() * 0.5f + halfArc

        fun pushQuad(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray, n: FloatArray) {
            val base = verts.size / 6
            for (p in arrayOf(p0, p1, p2, p3)) {
                verts.add(p[0]); verts.add(p[1]); verts.add(p[2])
                verts.add(n[0]); verts.add(n[1]); verts.add(n[2])
            }
            idxs.add(base.toShort()); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())
        }

        fun normalize3(x: Float, y: Float, z: Float): FloatArray {
            val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-5f)
            return floatArrayOf(x / l, y / l, z / l)
        }

        fun ptAt(t: Float, radius: Float, top: Boolean): FloatArray {
            val a = startA + (endA - startA) * t
            val flare = if (top) 1.07f else 1.0f
            val endness = abs(t * 2f - 1f) // 0 at back, 1 at front tips
            val y = if (top) 0.5f - endness * frontDip else -0.5f - endness * (frontDip * 0.65f)
            return floatArrayOf(cos(a) * radius * flare, y, sin(a) * radius * flare)
        }

        for (i in 0 until segments) {
            val t0 = i.toFloat() / segments
            val t1 = (i + 1).toFloat() / segments
            val aMid = startA + (endA - startA) * ((t0 + t1) * 0.5f)
            val on = normalize3(cos(aMid), 0f, sin(aMid))
            val inn = floatArrayOf(-on[0], 0f, -on[2])

            val ob0 = ptAt(t0, 1.0f, false); val ob1 = ptAt(t1, 1.0f, false)
            val ot0 = ptAt(t0, 1.0f, true); val ot1 = ptAt(t1, 1.0f, true)
            val ib0 = ptAt(t0, innerRatio, false); val ib1 = ptAt(t1, innerRatio, false)
            val it0 = ptAt(t0, innerRatio, true); val it1 = ptAt(t1, innerRatio, true)

            pushQuad(ob0, ot0, ot1, ob1, on)
            pushQuad(ib0, ib1, it1, it0, inn)
            pushQuad(it0, it1, ot1, ot0, floatArrayOf(0f, 1f, 0f))
            pushQuad(ob0, ob1, ib1, ib0, floatArrayOf(0f, -1f, 0f))

            if (i == 0) {
                val capN = normalize3(sin(startA), 0f, -cos(startA))
                pushQuad(ib0, it0, ot0, ob0, capN)
            }
            if (i == segments - 1) {
                val capN = normalize3(-sin(endA), 0f, cos(endA))
                pushQuad(ob1, ot1, it1, ib1, capN)
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Sculpted thick curved 3D jacket lapel (single side: -1f = left, +1f = right) following the
     * chest V-front contour cleanly with real beveled thickness — zero flat boxes, zero Z-fighting!
     * Local origin sits at the upper chest center; lapel extends from y = +0.46 (collar) to -0.44 (button).
     */
    fun buildLapelMesh(side: Float, segments: Int = 18): SimpleMeshData {
        val verts = ArrayList<Float>(segments * 24 * 6)
        val idxs = ArrayList<Short>(segments * 36)

        fun pushQuad(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray) {
            val ux = p1[0] - p0[0]; val uy = p1[1] - p0[1]; val uz = p1[2] - p0[2]
            val vx = p2[0] - p0[0]; val vy = p2[1] - p0[1]; val vz = p2[2] - p0[2]
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= l; ny /= l; nz /= l
            val base = verts.size / 6
            for (p in arrayOf(p0, p1, p2, p3)) {
                verts.add(p[0]); verts.add(p[1]); verts.add(p[2])
                verts.add(nx); verts.add(ny); verts.add(nz)
            }
            idxs.add(base.toShort()); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())
        }

        // Sweep parameter t: 0 = near collar/neck top, 1 = button point low on chest
        val innerPts = Array(segments + 1) { i ->
            val t = i.toFloat() / segments
            val y = 0.44f - t * 0.90f
            val x = side * (0.28f * (1f - t * 0.86f) + sin(t * PI.toFloat()) * 0.04f)
            // Hug chest curvature facing -Z (further -Z at mid chest, tucking gently back at collar & waist)
            val z = -0.34f - sin(t * PI.toFloat()) * 0.24f + t * 0.04f
            floatArrayOf(x, y, z)
        }
        val outerPts = Array(segments + 1) { i ->
            val t = i.toFloat() / segments
            val y = 0.46f - t * 0.92f
            // Classic shawl/notch width peaking across upper chest then tapering smoothly to button
            val w = 0.08f + sin(t * PI.toFloat()).let { it * it } * 0.17f + (1f - t) * 0.05f
            val x = innerPts[i][0] + side * w
            val z = innerPts[i][2] + 0.075f * (w / 0.22f)
            floatArrayOf(x, y, z)
        }
        val thick = 0.055f

        for (i in 0 until segments) {
            val fi0 = innerPts[i]; val fi1 = innerPts[i + 1]
            val fo0 = outerPts[i]; val fo1 = outerPts[i + 1]
            val bi0 = floatArrayOf(fi0[0], fi0[1], fi0[2] + thick)
            val bi1 = floatArrayOf(fi1[0], fi1[1], fi1[2] + thick)
            val bo0 = floatArrayOf(fo0[0], fo0[1], fo0[2] + thick)
            val bo1 = floatArrayOf(fo1[0], fo1[1], fo1[2] + thick)

            if (side < 0f) {
                pushQuad(fo0, fi0, fi1, fo1) // Front face (-Z)
                pushQuad(bi0, bo0, bo1, bi1) // Back face (+Z)
                pushQuad(bo0, fo0, fo1, bo1) // Outer thickness edge
                pushQuad(fi0, bi0, bi1, fi1) // Inner fold edge
            } else {
                pushQuad(fi0, fo0, fo1, fi1) // Front face (-Z)
                pushQuad(bo0, bi0, bi1, bo1) // Back face (+Z)
                pushQuad(fo0, bo0, bo1, fo1) // Outer thickness edge
                pushQuad(bi0, fi0, fi1, bi1) // Inner fold edge
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Convex curved 3D dress shirt bib sitting cleanly inside the jacket's V-front chest opening.
     * Local front faces -Z.
     */
    fun buildDressShirtBibMesh(stacks: Int = 10, slices: Int = 14): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = neck top, 1 = waist point
            val y = 0.5f - t
            val halfW = (0.36f * (1f - t * 0.58f)).coerceAtLeast(0.08f)
            val depth = 0.14f + sin(t * PI.toFloat()) * 0.08f
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                // Flat back (+Z tucked inside jacket), softly rounded chest front (-Z)
                val z = if (s < 0f) s * depth else s * 0.03f
                rawPts[st][sl * 3] = c * halfW
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = z
            }
        }
        return buildClosedGrid(rawPts, stacks, slices, capTop = true, capBottom = true)
    }

    /**
     * Sculpted 3D pleated bow tie (flared wings pinching neatly into center knot).
     */
    fun buildBowTieMesh(): SimpleMeshData {
        val stacks = 14
        val slices = 16
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            // Sweep X from -1.0 (left wing tip) to +1.0 (right wing tip)
            val t = st.toFloat() / stacks
            val u = t * 2f - 1f // -1..+1
            val absU = abs(u)
            val yHalf = when {
                absU < 0.18f -> 0.42f - absU * 0.65f
                else -> 0.30f + ((absU - 0.18f) / 0.82f) * 0.62f
            }
            val zHalf = 0.24f + absU * 0.18f
            // Subtle backward wrap following neck curve
            val zCurve = absU * absU * 0.16f
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                // Slight horizontal pleat groove on wings
                val pleat = if (absU > 0.28f) (1f - 0.18f * abs(c)) else 1f
                // Keep seam CW around +X: y = c * yHalf, z = s * zHalf
                rawPts[st][sl * 3] = u
                rawPts[st][sl * 3 + 1] = s * yHalf
                rawPts[st][sl * 3 + 2] = zCurve + c * zHalf * pleat
            }
        }
        // Build with outward normals along X axis
        val verts = ArrayList<Float>((stacks + 1) * (slices + 1) * 6)
        val idxs = ArrayList<Short>(stacks * slices * 6)
        for (st in 0..stacks) {
            for (sl in 0..slices) {
                val px = rawPts[st][sl * 3]
                val py = rawPts[st][sl * 3 + 1]
                val pz = rawPts[st][sl * 3 + 2]
                val nx = px * 0.22f
                val ny = py
                val nz = pz
                val l = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                verts.add(px); verts.add(py); verts.add(pz)
                verts.add(nx / l); verts.add(ny / l); verts.add(nz / l)
            }
        }
        val stride = slices + 1
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                // (a+1 - a) x (b - a) = (0, cos, -sin) x (1, 0, 0) = (0, -sin, -cos) -> swap to match outward!
                idxs.add(a.toShort()); idxs.add(b.toShort()); idxs.add((a + 1).toShort())
                idxs.add((a + 1).toShort()); idxs.add(b.toShort()); idxs.add((b + 1).toShort())
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Flowing pleated 3D concert evening gown skirt draping around seated hips, thighs, and knees.
     * Local Y goes from +0.5 (waist) down to -0.5 (lower knee/shin drape), forward toward -Z.
     */
    fun buildSeatedSkirtMesh(stacks: Int = 18, slices: Int = 32): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = waist, 1 = hem
            val y = 0.5f - t
            // Graceful seated flare: narrow waist -> full lap over thighs -> softly pleated fall
            val radX = 0.62f + sin(t * PI.toFloat() * 0.62f) * 0.44f + t * 0.14f
            val frontZ = 0.42f + t * 0.62f + sin(t * PI.toFloat() * 0.5f) * 0.34f
            val backZ = 0.40f + t * 0.18f
            val centerZ = -t * t * 0.38f
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                val pleat = 1f + sin(theta * 9f) * 0.036f * t
                val zScale = if (s < 0f) frontZ else backZ
                rawPts[st][sl * 3] = c * radX * pleat
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = centerZ + s * zScale * pleat
            }
        }
        return buildClosedGrid(rawPts, stacks, slices, capTop = true, capBottom = true)
    }

    private fun buildClosedGrid(
        pts: Array<FloatArray>,
        stacks: Int,
        slices: Int,
        capTop: Boolean,
        capBottom: Boolean
    ): SimpleMeshData {
        val stride = slices + 1
        val vCount = (stacks + 1) * stride
        val norms = FloatArray(vCount * 3)

        fun addNorm(ia: Int, ib: Int, ic: Int) {
            val ax = pts[ia / stride][(ia % stride) * 3]
            val ay = pts[ia / stride][(ia % stride) * 3 + 1]
            val az = pts[ia / stride][(ia % stride) * 3 + 2]
            val bx = pts[ib / stride][(ib % stride) * 3]
            val by = pts[ib / stride][(ib % stride) * 3 + 1]
            val bz = pts[ib / stride][(ib % stride) * 3 + 2]
            val cx = pts[ic / stride][(ic % stride) * 3]
            val cy = pts[ic / stride][(ic % stride) * 3 + 1]
            val cz = pts[ic / stride][(ic % stride) * 3 + 2]
            val ux = bx - ax; val uy = by - ay; val uz = bz - az
            val vx = cx - ax; val vy = cy - ay; val vz = cz - az
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            norms[ia * 3] += nx; norms[ia * 3 + 1] += ny; norms[ia * 3 + 2] += nz
            norms[ib * 3] += nx; norms[ib * 3 + 1] += ny; norms[ib * 3 + 2] += nz
            norms[ic * 3] += nx; norms[ic * 3 + 1] += ny; norms[ic * 3 + 2] += nz
        }

        val idxs = ArrayList<Short>(stacks * slices * 6 + slices * 6)
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                idxs.add(a.toShort()); idxs.add((a + 1).toShort()); idxs.add(b.toShort())
                addNorm(a, a + 1, b)
                idxs.add((a + 1).toShort()); idxs.add((b + 1).toShort()); idxs.add(b.toShort())
                addNorm(a + 1, b + 1, b)
            }
        }
        // Weld seam normals
        for (st in 0..stacks) {
            val i0 = (st * stride) * 3
            val i1 = (st * stride + slices) * 3
            val sx = norms[i0] + norms[i1]
            val sy = norms[i0 + 1] + norms[i1 + 1]
            val sz = norms[i0 + 2] + norms[i1 + 2]
            norms[i0] = sx; norms[i0 + 1] = sy; norms[i0 + 2] = sz
            norms[i1] = sx; norms[i1 + 1] = sy; norms[i1 + 2] = sz
        }

        val verts = ArrayList<Float>((vCount + slices * 2 + 4) * 6)
        for (st in 0..stacks) {
            for (sl in 0..slices) {
                val id = st * stride + sl
                val px = pts[st][sl * 3]; val py = pts[st][sl * 3 + 1]; val pz = pts[st][sl * 3 + 2]
                var nx = norms[id * 3]; var ny = norms[id * 3 + 1]; var nz = norms[id * 3 + 2]
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len < 1e-5f) {
                    val pl = sqrt(px * px + py * py + pz * pz).coerceAtLeast(1e-5f)
                    nx = px / pl; ny = py / pl; nz = pz / pl
                } else {
                    nx /= len; ny /= len; nz /= len
                }
                verts.add(px); verts.add(py); verts.add(pz)
                verts.add(nx); verts.add(ny); verts.add(nz)
            }
        }
        if (capTop) {
            val center = verts.size / 6
            verts.add(0f); verts.add(pts[0][1]); verts.add(0f); verts.add(0f); verts.add(1f); verts.add(0f)
            val ringStart = verts.size / 6
            for (sl in 0..slices) {
                verts.add(pts[0][sl * 3]); verts.add(pts[0][sl * 3 + 1]); verts.add(pts[0][sl * 3 + 2])
                verts.add(0f); verts.add(1f); verts.add(0f)
            }
            for (sl in 0 until slices) {
                idxs.add(center.toShort()); idxs.add((ringStart + sl + 1).toShort()); idxs.add((ringStart + sl).toShort())
            }
        }
        if (capBottom) {
            val center = verts.size / 6
            verts.add(0f); verts.add(pts[stacks][1]); verts.add(0f); verts.add(0f); verts.add(-1f); verts.add(0f)
            val ringStart = verts.size / 6
            for (sl in 0..slices) {
                verts.add(pts[stacks][sl * 3]); verts.add(pts[stacks][sl * 3 + 1]); verts.add(pts[stacks][sl * 3 + 2])
                verts.add(0f); verts.add(-1f); verts.add(0f)
            }
            for (sl in 0 until slices) {
                idxs.add(center.toShort()); idxs.add((ringStart + sl).toShort()); idxs.add((ringStart + sl + 1).toShort())
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }
}
