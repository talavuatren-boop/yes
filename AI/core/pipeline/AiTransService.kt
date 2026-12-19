package ai.core.pipeline

import ai.config.AiTransConfig
import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlParser
import ai.core.musicxml.AiMusicXmlWriter
import ai.core.validation.ScoreValidator
import ai.correction.CorrectionSession
import ai.engines.audio.AudioTranscriptionEngine
import ai.engines.image.ImageOmrEngine
import ai.engines.midi.MidiTranscriptionEngine
import ai.engines.pdf.PdfTranscriptionEngine
import ai.engines.video.VideoTranscriptionEngine
import ai.exporters.ScoreExporters
import ai.models.ExternalOmrClient
import ai.models.OmrModelDescriptor
import ai.models.OmrModelRegistry
import ai.preprocessing.GrayImage
import java.io.File

/**
 * Single public API facade for the rebuilt `AI/` transcription engine.
 * Routes every supported media type to its dedicated format-specific engine:
 * - MusicXML / MXL -> AiMusicXmlParser (lossless direct parse)
 * - PDF -> PdfTranscriptionEngine (vector/scanned/hybrid classifier + embedded/vector/external/Core OMR)
 * - PNG / JPG / WebP -> ImageOmrEngine (preprocessing + Core OMR + optional external workers)
 * - MIDI / RMID -> MidiTranscriptionEngine (variable meter/key/tempo + ties + pedals)
 * - Audio PCM -> AudioTranscriptionEngine (polyphonic 8192-pt FFT + harmonic comb peeling)
 * - Video PCM + Keyframes -> VideoTranscriptionEngine (audio + optional sheet-frame cross-check)
 */
class AiTransService(var config: AiTransConfig = AiTransConfig()) {

    fun registeredModels(): List<OmrModelDescriptor> = OmrModelRegistry.ALL_MODELS

    fun transcribeMusicXml(xml: String, title: String = "Imported Score"): TranscriptionOutput {
        val score = AiMusicXmlParser.parseXmlString(xml, title, sourceKind = CanonicalSourceKind.MUSIC_XML)
        return finalize(score, "ai_musicxml_direct", "AI/ MusicXML Parser", "First-party (Lossless)")
    }

    fun transcribeMxl(bytes: ByteArray, title: String = "Imported Score"): TranscriptionOutput {
        val score = AiMusicXmlParser.parseBytes(bytes, title).first
        return finalize(score, "ai_mxl_direct", "AI/ MXL Parser", "First-party (Lossless)")
    }

    fun transcribeMidi(bytes: ByteArray, fileName: String): TranscriptionOutput {
        val score = MidiTranscriptionEngine.parseBytes(bytes, fileName)
        return finalize(score, "ai_midi_engine", "AI/ MIDI Engine", "First-party (Lossless)")
    }

    fun transcribePdf(
        file: File,
        title: String,
        rasterizePages: ((File, Int, Int) -> List<GrayImage>)? = null,
        decodeJpegBytes: ((ByteArray) -> GrayImage?)? = null,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val engine = PdfTranscriptionEngine(config, ExternalOmrClient(config))
        return engine.transcribe(file, title, rasterizePages, decodeJpegBytes, onProgress)
    }

    fun transcribeImage(
        file: File,
        title: String,
        image: GrayImage,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val engine = ImageOmrEngine(config, ExternalOmrClient(config))
        return engine.transcribe(file, title, image, onProgress)
    }

    fun transcribeAudioPcm(
        samples: FloatArray,
        sampleRate: Int,
        title: String,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput = AudioTranscriptionEngine.transcribePcm(samples, sampleRate, title, onProgress)

    fun transcribeVideo(
        pcmSamples: FloatArray,
        sampleRate: Int,
        keyframes: List<GrayImage>,
        title: String,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput = VideoTranscriptionEngine.transcribe(
        pcmSamples = pcmSamples,
        sampleRate = sampleRate,
        keyframes = keyframes,
        title = title,
        enableSheetCrossCheck = config.enableVideoSheetCrossCheck,
        onProgress = onProgress
    )

    fun openCorrectionSession(score: CanonicalScore): CorrectionSession =
        CorrectionSession(score, uncertainThreshold = config.confidenceUncertainThreshold)

    fun exportMusicXml(score: CanonicalScore): String = ScoreExporters.toMusicXml(score)
    fun exportMxl(score: CanonicalScore): ByteArray = ScoreExporters.toMxlBytes(score)
    fun exportMidi(score: CanonicalScore): ByteArray = ScoreExporters.toMidiBytes(score)
    fun exportJsonReport(output: TranscriptionOutput): String = ScoreExporters.toJsonReport(output)

    private fun finalize(
        score: CanonicalScore,
        engineId: String,
        displayName: String,
        license: String
    ): TranscriptionOutput {
        val t0 = System.currentTimeMillis()
        val xml = AiMusicXmlWriter.write(score)
        val report = ScoreValidator.validate(score, checkXmlRoundtrip = true, uncertainThreshold = config.confidenceUncertainThreshold)
        val elapsed = System.currentTimeMillis() - t0
        return TranscriptionOutput(
            score = score,
            musicXml = xml,
            validation = report,
            enginesUsed = listOf(
                EngineExecutionSummary(
                    engineId = engineId,
                    displayName = displayName,
                    license = license,
                    status = "OK",
                    elapsedMs = elapsed,
                    detail = "${score.measures.size} bars, ${score.soundingNoteCount} notes"
                )
            )
        )
    }
}
