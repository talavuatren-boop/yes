package ai.tests

import ai.config.AiTransConfig
import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlParser
import ai.core.musicxml.AiMusicXmlWriter
import ai.engines.omr.CandidateEngineScore
import ai.engines.omr.MultiEngineAdjudicator
import ai.engines.omr.QualityGateStatus
import ai.models.ExternalOmrClient
import ai.models.OmrModelRegistry
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * Contract & regression suite verifying the repaired AI Trans backend integration,
 * MusicXML writer Root Cause #15 fixes, and strict Adjudicator Quality Gate.
 */
class BackendContractAndQualityGateTest {

    private fun sampleMusicXml(pitchStep: Char = 'C', octave: Int = 4, beats: Int = 4): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes>
                <divisions>1</divisions>
                <key><fifths>-4</fifths><mode>major</mode></key>
                <time><beats>$beats</beats><beat-type>4</beat-type></time>
                <staves>1</staves>
                <clef number="1"><sign>G</sign><line>2</line></clef>
              </attributes>
              <note>
                <pitch><step>$pitchStep</step><alter>-1</alter><octave>$octave</octave></pitch>
                <duration>$beats</duration>
                <voice>1</voice>
                <type>whole</type>
                <staff>1</staff>
              </note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent().replace("\n", "")

    private fun jsonEscape(raw: String): String =
        raw.replace("\\", "\\\\").replace("\"", "\\\"")

    @Test
    fun asyncSubmitAndPollParsesArraySchemaAndNormalizesEngines() {
        val pollCount = AtomicInteger(0)
        val audXml = jsonEscape(sampleMusicXml('A', 4))
        val homrXml = jsonEscape(sampleMusicXml('C', 5))

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/jobs") { ex ->
            when {
                ex.requestMethod == "POST" && ex.requestURI.path == "/api/v1/jobs" -> {
                    // Drain upload body
                    ex.requestBody.readBytes()
                    val resp = """{"job_id":"job_42","status":"queued","poll_url":"/api/v1/jobs/job_42"}""".toByteArray(Charsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(202, resp.size.toLong())
                    ex.responseBody.use { it.write(resp) }
                }
                ex.requestMethod == "GET" && ex.requestURI.path == "/api/v1/jobs/job_42" -> {
                    val n = pollCount.incrementAndGet()
                    val body = when (n) {
                        1 -> """{"job_id":"job_42","status":"queued","progress":15,"stage":"Queued"}"""
                        2 -> """{"job_id":"job_42","status":"running","progress":60,"stage":"Audiveris running"}"""
                        else -> """{
                            "job_id":"job_42",
                            "status":"done",
                            "progress":100,
                            "engines":[
                              {"id":"audiveris","status":"OK","elapsed_ms":1200,"musicxml":"$audXml"},
                              {"id":"homr","status":"OK","elapsed_ms":2400,"musicxml":"$homrXml"}
                            ]
                        }"""
                    }.toByteArray(Charsets.UTF_8)
                    ex.responseHeaders.add("Content-Type", "application/json")
                    ex.sendResponseHeaders(200, body.size.toLong())
                    ex.responseBody.use { it.write(body) }
                }
                else -> ex.sendResponseHeaders(404, -1)
            }
        }
        server.start()
        val tmpFile = File.createTempFile("contract_async", ".png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        try {
            val port = server.address.port
            val client = ExternalOmrClient(
                AiTransConfig(
                    omrBackendUrl = "http://127.0.0.1:$port",
                    enableOptionalHomr = true,
                    enableOptionalOemer = false,
                    httpPollIntervalMs = 100L,
                    httpJobMaxWaitMs = 10_000L
                )
            )
            val progressStages = mutableListOf<String>()
            val outcomes = client.runAllConfigured(tmpFile, "AsyncTest") { stage, _ -> progressStages.add(stage) }

            assertTrue("Expected >= 3 polls for queued->running->done", pollCount.get() >= 3)
            assertTrue("Expected progress callback to receive running stage", progressStages.any { it.contains("Audiveris") })

            val aud = outcomes.first { it.summary.engineId == "audiveris" }
            val homr = outcomes.first { it.summary.engineId == "homr" }
            assertEquals("OK", aud.summary.status)
            assertEquals("OK", homr.summary.status)
            assertEquals(-4, aud.score?.keySignature?.fifths)
            assertEquals('A', aud.score?.measures?.first()?.notes?.first()?.pitch?.step)
            assertEquals('C', homr.score?.measures?.first()?.notes?.first()?.pitch?.step)
        } finally {
            tmpFile.delete()
            server.stop(0)
        }
    }

    @Test
    fun syncFallbackParsesLegacyObjectSchemaAndOemerAlias() {
        val oemerXml = jsonEscape(sampleMusicXml('E', 4))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/jobs") { ex ->
            ex.requestBody.readBytes()
            ex.sendResponseHeaders(404, -1)
        }
        server.createContext("/api/v1/transcribe") { ex ->
            ex.requestBody.readBytes()
            val body = """{
                "engines":{
                  "oemer":{"status":"OK","elapsed_ms":3400,"musicxml":"$oemerXml"},
                  "audiveris":{"status":"ERROR","elapsed_ms":50,"error":"timeout"}
                }
            }""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        val tmpFile = File.createTempFile("contract_sync", ".pdf").apply { writeBytes(byteArrayOf(5, 6, 7)) }
        try {
            val port = server.address.port
            val client = ExternalOmrClient(
                AiTransConfig(
                    omrBackendUrl = "http://127.0.0.1:$port",
                    enableOptionalHomr = false,
                    enableOptionalOemer = true,
                    enableAsyncSubmitPoll = true
                )
            )
            val outcomes = client.runAllConfigured(tmpFile, "SyncFallback")
            val sr = outcomes.firstOrNull { it.summary.engineId == "score_reader" }
            val aud = outcomes.firstOrNull { it.summary.engineId == "audiveris" }
            assertNotNull("oemer alias must normalize to score_reader", sr)
            assertEquals("OK", sr!!.summary.status)
            assertEquals('E', sr.score?.measures?.first()?.notes?.first()?.pitch?.step)
            assertEquals("ERROR", aud?.summary?.status)
            assertTrue(aud?.summary?.detail?.contains("timeout") == true)
        } finally {
            tmpFile.delete()
            server.stop(0)
        }
    }

    @Test
    fun deepHealthCheckNeverReportsReadyWhenWorkerRunProbeFails() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/health/deep") { ex ->
            val body = """{
                "agpl_source_url":"https://github.com/Audiveris/audiveris/tree/5.11.0",
                "engines":[
                  {"id":"audiveris","available":false,"enabled":true,"detail":"probe /run HTTP 500"}
                ]
            }""".toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(503, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val client = ExternalOmrClient(
                AiTransConfig(
                    omrBackendUrl = "http://127.0.0.1:${server.address.port}",
                    enableOptionalHomr = false
                )
            )
            val health = client.checkHealth(probeTranscribe = true)
            assertTrue(health.reachable)
            assertFalse("Failed /run probe must NEVER report anyEngineReady=true", health.anyEngineReady)
            assertEquals("UNAVAILABLE", health.engines.first { it.engineId == "audiveris" }.status)
            assertTrue(health.engines.first { it.engineId == "audiveris" }.detail.contains("500"))
            assertEquals("https://github.com/Audiveris/audiveris/tree/5.11.0", health.agplSourceUrl)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun musicXmlWriterBacksUpActualCursorOnOverflowAndEmitsDetectedOpeningClefs() {
        // Measure 1 overflows 4/4 on Staff 1 (5 quarter beats) -> Staff 2 MUST still start at beat 0!
        val overflowScore = CanonicalScore(
            id = "overflow",
            title = "OverflowBackupTest",
            composer = "Test",
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            measures = listOf(
                CanonicalMeasure(
                    number = 1,
                    clefChanges = mapOf(1 to CanonicalClef.TENOR, 2 to CanonicalClef.BASS),
                    notes = listOf(
                        CanonicalNote("s1_a", CanonicalPitch('C', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 2.0, CanonicalNoteType.HALF),
                        CanonicalNote("s1_b", CanonicalPitch('D', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 2.0, 3.0, CanonicalNoteType.HALF, dotCount = 1),
                        CanonicalNote("s2_a", CanonicalPitch('C', 0, 3), false, CanonicalHand.LEFT, 2, 2, 0.0, 4.0, CanonicalNoteType.WHOLE)
                    )
                )
            )
        )
        val xml = AiMusicXmlWriter.write(overflowScore)
        assertTrue("Writer must emit actual TENOR clef C/4 on staff 1", xml.contains("""<clef number="1"><sign>C</sign><line>4</line></clef>"""))
        assertTrue("Writer must back up actual overflowing cursor (5 * 24 = 120)", xml.contains("""<backup><duration>120</duration></backup>"""))

        val parsed = AiMusicXmlParser.parseXmlString(xml, "OverflowParsed")
        val staff2Note = parsed.measures.first().notes.firstOrNull { it.staff == 2 }
        assertNotNull("Staff 2 note must survive round-trip", staff2Note)
        assertEquals("Staff 2 must start at beat 0.0 even after Staff 1 overflow", 0.0, staff2Note!!.startBeat, 0.01)

        // Single-staff BASS clef check (must not emit hardcoded <staves>2</staves> G/2)
        val singleBass = CanonicalScore(
            id = "single_bass",
            title = "SingleBass",
            composer = "Test",
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            measures = listOf(
                CanonicalMeasure(
                    number = 1,
                    clefChanges = mapOf(1 to CanonicalClef.BASS),
                    notes = listOf(
                        CanonicalNote("b1", CanonicalPitch('G', 0, 2), false, CanonicalHand.LEFT, 1, 1, 0.0, 4.0, CanonicalNoteType.WHOLE)
                    )
                )
            )
        )
        val bassXml = AiMusicXmlWriter.write(singleBass)
        assertTrue("Single-staff BASS must emit <staves>1</staves>", bassXml.contains("<staves>1</staves>"))
        assertTrue("Single-staff BASS must emit F/4 clef on staff 1", bassXml.contains("""<clef number="1"><sign>F</sign><line>4</line></clef>"""))
    }

    @Test
    fun adjudicatorQualityGateBlocksInvalidAndOfflineDraftOutputs() {
        val validBar = CanonicalMeasure(
            number = 1,
            notes = listOf(
                CanonicalNote("n1", CanonicalPitch('C', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 4.0, CanonicalNoteType.WHOLE),
                CanonicalNote("n2", CanonicalPitch('C', 0, 3), false, CanonicalHand.LEFT, 2, 2, 0.0, 4.0, CanonicalNoteType.WHOLE)
            )
        )
        val invalidBar = CanonicalMeasure(
            number = 1,
            notes = listOf(
                CanonicalNote("b1", CanonicalPitch('C', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 2.0, CanonicalNoteType.HALF),
                CanonicalNote("b2", CanonicalPitch('C', 0, 3), false, CanonicalHand.LEFT, 2, 2, 0.0, 1.0, CanonicalNoteType.QUARTER)
            )
        )
        val altValidBar = CanonicalMeasure(
            number = 1,
            notes = listOf(
                CanonicalNote("a1", CanonicalPitch('E', 0, 4), false, CanonicalHand.RIGHT, 1, 1, 0.0, 4.0, CanonicalNoteType.WHOLE),
                CanonicalNote("a2", CanonicalPitch('C', 0, 3), false, CanonicalHand.LEFT, 2, 2, 0.0, 4.0, CanonicalNoteType.WHOLE)
            )
        )

        fun makeScore(id: String, bar: CanonicalMeasure) = CanonicalScore(
            id = id,
            title = id,
            composer = "Test",
            keySignature = CanonicalKeySig(0, "major"),
            timeSignature = CanonicalTimeSig(4, 4),
            measures = listOf(bar)
        )

        // 1. Single invalid backend result -> DRAFT_ONLY_INVALID, confidence <= 35%
        val invalidAdj = MultiEngineAdjudicator.adjudicate(
            listOf(CandidateEngineScore("audiveris", "Audiveris 5.11.0", "AGPL-3.0", makeScore("bad", invalidBar)))
        )
        assertEquals(QualityGateStatus.DRAFT_ONLY_INVALID, invalidAdj.qualityGateStatus)
        assertTrue("0 valid bars must cap confidence <= 35%", invalidAdj.confidencePercent <= 35)
        assertTrue(invalidAdj.validationIssues.any { it.code == "QUALITY_GATE_REJECTED" })

        // 2. Offline Draft CV even with valid rhythm -> DRAFT_ONLY_INVALID, confidence <= 45%
        val draftAdj = MultiEngineAdjudicator.adjudicate(
            listOf(CandidateEngineScore(OmrModelRegistry.SCORE_READER_CORE.id, "Offline Draft (Fallback CV)", "First-party", makeScore("cv", validBar)))
        )
        assertEquals(QualityGateStatus.DRAFT_ONLY_INVALID, draftAdj.qualityGateStatus)
        assertTrue("Offline Draft CV must cap confidence <= 45%", draftAdj.confidencePercent <= 45)
        assertTrue(draftAdj.validationIssues.any { it.code == "OFFLINE_DRAFT_FALLBACK" })

        // 3. Valid Audiveris + Offline Draft CV -> Audiveris wins
        val preferBackend = MultiEngineAdjudicator.adjudicate(
            listOf(
                CandidateEngineScore(OmrModelRegistry.SCORE_READER_CORE.id, "Offline Draft (Fallback CV)", "First-party", makeScore("cv", validBar)),
                CandidateEngineScore("audiveris", "Audiveris 5.11.0", "AGPL-3.0", makeScore("aud", altValidBar))
            )
        )
        assertEquals("audiveris", preferBackend.selectedEngineId)
        assertEquals(QualityGateStatus.REVIEW_REQUIRED, preferBackend.qualityGateStatus)
        assertTrue(preferBackend.validationIssues.any { it.code == "ENGINE_DISAGREEMENT" })
        assertTrue("Disagreement must cap confidence <= 75%", preferBackend.confidencePercent <= 75)

        // 4. Clean single Audiveris matching time signature & round-trip -> VERIFIED
        val verifiedAdj = MultiEngineAdjudicator.adjudicate(
            listOf(CandidateEngineScore("audiveris", "Audiveris 5.11.0", "AGPL-3.0", makeScore("ok", validBar)))
        )
        assertEquals(QualityGateStatus.VERIFIED, verifiedAdj.qualityGateStatus)
    }
}
