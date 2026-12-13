package com.example.ai

import com.example.music.model.ScoreDocument
import java.io.File

/**
 * Models and state contracts for AI Music Lab:
 * - 100% On-Device Offline OMR (PDF/Image) & Polyphonic Audio DSP (FFT/Harmonic Comb)
 * - Optional Live Gemini Multimodal Video/Audio/Sheet Transcription (Firebase AI Logic)
 */

enum class TranscriptionEngineMode(val label: String, val shortLabel: String) {
    OFFLINE_FREE("Offline trên máy (Miễn phí)", "Offline · Free"),
    GEMINI_CLOUD("Gemini Cloud AI", "Gemini AI")
}

enum class StemType(val label: String) {
    VOCALS("Vocals"),
    PIANO("Piano"),
    BASS("Bass"),
    DRUMS("Drums"),
    OTHER("Other Instrumental")
}

data class SeparatedStemResult(
    val stemType: StemType,
    val outputFile: File,
    val sampleRateHz: Int
)

data class MusicAnalysisReport(
    val detectedKey: String,
    val mode: String,
    val estimatedBpm: Double,
    val estimatedTimeSignature: String,
    val chordProgression: List<String>,
    val confidenceScore: Float
)

data class VerificationIssue(
    val measureNumber: Int,
    val beatPosition: Double,
    val issueType: String,
    val confidence: Float,
    val detail: String
)

data class AiTranscriptionReport(
    val scoreId: String,
    val title: String,
    val composer: String,
    val detectedKey: String,
    val mode: String,
    val timeSignatureLabel: String,
    val tempoBpm: Int,
    val measureCount: Int,
    val noteCount: Int,
    val pedalEventCount: Int,
    val chordProgression: List<String>,
    val musicalAnalysis: String,
    val sourceLabel: String,
    val mediaDurationMs: Long,
    val usedVisualKeyframes: Boolean
)

sealed interface AiTranscriptionUiState {
    data object Idle : AiTranscriptionUiState
    data class PreparingMedia(
        val fileName: String,
        val detail: String
    ) : AiTranscriptionUiState

    data class Transcribing(
        val fileName: String,
        val stageLabel: String,
        val streamedChars: Int = 0
    ) : AiTranscriptionUiState

    data class Success(
        val report: AiTranscriptionReport,
        val score: ScoreDocument
    ) : AiTranscriptionUiState

    data class Error(
        val message: String,
        val fileName: String? = null
    ) : AiTranscriptionUiState
}

sealed interface SheetConversionUiState {
    data object Idle : SheetConversionUiState
    data class Converting(
        val entityId: String,
        val title: String,
        val detail: String,
        val streamedChars: Int = 0
    ) : SheetConversionUiState

    data class Error(
        val entityId: String,
        val title: String,
        val message: String
    ) : SheetConversionUiState
}

interface AudioStemSeparationService {
    val isConfigured: Boolean
    val requiredBackendDescription: String
    suspend fun separateStems(audioFile: File): Result<List<SeparatedStemResult>>
}

interface AudioToMidiTranscriptionService {
    val isConfigured: Boolean
    val requiredBackendDescription: String
    suspend fun transcribeToScore(audioFile: File): Result<Pair<ScoreDocument, MusicAnalysisReport>>
}

interface PdfOmrRecognitionService {
    val isConfigured: Boolean
    val requiredBackendDescription: String
    suspend fun recognizePdfToMusicXml(pdfFile: File): Result<ScoreDocument>
}

interface ScoreVerificationService {
    val isConfigured: Boolean
    val requiredBackendDescription: String
    suspend fun verifyScoreAgainstAudio(score: ScoreDocument, audioFile: File): Result<List<VerificationIssue>>
}

class UnconfiguredBackendRegistry {
    val stemSeparation = object : AudioStemSeparationService {
        override val isConfigured = false
        override val requiredBackendDescription =
            "Requires a Python/GPU stem-separation backend (e.g., Demucs v4) via authenticated HTTPS endpoint."
        override suspend fun separateStems(audioFile: File): Result<List<SeparatedStemResult>> =
            Result.failure(UnsupportedOperationException(requiredBackendDescription))
    }

    val audioTranscription = object : AudioToMidiTranscriptionService {
        override val isConfigured = true
        override val requiredBackendDescription =
            "On-Device Polyphonic FFT + Harmonic Comb Engine (Miễn phí 100%) + tùy chọn Gemini Cloud AI."
        override suspend fun transcribeToScore(audioFile: File): Result<Pair<ScoreDocument, MusicAnalysisReport>> =
            Result.failure(UnsupportedOperationException("Use OnDeviceAudioTranscriber or GeminiPianoTranscriber for URI transcription."))
    }

    val pdfOmr = object : PdfOmrRecognitionService {
        override val isConfigured = true
        override val requiredBackendDescription =
            "On-Device Sheet OMR Engine (Staff Removal + Notehead Detection, Miễn phí 100%) + tùy chọn Gemini Cloud OMR."
        override suspend fun recognizePdfToMusicXml(pdfFile: File): Result<ScoreDocument> =
            Result.failure(UnsupportedOperationException("Use OnDeviceSheetOmrEngine or GeminiPianoTranscriber.transcribeSheetFile."))
    }

    val scoreVerification = object : ScoreVerificationService {
        override val isConfigured = false
        override val requiredBackendDescription =
            "Requires dynamic time-warping audio-score alignment + Gemini/ML verification service."
        override suspend fun verifyScoreAgainstAudio(score: ScoreDocument, audioFile: File): Result<List<VerificationIssue>> =
            Result.failure(UnsupportedOperationException(requiredBackendDescription))
    }
}
