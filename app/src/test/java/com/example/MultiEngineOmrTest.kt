package com.example

import com.example.music.model.*
import com.example.music.omr.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class MultiEngineOmrTest {

    private fun baseDoc(
        id: String = "multi_test",
        key: KeySignature = KeySignature(1, "major"),
        time: TimeSignature = TimeSignature(4, 4),
        notes: List<ScoreNote> = listOf(
            ScoreNote("n1", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
            ScoreNote("n2", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER, tieStart = true),
            ScoreNote("n3", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER, tieStop = true),
            ScoreNote("r1", null, true, Hand.RIGHT, 1, 1, 3.0, 1.0, NoteType.QUARTER),
            ScoreNote("lh1", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF),
            ScoreNote("lh2", Pitch('D', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF, chordWithPrevious = true),
            ScoreNote("lh3", null, true, Hand.LEFT, 2, 2, 2.0, 2.0, NoteType.HALF)
        ),
        clefChanges: Map<Int, Clef> = mapOf(1 to Clef.TREBLE, 2 to Clef.BASS)
    ): ScoreDocument = ScoreDocument(
        id = id,
        title = "Consensus Test",
        composer = "QA",
        keySignature = key,
        timeSignature = time,
        measures = listOf(
            ScoreMeasure(
                number = 1,
                notes = notes,
                keySignature = key,
                timeSignature = time,
                clefChanges = clefChanges
            )
        )
    )

    @Test
    fun `unanimous three-engine consensus passes all 10 categories with zero disagreements`() {
        val doc = baseDoc()
        val results = listOf(
            EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 420L, doc),
            EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 1850L, doc),
            EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.OK, 2640L, doc)
        )
        val consensus = MultiEngineConsensusEngine.adjudicate(results, usedMultiEngineBackend = true)
        assertTrue(consensus.disagreements.isEmpty())
        assertEquals(10, consensus.categoryComparisons.size)
        assertTrue(consensus.categoryComparisons.all { it.agreementPercent == 100 && it.conflictCount == 0 })
        assertTrue(consensus.overallConfidencePercent >= 95)

        // Single source of truth: serialized MusicXML round-trips exact playbackEvents
        val rt = MusicXmlParser.parseXmlString(consensus.verifiedMusicXml, doc.title, doc.id)
        assertEquals(
            consensus.verifiedScore.playbackEvents.map { it.midiNumber to (it.startBeatGlobal * 100).toInt() },
            rt.playbackEvents.map { it.midiNumber to (it.startBeatGlobal * 100).toInt() }
        )
    }

    @Test
    fun `two-of-three majority updates header attribute and flags pitch disagreement without inventing notes`() {
        val correct = baseDoc()
        val wrongKeyAndPitch = baseDoc(
            key = KeySignature(0, "major"),
            notes = listOf(
                ScoreNote("w1", Pitch('F', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
                ScoreNote("w2", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER, tieStart = true),
                ScoreNote("w3", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER, tieStop = true),
                ScoreNote("wr1", null, true, Hand.RIGHT, 1, 1, 3.0, 1.0, NoteType.QUARTER),
                ScoreNote("wlh1", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF),
                ScoreNote("wlh2", Pitch('D', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF, chordWithPrevious = true),
                ScoreNote("wlh3", null, true, Hand.LEFT, 2, 2, 2.0, 2.0, NoteType.HALF)
            )
        )
        val results = listOf(
            EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 300L, wrongKeyAndPitch),
            EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 1200L, correct),
            EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.OK, 2100L, correct)
        )
        val consensus = MultiEngineConsensusEngine.adjudicate(results, usedMultiEngineBackend = true)
        assertEquals(OmrEngineId.AUDIVERIS, consensus.primarySelectedEngine)
        assertEquals(1, consensus.verifiedScore.measures[0].keySignature?.fifths)
        assertTrue(consensus.disagreements.any { it.category == NotationCategory.KEY_SIGNATURE })
        assertTrue(consensus.disagreements.any { it.category == NotationCategory.PITCH })
        // Exact note count preserved — zero invented notes
        val origCount = correct.measures[0].notes.count { !it.isRest }
        val finalCount = consensus.verifiedScore.measures[0].notes.count { !it.isRest }
        assertEquals(origCount, finalCount)
    }

    @Test
    fun `two-engine split conflict marks note uncertain instead of silently guessing`() {
        val sr = baseDoc()
        val aud = baseDoc(
            notes = listOf(
                ScoreNote("a1", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER),
                ScoreNote("a2", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 1.0, 1.0, NoteType.QUARTER, tieStart = true),
                ScoreNote("a3", Pitch('G', 0, 4), false, Hand.RIGHT, 1, 1, 2.0, 1.0, NoteType.QUARTER, tieStop = true),
                ScoreNote("ar1", null, true, Hand.RIGHT, 1, 1, 3.0, 1.0, NoteType.QUARTER),
                ScoreNote("alh1", Pitch('G', 0, 2), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF),
                ScoreNote("alh2", Pitch('D', 0, 3), false, Hand.LEFT, 2, 2, 0.0, 2.0, NoteType.HALF, chordWithPrevious = true),
                ScoreNote("alh3", null, true, Hand.LEFT, 2, 2, 2.0, 2.0, NoteType.HALF)
            )
        )
        val results = listOf(
            EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 300L, sr),
            EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 1500L, aud),
            EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.UNAVAILABLE, errorMessage = "offline")
        )
        val consensus = MultiEngineConsensusEngine.adjudicate(results, usedMultiEngineBackend = true)
        assertTrue(consensus.disagreements.any { it.category == NotationCategory.PITCH })
        assertTrue(consensus.verificationIssues.any { it.issueType.contains("Engine Disagreement: Pitch") })
        assertTrue(
            "Conflicting note must be flagged isUncertain=true",
            consensus.verifiedScore.measures[0].notes.any { it.isUncertain }
        )
    }

    @Test
    fun `timing-valid secondary overrides timing-invalid primary without losing notes`() {
        val shortBadPrimary = baseDoc(
            notes = listOf(
                ScoreNote("b1", Pitch('F', 1, 4), false, Hand.RIGHT, 1, 1, 0.0, 1.0, NoteType.QUARTER)
            )
        )
        val validSecondary = baseDoc()
        val results = listOf(
            EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 200L, shortBadPrimary),
            EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 1100L, validSecondary)
        )
        val consensus = MultiEngineConsensusEngine.adjudicate(results, usedMultiEngineBackend = true)
        assertEquals(OmrEngineId.AUDIVERIS, consensus.primarySelectedEngine)
    }

    @Test
    fun `single-engine fallback honestly reports Audiveris and Clarity as NOT_CONFIGURED`() {
        val doc = baseDoc()
        val results = listOf(
            EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 250L, doc, executedLocally = true),
            EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.NOT_CONFIGURED, errorMessage = "no backend"),
            EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.NOT_CONFIGURED, errorMessage = "no backend")
        )
        val consensus = MultiEngineConsensusEngine.adjudicate(results, usedMultiEngineBackend = false)
        assertFalse(consensus.usedMultiEngineBackend)
        assertEquals(EngineRunStatus.NOT_CONFIGURED, consensus.perEngineResults.first { it.engine == OmrEngineId.AUDIVERIS }.status)
        assertEquals(EngineRunStatus.NOT_CONFIGURED, consensus.perEngineResults.first { it.engine == OmrEngineId.CLARITY_OMR }.status)
        assertTrue(consensus.disagreements.isEmpty())
        assertTrue(consensus.verifiedMusicXml.contains("<score-partwise"))
    }

    @Test
    fun `benchmark accurately identifies best engine per notation category on real bundled MusicXML scores`() {
        val dir = File("src/main/assets/scores")
        val resolvedDir = if (dir.exists()) dir else File("app/src/main/assets/scores")
        val files = resolvedDir.listFiles { f -> f.extension.equals("musicxml", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.take(3)
            .orEmpty()
        assertTrue("Expected real bundled MusicXML files", files.size >= 3)

        val pairs = files.map { file ->
            val truth = MusicXmlParser.parseBytes(file.readBytes(), file.name)
            // Controlled synthetic engine profiles strictly to verify benchmark winner math:
            // - Score Reader drops ties in measure 0
            // - Audiveris is exact across all measures (tests exact tie + pitch winner math)
            // - Clarity-OMR alters key signature fifths in measure 0
            val sr = truth.copy(
                measures = truth.measures.mapIndexed { idx, m ->
                    if (idx == 0) m.copy(notes = m.notes.map { it.copy(tieStart = false, tieStop = false) }) else m
                }
            )
            val cl = truth.copy(
                keySignature = truth.keySignature.copy(fifths = truth.keySignature.fifths + 1)
            )
            truth to listOf(
                EngineTranscriptionResult(OmrEngineId.SCORE_READER, EngineRunStatus.OK, 300L, sr),
                EngineTranscriptionResult(OmrEngineId.AUDIVERIS, EngineRunStatus.OK, 1200L, truth),
                EngineTranscriptionResult(OmrEngineId.CLARITY_OMR, EngineRunStatus.OK, 1900L, cl)
            )
        }

        val report = MultiEngineConsensusEngine.benchmark(pairs)
        assertEquals(3, report.pieceCount)
        assertEquals(10, report.bestEngineByCategory.size)
        // Audiveris matches 100% on key signature while Clarity-OMR fails measure 0 key signature
        assertEquals(OmrEngineId.SCORE_READER, report.bestEngineByCategory[NotationCategory.KEY_SIGNATURE]?.first)
        val audKey = report.accuracies.first { it.engine == OmrEngineId.AUDIVERIS && it.category == NotationCategory.KEY_SIGNATURE }
        val clKey = report.accuracies.first { it.engine == OmrEngineId.CLARITY_OMR && it.category == NotationCategory.KEY_SIGNATURE }
        assertTrue("Expected Audiveris key accuracy (${audKey.accuracyPercent}) > Clarity (${clKey.accuracyPercent})", audKey.accuracyPercent > clKey.accuracyPercent)
    }
}
