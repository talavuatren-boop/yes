package ai.engines.video

import ai.core.music_data.*
import ai.core.musicxml.AiMusicXmlWriter
import ai.core.validation.ScoreValidator
import ai.engines.audio.AudioTranscriptionEngine
import ai.engines.omr.CoreOmrEngine
import ai.models.OmrModelRegistry
import ai.preprocessing.GrayImage
import ai.preprocessing.ImagePreprocessor

/**
 * Detects whether a video keyframe displays readable 5-line sheet music vs piano keyboard/blank frame.
 */
object VideoSheetMusicDetector {
    fun hasReadableSheetMusic(frame: GrayImage): Boolean {
        val prep = ImagePreprocessor.process(frame, enableDeskew = false)
        val bin = prep.binary
        val w = bin.width
        val h = bin.height
        if (w < 120 || h < 80) return false

        val rowCounts = IntArray(h)
        var totalInk = 0
        for (y in 0 until h) {
            val row = y * w
            var c = 0
            for (x in 0 until w) if (bin.ink[row + x]) c++
            rowCounts[y] = c
            totalInk += c
        }
        val inkDensity = totalInk.toFloat() / (w * h)
        if (inkDensity < 0.008f || inkDensity > 0.42f) return false

        // Reject dark vertical piano keyboard stripes: sheet music has crisp long horizontal 5-line runs
        val minLineLen = (w * 0.38f).toInt()
        val lineYs = mutableListOf<Int>()
        var y = 0
        while (y < h) {
            if (rowCounts[y] >= minLineLen) {
                val start = y
                while (y + 1 < h && rowCounts[y + 1] >= minLineLen) y++
                if (y - start <= 5) lineYs.add((start + y) / 2)
            }
            y++
        }
        if (lineYs.size < 5) return false
        for (i in 0..(lineYs.size - 5)) {
            val d1 = lineYs[i + 1] - lineYs[i]
            val d2 = lineYs[i + 2] - lineYs[i + 1]
            val d3 = lineYs[i + 3] - lineYs[i + 2]
            val d4 = lineYs[i + 4] - lineYs[i + 3]
            val avg = (d1 + d2 + d3 + d4) / 4.0
            if (avg in 3.0..38.0 &&
                kotlin.math.abs(d1 - avg) <= 3.0 &&
                kotlin.math.abs(d2 - avg) <= 3.0 &&
                kotlin.math.abs(d3 - avg) <= 3.0 &&
                kotlin.math.abs(d4 - avg) <= 3.0
            ) {
                return true
            }
        }
        return false
    }
}

/**
 * Format-specific Video transcription engine:
 * 1. Transcribes the extracted audio PCM stream with AudioTranscriptionEngine (`polyphonic_dsp_v2`).
 * 2. Optionally inspects extracted keyframes with VideoSheetMusicDetector.
 * 3. Runs CoreOmrEngine ONLY on keyframes that genuinely contain readable 5-line sheet music,
 *    adopting the sheet-frame score only when ScoreValidator confirms stronger timing/confidence.
 */
object VideoTranscriptionEngine {

    fun transcribe(
        pcmSamples: FloatArray,
        sampleRate: Int,
        keyframes: List<GrayImage>,
        title: String,
        enableSheetCrossCheck: Boolean = true,
        onProgress: (String, Int) -> Unit = { _, _ -> }
    ): TranscriptionOutput {
        val audioOut = AudioTranscriptionEngine.transcribePcm(pcmSamples, sampleRate, title) { msg, pct ->
            onProgress(msg, (pct * 0.72).toInt())
        }
        val diagnostics = audioOut.diagnostics.toMutableList()
        val engines = audioOut.enginesUsed.toMutableList()
        var chosenScore = audioOut.score.copy(sourceKind = CanonicalSourceKind.VIDEO_AUDIO)
        var chosenReport = audioOut.validation

        if (enableSheetCrossCheck && keyframes.isNotEmpty()) {
            onProgress("Checking video keyframes for readable sheet music...", 80)
            val sheetFrames = keyframes.filter { VideoSheetMusicDetector.hasReadableSheetMusic(it) }
            diagnostics.add("Video keyframes inspected: ${keyframes.size}, sheet frames detected: ${sheetFrames.size}")
            if (sheetFrames.isNotEmpty()) {
                val t0 = System.currentTimeMillis()
                val (sheetScore, omrDiag) = CoreOmrEngine.recognizePages(
                    pages = sheetFrames.take(8).map { it to false },
                    title = title,
                    sourceKind = CanonicalSourceKind.VIDEO_SHEET_FRAME
                )
                val sheetReport = ScoreValidator.validate(sheetScore, checkXmlRoundtrip = true)
                val elapsed = System.currentTimeMillis() - t0
                diagnostics.addAll(omrDiag)
                engines.add(
                    EngineExecutionSummary(
                        OmrModelRegistry.SCORE_READER_CORE.id,
                        "${OmrModelRegistry.SCORE_READER_CORE.displayName} (Video Sheet Frames)",
                        OmrModelRegistry.SCORE_READER_CORE.license,
                        "OK", elapsed,
                        "${sheetFrames.size} sheet frame(s), ${sheetScore.soundingNoteCount} notes, conf=${sheetReport.confidencePercent}%"
                    )
                )
                val adoptSheet = sheetScore.soundingNoteCount >= 4 &&
                    sheetReport.confidencePercent > chosenReport.confidencePercent + 5 &&
                    sheetReport.validTimingMeasures >= chosenReport.validTimingMeasures
                if (adoptSheet) {
                    chosenScore = sheetScore.copy(warnings = diagnostics)
                    chosenReport = sheetReport
                    diagnostics.add("Adopted video sheet-frame OMR score (stronger timing & confidence than audio).")
                } else {
                    diagnostics.add("Kept audio transcription (video sheet-frame OMR did not beat audio validation).")
                }
            }
        }

        val finalXml = AiMusicXmlWriter.write(chosenScore)
        onProgress("Completed video transcription", 100)
        return TranscriptionOutput(chosenScore, finalXml, chosenReport, engines, diagnostics)
    }
}
