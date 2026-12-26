package com.example

import com.example.music.harmony.HarmonyRhythmAnalyzer
import com.example.music.model.Hand
import com.example.music.model.KeySignature
import com.example.music.model.NoteType
import com.example.music.model.Pitch
import com.example.music.model.ScoreDocument
import com.example.music.model.ScoreMeasure
import com.example.music.model.ScoreNote
import com.example.music.model.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarmonyRhythmAnalyzerTest {

    private fun note(id: String, midi: Int, hand: Hand, beat: Double, dur: Double): ScoreNote =
        ScoreNote(
            id = id,
            pitch = Pitch.fromMidi(midi),
            isRest = false,
            hand = hand,
            startBeatInMeasure = beat,
            durationBeats = dur,
            noteType = NoteType.fromDurationBeats(dur).first
        )

    @Test
    fun estimateKeyDetectsCMajorAndAMinor() {
        val cMajorWeights = listOf(
            0 to 4.0, 2 to 1.5, 4 to 3.0, 5 to 2.0, 7 to 3.5, 9 to 1.5, 11 to 1.0
        )
        val (cRoot, cMinor, cConf) = HarmonyRhythmAnalyzer.estimateKey(cMajorWeights)
        assertEquals(0, cRoot)
        assertFalse(cMinor)
        assertTrue("Expected positive confidence, got $cConf", cConf > 0.5)

        val aMinorWeights = listOf(
            9 to 4.5, 11 to 1.2, 0 to 3.2, 2 to 2.0, 4 to 3.5, 5 to 2.0, 8 to 1.5
        )
        val (aRoot, aMinor, _) = HarmonyRhythmAnalyzer.estimateKey(aMinorWeights)
        assertEquals(9, aRoot)
        assertTrue(aMinor)
    }

    @Test
    fun analyzeScoreDetectsPopProgressionAndInversion() {
        val score = ScoreDocument(
            id = "pop_test",
            title = "I-V-vi-IV Test",
            composer = "Test",
            keySignature = KeySignature(fifths = 0, mode = "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 76,
            measures = listOf(
                // M1: C major (C3, E4, G4)
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        note("m1_l", 48, Hand.LEFT, 0.0, 4.0),
                        note("m1_r1", 64, Hand.RIGHT, 0.0, 2.0),
                        note("m1_r2", 67, Hand.RIGHT, 2.0, 2.0)
                    )
                ),
                // M2: G major over B (G/B) or G7
                ScoreMeasure(
                    number = 2,
                    notes = listOf(
                        note("m2_l", 55, Hand.LEFT, 0.0, 4.0),
                        note("m2_r1", 59, Hand.RIGHT, 0.0, 2.0),
                        note("m2_r2", 62, Hand.RIGHT, 2.0, 1.0),
                        note("m2_r3", 65, Hand.RIGHT, 3.0, 1.0)
                    )
                ),
                // M3: A minor
                ScoreMeasure(
                    number = 3,
                    notes = listOf(
                        note("m3_l", 45, Hand.LEFT, 0.0, 4.0),
                        note("m3_r1", 60, Hand.RIGHT, 0.0, 2.0),
                        note("m3_r2", 64, Hand.RIGHT, 2.0, 2.0)
                    )
                ),
                // M4: F major
                ScoreMeasure(
                    number = 4,
                    notes = listOf(
                        note("m4_l", 53, Hand.LEFT, 0.0, 4.0),
                        note("m4_r1", 60, Hand.RIGHT, 0.0, 2.0),
                        note("m4_r2", 65, Hand.RIGHT, 2.0, 1.0),
                        note("m4_r3", 69, Hand.RIGHT, 3.0, 1.0)
                    )
                )
            )
        )

        val report = HarmonyRhythmAnalyzer.analyzeScore(score)
        assertEquals("C Major", report.estimatedKeyLabel)
        assertEquals(4, report.chordsByMeasure.size)
        assertEquals("C", report.chordsByMeasure[0].symbol)
        assertEquals("I", report.chordsByMeasure[0].romanNumeral)
        assertTrue(report.chordsByMeasure[1].symbol.startsWith("G"))
        assertEquals("Am", report.chordsByMeasure[2].symbol)
        assertEquals("vi", report.chordsByMeasure[2].romanNumeral)
        assertEquals("F", report.chordsByMeasure[3].symbol)
        assertEquals("IV", report.chordsByMeasure[3].romanNumeral)

        // First inversion C/E check
        val invScore = score.copy(
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        note("inv_l", 52, Hand.LEFT, 0.0, 4.0), // E3 in bass
                        note("inv_r1", 60, Hand.RIGHT, 0.0, 4.0), // C4
                        note("inv_r2", 67, Hand.RIGHT, 0.0, 4.0)  // G4
                    )
                )
            )
        )
        val invReport = HarmonyRhythmAnalyzer.analyzeScore(invScore)
        assertEquals("C/E", invReport.chordsByMeasure.first().symbol)
    }

    @Test
    fun styleCatalogCoversCoreMetersAndBuildsPlayableNotes() {
        for (ts in listOf("2/4", "3/4", "4/4", "6/8", "3/8")) {
            val styles = HarmonyRhythmAnalyzer.stylesForTimeSignature(ts)
            assertTrue("Missing styles for $ts", styles.isNotEmpty())
            styles.forEach { st ->
                val majNotes = HarmonyRhythmAnalyzer.buildPreviewNotes(st, rootMidi = 48, isMinor = false, bars = 1)
                val minNotes = HarmonyRhythmAnalyzer.buildPreviewNotes(st, rootMidi = 48, isMinor = true, bars = 1)
                assertTrue("Empty preview for ${st.id}", majNotes.isNotEmpty())
                assertEquals(majNotes.size, minNotes.size)
                assertTrue(majNotes.all { it.midi in 21..108 && it.durationMs >= 110L })
            }
        }
    }

    @Test
    fun detectRhythmStyleMatchesWaltzAndAlberti() {
        val waltz = ScoreDocument(
            id = "waltz",
            title = "Waltz",
            composer = "Test",
            timeSignature = TimeSignature(3, 4),
            tempoBpm = 128,
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        note("w1", 48, Hand.LEFT, 0.0, 1.0),
                        note("w2", 60, Hand.LEFT, 1.0, 1.0),
                        note("w3", 64, Hand.LEFT, 1.0, 1.0),
                        note("w4", 60, Hand.LEFT, 2.0, 1.0)
                    )
                )
            )
        )
        val waltzReport = HarmonyRhythmAnalyzer.analyzeScore(waltz)
        assertNotNull(waltzReport.detectedStyle)
        assertEquals("waltz_3_4", waltzReport.detectedStyle?.id)

        val alberti = ScoreDocument(
            id = "alberti",
            title = "Sonatina",
            composer = "Test",
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 112,
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        note("a1", 48, Hand.LEFT, 0.0, 0.5),
                        note("a2", 55, Hand.LEFT, 0.5, 0.5),
                        note("a3", 52, Hand.LEFT, 1.0, 0.5),
                        note("a4", 55, Hand.LEFT, 1.5, 0.5),
                        note("a5", 48, Hand.LEFT, 2.0, 0.5),
                        note("a6", 55, Hand.LEFT, 2.5, 0.5),
                        note("a7", 52, Hand.LEFT, 3.0, 0.5),
                        note("a8", 55, Hand.LEFT, 3.5, 0.5)
                    )
                )
            )
        )
        val albertiReport = HarmonyRhythmAnalyzer.analyzeScore(alberti)
        assertEquals("alberti_4_4", albertiReport.detectedStyle?.id)
    }

    @Test
    fun detectInstantChordSupportsExtendedAndSlashChords() {
        assertEquals("Cmaj7", HarmonyRhythmAnalyzer.detectInstantChord(listOf(48, 52, 55, 59)))
        assertEquals("Dm7", HarmonyRhythmAnalyzer.detectInstantChord(listOf(50, 53, 57, 60)))
        assertEquals("G7/B", HarmonyRhythmAnalyzer.detectInstantChord(listOf(47, 55, 59, 62, 65)))
        assertEquals("F#m7b5", HarmonyRhythmAnalyzer.detectInstantChord(listOf(54, 57, 60, 64)))
        assertEquals("Cadd9", HarmonyRhythmAnalyzer.detectInstantChord(listOf(48, 52, 55, 62)))
    }

    @Test
    fun analyzeScoreRecognizesHalfDimAdd9AndSecondaryDominant() {
        val score = ScoreDocument(
            id = "ext_harmony",
            title = "Extended Harmony",
            composer = "Test",
            keySignature = KeySignature(fifths = 0, mode = "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 80,
            measures = listOf(
                // M1: Cadd9 (C3, D4, E4, G4)
                ScoreMeasure(1, listOf(
                    note("e1", 48, Hand.LEFT, 0.0, 4.0),
                    note("e2", 62, Hand.RIGHT, 0.0, 4.0),
                    note("e3", 64, Hand.RIGHT, 0.0, 4.0),
                    note("e4", 67, Hand.RIGHT, 0.0, 4.0)
                )),
                // M2: D7 (secondary dominant V7/V in C major)
                ScoreMeasure(2, listOf(
                    note("d1", 50, Hand.LEFT, 0.0, 4.0),
                    note("d2", 54, Hand.RIGHT, 0.0, 4.0),
                    note("d3", 57, Hand.RIGHT, 0.0, 4.0),
                    note("d4", 60, Hand.RIGHT, 0.0, 4.0)
                )),
                // M3: Bm7b5 (viiø7 in C major)
                ScoreMeasure(3, listOf(
                    note("b1", 47, Hand.LEFT, 0.0, 4.0),
                    note("b2", 50, Hand.RIGHT, 0.0, 4.0),
                    note("b3", 53, Hand.RIGHT, 0.0, 4.0),
                    note("b4", 57, Hand.RIGHT, 0.0, 4.0)
                )),
                // M4: C major
                ScoreMeasure(4, listOf(
                    note("c1", 48, Hand.LEFT, 0.0, 4.0),
                    note("c2", 64, Hand.RIGHT, 0.0, 4.0),
                    note("c3", 67, Hand.RIGHT, 0.0, 4.0)
                ))
            )
        )
        val report = HarmonyRhythmAnalyzer.analyzeScore(score)
        assertEquals("Cadd9", report.chordsByMeasure[0].symbol)
        assertEquals("D7", report.chordsByMeasure[1].symbol)
        assertEquals("Bm7b5", report.chordsByMeasure[2].symbol)
        assertEquals("viiø7", report.chordsByMeasure[2].romanNumeral)
        assertEquals("C", report.chordsByMeasure[3].symbol)
    }

    @Test
    fun march24PreviewSpansFullFourBeatsWithoutClipping() {
        val march = HarmonyRhythmAnalyzer.STYLE_CATALOG.first { it.id == "march_2_4" }
        val notes = HarmonyRhythmAnalyzer.buildPreviewNotes(march, rootMidi = 48, isMinor = false, bpm = 120, bars = 1)
        val uniqueStarts = notes.map { it.startMs }.distinct().sorted()
        assertEquals(listOf(0L, 500L, 1000L, 1500L), uniqueStarts)
    }
}
