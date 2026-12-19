package ai.engines.omr

import ai.core.music_data.*
import ai.postprocessing.ScorePostProcessor
import ai.preprocessing.GrayImage
import ai.preprocessing.ImagePreprocessor
import java.util.UUID

/**
 * Independent Core OMR Engine orchestrating:
 * GrayImage -> ImagePreprocessor (deskew + adaptive binarize + denoise)
 * -> StaffAndSystemDetector (5-line staffs + grand-staff pairing + staff erasure)
 * -> SymbolAndNoteRecognizer (barlines + noteheads + stems + beams + dots + accidentals)
 * -> CanonicalScore -> ScorePostProcessor.
 */
object CoreOmrEngine {

    fun recognizePages(
        pages: List<Pair<GrayImage, Boolean>>, // (image, enableDeskew)
        title: String,
        sourceKind: CanonicalSourceKind,
        keySigHint: CanonicalKeySig = CanonicalKeySig(0, "major"),
        timeSigHint: CanonicalTimeSig = CanonicalTimeSig(4, 4),
        scoreId: String = "ai_omr_${UUID.randomUUID().toString().take(8)}"
    ): Pair<CanonicalScore, List<String>> {
        val allBars = mutableListOf<RawOmrBar>()
        val diagnostics = mutableListOf<String>()

        for ((pageIdx, entry) in pages.withIndex()) {
            val (img, enableDeskew) = entry
            val prep = ImagePreprocessor.process(img, enableDeskew = enableDeskew)
            val systems = StaffAndSystemDetector.detectSystems(prep.binary, pageIdx)
            val allStaves = systems.flatMap { listOfNotNull(it.trebleStaff, it.bassStaff) }
            val erased = StaffAndSystemDetector.eraseStaffLines(prep.binary, allStaves)
            var pageBars = 0
            for (sys in systems) {
                val bars = SymbolAndNoteRecognizer.extractBarsFromSystem(prep.binary, erased, sys)
                allBars.addAll(bars)
                pageBars += bars.size
            }
            diagnostics.add(
                "Page ${pageIdx + 1}: ${img.width}x${img.height}, skew=${String.format("%.2f", prep.skewDegrees)}°, " +
                    "systems=${systems.size}, bars=$pageBars"
            )
        }

        val measures = SymbolAndNoteRecognizer.convertBarsToMeasures(allBars, keySigHint, timeSigHint, scoreId)
        val raw = CanonicalScore(
            id = scoreId,
            title = title.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "OMR Score" },
            composer = "AI/ Core Vision OMR",
            keySignature = keySigHint,
            timeSignature = timeSigHint,
            tempoBpm = 100,
            measures = measures,
            sourceKind = sourceKind,
            sourceEngine = "AI/ Core Vision OMR",
            sourceDetail = "${pages.size} page(s) scanned",
            pageCount = pages.size.coerceAtLeast(1)
        )
        return ScorePostProcessor.normalize(raw) to diagnostics
    }
}
