package ai.models

/**
 * Registry of evaluated real OMR & audio recognition engines/models with exact licenses,
 * weight availability, and runtime compatibility metadata.
 * Never claims an offline external model ran when it is not installed/configured.
 */
data class OmrModelDescriptor(
    val id: String,
    val displayName: String,
    val role: String,
    val license: String,
    val runtime: String,
    val weightsInfo: String,
    val runsOnAndroidOnDevice: Boolean,
    val upstreamRepo: String
)

object OmrModelRegistry {
    val VECTOR_PDF_SMUFL = OmrModelDescriptor(
        id = "vector_pdf_smufl",
        displayName = "AI/ Vector PDF SMuFL Parser",
        role = "Primary for MuseScore/SMuFL vector PDFs",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android",
        weightsInfo = "Deterministic geometry + ToUnicode CMap (no external weights)",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/pdf/VectorPdfMusicExtractor.kt"
    )

    val SCORE_READER_CORE = OmrModelDescriptor(
        id = "ai_core_omr",
        displayName = "AI/ Core Vision OMR",
        role = "Primary on-device OMR for scanned PDFs & photos",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android",
        weightsInfo = "Deterministic CV + geometry (no external weights required)",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/omr/CoreOmrEngine.kt"
    )

    val OEMER_SCORE_READER = OmrModelDescriptor(
        id = "oemer",
        displayName = "Score Reader (oemer)",
        role = "Neural primary backend OMR (UNet + SegNet ONNX)",
        license = "MIT",
        runtime = "Python 3.11 + onnxruntime + OpenCV",
        weightsInfo = "1st_*/2nd_* ONNX checkpoints fetched on first container run",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/BreezeWhite/oemer"
    )

    val AUDIVERIS = OmrModelDescriptor(
        id = "audiveris",
        displayName = "Audiveris",
        role = "Secondary recognition & validation engine",
        license = "AGPL-3.0 (isolated HTTP worker container)",
        runtime = "Java 25 + Tesseract OCR (Apache-2.0) + FreeType",
        weightsInfo = "Tesseract .traineddata",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/Audiveris/audiveris"
    )

    val CLARITY_OMR = OmrModelDescriptor(
        id = "clarity_omr",
        displayName = "Clarity-OMR",
        role = "Third experimental cross-check engine",
        license = "GPL-3.0 code / CC-BY-SA-4.0 weights",
        runtime = "Python + PyTorch + ultralytics YOLOv8 + timm DaViT-Base",
        weightsInfo = "huggingface.co/clquwu/Clarity-OMR (yolo.pt, model.safetensors ~200M params)",
        runsOnAndroidOnDevice = false,
        upstreamRepo = "https://github.com/clquwu/Clarity-OMR"
    )

    val POLYPHONIC_DSP_V2 = OmrModelDescriptor(
        id = "polyphonic_dsp_v2",
        displayName = "AI/ Polyphonic DSP v2",
        role = "On-device polyphonic audio transcription",
        license = "First-party (Project License)",
        runtime = "Pure JVM / Android (8192-pt Hann FFT + harmonic comb peeling)",
        weightsInfo = "Analytical DSP (zero network cost)",
        runsOnAndroidOnDevice = true,
        upstreamRepo = "internal://AI/engines/audio/AudioTranscriptionEngine.kt"
    )

    val ALL_MODELS = listOf(
        VECTOR_PDF_SMUFL,
        SCORE_READER_CORE,
        OEMER_SCORE_READER,
        AUDIVERIS,
        CLARITY_OMR,
        POLYPHONIC_DSP_V2
    )
}
