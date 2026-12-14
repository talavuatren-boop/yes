package com.example.ai

import com.example.music.model.ScoreDocument
import java.io.File

/**
 * Models and state contracts for 100% On-Device AI Music Lab:
 * - Polyphonic Audio & Video DSP (Hann FFT + Harmonic Comb + Krumhansl Key Inference)
 * - Sheet Optical Music Recognition (Adaptive Binarization + Staff Removal + Notehead Matching)
 * Zero Firebase, zero external tokens, zero cloud quota limits.
 */

enum class TranscriptionEngineMode(val label: String, val shortLabel: String) {
    OFFLINE_FREE("AI On-Device (100% Free)", "On-Device AI")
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

class UnconfiguredBackendRegistry {
    val audioTranscription = object : AudioToMidiTranscriptionService {
        override val isConfigured = true
        override val requiredBackendDescription =
            "Chạy trực tiếp trên thiết bị: 4096-pt FFT + Harmonic Comb + nhận diện hợp âm, tempo BPM & pedal tự động."
        override suspend fun transcribeToScore(audioFile: File): Result<Pair<ScoreDocument, MusicAnalysisReport>> =
            Result.failure(UnsupportedOperationException("Use OnDeviceAudioTranscriber for URI transcription."))
    }

    val pdfOmr = object : PdfOmrRecognitionService {
        override val isConfigured = true
        override val requiredBackendDescription =
            "Quét bản nhạc PDF & ảnh sheet trực tiếp trên thiết bị (không cần mạng, không giới hạn token)."
        override suspend fun recognizePdfToMusicXml(pdfFile: File): Result<ScoreDocument> =
            Result.failure(UnsupportedOperationException("Use OnDeviceSheetOmrEngine for sheet transcription."))
    }
}
