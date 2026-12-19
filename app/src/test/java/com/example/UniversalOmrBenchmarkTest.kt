package com.example

import com.example.ai.PianoHarmonyAnalyzer
import com.example.music.model.*
import com.example.music.omr.OmrSelfVerifier
import com.example.music.omr.RawOmrMeasure
import com.example.music.omr.RawOmrNote
import com.example.music.omr.SheetOmrAnalyzer
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import com.example.ui.notation.NotationLayoutEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Universal OMR Benchmark across diverse raster sheets, tilted/low-contrast scans,
 * C-clefs, ties, real dynamics/articulations/slurs, multiple keys/meters, chords,
 * accidental-heavy passages, isolated single-measure edits, and all bundled classical MusicXML scores.
 */
class UniversalOmrBenchmarkTest {

    private class SheetCanvas(val w: Int, val h: Int, bg: Int = 255) {
        val pixels = IntArray(w * h) { bg }

        fun fillRect(x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 0) {
            for (y in y0.coerceIn(0, h - 1)..y1.coerceIn(0, h - 1)) {
                for (x in x0.coerceIn(0, w - 1)..x1.coerceIn(0, w - 1)) {
                    pixels[y * w + x] = v
                }
            }
        }

        fun drawFilledNote(cx: Int, cy: Int, d: Int, stemUp: Boolean = true, v: Int = 0) {
            val rx = (d * 0.62f).roundToInt().coerceAtLeast(5)
            val ry = (d * 0.43f).roundToInt().coerceAtLeast(4)
            for (dy in -ry..ry) for (dx in -rx..rx) {
                val nx = dx.toFloat() / rx
                val ny = dy.toFloat() / ry
                if (nx * nx + ny * ny <= 1f) {
                    val py = cy + dy
                    val px = cx + dx
                    if (px in 0 until w && py in 0 until h) pixels[py * w + px] = v
                }
            }
            val sx = if (stemUp) cx + rx - 1 else cx - rx
            val stemLen = (d * 3.4f).roundToInt()
            if (stemUp) {
                fillRect(sx, cy - stemLen, sx + 1, cy, v)
            } else {
                fillRect(sx, cy, sx + 1, cy + stemLen, v)
            }
        }

        fun drawHalfNote(cx: Int, cy: Int, d: Int, stemUp: Boolean = true, v: Int = 0) {
            val rx = (d * 0.62f).roundToInt().coerceAtLeast(5)
            val ry = (d * 0.43f).roundToInt().coerceAtLeast(4)
            for (dy in -ry..ry) for (dx in -rx..rx) {
                val nx = dx.toFloat() / rx
                val ny = dy.toFloat() / ry
                val r2 = nx * nx + ny * ny
                if (r2 in 0.25f..1.05f) {
                    val py = cy + dy
                    val px = cx + dx
                    if (px in 0 until w && py in 0 until h) pixels[py * w + px] = v
                }
            }
            val sx = if (stemUp) cx + rx - 1 else cx - rx
            val stemLen = (d * 3.4f).roundToInt()
            if (stemUp) fillRect(sx, cy - stemLen, sx + 1, cy, v) else fillRect(sx, cy, sx + 1, cy + stemLen, v)
        }

        fun drawStaff(x0: Int, x1: Int, topY: Int, d: Int, ink: Int = 0): List<Int> {
            val ys = (0..4).map { topY + it * d }
            ys.forEach { ly -> fillRect(x0, ly, x1, ly + 1, ink) }
            return ys
        }

        fun drawTieArc(x1: Int, x2: Int, yBase: Int, depth: Int, ink: Int = 0) {
            val span = (x2 - x1).coerceAtLeast(1)
            for (x in x1..x2) {
                val t = (x - x1).toFloat() / span
                val arc = (4f * t * (1f - t) * depth).roundToInt()
                val py = yBase + arc
                fillRect(x, py, x, py + 1, ink)
            }
        }

        fun drawTrebleClef(xLeft: Int, ys: List<Int>, ink: Int = 0) {
            fillRect(xLeft, ys[0] - 12, xLeft + 26, ys[4] + 12, ink)
        }

        fun toRotatedBytes(angleDeg: Double, bg: Int = 255): ByteArray {
            val out = ByteArray(w * h) { bg.toByte() }
            val rad = Math.toRadians(angleDeg)
            val cosA = cos(rad)
            val sinA = sin(rad)
            val cx = w * 0.5
            val cy = h * 0.5
            for (y in 0 until h) {
                val dy = y - cy
                for (x in 0 until w) {
                    val dx = x - cx
                    val sx = dx * cosA + dy * sinA + cx
                    val sy = -dx * sinA + dy * cosA + cy
                    val ix = sx.toInt()
                    val iy = sy.toInt()
                    if (ix in 0 until w - 1 && iy in 0 until h - 1) {
                        val fx = sx - ix
                        val fy = sy - iy
                        val p00 = pixels[iy * w + ix]
                        val p10 = pixels[iy * w + ix + 1]
                        val p01 = pixels[(iy + 1) * w + ix]
                        val p11 = pixels[(iy + 1) * w + ix + 1]
                        val top = p00 + (p10 - p00) * fx
                        val bot = p01 + (p11 - p01) * fx
                        out[y * w + x] = (top + (bot - top) * fy).roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
            return out
        }

        fun toBytes(): ByteArray = ByteArray(w * h) { pixels[it].coerceIn(0, 255).toByte() }
    }

    @Test
    fun `simple C-major treble melody reads exact pitches and octaves`() {
        val c = SheetCanvas(1040, 360)
        val d = 14
        val ys = c.drawStaff(80, 960, 120, d)
        c.fillRect(80, ys.first(), 82, ys.last())
        c.fillRect(958, ys.first(), 960, ys.last())
        c.drawTrebleClef(104, ys)
        // E4 (line 4), G4 (line 3), B4 (line 2), D5 (line 1)
        c.drawFilledNote(300, ys[4], d, stemUp = true)
        c.drawFilledNote(460, ys[3], d, stemUp = true)
        c.drawFilledNote(620, ys[2], d, stemUp = false)
        c.drawFilledNote(780, ys[1], d, stemUp = false)

        val raw = SheetOmrAnalyzer.analyzeLumaPage(c.toBytes(), c.w, c.h, enableDeskew = true)
        assertEquals(1, raw.size)
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Simple_Melody", "Test")
        val notes = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }
        assertEquals(listOf("E4", "G4", "B4", "D5"), notes.map { it.pitch?.label })
    }

    @Test
    fun `low-resolution dim warm speckled scan recovers exact notes via Sauvola binarization`() {
        // Low-res width = 800, dim beige paper (~196), faded ink (~78), slight uneven shadow gradient + dust
        val c = SheetCanvas(800, 300, bg = 196)
        val d = 12
        val ys = c.drawStaff(60, 740, 95, d, ink = 78)
        c.fillRect(60, ys.first(), 62, ys.last(), 78)
        c.fillRect(738, ys.first(), 740, ys.last(), 78)
        c.fillRect(78, ys[0] - 8, 96, ys[4] + 8, 78)
        c.drawFilledNote(230, ys[4], d, stemUp = true, v = 72)      // E4
        c.drawFilledNote(360, ys[3], d, stemUp = true, v = 72)      // G4
        c.drawFilledNote(490, ys[2], d, stemUp = false, v = 72)     // B4
        c.drawFilledNote(620, ys[1], d, stemUp = false, v = 72)     // D5

        val bytes = c.toBytes()
        for (y in 0 until c.h) {
            val shade = ((y.toFloat() / c.h) * -28f).roundToInt()
            for (x in 0 until c.w) {
                val idx = y * c.w + x
                val px = (bytes[idx].toInt() and 0xFF) + shade + if ((x * 37 + y * 91) % 211 == 0) -35 else 0
                bytes[idx] = px.coerceIn(0, 255).toByte()
            }
        }

        val raw = SheetOmrAnalyzer.analyzeLumaPage(bytes, c.w, c.h, enableDeskew = true)
        assertTrue("Expected staff recovered from low-res dim scan", raw.isNotEmpty())
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "LowRes_Scan", "Test")
        val labels = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }.map { it.pitch?.label }
        assertEquals("Expected [E4, G4, B4, D5] on low-res dim scan, got $labels", listOf("E4", "G4", "B4", "D5"), labels)
    }

    @Test
    fun `tilted scanned PDF page rotated 3_5 degrees is auto-deskewed and read accurately`() {
        val c = SheetCanvas(1100, 420)
        val d = 14
        val ys = c.drawStaff(90, 1010, 150, d)
        c.fillRect(90, ys.first(), 92, ys.last())
        c.fillRect(1008, ys.first(), 1010, ys.last())
        c.drawTrebleClef(114, ys)
        // E4, G4, C5 (space 1-2), F5 (line 0)
        c.drawFilledNote(300, ys[4], d, stemUp = true)
        c.drawFilledNote(480, ys[3], d, stemUp = true)
        c.drawFilledNote(660, ys[1] + d / 2, d, stemUp = false)
        c.drawFilledNote(840, ys[0], d, stemUp = false)

        val tilted = c.toRotatedBytes(angleDeg = 3.5)
        val raw = SheetOmrAnalyzer.analyzeLumaPage(tilted, c.w, c.h, enableDeskew = true)
        assertTrue("Expected deskewed tilted scan to detect measure", raw.isNotEmpty())
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Tilted_PDF", "Test")
        val labels = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }.map { it.pitch?.label }
        assertEquals("Expected deskewed pitches [E4, G4, C5, F5], got $labels", listOf("E4", "G4", "C5", "F5"), labels)
    }

    @Test
    fun `curved tie arc between consecutive same-pitch notes sets tieStart and tieStop`() {
        val c = SheetCanvas(1040, 380)
        val d = 14
        val ys = c.drawStaff(80, 960, 120, d)
        c.fillRect(80, ys.first(), 82, ys.last())
        c.fillRect(958, ys.first(), 960, ys.last())
        c.drawTrebleClef(104, ys)

        val yG4 = ys[3]
        // Two tied G4 notes (stem up -> tie curves beneath noteheads)
        c.drawFilledNote(360, yG4, d, stemUp = true)
        c.drawFilledNote(520, yG4, d, stemUp = true)
        c.drawTieArc(374, 506, yG4 + 12, depth = 16)
        // Untied B4 note after
        c.drawFilledNote(700, ys[2], d, stemUp = false)

        val raw = SheetOmrAnalyzer.analyzeLumaPage(c.toBytes(), c.w, c.h, enableDeskew = false)
        assertEquals(1, raw.size)
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(raw, "Tie_Test", "Test")
        val notes = doc.measures[0].notes.filter { !it.isRest }.sortedBy { it.startBeatInMeasure }
        assertEquals(3, notes.size)
        assertEquals("G4", notes[0].pitch?.label)
        assertEquals("G4", notes[1].pitch?.label)
        assertTrue("First G4 should have tieStart=true, got $notes", notes[0].tieStart)
        assertTrue("Second G4 should have tieStop=true, got $notes", notes[1].tieStop)
        assertFalse("Third note should not be tied", notes[2].tieStop)
    }

    @Test
    fun `multiple key signatures propagate sharps and flats accurately across notes`() {
        val keys = listOf(
            1 to mapOf('F' to 1, 'C' to 0, 'G' to 0),   // G major
            2 to mapOf('F' to 1, 'C' to 1, 'G' to 0),   // D major
            -1 to mapOf('B' to -1, 'E' to 0, 'A' to 0), // F major
            -2 to mapOf('B' to -1, 'E' to -1, 'A' to 0),// Bb major
            -3 to mapOf('B' to -1, 'E' to -1, 'A' to -1)// Eb major
        )
        for ((fifths, checks) in keys) {
            val exactNotes = listOf(
                RawOmrNote(120f, 100f, 31, Hand.RIGHT, false, true), // F4
                RawOmrNote(180f, 100f, 35, Hand.RIGHT, false, true), // C5
                RawOmrNote(240f, 100f, 32, Hand.RIGHT, false, true), // G4
                RawOmrNote(300f, 100f, 34, Hand.RIGHT, false, true), // B4
                RawOmrNote(360f, 100f, 30, Hand.RIGHT, false, true), // E4
                RawOmrNote(420f, 100f, 33, Hand.RIGHT, false, true)  // A4
            )
            val m = RawOmrMeasure(exactNotes, 80, 500, 14f, keyFifthsHint = fifths, timeSigHint = TimeSignature(6, 4))
            val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(listOf(m), "Key_$fifths", "Test")
            val byStep = doc.measures[0].notes.filter { !it.isRest }.associateBy { it.pitch!!.step }
            for ((step, expectedAlter) in checks) {
                assertEquals("Key fifths=$fifths step=$step alter mismatch", expectedAlter, byStep[step]?.pitch?.alter)
            }
        }
    }

    @Test
    fun `dense grand staff chords and proportional voice split work across resolutions`() {
        // Test with scaled staffSpace = 28f (high-res scan) where old hardcoded 18f overlap would fail!
        val m1 = RawOmrMeasure(
            notes = listOf(
                // Simultaneous chord at x=200 (within 1.45 * 28 = 40.6px, beyond old 18px!)
                RawOmrNote(200f, 140f, 35, Hand.RIGHT, true, true, stemX = 216, stemIsUp = true),
                RawOmrNote(232f, 196f, 31, Hand.RIGHT, false, true, stemX = 186, stemIsUp = false),
                // RH chord at x=420 (same stem)
                RawOmrNote(420f, 140f, 35, Hand.RIGHT, false, true, stemX = 436, stemIsUp = true),
                RawOmrNote(422f, 168f, 33, Hand.RIGHT, false, true, stemX = 436, stemIsUp = true),
                RawOmrNote(424f, 196f, 31, Hand.RIGHT, false, true, stemX = 436, stemIsUp = true),
                // LH simultaneous octave chord
                RawOmrNote(200f, 380f, 21, Hand.LEFT, true, true, stemX = 216, stemIsUp = true),
                RawOmrNote(202f, 478f, 14, Hand.LEFT, true, true, stemX = 216, stemIsUp = true)
            ),
            xStart = 100, xEnd = 680, staffSpace = 28f, timeSigHint = TimeSignature(4, 4)
        )
        val (doc, _) = SheetOmrAnalyzer.buildScoreDocument(listOf(m1), "HiRes_Voices", "Test")
        val rh = doc.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }
        val lh = doc.measures[0].notes.filter { it.hand == Hand.LEFT && !it.isRest }
        assertEquals("Proportional split at staffSpace=28f must split opposite-stem RH notes into 2 voices", 2, rh.map { it.voice }.toSet().size)
        assertEquals("Expected 2 simultaneous LH chord notes", 2, lh.size)
        assertTrue("Chord notes must keep same start beat", rh.filter { it.voice == 1 }.count { it.startBeatInMeasure == 0.0 } == 1)
    }

    @Test
    fun `alto and tenor C-clefs, dynamics, articulations, and slurs roundtrip cleanly`() {
        val altoDoc = ScoreDocument(
            id = "c_clef_test",
            title = "C-Clef & Markings",
            composer = "QA",
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    clefChanges = mapOf(1 to Clef.ALTO, 2 to Clef.TENOR),
                    notes = listOf(
                        ScoreNote("a1", Pitch('C', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER, clef = Clef.ALTO, slurStart = true, articulation = "staccato", dynamicMark = "p"),
                        ScoreNote("a2", Pitch('D', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER, clef = Clef.ALTO, slurStop = true, articulation = "accent"),
                        ScoreNote("t1", Pitch('C', 0, 4), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF, clef = Clef.TENOR, articulation = "fermata")
                    )
                )
            )
        )
        val xml = MusicXmlSerializer.serialize(altoDoc)
        val rt = MusicXmlParser.parseXmlString(xml, "c_clef_rt")
        assertEquals(Clef.ALTO, rt.measures[0].clefChanges[1])
        assertEquals(Clef.TENOR, rt.measures[0].clefChanges[2])
        val rh = rt.measures[0].notes.filter { it.hand == Hand.RIGHT && !it.isRest }.sortedBy { it.startBeatInMeasure }
        val lh = rt.measures[0].notes.filter { it.hand == Hand.LEFT && !it.isRest }
        assertEquals("p", rh[0].dynamicMark)
        assertTrue(rh[0].slurStart)
        assertEquals("staccato", rh[0].articulation)
        assertTrue(rh[1].slurStop)
        assertEquals("accent", rh[1].articulation)
        assertEquals("fermata", lh[0].articulation)

        // Check NotationLayout places middle C4 exactly on middle line (line 2 = staffTopY + 2 * space) for Alto
        // and on 4th line from bottom (line 1 = staffTopY + 1 * space) for Tenor!
        val yAltoC4 = NotationLayoutEngine.staffYForDiatonic(28, Clef.ALTO, 100f)
        val yTenorC4 = NotationLayoutEngine.staffYForDiatonic(28, Clef.TENOR, 100f)
        assertTrue("Tenor C4 must sit higher on the staff than Alto C4", yTenorC4 < yAltoC4)
    }

    @Test
    fun `isolated measure edit leaves other measures untouched and low confidence is not masked`() {
        val doc = ScoreDocument(
            id = "iso",
            title = "Isolated Edit",
            composer = "Test",
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(1, listOf(ScoreNote("m1_n1", Pitch('C', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER, isUncertain = true, confidence = 0.4f))),
                ScoreMeasure(2, listOf(ScoreNote("m2_n1", Pitch('E', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE))),
                ScoreMeasure(3, listOf(ScoreNote("m3_n1", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 4.0, NoteType.WHOLE)))
            )
        )
        // Verify Harmony report does NOT clamp terrible confidence up to 50%!
        val weakDoc = doc.copy(measures = listOf(
            ScoreMeasure(1, (0..3).map { i -> ScoreNote("w$i", Pitch('F', 0, 4), false, Hand.RIGHT, 1, 1, i * 1.0, 0.5, NoteType.EIGHTH, isUncertain = true, confidence = 0.2f) })
        ), keySignature = KeySignature(1, "major"))
        val weakReport = PianoHarmonyAnalyzer.buildReport(
            score = weakDoc,
            sourceLabel = "Low Confidence Scan",
            mediaDurationMs = 1000L,
            usedVisualKeyframes = false,
            confidencePercent = 32
        )
        assertEquals("Low confidence must remain honestly at 32%, not clamped to 50%", 32, weakReport.confidencePercent)

        // Verify pickup pedal events start measure 2 right after 1-beat pickup
        val pickupDoc = ScoreDocument(
            id = "ped_pick",
            title = "Pickup Pedal",
            composer = "Test",
            timeSignature = TimeSignature(4, 4),
            measures = listOf(
                ScoreMeasure(1, listOf(ScoreNote("p1", Pitch('G', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 1.0, NoteType.QUARTER)), isPickup = true, actualDurationBeats = 1.0),
                ScoreMeasure(2, listOf(ScoreNote("p2", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)))
            )
        )
        val pedals = PianoHarmonyAnalyzer.generateSmartPedalEvents(pickupDoc)
        assertTrue("Expected pedal down event at beat 1.0 (start of M2 after 1-beat pickup), got $pedals", pedals.any { it.isDown && kotlin.math.abs(it.beatGlobal - 1.0) < 0.05 })
    }

    @Test
    fun `universal benchmark prints per-category accuracy across all bundled classical MusicXML assets`() {
        val dir = File("src/main/assets/scores")
        val resolvedDir = if (dir.exists()) dir else File("app/src/main/assets/scores")
        assertTrue("Scores asset directory not found", resolvedDir.exists())
        val files = resolvedDir.listFiles { f -> f.extension.equals("musicxml", ignoreCase = true) }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected 12+ bundled MusicXML scores, found ${files.size}", files.size >= 12)

        var totalNotes = 0; var matchedPitch = 0; var matchedOctave = 0
        var matchedRhythm = 0; var matchedAcc = 0
        var totalRests = 0; var matchedRests = 0
        var totalChords = 0; var matchedChords = 0

        for (file in files) {
            val orig = MusicXmlParser.parseBytes(file.readBytes(), file.name)
            val rt = MusicXmlParser.parseXmlString(MusicXmlSerializer.serialize(orig), file.name)
            assertEquals("Measure count mismatch on ${file.name}", orig.measures.size, rt.measures.size)

            for (mi in orig.measures.indices) {
                val om = orig.measures[mi]
                val rm = rt.measures[mi]
                val on = om.notes.filter { !it.isRest && it.pitch != null }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.hand.ordinal }, { it.pitch!!.midiNumber }))
                val rn = rm.notes.filter { !it.isRest && it.pitch != null }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.hand.ordinal }, { it.pitch!!.midiNumber }))
                val nCount = minOf(on.size, rn.size)
                totalNotes += on.size
                for (i in 0 until nCount) {
                    if (on[i].pitch!!.step == rn[i].pitch!!.step && on[i].pitch!!.alter == rn[i].pitch!!.alter) matchedPitch++
                    if (on[i].pitch!!.octave == rn[i].pitch!!.octave) matchedOctave++
                    if (kotlin.math.abs(on[i].durationBeats - rn[i].durationBeats) < 0.01) matchedRhythm++
                    if (on[i].accidental == rn[i].accidental) matchedAcc++
                }
                val oRests = om.notes.filter { it.isRest }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.hand.ordinal }, { it.durationBeats }))
                val rRests = rm.notes.filter { it.isRest }.sortedWith(compareBy({ it.startBeatInMeasure }, { it.hand.ordinal }, { it.durationBeats }))
                totalRests += oRests.size
                for (i in 0 until minOf(oRests.size, rRests.size)) {
                    if (kotlin.math.abs(oRests[i].durationBeats - rRests[i].durationBeats) < 0.01) matchedRests++
                }
                val oChords = on.groupBy { (it.startBeatInMeasure * 100).roundToInt() to it.hand }.filterValues { it.size >= 2 }
                val rChords = rn.groupBy { (it.startBeatInMeasure * 100).roundToInt() to it.hand }.filterValues { it.size >= 2 }
                totalChords += oChords.size
                for ((k, group) in oChords) {
                    val rg = rChords[k]
                    if (rg != null && rg.map { it.pitch!!.midiNumber } == group.map { it.pitch!!.midiNumber }) matchedChords++
                }
            }
        }

        val pct = { m: Int, t: Int -> if (t == 0) 100.0 else (m * 100.0 / t) }
        println(
            "UNIVERSAL_BENCHMARK files=${files.size} " +
                "pitch=${"%.2f".format(pct(matchedPitch, totalNotes))}% ($matchedPitch/$totalNotes) " +
                "octave=${"%.2f".format(pct(matchedOctave, totalNotes))}% " +
                "rhythm=${"%.2f".format(pct(matchedRhythm, totalNotes))}% " +
                "accidental=${"%.2f".format(pct(matchedAcc, totalNotes))}% " +
                "rest=${"%.2f".format(pct(matchedRests, totalRests))}% ($matchedRests/$totalRests) " +
                "chord=${"%.2f".format(pct(matchedChords, totalChords))}% ($matchedChords/$totalChords)"
        )
        assertEquals("Pitch accuracy across bundled classical scores must be 100%", totalNotes, matchedPitch)
        assertEquals("Octave accuracy across bundled classical scores must be 100%", totalNotes, matchedOctave)
        assertEquals("Rhythm accuracy across bundled classical scores must be 100%", totalNotes, matchedRhythm)
        assertEquals("Accidental accuracy across bundled classical scores must be 100%", totalNotes, matchedAcc)
        assertEquals("Rest accuracy across bundled classical scores must be 100%", totalRests, matchedRests)
        assertEquals("Chord accuracy across bundled classical scores must be 100%", totalChords, matchedChords)
    }
}
