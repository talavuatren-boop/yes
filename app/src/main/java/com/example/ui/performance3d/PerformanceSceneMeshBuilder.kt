package com.example.ui.performance3d

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin geometry builder producing strictly outward-facing, counter-clockwise (CCW)
 * interleaved position + normal (6 floats/vertex) OpenGL triangle meshes for the 3D Performance Studio.
 *
 * Every mesh satisfies: dot(cross(v1 - v0, v2 - v0), expectedOutwardNormal) > 0,
 * guaranteeing solid, non-transparent rendering with GL_CULL_FACE(GL_BACK) enabled.
 */
internal data class SimpleMeshData(
    val vertices: FloatArray, // x, y, z, nx, ny, nz
    val indices: ShortArray
)

internal object PerformanceSceneMeshBuilder {

    fun buildUnitBox(): SimpleMeshData {
        // 24 vertices (4 per face for crisp flat normals), 36 CCW outward indices
        val v = floatArrayOf(
            // Front (+Z)
            -0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
             0.5f, -0.5f,  0.5f,  0f,  0f,  1f,
             0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
            -0.5f,  0.5f,  0.5f,  0f,  0f,  1f,
            // Back (-Z)
             0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
            -0.5f, -0.5f, -0.5f,  0f,  0f, -1f,
            -0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
             0.5f,  0.5f, -0.5f,  0f,  0f, -1f,
            // Top (+Y)
            -0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
             0.5f,  0.5f,  0.5f,  0f,  1f,  0f,
             0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
            -0.5f,  0.5f, -0.5f,  0f,  1f,  0f,
            // Bottom (-Y)
            -0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
             0.5f, -0.5f, -0.5f,  0f, -1f,  0f,
             0.5f, -0.5f,  0.5f,  0f, -1f,  0f,
            -0.5f, -0.5f,  0.5f,  0f, -1f,  0f,
            // Right (+X)
             0.5f, -0.5f,  0.5f,  1f,  0f,  0f,
             0.5f, -0.5f, -0.5f,  1f,  0f,  0f,
             0.5f,  0.5f, -0.5f,  1f,  0f,  0f,
             0.5f,  0.5f,  0.5f,  1f,  0f,  0f,
            // Left (-X)
            -0.5f, -0.5f, -0.5f, -1f,  0f,  0f,
            -0.5f, -0.5f,  0.5f, -1f,  0f,  0f,
            -0.5f,  0.5f,  0.5f, -1f,  0f,  0f,
            -0.5f,  0.5f, -0.5f, -1f,  0f,  0f
        )
        val idx = ShortArray(36)
        for (f in 0 until 6) {
            val b = f * 4
            val o = f * 6
            idx[o] = b.toShort(); idx[o + 1] = (b + 1).toShort(); idx[o + 2] = (b + 2).toShort()
            idx[o + 3] = b.toShort(); idx[o + 4] = (b + 2).toShort(); idx[o + 5] = (b + 3).toShort()
        }
        return SimpleMeshData(v, idx)
    }

    /**
     * Unit cylinder along Y from -0.5 to +0.5, bottom radius = 1.0, top radius = [topRadiusRatio].
     * Strictly CCW outward winding so limbs, torso, piano legs, and casters are completely solid.
     */
    fun buildCylinder(segments: Int = 24, topRadiusRatio: Float = 1.0f): SimpleMeshData {
        val verts = ArrayList<Float>((segments * 4 + 4) * 6)
        val idxs = ArrayList<Short>(segments * 12)
        val slope = (1.0f - topRadiusRatio)
        val normLen = sqrt(1f + slope * slope).coerceAtLeast(1e-5f)
        val ny = slope / normLen
        val nr = 1f / normLen

        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            val c = cos(a)
            val s = sin(a)
            // Bottom ring (radius 1.0)
            verts.add(c); verts.add(-0.5f); verts.add(s)
            verts.add(c * nr); verts.add(ny); verts.add(s * nr)
            // Top ring (radius topRadiusRatio)
            verts.add(c * topRadiusRatio); verts.add(0.5f); verts.add(s * topRadiusRatio)
            verts.add(c * nr); verts.add(ny); verts.add(s * nr)
        }
        // Advancing theta goes CW in XZ when viewed from +Y:
        // (top - bot) x (next_bot - bot) = (0,1,0) x (-sin,0,cos) = (cos,0,sin) OUTWARD.
        for (i in 0 until segments) {
            val a = i * 2
            val b = a + 1
            val c = a + 2
            val d = a + 3
            idxs.add(a.toShort()); idxs.add(b.toShort()); idxs.add(c.toShort())
            idxs.add(b.toShort()); idxs.add(d.toShort()); idxs.add(c.toShort())
        }
        // Top cap (+Y normal): CW angle step -> (topCenter, i+1, i) yields +Y normal
        val topCenter = verts.size / 6
        verts.add(0f); verts.add(0.5f); verts.add(0f); verts.add(0f); verts.add(1f); verts.add(0f)
        val topRingStart = verts.size / 6
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            verts.add(cos(a) * topRadiusRatio); verts.add(0.5f); verts.add(sin(a) * topRadiusRatio)
            verts.add(0f); verts.add(1f); verts.add(0f)
        }
        for (i in 0 until segments) {
            idxs.add(topCenter.toShort())
            idxs.add((topRingStart + i + 1).toShort())
            idxs.add((topRingStart + i).toShort())
        }
        // Bottom cap (-Y normal): (botCenter, i, i+1) yields -Y normal
        val botCenter = verts.size / 6
        verts.add(0f); verts.add(-0.5f); verts.add(0f); verts.add(0f); verts.add(-1f); verts.add(0f)
        val botRingStart = verts.size / 6
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            verts.add(cos(a)); verts.add(-0.5f); verts.add(sin(a))
            verts.add(0f); verts.add(-1f); verts.add(0f)
        }
        for (i in 0 until segments) {
            idxs.add(botCenter.toShort())
            idxs.add((botRingStart + i).toShort())
            idxs.add((botRingStart + i + 1).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Smooth UV sphere with strictly CCW outward winding so head, hair, shoulders, elbows,
     * and knees render completely solid with seamless specular shading.
     */
    fun buildSphere(stacks: Int = 18, slices: Int = 26): SimpleMeshData {
        val verts = ArrayList<Float>((stacks + 1) * (slices + 1) * 6)
        val idxs = ArrayList<Short>(stacks * slices * 6)
        for (st in 0..stacks) {
            val v = st.toFloat() / stacks
            val phi = v * PI.toFloat()
            val y = cos(phi)
            val r = sin(phi)
            for (sl in 0..slices) {
                val u = sl.toFloat() / slices
                val theta = u * 2f * PI.toFloat()
                val x = r * cos(theta)
                val z = r * sin(theta)
                verts.add(x); verts.add(y); verts.add(z)
                verts.add(x); verts.add(y); verts.add(z)
            }
        }
        val stride = slices + 1
        // a=(phi,theta), b=(phi+dphi,theta) goes down (-Y), a+1=(phi,theta+dtheta) goes CW in XZ.
        // (a+1 - a) x (b - a) = (-sin,0,cos) x (0,-1,0) = (cos,0,sin) OUTWARD.
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                if (st != 0) {
                    idxs.add(a.toShort()); idxs.add((a + 1).toShort()); idxs.add(b.toShort())
                }
                if (st != stacks - 1) {
                    idxs.add((a + 1).toShort()); idxs.add((b + 1).toShort()); idxs.add(b.toShort())
                }
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Flat disc in XZ plane facing +Y (used for grounded contact shadow decals under legs & shoes).
     */
    fun buildDisc(segments: Int = 24): SimpleMeshData {
        val verts = ArrayList<Float>((segments + 2) * 6)
        val idxs = ArrayList<Short>(segments * 3)
        verts.add(0f); verts.add(0f); verts.add(0f); verts.add(0f); verts.add(1f); verts.add(0f)
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            verts.add(cos(a)); verts.add(0f); verts.add(sin(a)); verts.add(0f); verts.add(1f); verts.add(0f)
        }
        for (i in 0 until segments) {
            idxs.add(0.toShort())
            idxs.add((i + 2).toShort())
            idxs.add((i + 1).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Authentic concert grand piano planform outline (clockwise in XZ viewed from +Y):
     * straight bass spine on -X, sweeping rounded tail, classic S-curve treble bentside on +X.
     */
    fun grandPianoOutline(): List<Pair<Float, Float>> = listOf(
        -2.32f to -0.18f,  // Front-left bass cheek
        -2.32f to -3.55f,  // Long straight bass spine
        -2.20f to -4.12f,  // Tail curve start
        -1.88f to -4.52f,
        -1.36f to -4.74f,  // Tail apex
        -0.78f to -4.64f,
        -0.30f to -4.22f,
        0.04f to -3.56f,   // Treble bentside inward sweep
        0.34f to -2.85f,
        0.78f to -2.20f,
        1.38f to -1.66f,
        1.98f to -1.24f,
        2.28f to -0.84f,
        2.32f to -0.18f    // Front-right treble cheek
    )

    /**
     * Extrudes a clockwise XZ 2D polygon into a watertight, strictly outward-facing 3D slab
     * from y = yBottom to y = yTop. Both winding AND side normals point outward.
     */
    fun buildExtrudedPolygon(outline: List<Pair<Float, Float>>, yBottom: Float, yTop: Float): SimpleMeshData {
        val n = outline.size
        // Use interior centroid near the front-left mass so non-convex S-curve fans stay clean
        val cx = outline.map { it.first }.average().toFloat() * 0.7f - 0.35f
        val cz = outline.map { it.second }.average().toFloat() * 0.7f - 0.45f
        val verts = ArrayList<Float>((n * 6 + 2) * 6)
        val idxs = ArrayList<Short>(n * 12)

        // Top fan (+Y normal)
        val topCenter = 0
        verts.add(cx); verts.add(yTop); verts.add(cz); verts.add(0f); verts.add(1f); verts.add(0f)
        for (p in outline) {
            verts.add(p.first); verts.add(yTop); verts.add(p.second); verts.add(0f); verts.add(1f); verts.add(0f)
        }
        for (i in 0 until n) {
            val next = (i + 1) % n
            idxs.add(topCenter.toShort())
            idxs.add((1 + next).toShort())
            idxs.add((1 + i).toShort())
        }

        // Bottom fan (-Y normal)
        val botCenter = verts.size / 6
        verts.add(cx); verts.add(yBottom); verts.add(cz); verts.add(0f); verts.add(-1f); verts.add(0f)
        val botStart = verts.size / 6
        for (p in outline) {
            verts.add(p.first); verts.add(yBottom); verts.add(p.second); verts.add(0f); verts.add(-1f); verts.add(0f)
        }
        for (i in 0 until n) {
            val next = (i + 1) % n
            idxs.add(botCenter.toShort())
            idxs.add((botStart + i).toShort())
            idxs.add((botStart + next).toShort())
        }

        // Side walls: for CW outline tangent T=(dx,0,dz) and up U=(0,1,0),
        // outward normal = U x T = (dz, 0, -dx). CCW triangles = (v0,v2,v1) & (v0,v3,v2).
        for (i in 0 until n) {
            val p0 = outline[i]
            val p1 = outline[(i + 1) % n]
            val dx = p1.first - p0.first
            val dz = p1.second - p0.second
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
            val nx = dz / len
            val nz = -dx / len
            val base = verts.size / 6
            verts.add(p0.first); verts.add(yBottom); verts.add(p0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p1.first); verts.add(yBottom); verts.add(p1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p1.first); verts.add(yTop); verts.add(p1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p0.first); verts.add(yTop); verts.add(p0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 1).toShort())
            idxs.add(base.toShort()); idxs.add((base + 3).toShort()); idxs.add((base + 2).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Anatomically sculpted human head mesh (rounded cranium, brow ridge, nose bridge,
     * defined cheekbones, tapered jawline & chin) with strictly outward CCW winding.
     * Local forward faces -Z (toward the piano keyboard!).
     */
    fun buildSculptedHead(stacks: Int = 24, slices: Int = 32): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val phi = (st.toFloat() / stacks) * PI.toFloat()
            val y0 = cos(phi)
            val r0 = sin(phi)
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val dirX = r0 * cos(theta)
                val dirZ = r0 * sin(theta) // -1 = face front toward piano (-Z)

                // Base oval proportions (height > depth > width)
                var x = dirX * 0.88f
                var y = y0 * 1.12f
                var z = dirZ * 0.96f

                // Taper lower jaw & chin gracefully
                if (y0 < -0.1f) {
                    val jawT = ((-y0 - 0.1f) / 0.9f).coerceIn(0f, 1f)
                    val frontness = (-dirZ).coerceIn(0f, 1f)
                    x *= (1f - jawT * 0.34f)
                    z -= frontness * jawT * 0.10f * (1f - jawT * 0.4f)
                    if (dirZ > 0f) z *= (1f - jawT * 0.25f)
                }
                // Subtle cranium widening at back/top
                if (y0 > 0.15f) {
                    val topT = ((y0 - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    z += dirZ.coerceAtLeast(0f) * topT * 0.08f
                }
                // Brow ridge & subtle eye socket concavity facing -Z
                val faceMask = (-dirZ).coerceIn(0f, 1f)
                if (faceMask > 0.45f) {
                    val fx = kotlin.math.abs(dirX)
                    if (y0 in 0.10f..0.28f && fx < 0.55f) {
                        z -= 0.055f * faceMask * (1f - fx / 0.65f)
                    }
                    if (y0 in -0.05f..0.12f && fx in 0.14f..0.42f) {
                        val sock = sin(((fx - 0.14f) / 0.28f) * PI.toFloat())
                        z += 0.045f * faceMask * sock
                    }
                    // Nose bridge & tip
                    if (fx < 0.16f && y0 in -0.24f..0.16f) {
                        val nx = cos((fx / 0.16f) * PI.toFloat() * 0.5f)
                        val ny = sin(((y0 + 0.24f) / 0.40f) * PI.toFloat())
                        z -= (0.14f * (1f - (y0 + 0.24f) / 0.55f).coerceAtLeast(0.35f)) * nx * ny
                    }
                    // Subtle cheekbones
                    if (y0 in -0.24f..0.0f && fx in 0.28f..0.62f) {
                        val ch = sin(((fx - 0.28f) / 0.34f) * PI.toFloat())
                        x += kotlin.math.sign(dirX) * 0.03f * ch * faceMask
                        z -= 0.04f * ch * faceMask
                    }
                    // Soft lips fullness
                    if (y0 in -0.52f..-0.34f && fx < 0.28f) {
                        val lx = cos((fx / 0.28f) * PI.toFloat() * 0.5f)
                        val ly = sin(((y0 + 0.52f) / 0.18f) * PI.toFloat())
                        z -= 0.042f * lx * ly
                    }
                }
                rawPts[st][sl * 3] = x
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = z
            }
        }
        return buildLatheGridWithNormals(rawPts, stacks, slices)
    }

    /**
     * Sculpted human torso mesh (pelvis/hips -> tapered waist -> broad chest -> sloping shoulders)
     * with strictly outward CCW winding. Local Y goes from -0.5 (pelvis) to +0.5 (collar).
     */
    fun buildTailoredTorso(stacks: Int = 20, slices: Int = 28): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = top (collar), 1 = bottom (hip hem)
            val y = 0.5f - t
            // Natural anatomical V-taper + subtle waist cinch + gently flared coat hem
            val width = when {
                t < 0.14f -> 0.34f + (t / 0.14f) * 0.66f
                t < 0.58f -> 1.00f - ((t - 0.14f) / 0.44f) * 0.24f
                t < 0.78f -> 0.76f + ((t - 0.58f) / 0.20f) * 0.12f
                else -> 0.88f + ((t - 0.78f) / 0.22f) * 0.10f
            }
            val depth = when {
                t < 0.14f -> 0.30f + (t / 0.14f) * 0.26f
                t < 0.52f -> 0.56f - ((t - 0.14f) / 0.38f) * 0.08f
                else -> 0.48f + ((t - 0.52f) / 0.48f) * 0.08f
            }
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                // Slightly fuller chest on -Z (front) and flatter shoulder blades on +Z
                val chestBoost = if (s < 0f && t in 0.16f..0.48f) 1.08f else 1.0f
                rawPts[st][sl * 3] = c * width
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = s * depth * chestBoost
            }
        }
        return buildLatheGridWithNormals(rawPts, stacks, slices, capTop = true, capBottom = true)
    }

    /**
     * Sculpted human limb segment (wide top tapering through muscle belly to slim joint)
     * with strictly outward CCW winding. Local Y goes from -0.5 to +0.5.
     */
    fun buildSculptedLimb(topScale: Float, midScale: Float, botScale: Float, stacks: Int = 14, slices: Int = 20): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = top, 1 = bottom
            val y = 0.5f - t
            val r = if (t < 0.4f) {
                val u = t / 0.4f
                topScale + (midScale - topScale) * sin(u * PI.toFloat() * 0.5f)
            } else {
                val u = (t - 0.4f) / 0.6f
                midScale + (botScale - midScale) * (u * u * (3f - 2f * u))
            }
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                rawPts[st][sl * 3] = cos(theta) * r
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = sin(theta) * r
            }
        }
        return buildLatheGridWithNormals(rawPts, stacks, slices, capTop = true, capBottom = true)
    }

    /**
     * Builds a sleek concert dress shoe (rounded toe box toward -Z, raised instep, flat sole).
     */
    fun buildDressShoe(stacks: Int = 14, slices: Int = 20): SimpleMeshData {
        val rawPts = Array(stacks + 1) { FloatArray((slices + 1) * 3) }
        for (st in 0..stacks) {
            val t = st.toFloat() / stacks // 0 = toe (-Z), 1 = heel (+Z)
            val z = -0.52f + t * 1.04f
            val width = when {
                t < 0.25f -> 0.14f + sin((t / 0.25f) * PI.toFloat() * 0.5f) * 0.28f
                t < 0.62f -> 0.42f - ((t - 0.25f) / 0.37f) * 0.08f
                else -> 0.34f * (1f - ((t - 0.62f) / 0.38f).let { it * it } * 0.62f)
            }.coerceAtLeast(0.06f)
            val topH = when {
                t < 0.28f -> 0.10f + (t / 0.28f) * 0.14f
                t < 0.62f -> 0.24f + ((t - 0.28f) / 0.34f) * 0.24f
                else -> 0.48f * (1f - ((t - 0.62f) / 0.38f).let { it * it } * 0.35f)
            }.coerceAtLeast(0.08f)
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * 2f * PI.toFloat()
                val c = cos(theta)
                val s = sin(theta)
                val y = if (s > 0f) s * topH else s * 0.06f
                rawPts[st][sl * 3] = c * width
                rawPts[st][sl * 3 + 1] = y
                rawPts[st][sl * 3 + 2] = z
            }
        }
        // Orient seam winding outward along +Z axis
        val verts = ArrayList<Float>((stacks + 1) * (slices + 1) * 6)
        val idxs = ArrayList<Short>(stacks * slices * 6)
        for (st in 0..stacks) {
            for (sl in 0..slices) {
                val px = rawPts[st][sl * 3]
                val py = rawPts[st][sl * 3 + 1]
                val pz = rawPts[st][sl * 3 + 2]
                val len = sqrt(px * px + py * py + (pz * 0.35f) * (pz * 0.35f)).coerceAtLeast(1e-5f)
                verts.add(px); verts.add(py); verts.add(pz)
                verts.add(px / len); verts.add(py / len); verts.add((pz * 0.35f) / len)
            }
        }
        val stride = slices + 1
        // (a+1 - a) x (b - a) = (-sin, cos, 0) x (0, 0, +1) = (cos, sin, 0) OUTWARD.
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                idxs.add(a.toShort()); idxs.add((a + 1).toShort()); idxs.add(b.toShort())
                idxs.add((a + 1).toShort()); idxs.add((b + 1).toShort()); idxs.add(b.toShort())
            }
        }
        // Toe cap (-Z normal) & heel cap (+Z normal) so shoe is watertight and outward CCW
        val toeCenter = verts.size / 6
        verts.add(0f); verts.add(0.02f); verts.add(-0.54f); verts.add(0f); verts.add(0f); verts.add(-1f)
        for (sl in 0 until slices) {
            idxs.add(toeCenter.toShort()); idxs.add((sl + 1).toShort()); idxs.add(sl.toShort())
        }
        val heelCenter = verts.size / 6
        verts.add(0f); verts.add(0.06f); verts.add(0.54f); verts.add(0f); verts.add(0f); verts.add(1f)
        val heelRow = stacks * stride
        for (sl in 0 until slices) {
            idxs.add(heelCenter.toShort()); idxs.add((heelRow + sl).toShort()); idxs.add((heelRow + sl + 1).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Raised curved grand piano rim wall (hollow perimeter shell following grandPianoOutline)
     * so the spruce soundboard, cast-iron harp, and cross-strung strings sit *inside* a deep curved case!
     */
    fun buildHollowRimWall(outline: List<Pair<Float, Float>>, thickness: Float, yBottom: Float, yTop: Float): SimpleMeshData {
        val n = outline.size
        val cx = -0.65f
        val cz = -2.05f
        val inner = outline.map { (x, z) ->
            val dx = cx - x
            val dz = cz - z
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
            (x + (dx / len) * thickness) to (z + (dz / len) * thickness)
        }
        val verts = ArrayList<Float>(n * 16 * 6)
        val idxs = ArrayList<Short>(n * 24)
        for (i in 0 until n) {
            val next = (i + 1) % n
            val o0 = outline[i]; val o1 = outline[next]
            val i0 = inner[i]; val i1 = inner[next]
            val dx = o1.first - o0.first
            val dz = o1.second - o0.second
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
            val nx = dz / len
            val nz = -dx / len

            // Outer wall (+normal)
            var base = verts.size / 6
            verts.add(o0.first); verts.add(yBottom); verts.add(o0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(o1.first); verts.add(yBottom); verts.add(o1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(o1.first); verts.add(yTop); verts.add(o1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(o0.first); verts.add(yTop); verts.add(o0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 1).toShort())
            idxs.add(base.toShort()); idxs.add((base + 3).toShort()); idxs.add((base + 2).toShort())

            // Inner wall (-normal facing inward into soundboard cavity)
            base = verts.size / 6
            verts.add(i0.first); verts.add(yBottom); verts.add(i0.second); verts.add(-nx); verts.add(0f); verts.add(-nz)
            verts.add(i1.first); verts.add(yBottom); verts.add(i1.second); verts.add(-nx); verts.add(0f); verts.add(-nz)
            verts.add(i1.first); verts.add(yTop); verts.add(i1.second); verts.add(-nx); verts.add(0f); verts.add(-nz)
            verts.add(i0.first); verts.add(yTop); verts.add(i0.second); verts.add(-nx); verts.add(0f); verts.add(-nz)
            idxs.add(base.toShort()); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())

            // Top rim bevel ledge (+Y normal)
            base = verts.size / 6
            verts.add(o0.first); verts.add(yTop); verts.add(o0.second); verts.add(0f); verts.add(1f); verts.add(0f)
            verts.add(o1.first); verts.add(yTop); verts.add(o1.second); verts.add(0f); verts.add(1f); verts.add(0f)
            verts.add(i1.first); verts.add(yTop); verts.add(i1.second); verts.add(0f); verts.add(1f); verts.add(0f)
            verts.add(i0.first); verts.add(yTop); verts.add(i0.second); verts.add(0f); verts.add(1f); verts.add(0f)
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 1).toShort())
            idxs.add(base.toShort()); idxs.add((base + 3).toShort()); idxs.add((base + 2).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Converts a stacks x slices surface grid (st top->bottom, sl advancing CW in XZ from +Y)
     * into a strictly outward CCW mesh with averaged smooth normals.
     */
    private fun buildLatheGridWithNormals(
        pts: Array<FloatArray>,
        stacks: Int,
        slices: Int,
        capTop: Boolean = false,
        capBottom: Boolean = false
    ): SimpleMeshData {
        val stride = slices + 1
        val vCount = (stacks + 1) * stride
        val norms = FloatArray(vCount * 3)

        fun addFaceNorm(ia: Int, ib: Int, ic: Int) {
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

        val idxs = ArrayList<Short>(stacks * slices * 6 + (if (capTop) slices * 3 else 0) + (if (capBottom) slices * 3 else 0))
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                // Outward CCW matching buildSphere: (a, a+1, b) & (a+1, b+1, b)
                idxs.add(a.toShort()); idxs.add((a + 1).toShort()); idxs.add(b.toShort())
                addFaceNorm(a, a + 1, b)
                idxs.add((a + 1).toShort()); idxs.add((b + 1).toShort()); idxs.add(b.toShort())
                addFaceNorm(a + 1, b + 1, b)
            }
        }
        // Weld seam normals (sl=0 and sl=slices)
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
