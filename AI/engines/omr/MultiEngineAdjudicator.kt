package ai.engines.omr

import ai.core.music_data.*
import ai.core.validation.ScoreValidator
import ai.models.OmrModelRegistry

enum class QualityGateStatus {
    VERIFIED,
    REVIEW_REQUIRED,
    DRAFT_ONLY_INVALID
}

data class CandidateEngineScore(
    val engineId: String,
    val displayName: String,
    val license: String,
    val score: CanonicalScore
)

data class AdjudicationResult(
    val selectedScore: CanonicalScore,
    val selectedEngineId: String,
    val validationIssues: List<ValidationIssue>,
    val confidencePercent: Int,
    val qualityGateStatus: QualityGateStatus,
    val diagnostics: List<String>
)

/**
 * Validation-first cross-engine adjudicator with strict quality gating (fixes Diagnosis #12):
 * - NEVER treats a broken single-engine output as verified accurate sheet music.
 * - Prefers trained/deterministic backend engines (Audiveris -> homr -> oemer) over Offline Draft CV.
 * - Caps confidence strictly on timing failures, duplicates, or offline heuristic fallback.
 * - Records exact measure-level disagreements without blindly merging note streams.
 */
object MultiEngineAdjudicator {

    private val BACKEND_PRIORITY = mapOf(
        "pdf_embedded_musicxml" to 100,
        "pdf_embedded_midi" to 95,
        "audiveris" to 80,
        "homr" to 70,
        "score_reader" to 60,
        "clarity_omr" to 40,
        "vector_pdf_smufl" to 35,
        OmrModelRegistry.SCORE_READER_CORE.id to 10
    )

    fun adjudicate(candidates: List<CandidateEngineScore>): AdjudicationResult {
        require(candidates.isNotEmpty()) { "No OMR engine produced a candidate score." }

        val scored = candidates.map { c ->
            val vr = ScoreValidator.validate(c.score, checkXmlRoundtrip = true)
            val timingRatio = if (vr.totalMeasures > 0) vr.validTimingMeasures.toDouble() / vr.totalMeasures else 0.0
            val enginePrior = BACKEND_PRIORITY[c.engineId] ?: 20
            val rankScore = timingRatio * 60.0 +
                (if (vr.xmlRoundtripValid) 18.0 else 0.0) +
                (enginePrior * 0.22) -
                (vr.duplicateCount * 3.0 + vr.accidentalErrorCount * 2.0 + vr.missingStaffCount * 2.0).coerceAtMost(20.0)
            Triple(c, vr, rankScore)
        }.sortedByDescending { it.third }

        val (winner, winReport, _) = scored[0]
        val isOfflineDraft = winner.engineId == OmrModelRegistry.SCORE_READER_CORE.id
        val timingRatio = if (winReport.totalMeasures > 0) {
            winReport.validTimingMeasures.toDouble() / winReport.totalMeasures
        } else 0.0

        val extraIssues = mutableListOf<ValidationIssue>()
        val diagnostics = mutableListOf<String>()

        if (scored.size == 1) {
            diagnostics.add(
                "Single engine available: ${winner.displayName} " +
                    "(${winReport.validTimingMeasures}/${winReport.totalMeasures} valid bars, ${winReport.confidencePercent}% conf)"
            )
        } else {
            diagnostics.add(
                "Selected ${winner.displayName} " +
                    "(timing ${winReport.validTimingMeasures}/${winReport.totalMeasures}, dup=${winReport.duplicateCount}, accErr=${winReport.accidentalErrorCount})"
            )
            for (i in 1 until scored.size) {
                val (other, _, _) = scored[i]
                val minBars = minOf(winner.score.measures.size, other.score.measures.size)
                var disagreeBars = 0
                for (mi in 0 until minBars) {
                    val wMidis = winner.score.measures[mi].notes.filter { !it.isRest && it.pitch != null }.map { it.pitch!!.midiNumber }.sorted()
                    val oMidis = other.score.measures[mi].notes.filter { !it.isRest && it.pitch != null }.map { it.pitch!!.midiNumber }.sorted()
                    if (wMidis != oMidis) {
                        disagreeBars++
                        val mNum = winner.score.measures[mi].number
                        val firstNoteId = winner.score.measures[mi].notes.firstOrNull { !it.isRest }?.id
                        extraIssues.add(
                            ValidationIssue(
                                measureNumber = mNum,
                                beatPosition = 0.0,
                                code = "ENGINE_DISAGREEMENT",
                                severity = IssueSeverity.WARNING,
                                detail = "Engine Disagreement: ${winner.displayName} vs ${other.displayName} differ in M.$mNum (${wMidis.size} vs ${oMidis.size} notes)",
                                confidence = 0.55f,
                                noteId = firstNoteId
                            )
                        )
                    }
                }
                diagnostics.add("Cross-checked against ${other.displayName}: $disagreeBars/$minBars measures differ")
            }
        }

        // Strict Quality Gate — never import garbage or offline heuristic drafts as verified!
        val gate = when {
            winReport.totalMeasures == 0 || !winReport.xmlRoundtripValid -> QualityGateStatus.DRAFT_ONLY_INVALID
            winReport.validTimingMeasures == 0 -> QualityGateStatus.DRAFT_ONLY_INVALID
            timingRatio < 0.50 -> QualityGateStatus.DRAFT_ONLY_INVALID
            isOfflineDraft -> QualityGateStatus.DRAFT_ONLY_INVALID
            timingRatio < 0.85 || extraIssues.isNotEmpty() -> QualityGateStatus.REVIEW_REQUIRED
            else -> QualityGateStatus.VERIFIED
        }

        if (isOfflineDraft) {
            extraIssues.add(
                0,
                ValidationIssue(
                    measureNumber = 1,
                    beatPosition = 0.0,
                    code = "OFFLINE_DRAFT_FALLBACK",
                    severity = IssueSeverity.WARNING,
                    detail = "Produced by Offline Draft CV (no Audiveris server reachable). Manual verification required before trusting pitch/rhythm.",
                    confidence = 0.35f
                )
            )
            diagnostics.add("Quality Gate: DRAFT_ONLY_INVALID (Offline Draft CV fallback — configure Audiveris server for accurate recognition)")
        } else if (gate == QualityGateStatus.DRAFT_ONLY_INVALID) {
            extraIssues.add(
                0,
                ValidationIssue(
                    measureNumber = 1,
                    beatPosition = 0.0,
                    code = "QUALITY_GATE_REJECTED",
                    severity = IssueSeverity.ERROR,
                    detail = "Only ${winReport.validTimingMeasures}/${winReport.totalMeasures} measures match the time signature. Score flagged as draft — do not trust without review.",
                    confidence = 0.30f
                )
            )
            diagnostics.add("Quality Gate: DRAFT_ONLY_INVALID (${winReport.validTimingMeasures}/${winReport.totalMeasures} valid bars)")
        } else {
            diagnostics.add("Quality Gate: $gate (${winReport.validTimingMeasures}/${winReport.totalMeasures} valid bars)")
        }

        val disagreeCount = extraIssues.count { it.code == "ENGINE_DISAGREEMENT" }
        val rawConf = winReport.confidencePercent - (disagreeCount * 2).coerceAtMost(20)
        val cap = when {
            winReport.totalMeasures > 0 && winReport.validTimingMeasures == 0 -> 35
            gate == QualityGateStatus.DRAFT_ONLY_INVALID -> 45
            gate == QualityGateStatus.REVIEW_REQUIRED -> 75
            else -> 99
        }
        val adjustedConf = rawConf.coerceIn(0, cap)

        return AdjudicationResult(
            selectedScore = winner.score,
            selectedEngineId = winner.engineId,
            validationIssues = winReport.issues + extraIssues,
            confidencePercent = adjustedConf,
            qualityGateStatus = gate,
            diagnostics = diagnostics
        )
    }
}
