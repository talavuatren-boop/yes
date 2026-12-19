package com.example.music.omr

import com.example.ai.VerificationIssue
import com.example.music.model.ScoreDocument

enum class OmrEngineId(
    val apiKey: String,
    val displayName: String,
    val roleLabel: String,
    val licenseLabel: String,
    val repoUrl: String,
    val priorityOrder: Int
) {
    SCORE_READER(
        apiKey = "score_reader",
        displayName = "Score Reader",
        roleLabel = "Primary Recognition",
        licenseLabel = "On-Device / MIT (oemer)",
        repoUrl = "https://github.com/BreezeWhite/oemer",
        priorityOrder = 0
    ),
    AUDIVERIS(
        apiKey = "audiveris",
        displayName = "Audiveris",
        roleLabel = "Secondary & Validator",
        licenseLabel = "AGPL-3.0",
        repoUrl = "https://github.com/Audiveris/audiveris",
        priorityOrder = 1
    ),
    CLARITY_OMR(
        apiKey = "clarity_omr",
        displayName = "Clarity-OMR",
        roleLabel = "Experimental Cross-Check",
        licenseLabel = "GPL-3.0 / CC-BY-SA-4.0",
        repoUrl = "https://github.com/clquwu/Clarity-OMR",
        priorityOrder = 2
    );

    companion object {
        fun fromApiKey(key: String?): OmrEngineId? =
            entries.firstOrNull { it.apiKey.equals(key, ignoreCase = true) }
    }
}

enum class EngineRunStatus {
    OK,
    UNAVAILABLE,
    NOT_CONFIGURED,
    ERROR
}

enum class NotationCategory(val label: String) {
    KEY_SIGNATURE("Key Signature"),
    TIME_SIGNATURE("Time Signature"),
    CLEF("Clef"),
    PITCH("Pitch"),
    OCTAVE("Octave"),
    CHORD("Chords"),
    RHYTHM("Rhythm"),
    REST("Rests"),
    TIE("Ties"),
    ACCIDENTAL("Accidentals")
}

data class EngineHealthInfo(
    val engine: OmrEngineId,
    val available: Boolean,
    val detail: String
)

data class EngineTranscriptionResult(
    val engine: OmrEngineId,
    val status: EngineRunStatus,
    val elapsedMs: Long = 0L,
    val score: ScoreDocument? = null,
    val rawMusicXml: String? = null,
    val errorMessage: String? = null,
    val executedLocally: Boolean = false
)

data class NotationCategoryComparison(
    val category: NotationCategory,
    val measuresChecked: Int,
    val measuresAgreed: Int,
    val agreementPercent: Int,
    val conflictCount: Int
)

data class EngineDisagreement(
    val measureNumber: Int,
    val beatPosition: Double,
    val category: NotationCategory,
    val noteId: String,
    val engineValues: Map<OmrEngineId, String>,
    val resolution: String
)

data class MultiEngineConsensusResult(
    val verifiedScore: ScoreDocument,
    val verifiedMusicXml: String,
    val primarySelectedEngine: OmrEngineId,
    val perEngineResults: List<EngineTranscriptionResult>,
    val categoryComparisons: List<NotationCategoryComparison>,
    val disagreements: List<EngineDisagreement>,
    val verificationIssues: List<VerificationIssue>,
    val overallConfidencePercent: Int,
    val usedMultiEngineBackend: Boolean
)

data class EngineCategoryAccuracy(
    val engine: OmrEngineId,
    val category: NotationCategory,
    val matchedMeasures: Int,
    val totalMeasures: Int,
    val accuracyPercent: Double
)

data class MultiEngineBenchmarkReport(
    val pieceCount: Int,
    val accuracies: List<EngineCategoryAccuracy>,
    val bestEngineByCategory: Map<NotationCategory, Pair<OmrEngineId, Double>>
)
