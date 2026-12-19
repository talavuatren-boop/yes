package ai.models

/**
 * Registry of evaluated OMR & audio recognition engines with pinned versions,
 * verified license metadata, and honest runtime capability labels.
 * Never presents the local Kotlin CV draft as equivalent to a trained OMR engine.
 */
data class OmrModelDescriptor(
    val id: String,
    val displayName: String,
    val role: String,
    val license: String,
    val runtime: String,
    val weightsInfo: String,
    val runsOnAndroidOnDevice: Boolean,
    val upstreamRepo: String,
    val version: String = "pinned"
)

object OmrModelRegistry {
    val AUDIVERIS = OmrModelDescriptor(
        id = "audiveris",
        displayName = "Audiveris 5.11.0",
        role = "Primary backend recognition (printed PDFs & scans)",
        license = "AGPL-3.0 (isolated unmodified HTTP container)",
        runtime = "Java 25 + Tesseract OCR (Apache-2.0) + FreeType",
        weightsInfo = "Tesseract eng.traineddata",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/Audiveris/audiveris",
        version = "5.11.0"
    )

    val HOMR = OmrModelDescriptor(
        id = "homr",
        displayName = "homr",
        role = "Optional second opinion (camera photos)",
        license = "AGPL-3.0 (separation notice) / CC-BY-SA-4.0 weights",
        runtime = "Python 3.11 + UNet segmentation + Transformer",
        weightsInfo = "Fetched inside isolated container (no octave lines/glissandos)",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/liebharc/homr",
        version = "0.4.0"
    )

    val OEMER_SCORE_READER = OmrModelDescriptor(
        id = "score_reader",
        displayName = "oemer (Score Reader)",
        role = "Optional neural worker (MIT)",
        license = "MIT",
        runtime = "Python 3.11 + onnxruntime + OpenCV",
        weightsInfo = "1st_*/2nd_* ONNX checkpoints fetched on first container run",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/BreezeWhite/oemer",
        version = "pinned"
    )

    val CLARITY_OMR = OmrModelDescriptor(
        id = "clarity_omr",
        displayName = "Clarity-OMR (Experimental)",
        role = "Off default path (unverified repository/license terms)",
        license = "Unverified — verify upstream before use",
        runtime = "Python + PyTorch (isolated optional profile)",
        weightsInfo = "Unverified",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "unverified://clarity-omr",
        version = "experimental"
    )

    val VECTOR_PDF_SMUFL = OmrModelDescriptor(
        id = "vector_pdf_smufl",
        displayName = "AI/ Vector PDF Inspector",
        role = "Classifies vector PDFs & extracts staff/barline/glyph metadata",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android",
        weightsInfo = "Deterministic PDF geometry + ToUnicode CMap",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/pdf/VectorPdfMusicExtractor.kt",
        version = "2.0"
    )

    val SCORE_READER_CORE = OmrModelDescriptor(
        id = "ai_core_omr",
        displayName = "Offline Draft (Fallback CV)",
        role = "Emergency offline draft ONLY — NOT a trained OMR model",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android",
        weightsInfo = "Classical CV heuristics only (review required)",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/omr/TwoPassOmrPipeline.kt",
        version = "draft-2.0"
    )

    val POLYPHONIC_DSP_V2 = OmrModelDescriptor(
        id = "polyphonic_dsp_v2",
        displayName = "AI/ Polyphonic DSP v2",
        role = "On-device polyphonic audio transcription",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android (8192-pt Hann FFT + harmonic comb peeling)",
        weightsInfo = "Analytical DSP (zero network cost)",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/audio/AudioTranscriptionEngine.kt",
        version = "2.0"
    )

    val ALL_MODELS = listOf(
        AUDIVERIS,
        HOMR,
        OEMER_SCORE_READER,
        CLARITY_OMR,
        VECTOR_PDF_SMUFL,
        SCORE_READER_CORE,
        POLYPHONIC_DSP_V2
    )
}
