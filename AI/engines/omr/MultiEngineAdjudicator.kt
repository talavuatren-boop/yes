package ai.engines.omr

import ai.core.music_data.*
import ai.core.validation.ScoreValidator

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
    val diagnostics: List<String>
)

/**
 * Validation-first cross-engine adjudicator.
 * NEVER blindly merges conflicting note streams or votes three broken outputs as correct:
 * 1. Runs ScoreValidator on every engine independently.
 * 2. Ranks by structural timing validity, zero duplicates, MusicXML integrity, and accidental soundness.
 * 3. Flags cross-engine pitch/rhythm disagreements honestly on the winning canonical score.
 */
object MultiEngineAdjudicator {

    fun adjudicate(candidates: List<CandidateEngineScore>): AdjudicationResult {
        require(candidates.isNotEmpty()) { "No OMR engine produced a candidate score." }
        if (candidates.size == 1) {
            val only = candidates[0]
            val vr = ScoreValidator.validate(only.score, checkXmlRoundtrip = true)
            return AdjudicationResult(
                selectedScore = only.score,
                selectedEngineId = only.engineId,
                validationIssues = vr.issues,
                confidencePercent = vr.confidencePercent,
                diagnostics = listOf("Single engine available: ${only.displayName} (${vr.validTimingMeasures}/${vr.totalMeasures} valid bars, ${vr.confidencePercent}% conf)")
            )
        }

        val scored = candidates.map { c ->
            val vr = ScoreValidator.validate(c.score, checkXmlRoundtrip = true)
            val timingRatio = if (vr.totalMeasures > 0) vr.validTimingMeasures.toDouble() / vr.totalMeasures else 0.0
            val rankScore = timingRatio * 60.0 +
                (if (vr.xmlRoundtripValid) 20.0 else 0.0) +
                (20.0 - (vr.duplicateCount * 3.0 + vr.accidentalErrorCount * 2.0 + vr.missingStaffCount * 2.0).coerceAtMost(20.0))
            Triple(c, vr, rankScore)
        }.sortedByDescending { it.third }

        val (winner, winReport, _) = scored[0]
        val extraIssues = mutableListOf<ValidationIssue>()
        val diagnostics = mutableListOf<String>()
        diagnostics.add("Selected ${winner.displayName} (timing ${winReport.validTimingMeasures}/${winReport.totalMeasures}, dup=${winReport.duplicateCount}, accErr=${winReport.accidentalErrorCount})")

        // Record measure-level disagreements against secondary engines without mutating winner notes blindly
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

        val adjustedConf = (winReport.confidencePercent - (extraIssues.size * 2).coerceAtMost(20)).coerceIn(0, 99)
        return AdjudicationResult(
            selectedScore = winner.score,
            selectedEngineId = winner.engineId,
            validationIssues = winReport.issues + extraIssues,
            confidencePercent = adjustedConf,
            diagnostics = diagnostics
        )
    }
}
