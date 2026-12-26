package com.example

import com.example.music.audio.LiveDetectedNote
import com.example.music.audio.LiveScoreEngraver
import com.example.music.audio.QuantizeGrid
import com.example.music.model.Hand
import com.example.music.model.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveScoreEngraverTest {

    @Test
    fun buildScoreDocumentDetectsKeyGroupsChordsAndFiltersNoise() {
        val raw = listOf(
            // Simultaneous C major chord (LH C3 + RH E4, G4)
            LiveDetectedNote(id = "1", midi = 48, startMs = 500L, durationMs = 1000L, confidence = 0.90f, isBass = true),
            LiveDetectedNote(id = "2", midi = 64, startMs = 515L, durationMs = 1000L, confidence = 0.88f, isBass = false),
            LiveDetectedNote(id = "3", midi = 67, startMs = 520L, durationMs = 1000L, confidence = 0.86f, isBass = false),
            // Stray low-confidence noise blip (should be filtered out)
            LiveDetectedNote(id = "noise", midi = 73, startMs = 900L, durationMs = 150L, confidence = 0.25f, isBass = false),
            // Next chord G (G3 + B4, D5)
            LiveDetectedNote(id = "4", midi = 55, startMs = 1750L, durationMs = 900L, confidence = 0.92f, isBass = true),
            LiveDetectedNote(id = "5", midi = 71, startMs = 1760L, durationMs = 900L, confidence = 0.85f, isBass = false),
            LiveDetectedNote(id = "6", midi = 74, startMs = 1765L, durationMs = 900L, confidence = 0.84f, isBass = false)
        )

        val doc = LiveScoreEngraver.buildScoreDocument(
            rawNotes = raw,
            title = "Live Test",
            tempoBpm = 100,
            timeSignature = TimeSignature(4, 4),
            quantizeGrid = QuantizeGrid.EIGHTH
        )

        val allNotes = doc.measures.flatMap { it.notes }
        assertEquals("Noise blip should be filtered out", 6, allNotes.size)
        assertEquals(2, allNotes.count { it.hand == Hand.LEFT })
        assertEquals(4, allNotes.count { it.hand == Hand.RIGHT })
        // Check chord grouping on simultaneous RH notes
        assertTrue("Expected chordWithPrevious on simultaneous RH notes", allNotes.any { it.hand == Hand.RIGHT && it.chordWithPrevious })
        assertEquals("Live Test", doc.title)
        assertEquals(TimeSignature(4, 4), doc.timeSignature)
    }

    @Test
    fun buildScoreDocumentHonorsCustomMeterAndQuantizeGrid() {
        val raw = listOf(
            LiveDetectedNote(id = "1", midi = 62, startMs = 0L, durationMs = 500L, confidence = 0.9f, isBass = false),
            LiveDetectedNote(id = "2", midi = 66, startMs = 500L, durationMs = 500L, confidence = 0.9f, isBass = false),
            LiveDetectedNote(id = "3", midi = 69, startMs = 1000L, durationMs = 500L, confidence = 0.9f, isBass = false),
            LiveDetectedNote(id = "4", midi = 62, startMs = 1500L, durationMs = 500L, confidence = 0.9f, isBass = false)
        )
        val doc = LiveScoreEngraver.buildScoreDocument(
            rawNotes = raw,
            tempoBpm = 120,
            timeSignature = TimeSignature(3, 4),
            quantizeGrid = QuantizeGrid.QUARTER
        )
        assertEquals(TimeSignature(3, 4), doc.timeSignature)
        assertTrue("3/4 bar should wrap 4th beat into measure 2", doc.measures.size >= 2)
    }

    @Test
    fun harmonicPeelingPreservesRealOctavesAndFifths() {
        val sampleRate = 22050
        val fftSize = 4096
        val mag = FloatArray(fftSize / 2)

        fun addTone(freq: Double, amp: Float) {
            val bin = (freq * fftSize / sampleRate).toInt()
            if (bin in 1 until mag.size - 1) {
                mag[bin - 1] += amp * 0.45f
                mag[bin] += amp
                mag[bin + 1] += amp * 0.45f
            }
        }

        // Real C4 (261.63 Hz) + real C5 (523.25 Hz) played together (plus C4's own overtone)
        addTone(261.63, 1.0f)
        addTone(523.25, 1.35f) // fundamental C5 + C4 2nd harmonic
        addTone(784.88, 0.25f) // gentle 3rd harmonic of C4 only
        val octaveNotes = com.example.music.audio.LivePitchDetector.detectSalientNotes(mag, sampleRate, fftSize)
        val octaveMidis = octaveNotes.map { it.first }
        assertTrue("Expected C4 (60) in $octaveMidis", 60 in octaveMidis)
        assertTrue("Expected real C5 (72) preserved in $octaveMidis", 72 in octaveMidis)

        // Real C4 + G4 fifth
        val magFifth = FloatArray(fftSize / 2)
        fun addFifthTone(freq: Double, amp: Float) {
            val bin = (freq * fftSize / sampleRate).toInt()
            if (bin in 1 until magFifth.size - 1) {
                magFifth[bin - 1] += amp * 0.45f
                magFifth[bin] += amp
                magFifth[bin + 1] += amp * 0.45f
            }
        }
        addFifthTone(261.63, 1.0f)
        addFifthTone(392.00, 0.95f)
        val fifthNotes = com.example.music.audio.LivePitchDetector.detectSalientNotes(magFifth, sampleRate, fftSize)
        val fifthMidis = fifthNotes.map { it.first }
        assertTrue("Expected C4 (60) in $fifthMidis", 60 in fifthMidis)
        assertTrue("Expected G4 (67) preserved in $fifthMidis", 67 in fifthMidis)
    }

    @Test
    fun liveChordLabelRecognizesExtendedChords() {
        assertEquals("Cmaj7", com.example.music.audio.LivePitchDetector.estimateChordLabel(listOf(48, 52, 55, 59)))
        assertEquals("Dm7", com.example.music.audio.LivePitchDetector.estimateChordLabel(listOf(50, 53, 57, 60)))
        assertEquals("Asus4", com.example.music.audio.LivePitchDetector.estimateChordLabel(listOf(45, 50, 52)))
    }
}
