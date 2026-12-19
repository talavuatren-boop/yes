package ai.engines.omr

import ai.core.music_data.*
import ai.preprocessing.GrayImage
import java.util.UUID

/**
 * Independent Core OMR Engine facade delegating to the 6-pass `TwoPassOmrPipeline`
 * (`AI/pitch/` + `AI/rhythm/` + `AI/comparison/` + `TwoPassOmrPipeline`).
 */
object CoreOmrEngine {

    fun recognizePages(
        pages: List<Pair<GrayImage, Boolean>>, // (image, enableDeskew)
        title: String,
        sourceKind: CanonicalSourceKind,
        keySigHint: CanonicalKeySig? = null,
        timeSigHint: CanonicalTimeSig = CanonicalTimeSig(4, 4),
        scoreId: String = "ai_omr_${UUID.randomUUID().toString().take(8)}"
    ): Pair<CanonicalScore, List<String>> {
        val result = TwoPassOmrPipeline.execute(
            pages = pages,
            title = title,
            sourceKind = sourceKind,
            keySigHint = keySigHint,
            timeSigHint = timeSigHint,
            scoreId = scoreId
        )
        return result.score to result.diagnostics
    }
}
