package ai.engines.pdf

import ai.config.AiTransConfig
import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlParser
import ai.core.musicxml.AiMusicXmlWriter
import ai.core.validation.ScoreValidator
import ai.engines.midi.MidiTranscriptionEngine
import ai.engines.omr.CandidateEngineScore
import ai.engines.omr.CoreOmrEngine
import ai.engines.omr.MultiEngineAdjudicator
import ai.models.ExternalOmrClient
import ai.models.OmrModelRegistry
import ai.preprocessing.GrayImage
import java.io.File

/**
 * Format-specific PDF transcription router:
 * 1. Inspects PDF structure per page (VECTOR / SCANNED / HYBRID) and checks embedded MusicXML/MIDI attachments.
 * 2. Direct lossless parse if embedded MusicXML or MIDI exists.
 * 3. Runs VectorPdfMusicExtractor on VECTOR/HYBRID PDFs (reports exact staff/glyph geometry).
 * 4. Runs optional self-hosted ExternalOmrClient (oemer MIT, Audiveris AGPL-3.0, Clarity-OMR GPL-3.0).
 * 5. Extracts embedded JPEG streams OR invokes caller-supplied Android PdfRenderer rasterizer -> CoreOmrEngine.
 * 6. Adjudicates all real engine candidates with MultiEngineAdjudicator (never blindly merges or fabricates).
 */
class PdfTranscriptionEngine(
    private val config: AiTransConfig = AiTransConfig(),
    private val externalClient: ExternalOmrClient = ExternalOmrClient(config)
) {

    fun transcribe(
        file: File,
        title: String,
        rasterizePages: ((File, Int, Int) -> List<GrayImage>)? = null,
        decodeJpegBytes: ((ByteArray) -> GrayImage?)? = null,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val pdfBytes = file.readBytes()
        onProgress("Analyzing PDF structure...", 8)
        val structure = PdfStructureAnalyzer.analyzeBytes(pdfBytes)
        val diagnostics = mutableListOf<String>()
        val enginesUsed = mutableListOf<EngineExecutionSummary>()
        diagnostics.add(
            "PDF classification: ${structure.dominantKind}, pages=${structure.pageCount}, " +
                "embeddedJpegs=${structure.embeddedJpegCount}, musicFonts=${structure.musicFontsDetected.joinToString(",").ifBlank { "none" }}"
        )

        val sourceKind = when (structure.dominantKind) {
            PdfPageKind.VECTOR -> CanonicalSourceKind.PDF_VECTOR
            PdfPageKind.HYBRID -> CanonicalSourceKind.PDF_HYBRID
            PdfPageKind.SCANNED -> CanonicalSourceKind.PDF_SCANNED
        }

        // Step 1: Embedded lossless MusicXML or MIDI inside the PDF
        val musicXmlAtt = structure.embeddedAttachments.firstOrNull { it.kind == "MUSIC_XML" }
        if (musicXmlAtt != null) {
            val parsed = runCatching {
                AiMusicXmlParser.parseXmlString(String(musicXmlAtt.bytes, Charsets.UTF_8), title, sourceKind = sourceKind)
            }.getOrNull()
            if (parsed != null && parsed.measures.isNotEmpty()) {
                val xml = AiMusicXmlWriter.write(parsed)
                val vr = ScoreValidator.validate(parsed, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
                enginesUsed.add(EngineExecutionSummary("pdf_embedded_musicxml", "Embedded MusicXML", "Lossless", "OK", detail = "${parsed.measures.size} bars"))
                return TranscriptionOutput(parsed, xml, vr, enginesUsed, diagnostics)
            }
        }
        val midiAtt = structure.embeddedAttachments.firstOrNull { it.kind == "MIDI" }
        if (midiAtt != null) {
            val parsed = runCatching {
                MidiTranscriptionEngine.parseBytes(midiAtt.bytes, title).copy(sourceKind = sourceKind)
            }.getOrNull()
            if (parsed != null && parsed.measures.isNotEmpty()) {
                val xml = AiMusicXmlWriter.write(parsed)
                val vr = ScoreValidator.validate(parsed, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
                enginesUsed.add(EngineExecutionSummary("pdf_embedded_midi", "Embedded MIDI", "Lossless", "OK", detail = "${parsed.measures.size} bars"))
                return TranscriptionOutput(parsed, xml, vr, enginesUsed, diagnostics)
            }
        }

        val candidates = mutableListOf<CandidateEngineScore>()

        // Step 2: Vector PDF direct notation extraction when applicable
        if (config.enableVectorPdfDirectParse && structure.dominantKind != PdfPageKind.SCANNED) {
            onProgress("Inspecting vector music streams...", 20)
            val t0 = System.currentTimeMillis()
            val vecRes = VectorPdfMusicExtractor.extract(pdfBytes, structure)
            val elapsed = System.currentTimeMillis() - t0
            diagnostics.addAll(vecRes.diagnostics)
            if (vecRes.score != null && vecRes.score.measures.isNotEmpty()) {
                candidates.add(
                    CandidateEngineScore(
                        OmrModelRegistry.VECTOR_PDF_SMUFL.id,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.displayName,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.license,
                        vecRes.score
                    )
                )
                enginesUsed.add(
                    EngineExecutionSummary(
                        OmrModelRegistry.VECTOR_PDF_SMUFL.id,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.displayName,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.license,
                        "OK", elapsed, "${vecRes.score.measures.size} bars"
                    )
                )
            } else {
                enginesUsed.add(
                    EngineExecutionSummary(
                        OmrModelRegistry.VECTOR_PDF_SMUFL.id,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.displayName,
                        OmrModelRegistry.VECTOR_PDF_SMUFL.license,
                        "PARTIAL", elapsed, "Detected ${vecRes.staves.size} staves; raster OMR fallback used"
                    )
                )
            }
        }

        // Step 3: Self-hosted OMR backend (Audiveris 5.11.0 primary, optional homr/oemer/clarity)
        onProgress("Checking self-hosted OMR backend (Audiveris)...", 30)
        val externalOutcomes = externalClient.runAllConfigured(file, title, sourceKind = sourceKind, onProgress = onProgress)
        for (o in externalOutcomes) {
            enginesUsed.add(o.summary)
            if (o.score != null && o.score.measures.isNotEmpty()) {
                candidates.add(
                    CandidateEngineScore(
                        o.summary.engineId, o.summary.displayName, o.summary.license,
                        o.score.copy(sourceKind = sourceKind)
                    )
                )
            }
        }

        // Step 4: Offline Draft Fallback CV ONLY when no trained/backend OMR engine returned a score
        val hasBackendCandidate = candidates.any { it.engineId in setOf("audiveris", "homr", "score_reader", "clarity_omr") }
        if (!hasBackendCandidate) {
            onProgress("Backend unavailable — running Offline Draft (Fallback CV)...", 52)
            val enableDeskew = structure.dominantKind != PdfPageKind.VECTOR
            val pages: List<GrayImage> = when {
                rasterizePages != null -> {
                    val targetW = if (structure.dominantKind == PdfPageKind.VECTOR) config.vectorPdfTargetWidthPx else config.scannedPdfTargetWidthPx
                    runCatching { rasterizePages(file, targetW, config.maxPdfPages) }.getOrDefault(emptyList())
                }
                decodeJpegBytes != null && structure.embeddedJpegCount > 0 -> {
                    PdfStructureAnalyzer.extractEmbeddedJpegs(pdfBytes)
                        .take(config.maxPdfPages)
                        .mapNotNull { jpg -> runCatching { decodeJpegBytes(jpg) }.getOrNull() }
                }
                else -> emptyList()
            }

            if (pages.isNotEmpty()) {
                onProgress("Running AI/ Core Vision OMR on ${pages.size} page(s)...", 68)
                val t0 = System.currentTimeMillis()
                val (omrScore, omrDiag) = CoreOmrEngine.recognizePages(
                    pages = pages.map { it to enableDeskew },
                    title = title,
                    sourceKind = sourceKind
                )
                val elapsed = System.currentTimeMillis() - t0
                diagnostics.addAll(omrDiag)
                candidates.add(
                    CandidateEngineScore(
                        OmrModelRegistry.SCORE_READER_CORE.id,
                        OmrModelRegistry.SCORE_READER_CORE.displayName,
                        OmrModelRegistry.SCORE_READER_CORE.license,
                        omrScore
                    )
                )
                enginesUsed.add(
                    EngineExecutionSummary(
                        OmrModelRegistry.SCORE_READER_CORE.id,
                        OmrModelRegistry.SCORE_READER_CORE.displayName,
                        OmrModelRegistry.SCORE_READER_CORE.license,
                        "OFFLINE_DRAFT", elapsed, "${omrScore.measures.size} bars, ${omrScore.soundingNoteCount} notes (draft fallback — review required)"
                    )
                )
            } else {
                enginesUsed.add(
                    EngineExecutionSummary(
                        OmrModelRegistry.SCORE_READER_CORE.id,
                        OmrModelRegistry.SCORE_READER_CORE.displayName,
                        OmrModelRegistry.SCORE_READER_CORE.license,
                        "UNAVAILABLE", detail = "No rasterizer or embedded JPEG images available for this PDF"
                    )
                )
                diagnostics.add("No page rasterizer provided and no embedded JPEG images extracted from PDF.")
            }
        }

        // Step 5: Honest output when no candidate succeeded (never fabricate notes!)
        if (candidates.isEmpty()) {
            val emptyScore = CanonicalScore(
                id = "ai_pdf_empty",
                title = title.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "PDF Score" },
                composer = "Unrecognized PDF",
                measures = emptyList(),
                sourceKind = sourceKind,
                sourceEngine = "AI/ PDF Router",
                sourceDetail = "No raster OMR engine decoded notes from this PDF",
                pageCount = structure.pageCount,
                warnings = diagnostics
            )
            val vr = ScoreValidator.validate(emptyScore, checkXmlRoundtrip = false)
            return TranscriptionOutput(emptyScore, AiMusicXmlWriter.write(emptyScore), vr, enginesUsed, diagnostics)
        }

        onProgress("Validating and cross-checking OMR candidates...", 90)
        val adj = MultiEngineAdjudicator.adjudicate(candidates)
        diagnostics.addAll(adj.diagnostics)
        val winner = adj.selectedScore.copy(
            pageCount = maxOf(adj.selectedScore.pageCount, structure.pageCount),
            warnings = diagnostics
        )
        val finalXml = AiMusicXmlWriter.write(winner)
        val finalReport = ScoreValidator.validate(winner, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
            .copy(confidencePercent = adj.confidencePercent, issues = adj.validationIssues)
        onProgress("Completed PDF transcription", 100)
        return TranscriptionOutput(winner, finalXml, finalReport, enginesUsed, diagnostics)
    }
}
