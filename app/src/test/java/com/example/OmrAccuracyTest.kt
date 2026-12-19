package com.example

import com.example.music.midi.MidiCodec
import com.example.music.model.*
import com.example.music.omr.OmrSelfVerifier
import com.example.music.omr.RawOmrMeasure
import com.example.music.omr.RawOmrNote
import com.example.music.omr.SheetOmrAnalyzer
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Comprehensive OMR, Notation, Accidental, Rhythm, Rest, Meter, Multi-Voice,
 * MusicXML, Self-Verification, and Cross-Module Consistency Test Suite.
 */
class OmrAccuracyTest {

    @Test
    fun `bass clef single staff reads F-clef pitches and octaves accurately instead of treble`() {
        val w = 960
        val h = 380
        val luma = ByteArray(w * h) { 0xFF.toByte() }
        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Byte = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) luma[y * w + x] = v
            }
        }
        fun drawFilledNote(cx: Int, cy: Int, stemUp: Boolean = true) {
            for (dy in -6..6) for (dx in -9..9) {
                if ((dx * dx) / 81f + (dy * dy) / 36f <= 1f) luma[(cy + dy) * w + (cx + dx)] = 0
            }
            val sx = if (stemUp) cx + 8 else cx - 9
            fillRect(sx, if (stemUp) cy - 48 else cy, sx + 1, if (stemUp) cy else cy + 48)
        }

        val staffLeft = 80
        val staffRight = 880
        val d = 14
        val ys = (0..4).map { 120 + it * d } // Bass clef: A3, F3, D3, B2, G2
        ys.forEach { ly -> fillRect(staffLeft, ly, staffRight, ly + 1) }
        fillRect(staffLeft, ys.first(), staffLeft + 2, ys.last())
        fillRect(staffRight - 2, ys.first(), staffRight, ys.last())

        // Draw Bass clef curl (stops before bottom line 4) + two dots flanking F3 (line 1)
        fillRect(104, ys[0] + 2, 132, ys[2] + 6)
        fillRect(138, ys[0] + 4, 143, ys[0] + 9)
        fillRect(138, ys[1] + 4, 143, ys[1] + 9)

        // Notes: G2 (line 4), C3 (space 2-3), F3 (line 1), C4 (ledger line above)
        drawFilledNote(280, ys[4], stemUp = true)           // G2
        drawFilledNote(420, ys[2] + 7, stemUp = true)       // C3
        drawFilledNote(560, ys[1], stemUp = false)          // F3
        fillRect(682, ys[0] - d, 718, ys[0] - d + 1)        // C4 ledger line
        drawFilledNote(700, ys[0] - d, stemUp = false)      // C4

        val raw = SheetOmrAnalyzer.analyzeLumaPage(luma, w, h)
        assertEquals(1, raw.size)
        assertEquals("Single staff with F-clef must detect Clef.BASS", Clef.BASS, raw[0].trebleClef)
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Bass_Clef_Test", "Test")
        val notes = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }
        val labels = notes.map { it.pitch?.label }
        assertEquals("Expected exact Bass clef pitches [G2, C3, F3, C4], got $labels", listOf("G2", "C3", "F3", "C4"), labels)
        assertTrue(notes.all { it.hand == Hand.LEFT && it.clef == Clef.BASS })
    }

    @Test
    fun `omr detects whole rest, half rest, quarter rest, and 32nd beamed notes without inventing notes`() {
        val w = 1200
        val h = 420
        val luma = ByteArray(w * h) { 0xFF.toByte() }
        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Byte = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) luma[y * w + x] = v
            }
        }
        fun drawFilledNote(cx: Int, cy: Int, stemUp: Boolean = true) {
            for (dy in -6..6) for (dx in -9..9) {
                if ((dx * dx) / 81f + (dy * dy) / 36f <= 1f) luma[(cy + dy) * w + (cx + dx)] = 0
            }
            val sx = if (stemUp) cx + 8 else cx - 9
            fillRect(sx, if (stemUp) cy - 50 else cy, sx + 1, if (stemUp) cy else cy + 50)
        }

        val staffLeft = 80
        val staffRight = 1120
        val d = 14
        val ys = (0..4).map { 120 + it * d } // F5..E4
        ys.forEach { ly -> fillRect(staffLeft, ly, staffRight, ly + 1) }
        fillRect(staffLeft, ys.first(), staffLeft + 2, ys.last())
        fillRect(104, ys[0] - 12, 134, ys[4] + 12) // treble clef block
        fillRect(520, ys.first(), 522, ys.last())  // bar 1 | bar 2
        fillRect(820, ys.first(), 822, ys.last())  // bar 2 | bar 3
        fillRect(staffRight - 2, ys.first(), staffRight, ys.last())

        // Measure 1: two 32nd notes (3 beams!) + half rest sitting on line 2 + quarter rest zigzag
        val xA = 240; val xB = 290
        drawFilledNote(xA, ys[2] + 7, stemUp = true)
        drawFilledNote(xB, ys[1] + 7, stemUp = true)
        val stemA = xA + 8; val stemB = xB + 8
        // Three horizontal beams near stem tips
        fillRect(stemA, ys[2] - 43, stemB + 1, ys[2] - 40)
        fillRect(stemA, ys[2] - 35, stemB + 1, ys[2] - 32)
        fillRect(stemA, ys[2] - 27, stemB + 1, ys[2] - 24)
        // Half rest sitting ON line 2 (ys[2])
        fillRect(390, ys[2] - 7, 408, ys[2])

        // Measure 2: whole rest hanging BELOW line 1 (ys[1])
        fillRect(650, ys[1], 668, ys[1] + 7)

        // Measure 3: quarter rest zigzag centered in staff (ys[0]+4..ys[4]-4)
        fillRect(920, ys[0] + 6, 926, ys[1] + 2)
        fillRect(925, ys[1] + 1, 933, ys[2] - 1)
        fillRect(921, ys[2] - 2, 928, ys[3] + 1)
        fillRect(926, ys[3] + 1, 933, ys[4] - 6)

        val raw = SheetOmrAnalyzer.analyzeLumaPage(luma, w, h)
        assertEquals(3, raw.size)

        val m1Beamed = raw[0].notes.filter { !it.isRest }
        assertTrue("Expected 3-beam 32nd notes, got ${m1Beamed.map { it.beamCount }}", m1Beamed.any { it.beamCount == 3 })
        assertTrue("Expected HALF rest detected in m1, got ${raw[0].notes.filter { it.isRest }}", raw[0].notes.any { it.isRest && it.restType == NoteType.HALF })
        assertTrue("Expected WHOLE rest detected in m2, got ${raw[1].notes.filter { it.isRest }}", raw[1].notes.any { it.isRest && it.restType == NoteType.WHOLE })
        assertTrue("Expected NO invented notes in m2 whole-rest bar, got ${raw[1].notes.filter { !it.isRest }}", raw[1].notes.none { !it.isRest })
        assertTrue("Expected QUARTER rest detected in m3, got ${raw[2].notes.filter { it.isRest }}", raw[2].notes.any { it.isRest && it.restType == NoteType.QUARTER })
    }

    @Test
    fun `double sharp, double flat, natural cancellation, and barline reset follow music theory`() {
        val m1 = RawOmrMeasure(
            notes = listOf(
                RawOmrNote(120f, 100f, 33, Hand.RIGHT, false, true, detectedAlter = 2),  // A𝄪4
                RawOmrNote(200f, 100f, 33, Hand.RIGHT, false, true, detectedAlter = null), // carries 𝄪
                RawOmrNote(280f, 100f, 33, Hand.RIGHT, false, true, detectedAlter = 0),  // A♮4 cancels 𝄪
                RawOmrNote(360f, 100f, 33, Hand.RIGHT, false, true, detectedAlter = -2)  // A𝄫4
            ),
            xStart = 80, xEnd = 460, staffSpace = 14f, keyFifthsHint = -4, timeSigHint = TimeSignature(4, 4) // Ab major (Bb, Eb, Ab, Db)
        )
        val m2 = RawOmrMeasure(
            notes = listOf(
                RawOmrNote(120f, 100f, 33, Hand.RIGHT, false, true, detectedAlter = null) // Next bar: resets to key sig Ab!
            ),
            xStart = 80, xEnd = 460, staffSpace = 14f
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(listOf(m1, m2), "Double_Accidentals", "Test")
        val bar1 = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }.sortedBy { it.startBeatInMeasure }
        val bar2 = doc.measures[1].notes.filter { it.hand == Hand.RIGHT && !it.isRest }

        assertEquals(4, bar1.size)
        assertEquals(2, bar1[0].pitch?.alter); assertEquals(Accidental.DOUBLE_SHARP, bar1[0].accidental)
        assertEquals(2, bar1[1].pitch?.alter); assertEquals(Accidental.NONE, bar1[1].accidental)
        assertEquals(0, bar1[2].pitch?.alter); assertEquals(Accidental.NATURAL, bar1[2].accidental)
        assertEquals(-2, bar1[3].pitch?.alter); assertEquals(Accidental.DOUBLE_FLAT, bar1[3].accidental)
        assertEquals("Barline must reset accidental to Ab major key signature (-1)", -1, bar2[0].pitch?.alter)
    }

    @Test
    fun `multi-voice separation keeps overlapping stem-up melody and stem-down accompaniment distinct`() {
        val m1 = RawOmrMeasure(
            notes = listOf(
                RawOmrNote(150f, 90f, 35, Hand.RIGHT, true, true, stemX = 158, stemIsUp = true),   // Half D5 up
                RawOmrNote(152f, 118f, 31, Hand.RIGHT, false, true, stemX = 143, stemIsUp = false), // Quarter G4 down at same X!
                RawOmrNote(240f, 111f, 32, Hand.RIGHT, false, true, stemX = 231, stemIsUp = false), // Quarter A4 down
                RawOmrNote(330f, 97f, 34, Hand.RIGHT, true, true, stemX = 338, stemIsUp = true)     // Half C5 up
            ),
            xStart = 80, xEnd = 460, staffSpace = 14f, timeSigHint = TimeSignature(4, 4)
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(listOf(m1), "MultiVoice_OMR", "Test")
        val rh = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }
        val voices = rh.map { it.voice }.toSet()
        assertEquals("Opposite-stem overlapping notes must separate into 2 independent voices, got $rh", 2, voices.size)
        val upNotes = rh.filter { it.voice == 1 }
        val downNotes = rh.filter { it.voice != 1 }
        assertEquals(2, upNotes.size)
        assertEquals(2, downNotes.size)
    }

    @Test
    fun `pickup anacrusis measure preserves incomplete duration without stretching to full 4-4`() {
        val pickup = RawOmrMeasure(
            notes = listOf(
                RawOmrNote(160f, 100f, 32, Hand.RIGHT, false, true, beamCount = 0) // single quarter upbeat (1.0 beat)
            ),
            xStart = 80, xEnd = 260, staffSpace = 14f, timeSigHint = TimeSignature(4, 4)
        )
        val fullBar = RawOmrMeasure(
            notes = listOf(
                RawOmrNote(120f, 100f, 30, Hand.RIGHT, false, true),
                RawOmrNote(200f, 100f, 31, Hand.RIGHT, false, true),
                RawOmrNote(280f, 100f, 32, Hand.RIGHT, false, true),
                RawOmrNote(360f, 100f, 33, Hand.RIGHT, false, true)
            ),
            xStart = 80, xEnd = 460, staffSpace = 14f
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(listOf(pickup, fullBar), "Pickup_Test", "Test")
        assertTrue("First 1-beat measure must be marked isPickup=true", doc.measures[0].isPickup)
        assertEquals(1.0, doc.measures[0].actualDurationBeats ?: -1.0, 0.05)
        assertEquals("Timeline for measure 2 must begin right after 1-beat pickup", 1.0, doc.measureTimelines[1].startBeatGlobal, 0.05)
        assertEquals("Full measure 2 must remain 4 beats", 4.0, doc.measureTimelines[1].durationBeats, 0.05)

        // Verify MusicXML roundtrip preserves implicit pickup measure!
        val rt = MusicXmlParser.parseXmlString(MusicXmlSerializer.serialize(doc), "Pickup_RT")
        assertTrue(rt.measures[0].isPickup)
        assertEquals(1.0, rt.measureTimelines[0].durationBeats, 0.05)
        assertEquals(1.0, rt.measureTimelines[1].startBeatGlobal, 0.05)
    }

    @Test
    fun `compound and cut time signatures parse and compute exact bar durations`() {
        val meters = listOf(
            TimeSignature(2, 4) to 2.0,
            TimeSignature(3, 4) to 3.0,
            TimeSignature(4, 4) to 4.0,
            TimeSignature(2, 2) to 4.0,
            TimeSignature(6, 8) to 3.0,
            TimeSignature(9, 8) to 4.5,
            TimeSignature(12, 8) to 6.0,
            TimeSignature(5, 4) to 5.0
        )
        for ((ts, expectedBeats) in meters) {
            assertEquals("Bar length mismatch for ${ts.displayName}", expectedBeats, ts.measureQuarterBeats, 1e-6)
            val doc = ScoreDocument(
                id = "ts_${ts.beats}_${ts.beatType}",
                title = "Meter ${ts.displayName}",
                composer = "Test",
                timeSignature = ts,
                measures = listOf(
                    ScoreMeasure(
                        1,
                        listOf(
                            ScoreNote("r1", null, true, Hand.RIGHT, 1, 1, 0.0, expectedBeats, NoteType.WHOLE)
                        )
                    )
                )
            )
            val rt = MusicXmlParser.parseXmlString(MusicXmlSerializer.serialize(doc), "rt")
            assertEquals(ts, rt.timeSignature)
            assertEquals(expectedBeats, rt.measureTimelines[0].durationBeats, 0.02)
        }
    }

    @Test
    fun `cross-module consistency across ScoreDocument, MusicXML, playbackEvents, and MIDI`() {
        val original = ScoreDocument(
            id = "sync_test",
            title = "Consistency Suite",
            composer = "QA",
            keySignature = KeySignature(-2, "major"), // Bb major (Bb, Eb)
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 108,
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        ScoreNote("n1", Pitch('B', -1, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.75, NoteType.QUARTER, dotted = true, dotCount = 2),
                        ScoreNote("n2", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 1.75, 0.125, NoteType.THIRTY_SECOND, accidental = Accidental.NATURAL),
                        ScoreNote("n3", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 1.875, 0.125, NoteType.THIRTY_SECOND),
                        ScoreNote("r1", null, true, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER),
                        ScoreNote("n4", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 3.0, 1.0, NoteType.QUARTER), // stays B♮4!
                        ScoreNote("lh1", Pitch('B', -1, 2), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
                    )
                )
            )
        )

        val xml = MusicXmlSerializer.serialize(original)
        val xmlRt = MusicXmlParser.parseXmlString(xml, "sync_test")
        val origEv = original.playbackEvents.map { it.midiNumber to (it.startBeatGlobal * 100).toInt() }
        val xmlEv = xmlRt.playbackEvents.map { it.midiNumber to (it.startBeatGlobal * 100).toInt() }
        assertEquals("MusicXML roundtrip playbackEvents must match original exactly", origEv, xmlEv)

        val midiBytes = MidiCodec.encodeToMidi(original)
        val midiRt = MidiCodec.parseBytes(midiBytes, "sync_test.mid")
        val midiEv = midiRt.playbackEvents.map { it.midiNumber to (it.startBeatGlobal * 100).toInt() }
        assertEquals("MIDI roundtrip playbackEvents must match original pitches & onsets", origEv, midiEv)

        // Check self-verifier passes cleanly with high real confidence
        val ver = OmrSelfVerifier.verify(original, validateXmlRoundtrip = true)
        assertTrue("Expected valid XML roundtrip", ver.xmlRoundtripValid)
        assertEquals(0, ver.duplicateCount)
        assertEquals(0, ver.accidentalMismatchCount)
        assertEquals(1, ver.measureTimingValidCount)
        assertTrue("Expected high confidence (> 90), got ${ver.confidencePercent}", ver.confidencePercent >= 90)
    }

    @Test
    fun `omr self verifier flags timing mismatches, duplicates, accidental mismatches, and lowers confidence`() {
        val flawed = ScoreDocument(
            id = "flawed",
            title = "Flawed Score",
            composer = "Test",
            keySignature = KeySignature(1, "major"), // F# major key
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(
                    1,
                    listOf(
                        ScoreNote("d1", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER, confidence = 0.55f, isUncertain = true),
                        ScoreNote("d2", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER), // duplicate!
                        ScoreNote("bad_acc", Pitch('F', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER, accidental = Accidental.NONE) // missing ♮!
                        // short bar (only 2 / 4 beats!)
                    )
                )
            )
        )
        val report = OmrSelfVerifier.verify(flawed, validateXmlRoundtrip = true)
        assertEquals(1, report.duplicateCount)
        assertEquals(1, report.accidentalMismatchCount)
        assertEquals(0, report.measureTimingValidCount)
        assertTrue(report.uncertainNoteCount >= 1)
        assertTrue("Confidence must drop sharply on flawed score, got ${report.confidencePercent}", report.confidencePercent < 75)
        assertTrue(report.issues.any { it.issueType == "Duplicate Note" })
        assertTrue(report.issues.any { it.issueType == "Missing Accidental Sign" })
        assertTrue(report.issues.any { it.issueType == "Measure Timing Mismatch" })
    }

    @Test
    fun `all bundled real classical MusicXML scores roundtrip and pass structural consistency`() {
        val dir = File("src/main/assets/scores")
        val resolvedDir = if (dir.exists()) dir else File("app/src/main/assets/scores")
        assertTrue("Scores asset directory not found", resolvedDir.exists())
        val files = resolvedDir.listFiles { f -> f.extension.equals("musicxml", ignoreCase = true) }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected bundled MusicXML assets", files.isNotEmpty())

        for (file in files) {
            val parsed = MusicXmlParser.parseBytes(file.readBytes(), file.name)
            val xml = MusicXmlSerializer.serialize(parsed)
            val rt = MusicXmlParser.parseXmlString(xml, file.name)
            val origNoteCount = parsed.measures.sumOf { m -> m.notes.count { !it.isRest && it.pitch != null } }
            val rtNoteCount = rt.measures.sumOf { m -> m.notes.count { !it.isRest && it.pitch != null } }
            val origMidis = parsed.playbackEvents.map { it.midiNumber }
            val rtMidis = rt.playbackEvents.map { it.midiNumber }
            assertEquals("Measure count mismatch on ${file.name}", parsed.measures.size, rt.measures.size)
            assertEquals("Note count mismatch on ${file.name}", origNoteCount, rtNoteCount)
            assertEquals("Playback pitch sequence mismatch on ${file.name}", origMidis, rtMidis)
        }
    }
}
