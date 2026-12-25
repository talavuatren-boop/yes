package com.example

import com.example.ai.LiveVoiceLanguage
import com.example.ai.buildAudioTranslationPrompt
import com.example.ai.buildTranslationPrompt
import com.example.ai.normalizeRmsToBar
import com.example.ai.pcm16ToWavBytes
import com.example.ai.splitAudioTranscriptPayload
import com.example.music.model.Hand
import com.example.ui.learn.LearnLayoutMode
import com.example.ui.learn.LearnLayoutWeights
import com.example.ui.performance3d.PerformanceEnvironmentPreset
import com.example.ui.performance3d.PerformanceRoomRenderer
import com.example.ui.performance3d.allocateChordFingers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MasterUpgradeTest {

    @Test
    fun chordFingerAllocation_preventsDroppedNotesOnCollision() {
        val triad = listOf("n1" to 60, "n2" to 64, "n3" to 67)
        val allocatedRight = allocateChordFingers(
            notes = triad,
            fingerHints = { 3 }, // Deliberately collide every note on finger 3
            hand = Hand.RIGHT
        )
        assertEquals(3, allocatedRight.size)
        assertEquals(3, allocatedRight.keys.toSet().size)
        assertTrue(allocatedRight.keys.all { it in 1..5 })

        val fourNoteLeft = listOf("b1" to 48, "b2" to 52, "b3" to 55, "b4" to 59)
        val allocatedLeft = allocateChordFingers(
            notes = fourNoteLeft,
            fingerHints = { 1 }, // Deliberate collision on thumb
            hand = Hand.LEFT
        )
        assertEquals(4, allocatedLeft.size)
        assertEquals(4, allocatedLeft.values.map { it.second }.toSet().size)
    }

    @Test
    fun chordFingerAllocation_handlesFiveNoteClusterAndEmpty() {
        assertTrue(allocateChordFingers<String>(emptyList(), { 1 }, Hand.RIGHT).isEmpty())
        val cluster = listOf("a" to 60, "b" to 62, "c" to 64, "d" to 65, "e" to 67)
        val alloc = allocateChordFingers(cluster, { null }, Hand.RIGHT)
        assertEquals(5, alloc.size)
        assertEquals(setOf(1, 2, 3, 4, 5), alloc.keys)
    }

    @Test
    fun learnLayoutWeights_sumToOneAndMatchThirdProportions() {
        for (mode in LearnLayoutMode.entries) {
            val w = LearnLayoutWeights.forMode(mode)
            val sum = w.sheetWeight + w.waterfallWeight + w.keyboardWeight
            assertEquals("Weights must sum to 1.0 for $mode", 1.0f, sum, 0.001f)
        }
        val keysFocused = LearnLayoutWeights.forMode(LearnLayoutMode.KEYS_2_3)
        assertEquals(0.33f, keysFocused.sheetWeight, 0.01f)
        assertEquals(0.67f, keysFocused.keyboardWeight, 0.01f)

        val sheetFocused = LearnLayoutWeights.forMode(LearnLayoutMode.SHEET_2_3)
        assertEquals(0.67f, sheetFocused.sheetWeight, 0.01f)
        assertEquals(0.33f, sheetFocused.keyboardWeight, 0.01f)
    }

    @Test
    fun concertHallInstancedAudience_populatesAllThreeLevelsWithoutDuplicates() {
        val fullSeats = PerformanceRoomRenderer.instancedAudienceSeatsFor(
            PerformanceEnvironmentPreset.CONCERT_HALL,
            density = 1.0f
        )
        val lowSeats = PerformanceRoomRenderer.instancedAudienceSeatsFor(
            PerformanceEnvironmentPreset.CONCERT_HALL,
            density = 0.25f
        )
        assertTrue("Expected large multi-level crowd, got ${fullSeats.size}", fullSeats.size >= 150)
        assertTrue("Density should scale crowd size", fullSeats.size > lowSeats.size)

        val hasOrchestra = fullSeats.any { it.y < 0f }
        val hasMezzanine = fullSeats.any { it.y in 2.5f..4.2f }
        val hasGallery = fullSeats.any { it.y >= 5.5f }
        assertTrue("Concert Hall must populate ground orchestra", hasOrchestra)
        assertTrue("Concert Hall must populate Mezzanine 1st balcony", hasMezzanine)
        assertTrue("Concert Hall must populate 2nd Upper Gallery", hasGallery)

        val distinctCoords = fullSeats.map { "${it.x}_${it.y}_${it.z}" }.toSet()
        assertEquals("Audience seat coordinates must not duplicate", fullSeats.size, distinctCoords.size)

        val minimalSeats = PerformanceRoomRenderer.instancedAudienceSeatsFor(
            PerformanceEnvironmentPreset.MINIMAL_MODERN,
            density = 1.0f
        )
        assertTrue(minimalSeats.isEmpty())
    }

    @Test
    fun aiLiveVoiceHelpers_promptsWavAndRmsNormalization() {
        assertFalse(LiveVoiceLanguage.targetOptions.contains(LiveVoiceLanguage.AUTO))
        assertTrue(LiveVoiceLanguage.sourceOptions.contains(LiveVoiceLanguage.AUTO))

        val prompt = buildTranslationPrompt("Xin chào bạn", LiveVoiceLanguage.VI, LiveVoiceLanguage.EN)
        assertTrue(prompt.contains("Vietnamese"))
        assertTrue(prompt.contains("English"))
        assertTrue(prompt.contains("Xin chào bạn"))

        val audioPrompt = buildAudioTranslationPrompt(LiveVoiceLanguage.AUTO, LiveVoiceLanguage.JA)
        assertTrue(audioPrompt.contains("TRANSCRIPT:"))
        assertTrue(audioPrompt.contains("TRANSLATION:"))
        assertTrue(audioPrompt.contains("Japanese"))

        val (src, dst) = splitAudioTranscriptPayload("TRANSCRIPT: Xin chào\nTRANSLATION: Hello")
        assertEquals("Xin chào", src)
        assertEquals("Hello", dst)

        val quietBar = normalizeRmsToBar(-5f, isDbScale = true)
        val loudBar = normalizeRmsToBar(18f, isDbScale = true)
        assertTrue(quietBar in 0.07f..0.12f)
        assertTrue(loudBar in 0.95f..1.0f)

        val pcm = ByteArray(3200)
        val wav = pcm16ToWavBytes(pcm, sampleRate = 16_000, channels = 1)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        val sr = ByteBuffer.wrap(wav, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(16_000, sr)
    }
}
