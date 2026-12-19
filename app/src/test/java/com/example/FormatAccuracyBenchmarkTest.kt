package com.example

import com.example.music.audio.PolyphonicAudioAnalyzer
import com.example.music.audio.VideoSheetFrameDetector
import com.example.music.midi.MidiCodec
import com.example.music.model.*
import com.example.music.omr.OmrSelfVerifier
import com.example.music.omr.TranscriptionAccuracyEvaluator
import com.example.music.pdf.PdfContentClassifier
import com.example.music.pdf.PdfDocumentContentType
import com.example.music.pdf.PdfPageContentType
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.*
import kotlin.random.Random

/**
 * Per-format accuracy benchmark & regression suite for AI Trans Accuracy Rebuild.
 * Measures pitch, octave, rhythm, accidental, rest, chord, and complete-event accuracy
 * separately across MusicXML/MXL, PDF (vector/scanned/hybrid), MIDI, Audio PCM, and Video frame detection.
 */
class FormatAccuracyBenchmarkTest {

    @Test
    fun `format1 musicxml and mxl direct roundtrip benchmark across all bundled scores`() {
        val scoresDir = File("src/main/assets/scores").takeIf { it.isDirectory }
            ?: File("app/src/main/assets/scores")
        assertTrue("Expected bundled scores directory at ${scoresDir.path}", scoresDir.isDirectory)
        val xmlFiles = scoresDir.listFiles { f -> f.extension.equals("musicxml", ignoreCase = true) }
            ?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected >= 10 real MusicXML scores, found ${xmlFiles.size}", xmlFiles.size >= 10)

        var totalExp = 0; var totalPitch = 0; var totalOct = 0
        var totalRhy = 0; var totalAcc = 0; var totalComp = 0
        var totalRestExp = 0; var totalRestOk = 0
        var totalChordExp = 0; var totalChordOk = 0

        for (file in xmlFiles) {
            val orig = MusicXmlParser.parseBytes(file.readBytes(), file.name, scoreId = file.nameWithoutExtension)
            val reXml = MusicXmlSerializer.serialize(orig)
            val rt = MusicXmlParser.parseXmlString(reXml, orig.title, orig.id)
            val m = TranscriptionAccuracyEvaluator.evaluate(orig, rt, formatLabel = "MusicXML")
            println(m.toSummaryLine())

            totalExp += m.expectedNoteCount
            totalPitch += m.pitchCorrectCount
            totalOct += m.octaveCorrectCount
            totalRhy += m.rhythmCorrectCount
            totalAcc += m.accidentalCorrectCount
            totalComp += m.completeEventCorrectCount
            totalRestExp += m.expectedRestCount
            totalRestOk += m.restCorrectCount
            totalChordExp += m.expectedChordCount
            totalChordOk += m.chordCorrectCount
        }

        // Test compressed MXL container direct parse
        val sampleFile = xmlFiles.first { it.name.contains("minuet") }
        val origSample = MusicXmlParser.parseBytes(sampleFile.readBytes(), sampleFile.name, "mxl_test")
        val mxlBytes = wrapAsMxl(sampleFile.name, MusicXmlSerializer.serialize(origSample))
        val parsedMxl = MusicXmlParser.parseBytes(mxlBytes, "minuet.mxl", "mxl_test")
        val mxlMetrics = TranscriptionAccuracyEvaluator.evaluate(origSample, parsedMxl, formatLabel = "MXL")
        println(mxlMetrics.toSummaryLine())

        val pitchPct = totalPitch * 100.0 / totalExp
        val octPct = totalOct * 100.0 / totalExp
        val rhyPct = totalRhy * 100.0 / totalExp
        val accPct = totalAcc * 100.0 / totalExp
        val compPct = totalComp * 100.0 / totalExp
        val restPct = if (totalRestExp > 0) totalRestOk * 100.0 / totalRestExp else 100.0
        val chordPct = if (totalChordExp > 0) totalChordOk * 100.0 / totalChordExp else 100.0
        println(
            String.format(
                "BENCHMARK_SUMMARY_MUSICXML files=%d notes=%d pitch=%.2f%% octave=%.2f%% rhythm=%.2f%% acc=%.2f%% rest=%.2f%% chord=%.2f%% complete=%.2f%%",
                xmlFiles.size, totalExp, pitchPct, octPct, rhyPct, accPct, restPct, chordPct, compPct
            )
        )
        assertEquals("MXL pitch roundtrip", 100.0, mxlMetrics.pitchAccuracyPct, 0.01)
        assertEquals("MXL complete event roundtrip", 100.0, mxlMetrics.completeEventAccuracyPct, 0.01)
        assertTrue("MusicXML pitch accuracy >= 99% (got $pitchPct)", pitchPct >= 99.0)
        assertTrue("MusicXML complete accuracy >= 99% (got $compPct)", compPct >= 99.0)
    }

    @Test
    fun `format2 pdf content classifier distinguishes vector scanned and hybrid pdfs per page`() {
        val vectorPdf = buildMinimalPdf(
            listOf(
                PdfPageSpec(
                    stream = "q 0.5 w 40 700 m 550 700 l 40 710 m 550 710 l 40 720 m 550 720 l 40 730 m 550 730 l 40 740 m 550 740 l " +
                        "100 710 6 4 re f 120 715 6 4 re f 140 720 6 4 re f 160 725 6 4 re f 180 730 6 4 re f 200 735 6 4 re f S Q " +
                        "BT /F1 12 Tf 40 760 Td (Allegro) Tj (q=120) Tj ET",
                    hasFont = true,
                    hasImage = false,
                    compressStream = true
                )
            )
        )
        val scannedPdf = buildMinimalPdf(
            listOf(
                PdfPageSpec(
                    stream = "q 595 0 0 842 0 0 cm /Im0 Do Q",
                    hasFont = false,
                    hasImage = true,
                    compressStream = false
                )
            )
        )
        val hybridPdf = buildMinimalPdf(
            listOf(
                PdfPageSpec(
                    stream = "q 0.5 w 40 700 m 550 700 l 40 710 m 550 710 l 40 720 m 550 720 l 40 730 m 550 730 l 40 740 m 550 740 l " +
                        "100 710 6 4 re f 120 715 6 4 re f 140 720 6 4 re f 160 725 6 4 re f 180 730 6 4 re f 200 735 6 4 re f S Q " +
                        "BT /F1 12 Tf 40 760 Td (Page1) Tj (Vector) Tj ET",
                    hasFont = true,
                    hasImage = false,
                    compressStream = true
                ),
                PdfPageSpec(
                    stream = "q 595 0 0 842 0 0 cm /Im0 Do Q",
                    hasFont = false,
                    hasImage = true,
                    compressStream = false
                )
            )
        )
        val mixedSinglePagePdf = buildMinimalPdf(
            listOf(
                PdfPageSpec(
                    stream = "q 595 0 0 842 0 0 cm /Im0 Do Q " +
                        "BT /F1 12 Tf 40 760 Td (1) Tj (2) Tj (3) Tj (4) Tj ET",
                    hasFont = true,
                    hasImage = true,
                    compressStream = false
                )
            )
        )

        val vecRes = PdfContentClassifier.inspectBytes(vectorPdf)
        val scanRes = PdfContentClassifier.inspectBytes(scannedPdf)
        val hybRes = PdfContentClassifier.inspectBytes(hybridPdf)
        val mixRes = PdfContentClassifier.inspectBytes(mixedSinglePagePdf)

        println("BENCHMARK_PDF_CLASSIFIER vector=${vecRes.documentType}(${vecRes.vectorPageCount}v) " +
            "scanned=${scanRes.documentType}(${scanRes.scannedPageCount}s) " +
            "hybrid=${hybRes.documentType}(${hybRes.vectorPageCount}v/${hybRes.scannedPageCount}s) " +
            "mixedPage=${mixRes.documentType}(${mixRes.hybridPageCount}h)")

        assertEquals(PdfDocumentContentType.VECTOR, vecRes.documentType)
        assertEquals(PdfPageContentType.VECTOR, vecRes.pageTypeFor(0))
        assertEquals(PdfDocumentContentType.SCANNED, scanRes.documentType)
        assertEquals(PdfPageContentType.SCANNED, scanRes.pageTypeFor(0))
        assertEquals(PdfDocumentContentType.HYBRID, hybRes.documentType)
        assertEquals(PdfPageContentType.VECTOR, hybRes.pageTypeFor(0))
        assertEquals(PdfPageContentType.SCANNED, hybRes.pageTypeFor(1))
        assertEquals(PdfDocumentContentType.HYBRID, mixRes.documentType)
        assertEquals(PdfPageContentType.HYBRID, mixRes.pageTypeFor(0))
    }

    @Test
    fun `format3 midi preserves mid-score tempo time key changes and cross-barline tied notes`() {
        // Build a 3-measure score:
        // M1 (4/4, C major, 100 BPM): RH holds C5 for 2 beats, then D5 tied across barline for 4 beats (2 in M1 + 2 in M2)
        // M2 (3/4, G major, 128 BPM): RH D5 continuation (2 beats) + F#5 (1 beat); LH G3 (3 beats)
        // M3 (3/4, G major, 128 BPM): RH chord [B4, G5] (3 beats); LH G2 (3 beats)
        val gt = ScoreDocument(
            id = "midi_meta_tie",
            title = "MIDI Meta & Tie Test",
            composer = "Benchmark",
            genre = "Test",
            difficulty = "Intermediate",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 100,
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        ScoreNote("n1", Pitch('C', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 2.0, NoteType.HALF),
                        ScoreNote("n2", Pitch('D', 0, 5), false, Hand.RIGHT, 1, 1, 2.0, 2.0, NoteType.HALF, tieStart = true),
                        ScoreNote("l1", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
                    )
                ),
                ScoreMeasure(
                    number = 2,
                    keySignature = KeySignature(1, "major"),
                    timeSignature = TimeSignature(3, 4),
                    tempoBpm = 128,
                    notes = listOf(
                        ScoreNote("n2b", Pitch('D', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 2.0, NoteType.HALF, tieStop = true),
                        ScoreNote("n3", Pitch('F', 1, 5), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER),
                        ScoreNote("l2", Pitch('G', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 3.0, NoteType.HALF, dotted = true, dotCount = 1)
                    )
                ),
                ScoreMeasure(
                    number = 3,
                    notes = listOf(
                        ScoreNote("n4", Pitch('B', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 3.0, NoteType.HALF, dotted = true, dotCount = 1),
                        ScoreNote("n5", Pitch('G', 0, 5), false, Hand.RIGHT, 1, 1, 0.0, 3.0, NoteType.HALF, dotted = true, dotCount = 1, chordWithPrevious = true),
                        ScoreNote("l3", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 3.0, NoteType.HALF, dotted = true, dotCount = 1)
                    )
                )
            ),
            pedalEvents = listOf(
                PedalEvent(0.0, true, PedalType.SUSTAIN),
                PedalEvent(3.875, false, PedalType.SUSTAIN)
            ),
            sourceFormat = ScoreFormat.MIDI,
            isEditable = true
        )

        val midiBytes = MidiCodec.encodeToMidi(gt)
        val decoded = MidiCodec.parseBytes(midiBytes, "meta_tie.mid", scoreId = "midi_meta_tie")
        val metrics = TranscriptionAccuracyEvaluator.evaluate(
            groundTruth = gt,
            candidate = decoded,
            formatLabel = "MIDI",
            mergeTiedNotes = true
        )
        println(metrics.toSummaryLine())

        assertEquals("Expected 3 measures after 4/4->3/4 change", 3, decoded.measures.size)
        assertEquals("Expected mid-score key change to G major on M2", KeySignature(1, "major"), decoded.measures[1].keySignature)
        assertEquals("Expected mid-score time change to 3/4 on M2", TimeSignature(3, 4), decoded.measures[1].timeSignature)
        assertEquals("Expected mid-score tempo change to 128 BPM on M2", 128, decoded.measures[1].tempoBpm)

        val m1D5 = decoded.measures[0].notes.firstOrNull { !it.isRest && it.pitch?.midiNumber == 74 }
        val m2D5 = decoded.measures[1].notes.firstOrNull { !it.isRest && it.pitch?.midiNumber == 74 }
        assertNotNull("Expected D5 start in M1", m1D5)
        assertTrue("Expected D5 in M1 to have tieStart=true", m1D5!!.tieStart)
        assertNotNull("Expected D5 tied continuation in M2", m2D5)
        assertTrue("Expected D5 in M2 to have tieStop=true", m2D5!!.tieStop)
        assertEquals("MIDI pitch accuracy", 100.0, metrics.pitchAccuracyPct, 0.01)
        assertEquals("MIDI octave accuracy", 100.0, metrics.octaveAccuracyPct, 0.01)
        assertEquals("MIDI rhythm accuracy", 100.0, metrics.rhythmAccuracyPct, 0.01)
        assertEquals("MIDI complete event accuracy", 100.0, metrics.completeEventAccuracyPct, 0.01)
    }

    @Test
    fun `format4 audio pcm benchmark measures melody chords bass and noisy recording honestly`() {
        val sr = 22050

        // Case A: Clean piano-harmonic C-major melody at odd BPM = 95 BPM
        val bpmA = 95
        val secPerBeatA = 60.0 / bpmA
        val melodyNotes = listOf(
            60 to 0.0, 62 to 1.0, 64 to 2.0, 65 to 3.0,
            67 to 4.0, 65 to 5.0, 64 to 6.0, 60 to 7.0
        )
        val pcmMelody = synthesizePianoEvents(
            sr = sr,
            durationSec = melodyNotes.size * secPerBeatA + 0.8,
            events = melodyNotes.map { (midi, b) -> Triple(midi, b * secPerBeatA, secPerBeatA * 0.92) },
            noiseAmp = 0.0f
        )
        val (docA, repA) = PolyphonicAudioAnalyzer.transcribePcm(pcmMelody, sr, "melody_95bpm.wav", (pcmMelody.size * 1000L) / sr)
        val gtA = buildSimpleGt("melody_95bpm", bpmA, melodyNotes.map { (m, b) -> Triple(m, b, 1.0) })
        val mA = TranscriptionAccuracyEvaluator.evaluate(gtA, docA, "Audio-Melody95", mergeTiedNotes = true)
        println("${mA.toSummaryLine()} | estBpm=${repA.tempoBpm} conf=${repA.confidencePercent}%")
        println("BENCHMARK_DEBUG_MELODY_NOTES=" + docA.playbackEvents.joinToString { "${it.midiNumber}@${it.startBeatGlobal}+${it.durationBeats}" })

        // Case B: Polyphonic grand-staff chords (RH triad + LH bass) at 100 BPM
        val bpmB = 100
        val secPerBeatB = 60.0 / bpmB
        val chordBars = listOf(
            Triple(0.0, listOf(48, 60, 64, 67), 2.0), // C
            Triple(2.0, listOf(41, 60, 65, 69), 2.0), // F
            Triple(4.0, listOf(43, 59, 62, 67), 2.0), // G
            Triple(6.0, listOf(48, 60, 64, 67), 2.0)  // C
        )
        val chordEvents = chordBars.flatMap { (beat, midis, dur) ->
            midis.map { m -> Triple(m, beat, dur) }
        }
        val pcmChords = synthesizePianoEvents(
            sr = sr,
            durationSec = 8.0 * secPerBeatB + 0.8,
            events = chordEvents.map { (m, b, d) -> Triple(m, b * secPerBeatB, d * secPerBeatB * 0.92) },
            noiseAmp = 0.0f
        )
        val (docB, repB) = PolyphonicAudioAnalyzer.transcribePcm(pcmChords, sr, "chords_grand.wav", (pcmChords.size * 1000L) / sr)
        val gtB = buildSimpleGt("chords_grand", bpmB, chordEvents)
        val mB = TranscriptionAccuracyEvaluator.evaluate(gtB, docB, "Audio-Chords", mergeTiedNotes = true)
        println("${mB.toSummaryLine()} | estBpm=${repB.tempoBpm} conf=${repB.confidencePercent}%")
        println("BENCHMARK_DEBUG_CHORD_NOTES=" + docB.playbackEvents.joinToString { "${it.midiNumber}@${it.startBeatGlobal}+${it.durationBeats}" })

        // Case C: Ambient-noise contaminated melody
        val pcmNoisy = synthesizePianoEvents(
            sr = sr,
            durationSec = melodyNotes.size * secPerBeatA + 0.8,
            events = melodyNotes.map { (midi, b) -> Triple(midi, b * secPerBeatA, secPerBeatA * 0.92) },
            noiseAmp = 0.045f
        )
        val (docC, repC) = PolyphonicAudioAnalyzer.transcribePcm(pcmNoisy, sr, "melody_noisy.wav", (pcmNoisy.size * 1000L) / sr)
        val mC = TranscriptionAccuracyEvaluator.evaluate(gtA, docC, "Audio-Noisy", mergeTiedNotes = true)
        println("${mC.toSummaryLine()} | estBpm=${repC.tempoBpm} conf=${repC.confidencePercent}% src=${repC.sourceLabel}")

        // Assertions verify meaningful, honest accuracy without brittle perfection claims on raw DSP
        assertTrue("Melody pitch accuracy should be >= 75% (got ${mA.pitchAccuracyPct}%)", mA.pitchAccuracyPct >= 75.0)
        assertTrue("Chords pitch accuracy should be >= 65% (got ${mB.pitchAccuracyPct}%)", mB.pitchAccuracyPct >= 65.0)
        assertTrue("Noisy melody should not explode with duplicates (extra=${mC.extraCount})", mC.extraCount <= 4)
        assertTrue("Confidence must be honest (0..99)", repA.confidencePercent in 0..99 && repB.confidencePercent in 0..99 && repC.confidencePercent in 0..99)
    }

    @Test
    fun `format5 video sheet frame detector separates sheet frames from dark keyboard or blank frames`() {
        val w = 160
        val h = 90

        // 1. Bright sheet music frame with 2 crisp 5-line staves
        val sheetLuma = ByteArray(w * h) { 242.toByte() }
        for (baseY in listOf(18, 52)) {
            for (k in 0 until 5) {
                val y = baseY + k * 4
                for (x in 14 until w - 14) sheetLuma[y * w + x] = 40
            }
        }
        val sheetScore = VideoSheetFrameDetector.scoreSheetLikelihood(sheetLuma, w, h)

        // 2. Dark falling-notes / keyboard visualizer frame
        val darkKeyboardLuma = ByteArray(w * h) { 22 }
        for (y in 62 until h) {
            for (x in 0 until w) {
                darkKeyboardLuma[y * w + x] = if ((x / 6) % 2 == 0) 220.toByte() else 30
            }
        }
        val keyboardScore = VideoSheetFrameDetector.scoreSheetLikelihood(darkKeyboardLuma, w, h)

        // 3. Blank white wall / title card (bright, no staves)
        val blankLuma = ByteArray(w * h) { 245.toByte() }
        val blankScore = VideoSheetFrameDetector.scoreSheetLikelihood(blankLuma, w, h)

        println(String.format("BENCHMARK_VIDEO_FRAME_DETECTOR sheet=%.3f keyboard=%.3f blank=%.3f", sheetScore, keyboardScore, blankScore))
        assertTrue("Sheet music frame must score >= 0.58 (got $sheetScore)", sheetScore >= 0.58)
        assertTrue("Keyboard frame must score < 0.58 (got $keyboardScore)", keyboardScore < 0.58)
        assertTrue("Blank frame must score < 0.58 (got $blankScore)", blankScore < 0.58)
    }

    @Test
    fun `manual verification clears uncertain flag without re-flagging while keeping hard structural checks`() {
        val docWithUncertain = ScoreDocument(
            id = "verify_reval",
            title = "Revalidation Test",
            composer = "Test",
            genre = "Test",
            difficulty = "Beginner",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = 100,
            measures = listOf(
                ScoreMeasure(
                    number = 1,
                    notes = listOf(
                        ScoreNote("u1", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 2.0, NoteType.HALF, accidental = Accidental.SHARP, confidence = 0.55f, isUncertain = true),
                        ScoreNote("n2", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 2.0, NoteType.HALF),
                        ScoreNote("l1", Pitch('C', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 4.0, NoteType.WHOLE)
                    )
                )
            ),
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = true
        )

        val before = OmrSelfVerifier.verify(docWithUncertain, validateXmlRoundtrip = false)
        assertEquals("Expected 1 uncertain note before verification", 1, before.uncertainNoteCount)

        // Simulate user confirming note u1
        val confirmedDoc = docWithUncertain.copy(
            measures = listOf(
                docWithUncertain.measures[0].copy(
                    notes = docWithUncertain.measures[0].notes.map { n ->
                        if (n.id == "u1") n.copy(isUncertain = false, confidence = 0.55f, userVerified = true) else n
                    }
                )
            )
        )
        val after = OmrSelfVerifier.verify(confirmedDoc, validateXmlRoundtrip = false)
        assertEquals("Confirmed userVerified note must not be re-flagged as uncertain", 0, after.uncertainNoteCount)
        assertTrue("Confidence should improve after resolving uncertainty", after.confidencePercent > before.confidencePercent)

        // Hard structural bug (real duplicate note) MUST still be caught even if userVerified=true
        val dupDoc = confirmedDoc.copy(
            measures = listOf(
                confirmedDoc.measures[0].copy(
                    notes = confirmedDoc.measures[0].notes + ScoreNote(
                        "u1_dup", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 2.0, NoteType.HALF, accidental = Accidental.SHARP, userVerified = true
                    )
                )
            )
        )
        val dupVerify = OmrSelfVerifier.verify(dupDoc, validateXmlRoundtrip = false)
        assertEquals("Genuine duplicate must still be flagged", 1, dupVerify.duplicateCount)
    }

    @Test
    fun `canonical musicxml drives identical playback events across sheet player waterfall and hands`() {
        val scoresDir = File("src/main/assets/scores").takeIf { it.isDirectory }
            ?: File("app/src/main/assets/scores")
        val file = File(scoresDir, "fur_elise.musicxml")
        val orig = MusicXmlParser.parseBytes(file.readBytes(), file.name, "canon_check")
        val canonicalXml = MusicXmlSerializer.serialize(orig)
        val fromCanonical = MusicXmlParser.parseXmlString(canonicalXml, orig.title, orig.id)

        val e1 = orig.playbackEvents
        val e2 = fromCanonical.playbackEvents
        assertEquals("Canonical MusicXML playbackEvent count must match exactly", e1.size, e2.size)
        var mismatch = 0
        for (i in e1.indices) {
            if (e1[i].midiNumber != e2[i].midiNumber ||
                abs(e1[i].startBeatGlobal - e2[i].startBeatGlobal) > 0.005 ||
                abs(e1[i].durationBeats - e2[i].durationBeats) > 0.01 ||
                e1[i].hand != e2[i].hand
            ) {
                mismatch++
            }
        }
        println("BENCHMARK_CANONICAL_PLAYBACK_EVENTS total=${e1.size} mismatches=$mismatch")
        assertEquals("Expected zero playback event mismatches across canonical MusicXML consumers", 0, mismatch)
    }

    private fun synthesizePianoEvents(
        sr: Int,
        durationSec: Double,
        events: List<Triple<Int, Double, Double>>,
        noiseAmp: Float
    ): FloatArray {
        val n = (durationSec * sr).toInt()
        val buf = FloatArray(n)
        for ((midi, startSec, durSec) in events) {
            val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
            val s0 = (startSec * sr).toInt().coerceAtLeast(0)
            val s1 = ((startSec + durSec) * sr).toInt().coerceAtMost(n)
            for (i in s0 until s1) {
                val t = (i - s0).toDouble() / sr
                val attack = (t / 0.012).coerceIn(0.0, 1.0)
                val decay = exp(-t * 2.6)
                val env = attack * decay
                val sig = 0.55 * sin(2.0 * PI * f0 * t) +
                    0.25 * exp(-t * 3.5) * sin(2.0 * PI * f0 * 2.0 * t) +
                    0.12 * exp(-t * 4.5) * sin(2.0 * PI * f0 * 3.0 * t) +
                    0.06 * exp(-t * 5.5) * sin(2.0 * PI * f0 * 4.0 * t)
                buf[i] += (sig * env).toFloat()
            }
        }
        if (noiseAmp > 0f) {
            val rng = Random(42)
            for (i in buf.indices) {
                buf[i] += (rng.nextFloat() * 2f - 1f) * noiseAmp
            }
        }
        return buf
    }

    private fun buildSimpleGt(title: String, bpm: Int, events: List<Triple<Int, Double, Double>>): ScoreDocument {
        val maxBeat = events.maxOfOrNull { it.second + it.third } ?: 4.0
        val barCount = ceil(maxBeat / 4.0).toInt().coerceAtLeast(1)
        val byBar = Array(barCount) { mutableListOf<ScoreNote>() }
        events.forEachIndexed { idx, (midi, startBeat, dur) ->
            val barIdx = (startBeat / 4.0).toInt().coerceIn(0, barCount - 1)
            val hand = if (midi >= 60) Hand.RIGHT else Hand.LEFT
            val (nt, dot) = NoteType.fromDurationBeats(dur)
            byBar[barIdx].add(
                ScoreNote(
                    id = "gt_$idx",
                    pitch = Pitch.fromMidi(midi),
                    isRest = false,
                    hand = hand,
                    staff = if (hand == Hand.RIGHT) 1 else 2,
                    voice = if (hand == Hand.RIGHT) 1 else 2,
                    startBeatInMeasure = startBeat - barIdx * 4.0,
                    durationBeats = dur,
                    noteType = nt,
                    dotted = dot
                )
            )
        }
        return ScoreDocument(
            id = "gt_$title",
            title = title,
            composer = "Benchmark",
            genre = "Test",
            difficulty = "Custom",
            keySignature = KeySignature(0, "major"),
            timeSignature = TimeSignature(4, 4),
            tempoBpm = bpm,
            measures = byBar.mapIndexed { i, list -> ScoreMeasure(i + 1, list) },
            sourceFormat = ScoreFormat.MUSIC_XML
        )
    }

    private fun wrapAsMxl(entryName: String, xml: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(
                """<?xml version="1.0" encoding="UTF-8"?>
<container><rootfiles><rootfile full-path="$entryName"/></rootfiles></container>""".toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(entryName))
            zos.write(xml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return out.toByteArray()
    }

    private data class PdfPageSpec(
        val stream: String,
        val hasFont: Boolean,
        val hasImage: Boolean,
        val compressStream: Boolean
    )

    private fun buildMinimalPdf(pages: List<PdfPageSpec>): ByteArray {
        val sb = ByteArrayOutputStream()
        fun writeAscii(s: String) = sb.write(s.toByteArray(Charsets.ISO_8859_1))

        writeAscii("%PDF-1.4\n")
        var nextId = 3
        val pageIds = mutableListOf<Int>()
        val pageChunks = mutableListOf<ByteArray>()

        for (spec in pages) {
            val pageId = nextId++
            val contentId = nextId++
            val fontId = if (spec.hasFont) nextId++ else -1
            val imgId = if (spec.hasImage) nextId++ else -1
            pageIds.add(pageId)

            val resParts = mutableListOf<String>()
            if (fontId > 0) resParts.add("/Font << /F1 $fontId 0 R >>")
            if (imgId > 0) resParts.add("/XObject << /Im0 $imgId 0 R >>")
            val pageChunk = ByteArrayOutputStream()
            pageChunk.write(
                "$pageId 0 obj\n<< /Type /Page /Parent 2 0 R /Resources << ${resParts.joinToString(" ")} >> /Contents $contentId 0 R >>\nendobj\n"
                    .toByteArray(Charsets.ISO_8859_1)
            )
            val rawStream = spec.stream.toByteArray(Charsets.ISO_8859_1)
            val streamBytes = if (spec.compressStream) deflateBytes(rawStream) else rawStream
            val filter = if (spec.compressStream) " /Filter /FlateDecode" else ""
            pageChunk.write("$contentId 0 obj\n<< /Length ${streamBytes.size}$filter >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            pageChunk.write(streamBytes)
            pageChunk.write("\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))

            if (fontId > 0) {
                pageChunk.write("$fontId 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n".toByteArray(Charsets.ISO_8859_1))
            }
            if (imgId > 0) {
                pageChunk.write("$imgId 0 obj\n<< /Type /XObject /Subtype /Image /Width 10 /Height 10 /Length 0 >>\nstream\n\nendstream\nendobj\n".toByteArray(Charsets.ISO_8859_1))
            }
            pageChunks.add(pageChunk.toByteArray())
        }

        writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        writeAscii("2 0 obj\n<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>\nendobj\n")
        for (c in pageChunks) sb.write(c)
        writeAscii("%%EOF\n")
        return sb.toByteArray()
    }

    private fun deflateBytes(input: ByteArray): ByteArray {
        val deflater = Deflater()
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            out.write(buf, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }
}
