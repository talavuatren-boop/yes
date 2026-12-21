package com.example

import com.example.ui.performance3d.GlbModelLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GlbModelLoaderTest {

    private fun readAsset(name: String): ByteArray {
        val candidates = listOf(
            File("src/main/assets/$name"),
            File("app/src/main/assets/$name")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Asset $name not found in ${candidates.map { it.absolutePath }}")
        return file.readBytes()
    }

    @Test
    fun grandPianoRuntimeGlb_parsesArticulatedNodesAndTriangles() {
        val parsed = GlbModelLoader.parseGlbBytes("grand-piano-runtime.glb", readAsset("grand-piano-runtime.glb"))
        assertNotNull("grand-piano-runtime.glb must parse cleanly", parsed)
        val asset = parsed!!
        assertEquals(30172, asset.totalTriangles)
        val names = asset.nodes.map { it.name }.toSet()
        assertTrue(names.contains("grand-piano_body"))
        assertTrue(names.contains("lid"))
        assertTrue(names.contains("lid_prop"))
        assertTrue(names.contains("bench"))
    }

    @Test
    fun uprightPianoGlb_parsesMeshAndEmbeddedJpegTextures() {
        val parsed = GlbModelLoader.parseGlbBytes("upright-piano.glb", readAsset("upright-piano.glb"))
        assertNotNull("upright-piano.glb must parse cleanly", parsed)
        val asset = parsed!!
        assertTrue("Expected >15k tris, got ${asset.totalTriangles}", asset.totalTriangles > 15000)
        assertTrue("Expected embedded textures", asset.embeddedImages.any { it != null && it.isNotEmpty() })
    }

    @Test
    fun auditoriumHallGlb_parsesMeshAndEmbeddedJpegTextures() {
        val parsed = GlbModelLoader.parseGlbBytes("auditorium-hall-interior.glb", readAsset("auditorium-hall-interior.glb"))
        assertNotNull("auditorium-hall-interior.glb must parse cleanly", parsed)
        val asset = parsed!!
        assertTrue("Expected >15k tris, got ${asset.totalTriangles}", asset.totalTriangles > 15000)
        assertTrue("Expected embedded textures", asset.embeddedImages.any { it != null && it.isNotEmpty() })
    }

    @Test
    fun theatreStageGlb_parsesMultiNodeHierarchyAndTextures() {
        val parsed = GlbModelLoader.parseGlbBytes("theatre-stage-and-backstage.glb", readAsset("theatre-stage-and-backstage.glb"))
        assertNotNull("theatre-stage-and-backstage.glb must parse cleanly", parsed)
        val asset = parsed!!
        assertTrue("Expected >50k tris, got ${asset.totalTriangles}", asset.totalTriangles > 50000)
        assertTrue("Expected >50 nodes, got ${asset.nodes.size}", asset.nodes.size > 50)
        assertTrue("Expected embedded textures", asset.embeddedImages.any { it != null && it.isNotEmpty() })
    }

    @Test
    fun originalCompressedGrandPiano_returnsNullSafelyWithoutCrash() {
        val parsed = GlbModelLoader.parseGlbBytes("grand-piano-v1-lod0.glb", readAsset("grand-piano-v1-lod0.glb"))
        assertNull("Original meshopt/KTX2 GLB should fail gracefully to null", parsed)
    }
}
