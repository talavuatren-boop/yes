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
}
