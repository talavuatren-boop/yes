package com.example

import com.example.ai.LiveVoiceLanguage
import com.example.ai.TranslationTone
import com.example.ai.VoiceTranslationEntry
import com.example.ai.buildAudioTranslationPrompt
import com.example.ai.buildTranslationPrompt
import com.example.ai.cleanTranslatedOutput
import com.example.ai.splitAudioTranscriptPayload
import com.example.music.harmony.ChordAudioAnalyzer
import com.example.music.model.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

class MediaChordSyncAnalyzerTest {

    private val sampleRate = 11_025

    private fun midiToFreq(midi: Int, refA4: Double = 440.0): Double =
        refA4 * 2.0.pow((midi - 69) / 12.0)

    private fun synthesizeChordProgression(
        segments: List<Pair<List<Int>, Double>>,
        refA4: Double = 440.0
    ): FloatArray {
        val totalSamples = segments.sumOf { (_, sec) -> (sec * sampleRate).toInt() }
        val pcm = FloatArray(totalSamples)
        var cursor = 0
        for ((midis, durSec) in segments) {
            val n = (durSec * sampleRate).toInt()
            val norm = 0.7f / midis.size.coerceAtLeast(1)
            for (i in 0 until n) {
                val t = i.toDouble() / sampleRate
                val env = (1.0 - exp(-t * 45.0)) * exp(-t * 0.6)
                var sample = 0.0
                for (m in midis) {
                    val f = midiToFreq(m, refA4)
                    sample += sin(2.0 * PI * f * t) + 0.30 * sin(2.0 * PI * f * 2.0 * t)
                }
                pcm[cursor + i] = (sample * norm * env).toFloat().coerceIn(-1f, 1f)
            }
            cursor += n
        }
        return pcm
    }

    @Test
    fun analyzePcmDetectsPopProgressionAndExtendedJazzCadence() {
        // C -> G -> Am -> F (2s each)
        val popPcm = synthesizeChordProgression(
            listOf(
                listOf(48, 60, 64, 67) to 2.0, // C
                listOf(43, 59, 62, 67) to 2.0, // G
                listOf(45, 60, 64, 69) to 2.0, // Am
                listOf(41, 57, 60, 65) to 2.0  // F
            )
        )
        val pop = ChordAudioAnalyzer.analyzePcm(popPcm, sampleRate)
        assertEquals("C", pop.secondBySecondChords[0].symbol)
        assertEquals("G", pop.secondBySecondChords[2].symbol)
        assertEquals("Am", pop.secondBySecondChords[4].symbol)
        assertEquals("F", pop.secondBySecondChords[6].symbol)

        // Dm7 -> G7 -> Cmaj7 (2.5s each)
        val jazzPcm = synthesizeChordProgression(
            listOf(
                listOf(50, 57, 60, 65) to 2.5, // Dm7
                listOf(43, 55, 59, 62, 65) to 2.5, // G7
                listOf(48, 55, 59, 64) to 2.5  // Cmaj7
            )
        )
        val jazz = ChordAudioAnalyzer.analyzePcm(jazzPcm, sampleRate)
        assertEquals("Dm7", jazz.secondBySecondChords[1].symbol)
        assertEquals("G7", jazz.secondBySecondChords[3].symbol)
        assertEquals("Cmaj7", jazz.secondBySecondChords[6].symbol)
    }

    @Test
    fun analyzePcmDetectsSlashBassAndCompensatesDetunedA444() {
        // C/E: strong E2 (40) bass under C4-E4-G4 triad
        val slashPcm = synthesizeChordProgression(
            listOf(listOf(40, 52, 60, 64, 67) to 3.0)
        )
        val slash = ChordAudioAnalyzer.analyzePcm(slashPcm, sampleRate)
        assertEquals("C/E", slash.secondBySecondChords[1].symbol)

        // A=444Hz sharp recording of C major
        val detunedPcm = synthesizeChordProgression(
            listOf(listOf(48, 60, 64, 67) to 3.0),
            refA4 = 444.0
        )
        val offset = ChordAudioAnalyzer.estimateTuningOffsetSemitones(detunedPcm, sampleRate)
        assertTrue("Expected positive tuning offset near +0.16, got $offset", offset in 0.08..0.28)
        val detuned = ChordAudioAnalyzer.analyzePcm(detunedPcm, sampleRate)
        assertEquals("C", detuned.secondBySecondChords[1].symbol)
    }

    @Test
    fun estimateTimeSignatureDetectsWaltz34Pulse() {
        val bpm = 120 // 0.5s per beat
        val beatSamples = (0.5 * sampleRate).toInt()
        val beats = 18 // 6 bars of 3/4
        val pcm = FloatArray(beatSamples * beats)
        for (b in 0 until beats) {
            val isDownbeat = b % 3 == 0
            val amp = if (isDownbeat) 0.9f else 0.35f
            val base = b * beatSamples
            for (i in 0 until beatSamples) {
                val t = i.toDouble() / sampleRate
                pcm[base + i] = (sin(2.0 * PI * 220.0 * t) * amp * exp(-t * 14.0)).toFloat()
            }
        }
        val ts = ChordAudioAnalyzer.estimateTimeSignature(pcm, sampleRate, bpm)
        assertEquals(TimeSignature(3, 4), ts)
    }

    @Test
    fun translatorHelpersSupportContextToneAndOutputSanitizing() {
        assertEquals("Hold the sustain pedal longer.", cleanTranslatedOutput("```\"**Translation:** Hold the sustain pedal longer.\"```"))

        val history = listOf(
            VoiceTranslationEntry(
                id = 1L,
                sourceText = "Đoạn điệp khúc đánh chậm hơn nhé.",
                translatedText = "Play the chorus slower.",
                sourceLang = LiveVoiceLanguage.VI,
                targetLang = LiveVoiceLanguage.EN,
                timestampMs = 1L
            )
        )
        val prompt = buildTranslationPrompt(
            sourceText = "Và giữ pedal ở hợp âm Am7.",
            sourceLang = LiveVoiceLanguage.VI,
            targetLang = LiveVoiceLanguage.EN,
            recentHistory = history,
            tone = TranslationTone.MUSIC_COACH
        )
        assertTrue(prompt.contains("Recent context"))
        assertTrue(prompt.contains("Play the chorus slower."))
        assertTrue(prompt.contains("music-theory terminology"))

        val audioPrompt = buildAudioTranslationPrompt(
            sourceLang = LiveVoiceLanguage.VI,
            targetLang = LiveVoiceLanguage.EN,
            recentHistory = history,
            tone = TranslationTone.POLITE
        )
        assertTrue(audioPrompt.contains("Recent conversation context"))
        assertTrue(audioPrompt.contains("polite"))

        val (src, dst) = splitAudioTranscriptPayload("TRANSCRIPT: Xin chào\nTRANSLATION: \"**Hello**\"")
        assertEquals("Xin chào", src)
        assertEquals("Hello", dst)
    }
}
