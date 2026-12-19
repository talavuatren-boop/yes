package com.example.ai

import android.content.Context
import android.net.Uri
import com.example.music.ScoreSanitizer
import com.example.music.audio.OnDeviceAudioTranscriber
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.Hand
import com.example.music.model.KeySignature
import com.example.music.model.PedalEvent
import com.example.music.model.PedalType
import com.example.music.model.ScoreDocument
import com.example.music.model.ScoreNote
import com.example.music.model.midiNoteName
import com.example.music.omr.EngineHealthInfo
import com.example.music.omr.EngineRunStatus
import com.example.music.omr.EngineTranscriptionResult
import com.example.music.omr.MultiEngineBackendClient
import com.example.music.omr.MultiEngineConsensusEngine
import com.example.music.omr.MultiEngineConsensusResult
import com.example.music.omr.OmrEngineId
import com.example.music.omr.OnDeviceSheetOmrEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

import com.example.music.arrangement.ScoreArrangementEngine
import com.example.music.audio.AudioStemSeparator
import com.example.music.midi.MidiCodec

/**
 * Unified 100% On-Device Custom Piano AI Engine.
 * Orchestrates Audio/Video DSP transcription, Vision Sheet OMR,
 * Time-Frequency Mid-Side Stem Separation, Auto LH/RH Arrangement,
 * Viterbi DP ergonomic fingering, extended chord recognition,
 * harmonic-change sustain pedaling, and personalized practice coaching.
 */
class LocalPianoAiEngine(context: Context) {

    private val audioTranscriber = OnDeviceAudioTranscriber(context)
    private val sheetOmrEngine = OnDeviceSheetOmrEngine(context)
    private val omrBackendClient = MultiEngineBackendClient(context)
    private val stemSeparator = AudioStemSeparator(context)

    fun getOmrBackendUrl(): String = omrBackendClient.getConfiguredBackendUrl()

    fun setOmrBackendUrl(rawUrl: String) = omrBackendClient.setConfiguredBackendUrl(rawUrl)

    suspend fun fetchOmrEngineStatuses(): List<EngineHealthInfo> = omrBackendClient.fetchEngineStatuses()

    suspend fun transcribeMedia(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = audioTranscriber.transcribeUri(uri, onProgress)

    suspend fun transcribeLocalAudioFile(
        file: File,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> =
        audioTranscriber.transcribeUri(Uri.fromFile(file), onProgress)

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = sheetOmrEngine.transcribeSheetFile(file, title, isPdf, onProgress)

    /**
     * Multi-engine OMR pipeline:
     * 1. If a self-hosted `omr-backend` URL is configured, executes Score Reader (oemer),
     *    Audiveris (AGPL-3.0), and Clarity-OMR (GPL-3.0) in parallel.
     * 2. Runs on-device Score Reader locally if backend isn't configured or fails to return
     *    a Score Reader result, leaving Audiveris / Clarity-OMR honestly marked UNAVAILABLE
     *    or NOT_CONFIGURED (never fabricating engine results).
     * 3. Normalizes, compares across 10 notation categories, flags conflicts for manual
     *    review, and validates MusicXML round-trip as single source of truth.
     */
    suspend fun transcribeSheetMultiEngine(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Triple<ScoreDocument, AiTranscriptionReport, MultiEngineConsensusResult> {
        val backendUrl = omrBackendClient.getConfiguredBackendUrl()
        val results = mutableListOf<EngineTranscriptionResult>()
        var usedBackend = false

        if (backendUrl.isNotBlank()) {
            onProgress("Đang gửi tới máy chủ OMR (Score Reader · Audiveris · Clarity-OMR)...", 15)
            val backendResults = runCatching {
                omrBackendClient.transcribeFile(file, title)
            }.getOrElse { err ->
                listOf(
                    EngineTranscriptionResult(
                        engine = OmrEngineId.AUDIVERIS,
                        status = EngineRunStatus.UNAVAILABLE,
                        errorMessage = "Backend unreachable: ${err.message ?: "error"}"
                    ),
                    EngineTranscriptionResult(
                        engine = OmrEngineId.CLARITY_OMR,
                        status = EngineRunStatus.UNAVAILABLE,
                        errorMessage = "Backend unreachable: ${err.message ?: "error"}"
                    )
                )
            }
            results.addAll(backendResults)
            usedBackend = backendResults.any { it.status == EngineRunStatus.OK }
        }

        // Always ensure primary Score Reader runs (local fallback if backend didn't supply it)
        val hasPrimaryOk = results.any { it.engine == OmrEngineId.SCORE_READER && it.status == EngineRunStatus.OK }
        if (!hasPrimaryOk) {
            val t0 = System.currentTimeMillis()
            val (localDoc, _) = sheetOmrEngine.transcribeSheetFile(file, title, isPdf) { msg, pct ->
                onProgress("Score Reader (On-Device): $msg", pct)
            }
            val elapsed = System.currentTimeMillis() - t0
            results.removeAll { it.engine == OmrEngineId.SCORE_READER }
            results.add(
                EngineTranscriptionResult(
                    engine = OmrEngineId.SCORE_READER,
                    status = EngineRunStatus.OK,
                    elapsedMs = elapsed,
                    score = localDoc,
                    executedLocally = true
                )
            )
        }

        // Ensure secondary engines are explicitly represented (honestly NOT_CONFIGURED if no backend)
        for (sec in listOf(OmrEngineId.AUDIVERIS, OmrEngineId.CLARITY_OMR)) {
            if (results.none { it.engine == sec }) {
                results.add(
                    EngineTranscriptionResult(
                        engine = sec,
                        status = if (backendUrl.isBlank()) EngineRunStatus.NOT_CONFIGURED else EngineRunStatus.UNAVAILABLE,
                        errorMessage = if (backendUrl.isBlank()) "Self-hosted backend not configured" else "Not returned by backend"
                    )
                )
            }
        }

        onProgress("Đang đối chiếu 10 hạng mục nốt nhạc & xác thực MusicXML...", 92)
        val consensus = MultiEngineConsensusEngine.adjudicate(
            results = results.sortedBy { it.engine.priorityOrder },
            usedMultiEngineBackend = usedBackend
        )
        val verifiedScore = consensus.verifiedScore
        val okEngineNames = consensus.perEngineResults
            .filter { it.status == EngineRunStatus.OK }
            .joinToString(" + ") { it.engine.displayName }
        val report = PianoHarmonyAnalyzer.buildReport(
            score = verifiedScore,
            sourceLabel = if (usedBackend) "Multi-Engine OMR ($okEngineNames)" else "Score Reader (On-Device · Audiveris/Clarity offline)",
            mediaDurationMs = ((verifiedScore.totalBeats / verifiedScore.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = consensus.overallConfidencePercent
        )
        return Triple(verifiedScore, report, consensus)
    }

    suspend fun separateStems(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): List<SeparatedStemResult> = stemSeparator.separateUri(uri, onProgress)

    fun createAutoArrangement(score: ScoreDocument): ScoreDocument {
        return ScoreArrangementEngine.generateLhRhArrangement(score)
    }

    fun transcribeMidiToSheet(bytes: ByteArray, fileName: String): Pair<ScoreDocument, AiTranscriptionReport> {
        val raw = MidiCodec.parseBytes(bytes, fileName).copy(
            isAiArrangement = false,
            sourceProvenance = "Original · MIDI Transcription"
        )
        val withPedals = if (raw.pedalEvents.isEmpty()) {
            raw.copy(pedalEvents = PianoHarmonyAnalyzer.generateSmartPedalEvents(raw))
        } else raw
        val enriched = ScoreSanitizer.clean(FingeringAnalyzer.applyAiFingeringToScore(withPedals, overwriteExisting = false))
        val verification = com.example.music.omr.OmrSelfVerifier.verify(enriched, validateXmlRoundtrip = true)
        val report = PianoHarmonyAnalyzer.buildReport(
            score = enriched,
            sourceLabel = "Studio MIDI-to-Sheet Quantizer (${verification.measureTimingValidCount}/${verification.totalMeasures} valid bars)",
            mediaDurationMs = ((enriched.totalBeats / enriched.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = verification.confidencePercent
        )
        return enriched to report
    }

    fun listUncertainNotes(score: ScoreDocument): List<VerificationIssue> {
        return com.example.music.omr.OmrSelfVerifier.verify(score, validateXmlRoundtrip = false).issues
    }

    fun applySmartFingering(score: ScoreDocument): ScoreDocument {
        return ScoreSanitizer.clean(FingeringAnalyzer.applyAiFingeringToScore(score, overwriteExisting = true))
    }

    fun applySmartPedaling(score: ScoreDocument): ScoreDocument {
        val generated = PianoHarmonyAnalyzer.generateSmartPedalEvents(score)
        return score.copy(pedalEvents = generated)
    }

    fun analyzeScore(score: ScoreDocument): AiTranscriptionReport {
        val verification = com.example.music.omr.OmrSelfVerifier.verify(score, validateXmlRoundtrip = false)
        return PianoHarmonyAnalyzer.buildReport(
            score = score,
            sourceLabel = if (score.isAiArrangement) score.sourceProvenance else "Studio AI Score Analysis",
            mediaDurationMs = ((score.totalBeats / score.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = verification.confidencePercent
        )
    }
}

/**
 * Shared Musical Intelligence Engine for Chord Recognition, Harmonic-Change Sustain Pedaling,
 * Difficulty Estimation, and Practice Coaching across Audio DSP, Sheet OMR, and Score Studio.
 */
object PianoHarmonyAnalyzer {

    fun inferChordSymbol(notes: List<ScoreNote>, keySig: KeySignature): String? {
        val sounding = notes.filter { !it.isRest && it.pitch != null }
        if (sounding.size < 2) return null
        val pcs = sounding.map { it.pitch!!.midiNumber % 12 }.toSet()
        val preferFlat = keySig.fifths < 0
        val names = if (preferFlat) {
            arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        } else {
            arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        }
        val bassPc = sounding.minByOrNull { it.pitch!!.midiNumber }?.pitch?.midiNumber?.rem(12)

        var bestLabel: String? = null
        var bestScore = -1

        for (root in pcs) {
            val hasMaj3 = ((root + 4) % 12) in pcs
            val hasMin3 = ((root + 3) % 12) in pcs
            val hasPerf5 = ((root + 7) % 12) in pcs
            val hasDim5 = ((root + 6) % 12) in pcs
            val hasAug5 = ((root + 8) % 12) in pcs
            val hasMin7 = ((root + 10) % 12) in pcs
            val hasMaj7 = ((root + 11) % 12) in pcs
            val hasSus4 = ((root + 5) % 12) in pcs && !hasMaj3 && !hasMin3
            val hasSus2 = ((root + 2) % 12) in pcs && !hasMaj3 && !hasMin3
            val has9 = ((root + 2) % 12) in pcs
            val bassBonus = if (root == bassPc) 3 else 0

            fun consider(score: Int, label: String) {
                val total = score + bassBonus
                if (total > bestScore) {
                    bestScore = total
                    bestLabel = label
                }
            }

            when {
                hasMaj3 && hasPerf5 && hasMaj7 -> consider(7, "${names[root]}maj7")
                hasMaj3 && hasPerf5 && hasMin7 -> consider(7, "${names[root]}7")
                hasMin3 && hasPerf5 && hasMin7 -> consider(7, "${names[root]}m7")
                hasMin3 && hasDim5 -> consider(6, "${names[root]}dim")
                hasMaj3 && hasAug5 -> consider(6, "${names[root]}aug")
                hasMaj3 && hasPerf5 && has9 -> consider(6, "${names[root]}add9")
                hasMaj3 && hasPerf5 -> consider(5, names[root])
                hasMin3 && hasPerf5 -> consider(5, "${names[root]}m")
                hasSus4 && hasPerf5 -> consider(4, "${names[root]}sus4")
                hasSus2 && hasPerf5 -> consider(4, "${names[root]}sus2")
                hasMaj3 -> consider(3, names[root])
                hasMin3 -> consider(3, "${names[root]}m")
                hasPerf5 -> consider(2, "${names[root]}5")
            }
        }
        return bestLabel
    }

    /**
     * Places realistic sustain pedal markings (Ped. / *) aligned to harmonic changes:
     * lifts and re-depresses mid-bar whenever the harmonic root changes cleanly between bar halves.
     */
    fun generateSmartPedalEvents(score: ScoreDocument): List<PedalEvent> {
        val pedalEvents = ArrayList<PedalEvent>()
        var cursorBeat = 0.0

        for (m in score.measures) {
            val ts = m.timeSignature ?: score.timeSignature
            val barBeats = (m.actualDurationBeats?.takeIf { it > 0.05 } ?: ts.measureQuarterBeats).coerceAtLeast(0.25)
            val realNotes = m.notes.filter { !it.isRest && it.pitch != null }
            val hasHarmony = realNotes.any { it.hand == Hand.LEFT } || realNotes.size >= 3

            if (hasHarmony) {
                val halfBar = barBeats * 0.5
                val firstHalfNotes = realNotes.filter { it.startBeatInMeasure < halfBar - 0.05 }
                val secondHalfNotes = realNotes.filter { it.startBeatInMeasure >= halfBar - 0.05 }

                val chord1 = inferChordSymbol(firstHalfNotes, score.keySignature)
                val chord2 = inferChordSymbol(secondHalfNotes, score.keySignature)
                val chordChangeMidBar = barBeats >= 3.0 &&
                    chord1 != null &&
                    chord2 != null &&
                    chord1 != chord2 &&
                    secondHalfNotes.any { it.hand == Hand.LEFT }

                if (chordChangeMidBar) {
                    pedalEvents.add(PedalEvent(beatGlobal = cursorBeat, isDown = true, pedalType = PedalType.SUSTAIN))
                    pedalEvents.add(PedalEvent(beatGlobal = cursorBeat + halfBar - 0.125, isDown = false, pedalType = PedalType.SUSTAIN))
                    pedalEvents.add(PedalEvent(beatGlobal = cursorBeat + halfBar, isDown = true, pedalType = PedalType.SUSTAIN))
                    pedalEvents.add(
                        PedalEvent(
                            beatGlobal = (cursorBeat + barBeats - 0.125).coerceAtLeast(cursorBeat + halfBar + 0.25),
                            isDown = false,
                            pedalType = PedalType.SUSTAIN
                        )
                    )
                } else {
                    pedalEvents.add(PedalEvent(beatGlobal = cursorBeat, isDown = true, pedalType = PedalType.SUSTAIN))
                    pedalEvents.add(
                        PedalEvent(
                            beatGlobal = (cursorBeat + barBeats - 0.125).coerceAtLeast(cursorBeat + 0.5),
                            isDown = false,
                            pedalType = PedalType.SUSTAIN
                        )
                    )
                }
            }
            cursorBeat += barBeats
        }
        return pedalEvents
    }

    fun buildReport(
        score: ScoreDocument,
        sourceLabel: String,
        mediaDurationMs: Long,
        usedVisualKeyframes: Boolean,
        confidencePercent: Int = 90
    ): AiTranscriptionReport {
        val sounding = score.measures.flatMap { m -> m.notes.filter { !it.isRest && it.pitch != null } }
        val rhCount = sounding.count { it.hand == Hand.RIGHT }
        val lhCount = sounding.count { it.hand == Hand.LEFT }
        val minMidi = sounding.minOfOrNull { it.pitch!!.midiNumber }
        val maxMidi = sounding.maxOfOrNull { it.pitch!!.midiNumber }
        val pitchRange = if (minMidi != null && maxMidi != null) {
            "${midiNoteName(minMidi)} – ${midiNoteName(maxMidi)}"
        } else {
            "—"
        }

        val chords = ArrayList<String>()
        score.measures.forEach { m ->
            val chord = inferChordSymbol(m.notes, score.keySignature)
            if (chord != null && chords.lastOrNull() != chord) {
                chords.add(chord)
            }
        }

        // Compute polyphony & rhythmic density for difficulty & coaching tips
        val onsetGroups = score.playbackEvents.groupBy { (it.startBeatGlobal * 12.0).roundToInt() }.values
        val avgPolyphony = if (onsetGroups.isNotEmpty()) {
            onsetGroups.map { it.size }.average().toFloat()
        } else 1.0f

        val totalBeats = score.totalBeats.coerceAtLeast(1.0)
        val notesPerBeat = sounding.size.toDouble() / totalBeats
        val maxJump = computeMaxHandJump(sounding)
        val hasFastSubdivisions = sounding.any { it.durationBeats <= 0.25 }

        val difficulty = when {
            (notesPerBeat >= 3.2 && avgPolyphony >= 2.2f) || (hasFastSubdivisions && score.tempoBpm >= 124) || maxJump >= 16 ->
                "Advanced"
            notesPerBeat >= 1.6 || avgPolyphony >= 1.6f || maxJump >= 10 ->
                "Intermediate"
            else ->
                "Beginner"
        }

        val tips = buildPracticeTips(
            score = score,
            rhCount = rhCount,
            lhCount = lhCount,
            avgPolyphony = avgPolyphony,
            maxJump = maxJump,
            chords = chords,
            difficulty = difficulty
        )

        val analysisText = buildString {
            append("On-device AI analyzed ${score.measures.size} measures (${sounding.size} notes: $rhCount RH / $lhCount LH) ")
            append("in ${score.keySignature.displayName}, ${score.timeSignature.displayName} meter at ${score.tempoBpm} BPM. ")
            if (chords.isNotEmpty()) {
                append("Detected harmony moves through ${chords.take(6).joinToString(" → ")}. ")
            }
            append("Estimated level: $difficulty (avg ${String.format("%.1f", avgPolyphony)} voices/onset, range $pitchRange).")
        }

        return AiTranscriptionReport(
            scoreId = score.id,
            title = score.title,
            composer = score.composer,
            detectedKey = score.keySignature.displayName,
            mode = score.keySignature.mode,
            timeSignatureLabel = score.timeSignature.displayName,
            tempoBpm = score.tempoBpm,
            measureCount = score.measures.size,
            noteCount = sounding.size,
            pedalEventCount = score.pedalEvents.size,
            chordProgression = chords.take(16),
            musicalAnalysis = analysisText,
            sourceLabel = sourceLabel,
            mediaDurationMs = mediaDurationMs,
            usedVisualKeyframes = usedVisualKeyframes,
            difficultyEstimate = difficulty,
            rhNoteCount = rhCount,
            lhNoteCount = lhCount,
            pitchRangeLabel = pitchRange,
            avgPolyphony = avgPolyphony,
            confidencePercent = confidencePercent.coerceIn(0, 99),
            practiceTips = tips
        )
    }

    private fun computeMaxHandJump(notes: List<ScoreNote>): Int {
        var maxJump = 0
        for (hand in listOf(Hand.RIGHT, Hand.LEFT)) {
            val handNotes = notes.filter { it.hand == hand }
            for (i in 1 until handNotes.size) {
                val j = abs(handNotes[i].pitch!!.midiNumber - handNotes[i - 1].pitch!!.midiNumber)
                if (j > maxJump) maxJump = j
            }
        }
        return maxJump
    }

    private fun buildPracticeTips(
        score: ScoreDocument,
        rhCount: Int,
        lhCount: Int,
        avgPolyphony: Float,
        maxJump: Int,
        chords: List<String>,
        difficulty: String
    ): List<String> {
        val tips = ArrayList<String>()
        val slowBpm = max(48, (score.tempoBpm * 0.72f).roundToInt())
        tips.add("Practice slow hands-separate at $slowBpm BPM before combining at ${score.tempoBpm} BPM.")
        if (abs(score.keySignature.fifths) >= 2) {
            tips.add("Warm up with the ${score.keySignature.displayName} scale and arpeggio to lock in key accidentals.")
        }
        if (maxJump >= 10) {
            tips.add("Watch wide position shifts (up to $maxJump semitones)—spot the target key before lifting.")
        }
        if (avgPolyphony >= 2.2f || (rhCount > 0 && lhCount > 0)) {
            tips.add("Voice the top melody notes slightly brighter than the accompaniment chords.")
        }
        if (score.pedalEvents.isNotEmpty() || chords.isNotEmpty()) {
            tips.add("Change sustain pedal cleanly on each harmony shift (${chords.take(4).joinToString(", ").ifBlank { "barline" }}) to keep bass crisp.")
        }
        if (difficulty == "Beginner" && tips.size < 3) {
            tips.add("Follow the 1–5 fingerings in Score Studio and Virtual Hands to build relaxed wrist motion.")
        }
        return tips.take(4)
    }
}
