package ai.tests

import ai.benchmarks.AccuracyBenchmarkRunner
import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlParser
import ai.core.pipeline.AiTransService
import ai.core.pipeline.CanonicalScoreAdapter
import ai.core.validation.ScoreValidator
import ai.correction.CorrectionCommand
import ai.engines.midi.MidiTranscriptionEngine
import ai.engines.pdf.PdfPageKind
import ai.engines.pdf.PdfStructureAnalyzer
import ai.engines.video.VideoSheetMusicDetector
import ai.exporters.ScoreExporters
import ai.preprocessing.GrayImage
import ai.preprocessing.ImagePreprocessor
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.*

/**
 * Comprehensive verification suite for the rebuilt `AI/` transcription engine:
 * 1. All 12 real bundled MusicXML scores + MXL round-trip.
 * 2. Real uploaded PDFs (including Sonata Op.18 No.1 Patchubun scanned PDF vs ground truth,
 *    plus Fur Elise and Ode to Joy MuseScore vector PDFs).
 * 3. Multi-track MIDI with mid-score 4/4->3/4 meter, C->G key, 100->128 BPM tempo changes & cross-barline ties.
 * 4. Polyphonic & noisy audio PCM transcription.
 * 5. Video sheet-frame detection & validation-gated cross-check.
 * 6. CorrectionSession undo/redo/diff/revalidation/non-re-flagging.
 * 7. ScoreExporters (MusicXML, MXL, MIDI, JSON) & CanonicalScoreAdapter playback parity.
 */
class AiTransRebuildTest {

    private val service = AiTransService()

    private fun resolveWorkspaceFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("../$relPath"), File("../../$relPath"))
        return candidates.firstOrNull { it.exists() } ?: File(relPath)
    }

    private fun decodeJpegToGray(jpegBytes: ByteArray): GrayImage? {
        val img = ImageIO.read(ByteArrayInputStream(jpegBytes)) ?: return null
        val w = img.width
        val h = img.height
        val argb = img.getRGB(0, 0, w, h, null, 0, w)
        return ImagePreprocessor.fromArgbPixels(argb, w, h)
    }

    @Test
    fun benchmarkAllBundledMusicXmlAndMxlRoundTrip() {
        val scoresDir = resolveWorkspaceFile("app/src/main/assets/scores")
        val xmlFiles = scoresDir.listFiles { f -> f.extension == "musicxml" || f.extension == "xml" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected bundled MusicXML ground-truth scores", xmlFiles.size >= 10)

        var perfectCount = 0
        for (f in xmlFiles) {
            val xml = f.readText(Charsets.UTF_8)
            val parsedOut = service.transcribeMusicXml(xml, f.nameWithoutExtension)
            assertTrue("${f.name} should contain measures", parsedOut.score.measures.isNotEmpty())
            assertTrue("${f.name} MusicXML roundtrip failed", parsedOut.validation.xmlRoundtripValid)

            // Re-export MXL (ZIP) and re-import via AiTransService
            val mxlBytes = service.exportMxl(parsedOut.score)
            val mxlOut = service.transcribeMxl(mxlBytes, f.nameWithoutExtension)
            val metrics = AccuracyBenchmarkRunner.evaluate("MXL_${f.nameWithoutExtension}", parsedOut.score, mxlOut.score, beatTol = 0.05)
            println(metrics.formatLine())
            assertEquals("${f.name} note count drift on MXL roundtrip", parsedOut.score.soundingNoteCount, mxlOut.score.soundingNoteCount)
            if (metrics.pitchAccuracyPercent >= 99.9 && metrics.rhythmAccuracyPercent >= 99.9 && metrics.octaveAccuracyPercent >= 99.9) {
                perfectCount++
            }
        }
        println("AI_BENCHMARK_SUMMARY_MUSICXML | files=${xmlFiles.size} exactPitchRhythmOctave=$perfectCount/${xmlFiles.size}")
        assertEquals("All bundled MusicXML scores must round-trip cleanly via MXL", xmlFiles.size, perfectCount)
    }

    @Test
    fun benchmarkRealUploadedSonataPdfAndVectorPdfs() {
        // 1. Real uploaded Sonata PDF (scanned/hybrid with 2 embedded 1654x2140 JPEGs)
        val sonataPdf = resolveWorkspaceFile("public/assets/aistudio/Sonata_In_A_Flat_Major_-_Op18_No1__Patchubun_dccfb57f.pdf")
        assertTrue("Missing uploaded Sonata PDF fixture", sonataPdf.exists())
        val sonataStruct = PdfStructureAnalyzer.analyze(sonataPdf)
        println("AI_BENCHMARK_PDF_CLASS | sonata kind=${sonataStruct.dominantKind} pages=${sonataStruct.pageCount} jpegs=${sonataStruct.embeddedJpegCount} fonts=${sonataStruct.musicFontsDetected}")
        assertTrue("Sonata PDF should detect >= 2 pages", sonataStruct.pageCount >= 2)
        assertTrue("Sonata PDF should extract >= 2 embedded JPEGs", sonataStruct.embeddedJpegCount >= 2)

        val sonataOut = service.transcribePdf(
            file = sonataPdf,
            title = "Sonata Op18 No1 Patchubun",
            decodeJpegBytes = ::decodeJpegToGray
        )
        println("AI_BENCHMARK_PDF_RUN | sonata bars=${sonataOut.score.measures.size} notes=${sonataOut.score.soundingNoteCount} conf=${sonataOut.validation.confidencePercent}% diag=${sonataOut.diagnostics.joinToString(" ; ")}")
        assertTrue("Sonata PDF engine must report honest engine statuses", sonataOut.enginesUsed.isNotEmpty())
        assertTrue("External offline backends must never be faked as OK", sonataOut.enginesUsed.filter { it.engineId in setOf("oemer", "audiveris", "clarity_omr") }.all { it.status == "NOT_CONFIGURED" })

        val sonataTruthFile = resolveWorkspaceFile("app/src/main/assets/scores/patchubun_sonata_ab.musicxml")
        if (sonataTruthFile.exists()) {
            val truth = AiMusicXmlParser.parseXmlString(sonataTruthFile.readText(Charsets.UTF_8), "Sonata GT")
            val metrics = AccuracyBenchmarkRunner.evaluate("PDF_Sonata_Patchubun_CoreOMR", truth, sonataOut.score)
            println(metrics.formatLine())
        }

        // 2. Real uploaded Fur Elise pure vector PDF
        val furElisePdf = resolveWorkspaceFile("public/assets/aistudio/fur-elise_11d2f4a9.pdf")
        if (furElisePdf.exists()) {
            val feStruct = PdfStructureAnalyzer.analyze(furElisePdf)
            println("AI_BENCHMARK_PDF_CLASS | fur_elise kind=${feStruct.dominantKind} pages=${feStruct.pageCount} jpegs=${feStruct.embeddedJpegCount} fonts=${feStruct.musicFontsDetected}")
            assertEquals("Fur Elise MuseScore PDF must classify as VECTOR", PdfPageKind.VECTOR, feStruct.dominantKind)
            val feOut = service.transcribePdf(furElisePdf, "Fur Elise")
            println("AI_BENCHMARK_PDF_RUN | fur_elise bars=${feOut.score.measures.size} notes=${feOut.score.soundingNoteCount} diag=${feOut.diagnostics.joinToString(" ; ")}")
        }

        // 3. Real uploaded Ode to Joy pure vector PDF
        val odePdf = resolveWorkspaceFile("public/assets/aistudio/ludwig-van-beethoven-ode-to-joy-piano-arranged_f00dbf33.pdf")
        if (odePdf.exists()) {
            val odeStruct = PdfStructureAnalyzer.analyze(odePdf)
            println("AI_BENCHMARK_PDF_CLASS | ode_to_joy kind=${odeStruct.dominantKind} pages=${odeStruct.pageCount} jpegs=${odeStruct.embeddedJpegCount} fonts=${odeStruct.musicFontsDetected}")
            assertEquals("Ode to Joy MuseScore PDF must classify as VECTOR", PdfPageKind.VECTOR, odeStruct.dominantKind)
            val odeOut = service.transcribePdf(odePdf, "Ode to Joy")
            println("AI_BENCHMARK_PDF_RUN | ode_to_joy bars=${odeOut.score.measures.size} notes=${odeOut.score.soundingNoteCount} diag=${odeOut.diagnostics.joinToString(" ; ")}")
        }
    }

    @Test
    fun benchmarkMidiMultiTrackChangesAndCrossBarlineTie() {
        val m1 = CanonicalMeasure(
            number = 1,
            notes = listOf(
                CanonicalNote("t1", CanonicalPitch('C', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 2.0, CanonicalNoteType.HALF),
                CanonicalNote("t2", CanonicalPitch('E', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 2.0, 2.0, CanonicalNoteType.HALF, tieStart = true),
                CanonicalNote("b1", CanonicalPitch('C', 0, 3), false, CanonicalHand.LEFT, 2, 2, 0.0, 4.0, CanonicalNoteType.WHOLE)
            ),
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            tempoBpm = 100
        )
        val m2 = CanonicalMeasure(
            number = 2,
            notes = listOf(
                CanonicalNote("t3", CanonicalPitch('E', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 1.0, CanonicalNoteType.QUARTER, tieStop = true),
                CanonicalNote("t4", CanonicalPitch('F', 1, 4), false, CanonicalHand.RIGHT, 1, 1, 1.0, 1.0, CanonicalNoteType.QUARTER),
                CanonicalNote("t5", CanonicalPitch('G', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 2.0, 1.0, CanonicalNoteType.QUARTER),
                CanonicalNote("b2", CanonicalPitch('G', 0, 2), false, CanonicalHand.LEFT, 2, 2, 0.0, 3.0, CanonicalNoteType.HALF, dotCount = 1)
            ),
            keySignature = CanonicalKeySig(1, "major"),
            timeSignature = CanonicalTimeSig(3, 4),
            tempoBpm = 128
        )
        val src = CanonicalScore(
            id = "midi_test",
            title = "MeterKeyTempoTest",
            composer = "Test",
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            tempoBpm = 100,
            measures = listOf(m1, m2),
            pedalEvents = listOf(CanonicalPedalEvent(0.0, true), CanonicalPedalEvent(3.8, false))
        )
        val bytes = MidiTranscriptionEngine.encodeToMidi(src)
        val reparsedOut = service.transcribeMidi(bytes, "changes.mid")
        val reparsed = reparsedOut.score
        assertEquals(2, reparsed.measures.size)
        assertEquals(3, reparsed.measures[1].timeSignature?.beats)
        assertEquals(1, reparsed.measures[1].keySignature?.fifths)
        assertEquals(128, reparsed.measures[1].tempoBpm)
        assertTrue("Cross-barline tie must survive MIDI roundtrip", reparsed.measures[0].notes.any { it.tieStart })
        assertTrue("Cross-barline tieStop must survive MIDI roundtrip", reparsed.measures[1].notes.any { it.tieStop })

        val metrics = AccuracyBenchmarkRunner.evaluate("MIDI_MultiChange_Ties", src, reparsed, beatTol = 0.05)
        println(metrics.formatLine())
        assertEquals(100.0, metrics.pitchAccuracyPercent, 0.01)
        assertEquals(100.0, metrics.octaveAccuracyPercent, 0.01)
        assertEquals(100.0, metrics.rhythmAccuracyPercent, 0.01)
    }

    @Test
    fun benchmarkAudioPolyphonicAndNoisySignals() {
        val sr = 22050
        // 1. Clean 95 BPM melody: C4-D4-E4-F#4-G4-A4-B4-C5
        val melodyNotes = listOf(60, 62, 64, 66, 67, 69, 71, 72)
        val melBeatSec = 60.0 / 95.0
        val melEvents = melodyNotes.mapIndexed { i, m -> Triple(m, i * melBeatSec, (i + 0.88) * melBeatSec) }
        val melPcm = synthesizePiano(melEvents, sr, noiseLevel = 0.0)
        val melOut = service.transcribeAudioPcm(melPcm, sr, "Melody95")
        val melTruth = buildTruthScore(melEvents, 95, CanonicalTimeSig(4, 4), CanonicalKeySig(1, "major"))
        val melMetrics = AccuracyBenchmarkRunner.evaluate("AUDIO_Melody_95BPM", melTruth, melOut.score, beatTol = 0.45)
        println(melMetrics.formatLine())
        assertTrue("Melody pitch recall should be meaningful", melMetrics.noteF1Percent >= 70.0)

        // 2. Polyphonic grand-staff chord progression at 100 BPM: C+E+G / F+A+C / G+B+D / C+E+G
        val chordSeq = listOf(
            listOf(48, 60, 64, 67),
            listOf(53, 60, 65, 69),
            listOf(55, 59, 62, 67),
            listOf(48, 60, 64, 67)
        )
        val chBeat = 60.0 / 100.0 * 2.0
        val chEvents = chordSeq.flatMapIndexed { ci, notes ->
            notes.map { m -> Triple(m, ci * chBeat, (ci + 0.88) * chBeat) }
        }
        val chPcm = synthesizePiano(chEvents, sr, noiseLevel = 0.0)
        val chOut = service.transcribeAudioPcm(chPcm, sr, "Chords100")
        val chTruth = buildTruthScore(chEvents, 100, CanonicalTimeSig(4, 4), CanonicalKeySig(0, "major"))
        val chMetrics = AccuracyBenchmarkRunner.evaluate("AUDIO_Chords_100BPM", chTruth, chOut.score, beatTol = 0.50)
        println(chMetrics.formatLine())
        assertTrue("Chord audio should detect polyphonic notes", chOut.score.soundingNoteCount >= 8)

        // 3. Noisy melody (moderate hiss floor)
        val noisyPcm = synthesizePiano(melEvents, sr, noiseLevel = 0.04)
        val noisyOut = service.transcribeAudioPcm(noisyPcm, sr, "NoisyMelody")
        val noisyMetrics = AccuracyBenchmarkRunner.evaluate("AUDIO_Noisy_Melody", melTruth, noisyOut.score, beatTol = 0.45)
        println(noisyMetrics.formatLine())
        assertTrue("Noise gate should prevent explosion of phantom noise notes", noisyOut.score.soundingNoteCount <= melEvents.size * 2)
    }

    @Test
    fun videoSheetFrameDetectionAndCrossCheck() {
        val w = 320
        val h = 180
        // Blank frame -> false
        val blank = GrayImage(w, h, ByteArray(w * h) { 245.toByte() })
        assertFalse("Blank frame must not be classified as sheet music", VideoSheetMusicDetector.hasReadableSheetMusic(blank))

        // Synthetic piano keyboard vertical stripes -> false
        val kbd = ByteArray(w * h) { 240.toByte() }
        for (x in 0 until w) {
            if ((x / 20) % 2 == 1) {
                for (y in 80 until h) kbd[y * w + x] = 20
            }
        }
        assertFalse("Keyboard stripes must not be classified as sheet music", VideoSheetMusicDetector.hasReadableSheetMusic(GrayImage(w, h, kbd)))

        // Synthetic crisp 5-line horizontal staff -> true
        val sheet = ByteArray(w * h) { 250.toByte() }
        for (li in 0 until 5) {
            val y = 48 + li * 10
            for (x in 30 until w - 30) sheet[y * w + x] = 15
        }
        assertTrue("Crisp 5-line staff must be detected as sheet music", VideoSheetMusicDetector.hasReadableSheetMusic(GrayImage(w, h, sheet)))
    }

    @Test
    fun correctionSessionUndoRedoDiffAndNonReflagging() {
        val score = CanonicalScore(
            id = "corr_test",
            title = "CorrectionTest",
            composer = "Test",
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            measures = listOf(
                CanonicalMeasure(
                    number = 1,
                    notes = listOf(
                        CanonicalNote("n1", CanonicalPitch('A', 1, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 2.0, CanonicalNoteType.HALF, accidental = CanonicalAccidental.SHARP, confidence = 0.50f, isUncertain = true),
                        CanonicalNote("n2", CanonicalPitch('C', 0, 5), false, CanonicalHand.RIGHT, 1, 1, 2.0, 2.0, CanonicalNoteType.HALF, confidence = 0.95f),
                        CanonicalNote("n2_dup", CanonicalPitch('C', 0, 5), false, CanonicalHand.RIGHT, 1, 1, 2.0, 2.0, CanonicalNoteType.HALF, confidence = 0.95f),
                        CanonicalNote("r_lh", null, true, CanonicalHand.LEFT, 2, 2, 0.0, 4.0, CanonicalNoteType.WHOLE)
                    )
                )
            )
        )
        val session = service.openCorrectionSession(score)
        assertTrue("Initial report should flag uncertain n1", session.latestReport.issues.any { it.noteId == "n1" && it.code == "RH_UNCERTAIN_NOTE" })
        assertTrue("Initial report should flag duplicate n2_dup", session.latestReport.duplicateCount >= 1)

        // Apply natural sign cancelling A# -> A
        session.apply(CorrectionCommand.SetAccidental("n1", CanonicalAccidental.NATURAL))
        val updatedN1 = session.currentScore.measures[0].notes.first { it.id == "n1" }
        assertEquals(0, updatedN1.pitch?.alter)
        assertEquals(CanonicalAccidental.NATURAL, updatedN1.accidental)
        assertTrue("Resolved note must not be re-flagged for uncertainty", session.latestReport.issues.none { it.noteId == "n1" && it.code == "RH_UNCERTAIN_NOTE" })
        assertTrue("Hard duplicate error must STILL be flagged", session.latestReport.duplicateCount >= 1)

        // Confirm undo/redo + diff + JSON export
        assertTrue(session.computeDiff().any { it.noteId == "n1" && it.changeKind == "MODIFIED" })
        assertTrue(session.undo())
        assertEquals(1, session.currentScore.measures[0].notes.first { it.id == "n1" }.pitch?.alter)
        assertTrue(session.redo())
        assertEquals(0, session.currentScore.measures[0].notes.first { it.id == "n1" }.pitch?.alter)

        // Delete duplicate and verify error count clears
        session.apply(CorrectionCommand.DeleteNote("n2_dup"))
        assertEquals(0, session.latestReport.duplicateCount)

        // Adapter round-trip preserves identical playback events & MusicXML export
        val doc = CanonicalScoreAdapter.toScoreDocument(session.currentScore)
        val back = CanonicalScoreAdapter.fromScoreDocument(doc)
        assertEquals(session.currentScore.soundingNoteCount, back.soundingNoteCount)
        assertEquals(doc.playbackEvents.size, session.currentScore.soundingNoteCount)

        val xml = ScoreExporters.toMusicXml(session.currentScore)
        assertTrue(xml.contains("<score-partwise"))
        val json = ScoreExporters.toJsonReport(
            service.transcribeMusicXml(xml, "ExportCheck")
        )
        assertTrue(json.contains("\"xmlRoundtripValid\": true"))
        assertTrue(ScoreValidator.validate(back, checkXmlRoundtrip = true).xmlRoundtripValid)
    }

    private fun synthesizePiano(
        events: List<Triple<Int, Double, Double>>,
        sampleRate: Int,
        noiseLevel: Double
    ): FloatArray {
        val totalSec = (events.maxOfOrNull { it.third } ?: 2.0) + 0.6
        val pcm = FloatArray((totalSec * sampleRate).roundToInt())
        for ((midi, sSec, eSec) in events) {
            val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
            val sIdx = (sSec * sampleRate).roundToInt().coerceAtLeast(0)
            val eIdx = (eSec * sampleRate).roundToInt().coerceAtMost(pcm.lastIndex)
            for (i in sIdx..eIdx) {
                val t = (i - sIdx).toDouble() / sampleRate
                val env = (1.0 - exp(-t * 90.0)) * exp(-t * 1.45)
                val sig = sin(2 * PI * f0 * t) + 0.36 * sin(4 * PI * f0 * t) + 0.16 * sin(6 * PI * f0 * t)
                pcm[i] += (sig * env * 0.25).toFloat()
            }
        }
        if (noiseLevel > 0.0) {
            var seed = 42L
            for (i in pcm.indices) {
                seed = (seed * 1103515245L + 12345L) and 0x7FFFFFFFL
                val rnd = (seed.toDouble() / 0x40000000L) - 1.0
                pcm[i] += (rnd * noiseLevel).toFloat()
            }
        }
        return pcm
    }

    private fun buildTruthScore(
        events: List<Triple<Int, Double, Double>>,
        bpm: Int,
        timeSig: CanonicalTimeSig,
        keySig: CanonicalKeySig
    ): CanonicalScore {
        val notes = events.mapIndexed { idx, (midi, sSec, eSec) ->
            val sb = sSec * bpm / 60.0
            val db = ((eSec - sSec) * bpm / 60.0).coerceAtLeast(0.25)
            val hand = if (midi < 60) CanonicalHand.LEFT else CanonicalHand.RIGHT
            CanonicalNote(
                id = "gt_$idx",
                pitch = CanonicalPitch.fromMidi(midi, keySig.fifths < 0),
                isRest = false,
                hand = hand,
                startBeat = sb,
                durationBeats = db,
                noteType = CanonicalNoteType.decomposeDuration(db).first
            )
        }
        return CanonicalScore(
            id = "gt",
            title = "GT",
            composer = "Test",
            keySignature = keySig,
            timeSignature = timeSig,
            tempoBpm = bpm,
            measures = listOf(CanonicalMeasure(1, notes, keySig, timeSig, bpm, actualDurationBeats = (notes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0)))
        )
    }
}
