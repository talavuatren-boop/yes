package com.example.ai

import com.example.music.model.ScoreDocument
import java.io.File

/**
 * Models and state contracts for Piano Studio's 100% On-Device Custom AI Suite:
 * 1. Polyphonic Audio & Video DSP (Zero-padded 8192-pt FFT + Harmonic Comb + Viterbi RH/LH Split)
 * 2. Vision Sheet OMR (Photo Deskew + Adaptive Binarization + Staff Removal + Notehead/Beam/Accidental AI)
 * 3. Conservatory Fingering AI (Viterbi Dynamic Programming 1–5 Solver)
 * 4. Harmonic, Pedal & Practice Coach AI (Extended Chord Inference + Harmonic-Change Pedaling)
 */

enum class TranscriptionEngineMode(val label: String, val shortLabel: String) {
    ON_DEVICE_STUDIO_AI("Studio Neural-DSP & OMR AI", "Studio AI")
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
    val detail: String,
    val noteId: String = ""
)

data class AiModuleCapability(
    val id: String,
    val title: String,
    val subtitle: String,
    val algorithmSummary: String,
    val statusBadge: String = "Active · Offline"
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
    val usedVisualKeyframes: Boolean,
    val difficultyEstimate: String = "Intermediate",
    val rhNoteCount: Int = 0,
    val lhNoteCount: Int = 0,
    val pitchRangeLabel: String = "C3 – C6",
    val avgPolyphony: Float = 1.0f,
    val confidencePercent: Int = 92,
    val practiceTips: List<String> = emptyList()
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

object LocalPianoAiCapabilities {
    val modules: List<AiModuleCapability> = listOf(
        AiModuleCapability(
            id = "audio_dsp",
            title = "Polyphonic Audio & Video DSP",
            subtitle = "8192-pt Zero-Padded FFT · 6-Voice Harmonic Comb · Viterbi Hand Split",
            algorithmSummary = "Extracts pitch spectrum, auto-detects key (Krumhansl-Kessler), meter (4/4, 3/4, 2/4, 6/8), BPM, extended chords & smart harmonic sustain pedals up to 3 minutes offline."
        ),
        AiModuleCapability(
            id = "vision_omr",
            title = "Vision Sheet OMR Engine",
            subtitle = "Photo Deskew · Adaptive Threshold · Notehead, Beam & Accidental AI",
            algorithmSummary = "Scans up to 10 PDF pages or tilted camera sheet photos completely on-device, recognizing treble/bass staves, stems, 8th/16th beams, dots, sharps/flats/naturals & key signatures."
        ),
        AiModuleCapability(
            id = "fingering_ai",
            title = "Conservatory Fingering & Pedal AI",
            subtitle = "Viterbi DP Finger Solver (1–5) · Harmonic-Change Pedaling · Coach",
            algorithmSummary = "Plans ergonomic thumb-under & finger-over passages across full phrases, generates musical Ped. / * markings on chord changes, and creates tailored practice guidance."
        )
    )
}
