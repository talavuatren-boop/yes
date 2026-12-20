package com.example

import com.example.ui.performance3d.PerformanceSceneMeshBuilder
import com.example.ui.performance3d.SimpleMeshData
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies every 3D Performance Studio mesh has strictly outward-facing CCW triangle winding
 * relative to vertex normals so GL_CULL_FACE(GL_BACK) never makes limbs, head, or piano transparent.
 */
class PerformanceMeshWindingTest {

    private fun assertOutwardWinding(name: String, mesh: SimpleMeshData) {
        var tested = 0
        var inward = 0
        val v = mesh.vertices
        val idx = mesh.indices
        var i = 0
        while (i < idx.size) {
            val i0 = idx[i].toInt() and 0xFFFF
            val i1 = idx[i + 1].toInt() and 0xFFFF
            val i2 = idx[i + 2].toInt() and 0xFFFF
            val o0 = i0 * 6
            val o1 = i1 * 6
            val o2 = i2 * 6
            val ax = v[o1] - v[o0]
            val ay = v[o1 + 1] - v[o0 + 1]
            val az = v[o1 + 2] - v[o0 + 2]
            val bx = v[o2] - v[o0]
            val by = v[o2 + 1] - v[o0 + 1]
            val bz = v[o2 + 2] - v[o0 + 2]
            val fx = ay * bz - az * by
            val fy = az * bx - ax * bz
            val fz = ax * by - ay * bx
            val nx = (v[o0 + 3] + v[o1 + 3] + v[o2 + 3]) / 3f
            val ny = (v[o0 + 4] + v[o1 + 4] + v[o2 + 4]) / 3f
            val nz = (v[o0 + 5] + v[o1 + 5] + v[o2 + 5]) / 3f
            val dot = fx * nx + fy * ny + fz * nz
            val areaSq = fx * fx + fy * fy + fz * fz
            if (areaSq > 1e-10f) {
                tested++
                if (dot <= 0f) inward++
            }
            i += 3
        }
        assertTrue("$name had no non-degenerate triangles", tested > 0)
        assertTrue("$name has $inward/$tested inward-facing (transparent/culled) triangles!", inward == 0)
    }

    @Test
    fun allProceduralMeshesAreSolidOutwardWound() {
        assertOutwardWinding("unitBox", PerformanceSceneMeshBuilder.buildUnitBox())
        assertOutwardWinding("cylinder", PerformanceSceneMeshBuilder.buildCylinder(24, 1.0f))
        assertOutwardWinding("taperedCylinder", PerformanceSceneMeshBuilder.buildCylinder(24, 0.72f))
        assertOutwardWinding("sphere", PerformanceSceneMeshBuilder.buildSphere(18, 26))
        assertOutwardWinding("disc", PerformanceSceneMeshBuilder.buildDisc(28))
        val outline = PerformanceSceneMeshBuilder.grandPianoOutline()
        assertOutwardWinding("grandBody", PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, -0.44f, 0.055f))
        assertOutwardWinding("grandRimWall", PerformanceSceneMeshBuilder.buildHollowRimWall(outline, 0.14f, 0.04f, 0.16f))
        assertOutwardWinding("grandLid", PerformanceSceneMeshBuilder.buildExtrudedPolygon(outline, 0f, 0.052f))
        assertOutwardWinding("sculptedHead", PerformanceSceneMeshBuilder.buildSculptedHead())
        assertOutwardWinding("tailoredTorso", PerformanceSceneMeshBuilder.buildTailoredTorso())
        assertOutwardWinding("upperLimb", PerformanceSceneMeshBuilder.buildSculptedLimb(1.0f, 1.08f, 0.76f))
        assertOutwardWinding("lowerLimb", PerformanceSceneMeshBuilder.buildSculptedLimb(0.95f, 1.05f, 0.64f))
        assertOutwardWinding("dressShoe", PerformanceSceneMeshBuilder.buildDressShoe())
    }
}
