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

import ai.config.AiTransConfig
import ai.core.pipeline.AiTransService
import ai.core.pipeline.CanonicalScoreAdapter
import ai.core.validation.ScoreValidator
import com.example.music.arrangement.ScoreArrangementEngine
import com.example.music.audio.AudioStemSeparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Unified On-Device Piano AI Facade.
 * Routes all transcription and validation tasks through the rebuilt, independent `AI/` engine
 * via `AiTransService` + `CanonicalScoreAdapter`. Legacy backup engines remain untouched on disk.
 */
class LocalPianoAiEngine(private val context: Context) {

    private val omrBackendClient = MultiEngineBackendClient(context)
    private val stemSeparator = AudioStemSeparator(context)
    val aiTransService: AiTransService = AiTransService(
        AiTransConfig(omrBackendUrl = omrBackendClient.getConfiguredBackendUrl())
    )

    fun getOmrBackendUrl(): String = omrBackendClient.getConfiguredBackendUrl()

    fun setOmrBackendUrl(rawUrl: String) {
        omrBackendClient.setConfiguredBackendUrl(rawUrl)
        aiTransService.config = aiTransService.config.copy(omrBackendUrl = omrBackendClient.getConfiguredBackendUrl())
    }

    suspend fun fetchOmrEngineStatuses(): List<EngineHealthInfo> = omrBackendClient.fetchEngineStatuses()

    suspend fun transcribeMedia(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        onProgress("Decoding audio/video media stream...", 10)
        val media = AndroidMediaBridge.decodeMediaUri(
            context = context,
            uri = uri,
            targetSampleRate = aiTransService.config.audioSampleRateHz,
            maxDurationSec = aiTransService.config.audioMaxDurationSec
        )
        val title = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.replace('_', ' ')
            ?.takeIf { it.isNotBlank() } ?: "Transcribed Audio"
        val output = if (media.isVideo) {
            aiTransService.transcribeVideo(media.pcm, media.sampleRate, media.keyframes, title, onProgress)
        } else {
            aiTransService.transcribeAudioPcm(media.pcm, media.sampleRate, title, onProgress)
        }
        val doc = ScoreSanitizer.clean(
            FingeringAnalyzer.applyAiFingeringToScore(
                CanonicalScoreAdapter.toScoreDocument(output.score),
                overwriteExisting = false
            )
        )
        val usedSheetFrames = output.diagnostics.any { it.contains("Adopted video sheet-frame OMR") }
        val report = PianoHarmonyAnalyzer.buildReport(
            score = doc,
            sourceLabel = "${output.score.sourceEngine} (${output.validation.validTimingMeasures}/${output.validation.totalMeasures} valid bars)",
            mediaDurationMs = media.durationMs.coerceAtLeast(
                ((doc.totalBeats / doc.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong()
            ),
            usedVisualKeyframes = usedSheetFrames,
            confidencePercent = output.validation.confidencePercent
        )
        doc to report
    }

    suspend fun transcribeLocalAudioFile(
        file: File,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> =
        transcribeMedia(Uri.fromFile(file), onProgress)

    suspend fun transcribeSheetFile(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Pair<ScoreDocument, AiTranscriptionReport> = withContext(Dispatchers.Default) {
        val output = runNewSheetEngine(file, title, isPdf, onProgress)
        val doc = ScoreSanitizer.clean(
            FingeringAnalyzer.applyAiFingeringToScore(
                CanonicalScoreAdapter.toScoreDocument(output.score),
                overwriteExisting = false
            )
        )
        val report = PianoHarmonyAnalyzer.buildReport(
            score = doc,
            sourceLabel = "${output.score.sourceEngine} (${output.validation.validTimingMeasures}/${output.validation.totalMeasures} valid bars)",
            mediaDurationMs = ((doc.totalBeats / doc.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = output.validation.confidencePercent
        )
        doc to report
    }

    /**
     * Multi-engine OMR pipeline powered by the rebuilt `AI/` engine:
     * Executes embedded/vector/external/Core OMR engines honestly without fabricating offline results,
     * validates MusicXML round-trip as single source of truth, and adapts status/issues cleanly.
     */
    suspend fun transcribeSheetMultiEngine(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ): Triple<ScoreDocument, AiTranscriptionReport, MultiEngineConsensusResult> = withContext(Dispatchers.Default) {
        aiTransService.config = aiTransService.config.copy(omrBackendUrl = omrBackendClient.getConfiguredBackendUrl())
        val output = runNewSheetEngine(file, title, isPdf, onProgress)
        val doc = ScoreSanitizer.clean(
            FingeringAnalyzer.applyAiFingeringToScore(
                CanonicalScoreAdapter.toScoreDocument(output.score),
                overwriteExisting = false
            )
        )

        val mappedEngines = output.enginesUsed.mapNotNull { e ->
            val engineId = when (e.engineId) {
                "audiveris" -> OmrEngineId.AUDIVERIS
                "homr" -> OmrEngineId.HOMR
                "score_reader", "oemer", "ai_core_omr", "vector_pdf_smufl", "pdf_embedded_musicxml", "pdf_embedded_midi" -> OmrEngineId.SCORE_READER
                "clarity_omr" -> OmrEngineId.CLARITY_OMR
                else -> null
            } ?: return@mapNotNull null
            val st = when (e.status.uppercase()) {
                "OK" -> EngineRunStatus.OK
                "OFFLINE_DRAFT" -> EngineRunStatus.OFFLINE_DRAFT
                "NOT_CONFIGURED" -> EngineRunStatus.NOT_CONFIGURED
                "ERROR" -> EngineRunStatus.ERROR
                else -> EngineRunStatus.UNAVAILABLE
            }
            val isLocal = e.engineId !in setOf("audiveris", "homr", "score_reader", "oemer", "clarity_omr")
            EngineTranscriptionResult(
                engine = engineId,
                status = st,
                elapsedMs = e.elapsedMs,
                score = if (st == EngineRunStatus.OK || st == EngineRunStatus.OFFLINE_DRAFT) doc else null,
                rawMusicXml = if (st == EngineRunStatus.OK || st == EngineRunStatus.OFFLINE_DRAFT) output.musicXml else null,
                errorMessage = if (st != EngineRunStatus.OK) e.detail else null,
                executedLocally = isLocal
            )
        }.sortedBy {
            when (it.status) {
                EngineRunStatus.OK -> 0
                EngineRunStatus.OFFLINE_DRAFT -> 1
                EngineRunStatus.ERROR -> 2
                EngineRunStatus.UNAVAILABLE -> 3
                EngineRunStatus.NOT_CONFIGURED -> 4
            }
        }.distinctBy { it.engine }

        val mappedIssues = output.validation.issues.map { i ->
            VerificationIssue(
                measureNumber = i.measureNumber,
                beatPosition = i.beatPosition,
                issueType = i.code,
                confidence = i.confidence,
                detail = i.detail,
                noteId = i.noteId.orEmpty()
            )
        }

        val realDisagreements = mappedIssues.filter { it.issueType == "ENGINE_DISAGREEMENT" }.map { iss ->
            com.example.music.omr.EngineDisagreement(
                measureNumber = iss.measureNumber,
                beatPosition = iss.beatPosition,
                category = com.example.music.omr.NotationCategory.PITCH,
                noteId = iss.noteId.orEmpty(),
                engineValues = emptyMap(),
                resolution = iss.detail
            )
        }

        val usedBackend = mappedEngines.any { !it.executedLocally && it.status == EngineRunStatus.OK }
        val usedOfflineDraft = output.enginesUsed.any { it.engineId == "ai_core_omr" } && !usedBackend
        val winningEngine = when {
            mappedEngines.any { it.engine == OmrEngineId.AUDIVERIS && it.status == EngineRunStatus.OK } -> OmrEngineId.AUDIVERIS
            mappedEngines.any { it.engine == OmrEngineId.HOMR && it.status == EngineRunStatus.OK } -> OmrEngineId.HOMR
            else -> OmrEngineId.SCORE_READER
        }
        val timingRatio = if (output.validation.totalMeasures > 0) {
            output.validation.validTimingMeasures.toDouble() / output.validation.totalMeasures
        } else 0.0
        val gateLabel = when {
            usedOfflineDraft || output.validation.validTimingMeasures == 0 || timingRatio < 0.50 -> "DRAFT_ONLY_INVALID"
            timingRatio < 0.85 || realDisagreements.isNotEmpty() -> "REVIEW_REQUIRED"
            else -> "VERIFIED"
        }
        val okNames = mappedEngines.filter { it.status == EngineRunStatus.OK }.joinToString(" + ") { it.engine.displayName }

        val consensus = MultiEngineConsensusResult(
            verifiedScore = doc,
            verifiedMusicXml = output.musicXml,
            primarySelectedEngine = winningEngine,
            perEngineResults = mappedEngines,
            categoryComparisons = com.example.music.omr.NotationCategory.entries.map { cat ->
                com.example.music.omr.NotationCategoryComparison(
                    category = cat,
                    measuresChecked = output.validation.totalMeasures,
                    measuresAgreed = output.validation.validTimingMeasures,
                    agreementPercent = output.validation.confidencePercent,
                    conflictCount = realDisagreements.size
                )
            },
            disagreements = realDisagreements,
            verificationIssues = mappedIssues,
            overallConfidencePercent = output.validation.confidencePercent,
            usedMultiEngineBackend = usedBackend,
            qualityGateStatus = gateLabel
        )
        val report = PianoHarmonyAnalyzer.buildReport(
            score = doc,
            sourceLabel = when {
                usedBackend -> "Self-Hosted OMR ($okNames)"
                usedOfflineDraft -> "Offline Draft CV — Review Required (Audiveris offline)"
                else -> "${output.score.sourceEngine} ($gateLabel)"
            },
            mediaDurationMs = ((doc.totalBeats / doc.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = output.validation.confidencePercent
        )
        Triple(doc, report, consensus)
    }

    private fun runNewSheetEngine(
        file: File,
        title: String,
        isPdf: Boolean,
        onProgress: (String, Int) -> Unit
    ) = if (isPdf) {
        aiTransService.transcribePdf(
            file = file,
            title = title,
            rasterizePages = { f, w, maxP -> AndroidMediaBridge.rasterizePdfPages(f, w, maxP) },
            decodeJpegBytes = { jpg -> AndroidMediaBridge.decodeJpegBytes(jpg) },
            onProgress = onProgress
        )
    } else {
        val gray = AndroidMediaBridge.decodeImageFile(file)
            ?: throw IllegalArgumentException("Unable to decode sheet image: ${file.name}")
        aiTransService.transcribeImage(file, title, gray, onProgress)
    }

    suspend fun separateStems(
        uri: Uri,
        onProgress: (String, Int) -> Unit
    ): List<SeparatedStemResult> = stemSeparator.separateUri(uri, onProgress)

    fun createAutoArrangement(score: ScoreDocument): ScoreDocument {
        return ScoreArrangementEngine.generateLhRhArrangement(score)
    }

    fun transcribeMidiToSheet(bytes: ByteArray, fileName: String): Pair<ScoreDocument, AiTranscriptionReport> {
        val output = aiTransService.transcribeMidi(bytes, fileName)
        val rawDoc = CanonicalScoreAdapter.toScoreDocument(output.score).copy(
            isAiArrangement = false,
            sourceProvenance = "AI/ MIDI Engine"
        )
        val withPedals = if (rawDoc.pedalEvents.isEmpty()) {
            rawDoc.copy(pedalEvents = PianoHarmonyAnalyzer.generateSmartPedalEvents(rawDoc))
        } else rawDoc
        val enriched = ScoreSanitizer.clean(FingeringAnalyzer.applyAiFingeringToScore(withPedals, overwriteExisting = false))
        val report = PianoHarmonyAnalyzer.buildReport(
            score = enriched,
            sourceLabel = "AI/ MIDI Engine (${output.validation.validTimingMeasures}/${output.validation.totalMeasures} valid bars)",
            mediaDurationMs = ((enriched.totalBeats / enriched.tempoBpm.coerceAtLeast(30)) * 60_000.0).roundToInt().toLong(),
            usedVisualKeyframes = false,
            confidencePercent = output.validation.confidencePercent
        )
        return enriched to report
    }

    fun listUncertainNotes(score: ScoreDocument): List<VerificationIssue> {
        val canonical = CanonicalScoreAdapter.fromScoreDocument(score)
        return ScoreValidator.validate(canonical, checkXmlRoundtrip = false).issues.map { i ->
            VerificationIssue(
                measureNumber = i.measureNumber,
                beatPosition = i.beatPosition,
                issueType = i.code,
                confidence = i.confidence,
                detail = i.detail,
                noteId = i.noteId.orEmpty()
            )
        }
    }

    fun applySmartFingering(score: ScoreDocument): ScoreDocument {
        return ScoreSanitizer.clean(FingeringAnalyzer.applyAiFingeringToScore(score, overwriteExisting = true))
    }

    fun applySmartPedaling(score: ScoreDocument): ScoreDocument {
        val generated = PianoHarmonyAnalyzer.generateSmartPedalEvents(score)
        return score.copy(pedalEvents = generated)
    }

    fun analyzeScore(score: ScoreDocument): AiTranscriptionReport {
        val canonical = CanonicalScoreAdapter.fromScoreDocument(score)
        val verification = ScoreValidator.validate(canonical, checkXmlRoundtrip = false)
        return PianoHarmonyAnalyzer.buildReport(
            score = score,
            sourceLabel = if (score.isAiArrangement) score.sourceProvenance else "AI/ Score Validator",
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
