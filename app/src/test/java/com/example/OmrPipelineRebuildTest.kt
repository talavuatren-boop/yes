package com.example

import com.example.music.model.*
import com.example.music.omr.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import com.example.ui.notation.NotationLayoutEngine
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * End-to-end verification tests covering every root-cause defect repaired in the
 * Piano Studio AI Trans pipeline rebuild.
 */
class OmrPipelineRebuildTest {

    private class RasterSheet(val w: Int, val h: Int, bg: Int = 255) {
        val pixels = IntArray(w * h) { bg }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) {
                    pixels[y * w + x] = v
                }
            }
        }

        fun drawStaff(x0: Int, x1: Int, topY: Int, d: Int): List<Int> {
            val ys = (0..4).map { topY + it * d }
            ys.forEach { ly -> fillRect(x0, ly, x1, ly + 1, 0) }
            return ys
        }

        fun drawTrebleClef(xLeft: Int, ys: List<Int>) {
            fillRect(xLeft, ys[0] - 12, xLeft + 24, ys[4] + 12, 0)
        }

        fun drawFilledNote(cx: Int, cy: Int, d: Int, stemUp: Boolean = true) {
            val rx = (d * 0.62f).roundToInt().coerceAtLeast(5)
            val ry = (d * 0.43f).roundToInt().coerceAtLeast(4)
            for (dy in -ry..ry) for (dx in -rx..rx) {
                val nx = dx.toFloat() / rx
                val ny = dy.toFloat() / ry
                if (nx * nx + ny * ny <= 1f) {
                    val px = cx + dx
                    val py = cy + dy
                    if (px in 0 until w && py in 0 until h) pixels[py * w + px] = 0
                }
            }
            val sx = if (stemUp) cx + rx - 1 else cx - rx
            val stemLen = (d * 3.4f).roundToInt()
            if (stemUp) fillRect(sx, cy - stemLen, sx + 1, cy, 0)
            else fillRect(sx, cy, sx + 1, cy + stemLen, 0)
        }

        fun toBytes(): ByteArray = ByteArray(w * h) { pixels[it].coerceIn(0, 255).toByte() }
    }

    @Test
    fun `two stacked single-staff systems without brace or connecting barline stay separate`() {
        val c = RasterSheet(1040, 560)
        val d = 14
        val s1 = c.drawStaff(80, 960, 100, d)
        val s2 = c.drawStaff(80, 960, 290, d)
        // Individual staff-only start/end barlines — NO line spanning s1.topY..s2.bottomY
        c.fillRect(80, s1.first(), 82, s1.last())
        c.fillRect(958, s1.first(), 960, s1.last())
        c.fillRect(80, s2.first(), 82, s2.last())
        c.fillRect(958, s2.first(), 960, s2.last())
        c.drawTrebleClef(104, s1)
        c.drawTrebleClef(104, s2)
        c.drawFilledNote(320, s1[4], d)
        c.drawFilledNote(500, s1[3], d)
        c.drawFilledNote(320, s2[2], d)
        c.drawFilledNote(500, s2[1], d)

        val measures = SheetOmrAnalyzer.analyzeLumaPage(c.toBytes(), c.w, c.h, enableDeskew = false, pageIndex = 0)
        assertEquals("Two unconnected single-staff systems must stay 2 separate measures, not merge into 1 grand staff", 2, measures.size)
        assertTrue("Both systems must remain RIGHT/treble single-staff notes", measures.all { m -> m.notes.all { it.hand == Hand.RIGHT } })
    }

    @Test
    fun `true grand staff with connecting system barlines pairs into RH and LH`() {
        val c = RasterSheet(1040, 560)
        val d = 14
        val s1 = c.drawStaff(80, 960, 100, d)
        val s2 = c.drawStaff(80, 960, 290, d)
        // Continuous grand-staff connecting barlines on left & right
        c.fillRect(80, s1.first(), 82, s2.last())
        c.fillRect(958, s1.first(), 960, s2.last())
        c.drawTrebleClef(104, s1)
        c.fillRect(104, s2[0] + 2, 128, s2[3] + 2)
        c.drawFilledNote(320, s1[4], d)
        c.drawFilledNote(320, s2[2], d)

        val measures = SheetOmrAnalyzer.analyzeLumaPage(c.toBytes(), c.w, c.h, enableDeskew = false, pageIndex = 0)
        assertEquals("Connected grand staff should yield 1 paired system measure", 1, measures.size)
        assertTrue(measures[0].notes.any { it.hand == Hand.RIGHT })
        assertTrue(measures[0].notes.any { it.hand == Hand.LEFT })
    }

    @Test
    fun `mid-score clef changes persist across build, MusicXML round-trip, and NotationLayout`() {
        val raw = listOf(
            RawOmrMeasure(
                notes = listOf(
                    RawOmrNote(100f, 100f, 34, Hand.RIGHT, false, true, clef = Clef.TREBLE),
                    RawOmrNote(200f, 100f, 34, Hand.RIGHT, false, true, clef = Clef.TREBLE),
                    RawOmrNote(300f, 100f, 34, Hand.RIGHT, false, true, clef = Clef.TREBLE),
                    RawOmrNote(400f, 100f, 34, Hand.RIGHT, false, true, clef = Clef.TREBLE)
                ),
                xStart = 50, xEnd = 450, staffSpace = 12f,
                trebleClef = Clef.TREBLE, bassClef = Clef.BASS, pageIndex = 0
            ),
            RawOmrMeasure(
                notes = listOf(
                    RawOmrNote(100f, 100f, 22, Hand.RIGHT, false, true, clef = Clef.BASS),
                    RawOmrNote(200f, 100f, 22, Hand.RIGHT, false, true, clef = Clef.BASS),
                    RawOmrNote(300f, 100f, 22, Hand.RIGHT, false, true, clef = Clef.BASS),
                    RawOmrNote(400f, 100f, 22, Hand.RIGHT, false, true, clef = Clef.BASS)
                ),
                xStart = 50, xEnd = 450, staffSpace = 12f,
                trebleClef = Clef.BASS, bassClef = Clef.BASS, pageIndex = 1
            ),
            RawOmrMeasure(
                notes = listOf(
                    RawOmrNote(100f, 100f, 28, Hand.RIGHT, false, true, clef = Clef.ALTO),
                    RawOmrNote(200f, 100f, 28, Hand.RIGHT, false, true, clef = Clef.ALTO),
                    RawOmrNote(300f, 100f, 28, Hand.RIGHT, false, true, clef = Clef.ALTO),
                    RawOmrNote(400f, 100f, 28, Hand.RIGHT, false, true, clef = Clef.ALTO)
                ),
                xStart = 50, xEnd = 450, staffSpace = 12f,
                trebleClef = Clef.ALTO, bassClef = Clef.BASS, pageIndex = 1
            )
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Clef Change Test", "test", pageCount = 2)
        assertEquals(2, doc.pageCount)
        assertEquals(Clef.TREBLE, doc.measures[0].clefChanges[1])
        assertEquals(Clef.BASS, doc.measures[1].clefChanges[1])
        assertEquals(Clef.ALTO, doc.measures[2].clefChanges[1])

        val xml = MusicXmlSerializer.serialize(doc)
        val rt = MusicXmlParser.parseXmlString(xml, doc.title, doc.id)
        assertEquals(Clef.BASS, rt.measures[1].clefChanges[1])
        assertEquals(Clef.ALTO, rt.measures[2].clefChanges[1])

        val plan = NotationLayoutEngine.layout(rt, measuresPerSystem = 2)
        val m2 = plan.allMeasures[1]
        val m3 = plan.allMeasures[2]
        assertTrue("Mid-system clef change flag must be set on measure 2", m2.showTrebleClefChange)
        assertEquals(Clef.BASS, m2.activeTrebleClef)
        // Measure 3 starts system 2 and switches to Alto clef -> D3(22) vs C4(28) both sit on middle line of their respective clefs!
        assertEquals(Clef.ALTO, m3.activeTrebleClef)
        val m2NoteY = m2.noteLayouts.first { !it.note.isRest }.y - m2.trebleTopY
        val m3NoteY = m3.noteLayouts.first { !it.note.isRest }.y - m3.trebleTopY
        assertEquals("Both D3 in bass clef and C4 in alto clef must render on the middle staff line", 16.8f, m2NoteY, 0.2f)
        assertEquals("C4 in alto clef must render on the middle staff line", 16.8f, m3NoteY, 0.2f)
    }

    @Test
    fun `header conflict and fallback bar slicing lower confidence and flag uncertain notes`() {
        val raw = listOf(
            RawOmrMeasure(
                notes = listOf(
                    RawOmrNote(100f, 100f, 34, Hand.RIGHT, false, true, confidence = 0.96f),
                    RawOmrNote(220f, 100f, 35, Hand.RIGHT, false, true, confidence = 0.96f)
                ),
                xStart = 40, xEnd = 500, staffSpace = 12f,
                usedFallbackBarSlicing = true,
                headerConflict = true
            )
        )
        val (doc, report) = SheetOmrAnalyzer.buildScoreDocument(raw, "Conflict Test", "test")
        val sounding = doc.measures[0].notes.filter { !it.isRest }
        assertTrue("Notes under header conflict / fallback slicing must be flagged uncertain", sounding.all { it.isUncertain })
        assertTrue("Confidence must be capped honestly when bar timing fails (${report.confidencePercent})", report.confidencePercent <= 50)
    }

    @Test
    fun `chord modal beam prevents single artifact from corrupting chord duration`() {
        val raw = listOf(
            RawOmrMeasure(
                notes = listOf(
                    // 3-note quarter chord where 1 stray stem artifact falsely reports beamCount=2
                    RawOmrNote(100f, 100f, 28, Hand.RIGHT, false, true, beamCount = 0, stemX = 108, stemIsUp = true, confidence = 0.95f),
                    RawOmrNote(100f, 88f, 30, Hand.RIGHT, false, true, beamCount = 0, stemX = 108, stemIsUp = true, confidence = 0.94f),
                    RawOmrNote(100f, 76f, 32, Hand.RIGHT, false, true, beamCount = 2, stemX = 108, stemIsUp = true, confidence = 0.60f),
                    RawOmrNote(200f, 100f, 34, Hand.RIGHT, false, true, beamCount = 0, stemX = 208, stemIsUp = true, confidence = 0.95f),
                    RawOmrNote(300f, 100f, 34, Hand.RIGHT, false, true, beamCount = 0, stemX = 308, stemIsUp = true, confidence = 0.95f),
                    RawOmrNote(400f, 100f, 34, Hand.RIGHT, false, true, beamCount = 0, stemX = 408, stemIsUp = true, confidence = 0.95f)
                ),
                xStart = 50, xEnd = 460, staffSpace = 12f,
                timeSigHint = TimeSignature(4, 4)
            )
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Modal Beam", "test")
        val chordNotes = doc.measures[0].notes.filter { !it.isRest && it.startBeatInMeasure == 0.0 }
        assertEquals(3, chordNotes.size)
        assertTrue("Chord must remain quarter notes (1.0 beat), not 16ths", chordNotes.all { it.noteType == NoteType.QUARTER && abs(it.durationBeats - 1.0) < 1e-4 })
    }

    @Test
    fun `three agreeing engines with broken measure timing never earn high confidence`() {
        val broken = ScoreDocument(
            id = "broken",
            title = "All Wrong",
            composer = "Test",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        ScoreNote("b1", Pitch('C', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
                        ScoreNote("b2", Pitch('D', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER)
                    )
                )
            )
        )
        val res = MultiEngineConsensusEngine.adjudicate(
            results = listOf(
                EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 100L, broken),
                EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 100L, broken),
                EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.OK, 100L, broken)
            ),
            usedMultiEngineBackend = true
        )
        assertTrue("Blind voting guard must cap confidence <= 45% when all engines fail timing (${res.overallConfidencePercent})", res.overallConfidencePercent <= 45)
    }

    @Test
    fun `pickup measure numbering 0 vs 1 aligns across engines without false disagreements`() {
        val mNotes = listOf(
            ScoreNote("p1", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
            ScoreNote("pr", null, true, Hand.LEFT, 2, 2, 0.0, 1.0, NoteType.QUARTER)
        )
        val m2Notes = listOf(
            ScoreNote("m2n", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE),
            ScoreNote("m2r", null, true, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
        )
        val zeroBased = ScoreDocument(
            id = "z", title = "Pickup", composer = "T", timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(number = 0, notes = mNotes, isPickup = true, actualDurationBeats = 1.0),
                ScoreMeasure(number = 1, notes = m2Notes)
            )
        )
        val oneBased = zeroBased.copy(
            id = "o",
            measures = listOf(
                ScoreMeasure(number = 1, notes = mNotes, isPickup = true, actualDurationBeats = 1.0),
                ScoreMeasure(number = 2, notes = m2Notes)
            )
        )
        val res = MultiEngineConsensusEngine.adjudicate(
            results = listOf(
                EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 100L, zeroBased),
                EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 100L, oneBased)
            ),
            usedMultiEngineBackend = true
        )
        assertTrue("Pickup 0-vs-1 offset must align cleanly with 0 disagreements: ${res.disagreements}", res.disagreements.isEmpty())
    }

    @Test
    fun `MusicXmlParser suppresses spurious accidental on tied continuation and keeps pickup pedal timing exact`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1" implicit="yes">
                  <attributes>
                    <divisions>1</divisions>
                    <key><fifths>0</fifths></key>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                    <staves>2</staves>
                    <clef number="1"><sign>G</sign><line>2</line></clef>
                    <clef number="2"><sign>F</sign><line>4</line></clef>
                  </attributes>
                  <note>
                    <pitch><step>F</step><alter>1</alter><octave>4</octave></pitch>
                    <duration>1</duration><tie type="start"/><voice>1</voice><type>quarter</type><accidental>sharp</accidental><staff>1</staff>
                  </note>
                </measure>
                <measure number="2">
                  <direction><direction-type><pedal type="start"/></direction-type></direction>
                  <note>
                    <pitch><step>F</step><alter>1</alter><octave>4</octave></pitch>
                    <duration>2</duration><tie type="stop"/><voice>1</voice><type>half</type><staff>1</staff>
                  </note>
                  <note>
                    <rest/><duration>2</duration><voice>1</voice><type>half</type><staff>1</staff>
                  </note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()

        val parsed = MusicXmlParser.parseXmlString(xml, "Tie & Pickup Test")
        val m1Note = parsed.measures[0].notes.first { !it.isRest }
        val m2Note = parsed.measures[1].notes.first { !it.isRest }
        assertEquals(Accidental.SHARP, m1Note.accidental)
        assertEquals("Tied continuation without explicit <accidental> must not invent a reprinted sharp", Accidental.NONE, m2Note.accidental)
        assertEquals(1, m2Note.pitch?.alter)
        assertEquals("Pedal in measure 2 after 1-beat pickup must sit at global beat 1.0", 1.0, parsed.pedalEvents.first().beatGlobal, 1e-4)
    }

    @Test
    fun `quarter-note triplet in 3-4 time is recognized without distorting bar duration`() {
        val raw = listOf(
            RawOmrMeasure(
                notes = listOf(
                    RawOmrNote(100f, 100f, 32, Hand.RIGHT, false, true, beamCount = 0, stemIsUp = true),
                    RawOmrNote(200f, 100f, 33, Hand.RIGHT, false, true, beamCount = 0, stemIsUp = true),
                    RawOmrNote(300f, 100f, 34, Hand.RIGHT, false, true, beamCount = 0, stemIsUp = true),
                    RawOmrNote(420f, 100f, 35, Hand.RIGHT, false, true, beamCount = 0, stemIsUp = true)
                ),
                xStart = 50, xEnd = 520, staffSpace = 12f,
                timeSigHint = TimeSignature(3, 4)
            )
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Quarter Triplet", "test")
        val rh = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }
        assertEquals(4, rh.size)
        val sum = rh.sumOf { it.durationBeats }
        assertEquals("3 quarter-triplet notes (2 beats) + 1 quarter (1 beat) = 3.0 beats", 3.0, sum, 0.02)
        assertEquals(3, rh.count { it.tupletActual == 3 && it.tupletNormal == 2 })
    }
}
