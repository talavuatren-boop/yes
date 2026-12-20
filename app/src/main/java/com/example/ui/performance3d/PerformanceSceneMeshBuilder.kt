package com.example.ui.performance3d

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin geometry builder producing interleaved position + normal (6 floats/vertex)
 * OpenGL triangle meshes for the 3D Performance Studio:
 * - Curved Concert Grand Piano body (S-shaped bentside, cheek blocks, soundboard, gold harp)
 * - Studio Upright Piano cabinet & panels
 * - Rounded cylinders / capsules for arms, legs, torso, legs/casters, pedal lyre
 * - UV spheres for head, hair volume, shoulder/elbow/knee joints
 * - Flat & paneled studio room floor/walls/acoustic baffles
 */
internal data class SimpleMeshData(
    val vertices: FloatArray, // x, y, z, nx, ny, nz
    val indices: ShortArray
)

internal object PerformanceSceneMeshBuilder {

    fun buildUnitBox(): SimpleMeshData {
        // 24 vertices (4 per face for crisp flat normals), 36 indices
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

    fun buildCylinder(segments: Int = 18): SimpleMeshData {
        // Unit cylinder along Y from -0.5 to +0.5, radius 1.0
        val verts = ArrayList<Float>((segments * 4 + 2) * 6)
        val idxs = ArrayList<Short>(segments * 12)
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            val c = cos(a); val s = sin(a)
            // Bottom ring
            verts.add(c); verts.add(-0.5f); verts.add(s); verts.add(c); verts.add(0f); verts.add(s)
            // Top ring
            verts.add(c); verts.add(0.5f); verts.add(s); verts.add(c); verts.add(0f); verts.add(s)
        }
        for (i in 0 until segments) {
            val a = i * 2
            val b = a + 1
            val c = a + 2
            val d = a + 3
            idxs.add(a.toShort()); idxs.add(c.toShort()); idxs.add(b.toShort())
            idxs.add(b.toShort()); idxs.add(c.toShort()); idxs.add(d.toShort())
        }
        val topCenter = verts.size / 6
        verts.add(0f); verts.add(0.5f); verts.add(0f); verts.add(0f); verts.add(1f); verts.add(0f)
        val topRingStart = verts.size / 6
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            verts.add(cos(a)); verts.add(0.5f); verts.add(sin(a)); verts.add(0f); verts.add(1f); verts.add(0f)
        }
        for (i in 0 until segments) {
            idxs.add(topCenter.toShort())
            idxs.add((topRingStart + i + 1).toShort())
            idxs.add((topRingStart + i).toShort())
        }
        val botCenter = verts.size / 6
        verts.add(0f); verts.add(-0.5f); verts.add(0f); verts.add(0f); verts.add(-1f); verts.add(0f)
        val botRingStart = verts.size / 6
        for (i in 0..segments) {
            val a = (i.toFloat() / segments) * 2f * PI.toFloat()
            verts.add(cos(a)); verts.add(-0.5f); verts.add(sin(a)); verts.add(0f); verts.add(-1f); verts.add(0f)
        }
        for (i in 0 until segments) {
            idxs.add(botCenter.toShort())
            idxs.add((botRingStart + i).toShort())
            idxs.add((botRingStart + i + 1).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    fun buildSphere(stacks: Int = 14, slices: Int = 20): SimpleMeshData {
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
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * stride + sl
                val b = a + stride
                idxs.add(a.toShort()); idxs.add(b.toShort()); idxs.add((a + 1).toShort())
                idxs.add((a + 1).toShort()); idxs.add(b.toShort()); idxs.add((b + 1).toShort())
            }
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }

    /**
     * Authentic concert grand piano planform outline (bass spine straight on -X,
     * classic rounded tail curve, sweeping S-curve treble bentside on +X).
     */
    fun grandPianoOutline(): List<Pair<Float, Float>> = listOf(
        -2.32f to -0.18f,  // Front-left bass cheek
        -2.32f to -3.65f,  // Long straight bass spine
        -2.18f to -4.18f,  // Tail curve start
        -1.78f to -4.55f,
        -1.22f to -4.68f,  // Tail apex
        -0.66f to -4.50f,
        -0.25f to -4.05f,
        0.06f to -3.35f,   // Treble bentside inward sweep
        0.38f to -2.65f,
        0.86f to -2.05f,
        1.48f to -1.55f,
        2.08f to -1.18f,
        2.32f to -0.78f,
        2.32f to -0.18f    // Front-right treble cheek
    )

    /**
     * Extrudes a 2D (x, z) polygon into a watertight 3D slab from y = yBottom to y = yTop.
     */
    fun buildExtrudedPolygon(outline: List<Pair<Float, Float>>, yBottom: Float, yTop: Float): SimpleMeshData {
        val n = outline.size
        val cx = outline.map { it.first }.average().toFloat()
        val cz = outline.map { it.second }.average().toFloat()
        val verts = ArrayList<Float>((n * 6 + 2) * 6)
        val idxs = ArrayList<Short>(n * 12)

        // Top fan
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

        // Bottom fan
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

        // Side walls with outward normals
        for (i in 0 until n) {
            val p0 = outline[i]
            val p1 = outline[(i + 1) % n]
            val dx = p1.first - p0.first
            val dz = p1.second - p0.second
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
            // Outward normal for clockwise winding in XZ
            val nx = -dz / len
            val nz = dx / len
            val base = verts.size / 6
            verts.add(p0.first); verts.add(yBottom); verts.add(p0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p1.first); verts.add(yBottom); verts.add(p1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p1.first); verts.add(yTop); verts.add(p1.second); verts.add(nx); verts.add(0f); verts.add(nz)
            verts.add(p0.first); verts.add(yTop); verts.add(p0.second); verts.add(nx); verts.add(0f); verts.add(nz)
            idxs.add(base.toShort()); idxs.add((base + 1).toShort()); idxs.add((base + 2).toShort())
            idxs.add(base.toShort()); idxs.add((base + 2).toShort()); idxs.add((base + 3).toShort())
        }
        return SimpleMeshData(verts.toFloatArray(), idxs.toShortArray())
    }
}
