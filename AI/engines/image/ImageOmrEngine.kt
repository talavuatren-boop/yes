package ai.engines.image

import ai.config.AiTransConfig
import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlWriter
import ai.core.validation.ScoreValidator
import ai.engines.omr.CandidateEngineScore
import ai.engines.omr.CoreOmrEngine
import ai.engines.omr.MultiEngineAdjudicator
import ai.models.ExternalOmrClient
import ai.models.OmrModelRegistry
import ai.preprocessing.GrayImage
import java.io.File

/**
 * Format-specific image OMR engine for PNG, JPG, and WebP sheet-music photographs or scans.
 * Always keeps external self-hosted engines (oemer, Audiveris, Clarity-OMR) optional and honest.
 */
class ImageOmrEngine(
    private val config: AiTransConfig = AiTransConfig(),
    private val externalClient: ExternalOmrClient = ExternalOmrClient(config)
) {

    fun transcribe(
        file: File,
        title: String,
        grayImage: GrayImage,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val candidates = mutableListOf<CandidateEngineScore>()
        val enginesUsed = mutableListOf<EngineExecutionSummary>()
        val diagnostics = mutableListOf<String>()

        onProgress("Checking self-hosted OMR engines...", 18)
        for (o in externalClient.runAllConfigured(file, title)) {
            enginesUsed.add(o.summary)
            if (o.score != null && o.score.measures.isNotEmpty()) {
                candidates.add(
                    CandidateEngineScore(
                        o.summary.engineId, o.summary.displayName, o.summary.license,
                        o.score.copy(sourceKind = CanonicalSourceKind.IMAGE_OMR)
                    )
                )
            }
        }

        onProgress("Running AI/ Core Vision OMR on sheet image...", 52)
        val t0 = System.currentTimeMillis()
        val (localScore, omrDiag) = CoreOmrEngine.recognizePages(
            pages = listOf(grayImage to true),
            title = title,
            sourceKind = CanonicalSourceKind.IMAGE_OMR
        )
        val elapsed = System.currentTimeMillis() - t0
        diagnostics.addAll(omrDiag)
        candidates.add(
            CandidateEngineScore(
                OmrModelRegistry.SCORE_READER_CORE.id,
                OmrModelRegistry.SCORE_READER_CORE.displayName,
                OmrModelRegistry.SCORE_READER_CORE.license,
                localScore
            )
        )
        enginesUsed.add(
            EngineExecutionSummary(
                OmrModelRegistry.SCORE_READER_CORE.id,
                OmrModelRegistry.SCORE_READER_CORE.displayName,
                OmrModelRegistry.SCORE_READER_CORE.license,
                "OK", elapsed, "${localScore.measures.size} bars, ${localScore.soundingNoteCount} notes"
            )
        )

        onProgress("Validating and cross-checking...", 90)
        val adj = MultiEngineAdjudicator.adjudicate(candidates)
        diagnostics.addAll(adj.diagnostics)
        val winner = adj.selectedScore.copy(warnings = diagnostics)
        val xml = AiMusicXmlWriter.write(winner)
        val vr = ScoreValidator.validate(winner, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
            .copy(confidencePercent = adj.confidencePercent, issues = adj.validationIssues)
        return TranscriptionOutput(winner, xml, vr, enginesUsed, diagnostics)
    }

    fun transcribeGrayImageOnly(
        image: GrayImage,
        title: String,
        keySigHint: CanonicalKeySig = CanonicalKeySig(0, "major"),
        timeSigHint: CanonicalTimeSig = CanonicalTimeSig(4, 4)
    ): TranscriptionOutput {
        val t0 = System.currentTimeMillis()
        val (score, diag) = CoreOmrEngine.recognizePages(
            pages = listOf(image to true),
            title = title,
            sourceKind = CanonicalSourceKind.IMAGE_OMR,
            keySigHint = keySigHint,
            timeSigHint = timeSigHint
        )
        val elapsed = System.currentTimeMillis() - t0
        val xml = AiMusicXmlWriter.write(score)
        val vr = ScoreValidator.validate(score, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
        return TranscriptionOutput(
            score = score.copy(warnings = diag),
            musicXml = xml,
            validation = vr,
            enginesUsed = listOf(
                EngineExecutionSummary(
                    OmrModelRegistry.SCORE_READER_CORE.id,
                    OmrModelRegistry.SCORE_READER_CORE.displayName,
                    OmrModelRegistry.SCORE_READER_CORE.license,
                    "OK", elapsed, "${score.measures.size} bars, ${score.soundingNoteCount} notes"
                )
            ),
            diagnostics = diag
        )
    }
}
