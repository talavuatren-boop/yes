package com.example

import com.example.music.harmony.AccompanimentStyleEngine
import com.example.music.harmony.ArrangementTier
import com.example.music.harmony.ChordQuality
import com.example.music.harmony.ChordSpan
import com.example.music.model.Hand
import com.example.music.model.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccompanimentStyleEngineTest {

    private val popSpans = listOf(
        ChordSpan(0, 0L, 2400L, rootPc = 0, bassPc = 0, quality = ChordQuality.MAJOR, symbol = "C", romanNumeral = "I"),
        ChordSpan(1, 2400L, 4800L, rootPc = 7, bassPc = 7, quality = ChordQuality.MAJOR, symbol = "G", romanNumeral = "V"),
        ChordSpan(2, 4800L, 7200L, rootPc = 9, bassPc = 9, quality = ChordQuality.MINOR, symbol = "Am", romanNumeral = "vi"),
        ChordSpan(3, 7200L, 9600L, rootPc = 5, bassPc = 5, quality = ChordQuality.MAJOR, symbol = "F", romanNumeral = "IV")
    )

    @Test
    fun basicVsBalladVsRockDensityAndVoicings() {
        val ts = TimeSignature(4, 4)
        val basic = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.BASIC, 0, false)
        val ballad = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.ADVANCED_BALLAD, 0, false)
        val rock = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.ADVANCED_ROCK, 0, false)

        val basicNoteCount = basic.sumOf { it.notes.size }
        val balladNoteCount = ballad.sumOf { it.notes.size }
        val rockNoteCount = rock.sumOf { it.notes.size }

        // Basic should be sparse block chords (1 LH + 3 RH = 4 per bar)
        assertEquals(16, basicNoteCount)
        // Ballad should be richer than Basic with 8th-note broken LH & color tones
        assertTrue("Ballad ($balladNoteCount) should be richer than Basic ($basicNoteCount)", balladNoteCount > basicNoteCount * 2)
        // Rock should be very dense & driving with minimal empty gaps
        assertTrue("Rock ($rockNoteCount) should be denser than Ballad ($balladNoteCount)", rockNoteCount > balladNoteCount)

        // Rock LH must cover every 8th-note slot (0.0, 0.5, ..., 3.5) with zero empty beats
        val rockLhSlots = rock.first().notes.filter { it.hand == Hand.LEFT }.map { it.startBeatInMeasure }.toSet()
        assertEquals(setOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5), rockLhSlots)
    }

    @Test
    fun transposeAndScoreExportWorkCleanly() {
        val ts = TimeSignature(4, 4)
        val basePlan = com.example.music.harmony.SongArrangementPlan(
            title = "Test Song",
            sourceLabel = "MP4 Video",
            isVideo = true,
            estimatedKeyLabel = "C Major",
            keyRootPc = 0,
            isMinor = false,
            timeSignature = ts,
            tempoBpm = 100,
            detectedVibe = ArrangementTier.ADVANCED_BALLAD,
            totalDurationMs = 9600L,
            tier = ArrangementTier.BASIC,
            measures = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.BASIC, 0, false),
            secondBySecondChords = AccompanimentStyleEngine.expandToSeconds(popSpans, 9600L)
        )

        val transposed = AccompanimentStyleEngine.transposePlan(
            source = basePlan,
            newTransposeSemitones = 2,
            newTier = ArrangementTier.ADVANCED_BALLAD
        )
        assertEquals("D Major", transposed.estimatedKeyLabel)
        assertEquals("D", transposed.measures[0].chord.symbol)
        assertEquals("A", transposed.measures[1].chord.symbol)
        assertEquals("Bm", transposed.measures[2].chord.symbol)
        assertEquals("G", transposed.measures[3].chord.symbol)

        val exported = AccompanimentStyleEngine.buildScoreDocument(transposed)
        assertEquals(4, exported.measures.size)
        assertTrue(exported.measures.all { it.notes.isNotEmpty() })
        assertTrue(exported.isAiArrangement)
    }

    @Test
    fun advancedGrooveSupportsMultipleMeters() {
        listOf(TimeSignature(2, 4), TimeSignature(3, 4), TimeSignature(4, 4), TimeSignature(6, 8)).forEach { ts ->
            val arranged = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.ADVANCED_GROOVE, 0, false)
            assertEquals(4, arranged.size)
            assertTrue("Empty groove notes for ${ts.displayName}", arranged.all { it.notes.size >= 6 })
        }
    }

    @Test
    fun dimAugFifthsAndExtendedQualitiesAreHarmonicallyAccurate() {
        val ts = TimeSignature(4, 4)
        val spans = listOf(
            ChordSpan(0, 0L, 2000L, rootPc = 11, bassPc = 11, quality = ChordQuality.MIN7B5, symbol = "Bm7b5", romanNumeral = "viiø7"),
            ChordSpan(1, 2000L, 4000L, rootPc = 0, bassPc = 0, quality = ChordQuality.AUGMENTED, symbol = "Caug", romanNumeral = "I+"),
            ChordSpan(2, 4000L, 6000L, rootPc = 5, bassPc = 5, quality = ChordQuality.ADD9, symbol = "Fadd9", romanNumeral = "IVadd9"),
            ChordSpan(3, 6000L, 8000L, rootPc = 7, bassPc = 7, quality = ChordQuality.DIMINISHED, symbol = "Gdim", romanNumeral = "v°")
        )
        val rock = AccompanimentStyleEngine.arrangeMeasures(spans, ts, ArrangementTier.ADVANCED_ROCK, 0, false)

        // Bm7b5 LH fifth at beat 0.5 must be F (pc 5 = root + 6), not F# (pc 6)
        val bmLhFifth = rock[0].notes.first { it.hand == Hand.LEFT && it.startBeatInMeasure == 0.5 }
        assertEquals(5, bmLhFifth.midi % 12)

        // Caug LH fifth at beat 0.5 must be G# (pc 8 = root + 8), not G (pc 7)
        val cAugLhFifth = rock[1].notes.first { it.hand == Hand.LEFT && it.startBeatInMeasure == 0.5 }
        assertEquals(8, cAugLhFifth.midi % 12)

        // Gdim LH fifth at beat 0.5 must be Db/C# (pc 1 = root + 6)
        val gDimLhFifth = rock[3].notes.first { it.hand == Hand.LEFT && it.startBeatInMeasure == 0.5 }
        assertEquals(1, gDimLhFifth.midi % 12)

        // Fadd9 should produce 4 distinct RH pitch classes
        assertEquals(4, rock[2].rhChordMidis.map { it % 12 }.distinct().size)
    }

    @Test
    fun balladShimmerIsDiatonicAndVoiceLeadingRetainsCommonTones() {
        val ts = TimeSignature(4, 4)
        val cMajorScale = setOf(0, 2, 4, 5, 7, 9, 11)
        val ballad = AccompanimentStyleEngine.arrangeMeasures(popSpans, ts, ArrangementTier.ADVANCED_BALLAD, keyRootPc = 0, isMinor = false)
        // Beat 3.0 shimmer note in every bar must stay inside C Major (no accidental C#/D#/F#/G#/A#)
        ballad.forEach { bar ->
            val shimmer = bar.notes.first { it.hand == Hand.RIGHT && it.startBeatInMeasure == 3.0 }
            assertTrue("Expected diatonic shimmer in bar ${bar.measureNumber}, got midi=${shimmer.midi}", (shimmer.midi % 12) in cMajorScale)
        }

        // Basic C -> Am shares 2 exact pitches (C and E) under common-tone voice leading
        val cToAm = listOf(
            ChordSpan(0, 0L, 2000L, rootPc = 0, bassPc = 0, quality = ChordQuality.MAJOR, symbol = "C", romanNumeral = "I"),
            ChordSpan(1, 2000L, 4000L, rootPc = 9, bassPc = 9, quality = ChordQuality.MINOR, symbol = "Am", romanNumeral = "vi")
        )
        val basic = AccompanimentStyleEngine.arrangeMeasures(cToAm, ts, ArrangementTier.BASIC, 0, false)
        val sharedExact = basic[0].rhChordMidis.count { it in basic[1].rhChordMidis }
        assertTrue("Expected at least 2 exact shared RH tones between C and Am, got $sharedExact", sharedExact >= 2)
    }
}
