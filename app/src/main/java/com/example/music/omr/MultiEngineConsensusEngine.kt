package com.example.music.omr

import com.example.ai.VerificationIssue
import com.example.music.model.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin multi-engine OMR normalizer, 10-dimension comparator, and conservative
 * consensus adjudicator.
 *
 * Guarantees:
 * 1. Never blindly merges conflicting notes or invents notes.
 * 2. Compares key signature, time signature, clef, pitch, octave, chords, rhythm,
 *    rests, ties, and accidentals measure-by-measure.
 * 3. Flags every unresolved disagreement on the actual note/measure (`isUncertain = true`)
 *    and records competing readings from each engine for manual review.
 * 4. Validates MusicXML round-trip so verified MusicXML is the single source of truth
 *    for Score Studio, Piano Player, Waterfall, and Virtual Hands.
 */
object MultiEngineConsensusEngine {

    fun adjudicate(
        results: List<EngineTranscriptionResult>,
        usedMultiEngineBackend: Boolean
    ): MultiEngineConsensusResult {
        val okResults = results
            .filter { it.status == EngineRunStatus.OK && it.score != null }
            .map { r -> r.copy(score = normalizePickupOffset(r.score!!)) }
            .sortedBy { it.engine.priorityOrder }

        require(okResults.isNotEmpty()) {
            "No OMR engine produced a valid notation score."
        }

        // Compute honest per-engine self-verification scores (timing, duplicates, accidentals, XML roundtrip)
        val selfReports = okResults.associate { r ->
            r.engine to OmrSelfVerifier.verify(r.score!!, validateXmlRoundtrip = true)
        }

        // Single-engine path: never fabricate multi-engine agreement
        if (okResults.size == 1) {
            val sole = okResults.first()
            val ver = selfReports.getValue(sole.engine)
            val xml = MusicXmlSerializer.serialize(sole.score!!)
            val verifiedDoc = runCatching {
                MusicXmlParser.parseXmlString(xml, sole.score.title, sole.score.id)
            }.getOrDefault(sole.score)
            return MultiEngineConsensusResult(
                verifiedScore = verifiedDoc,
                verifiedMusicXml = xml,
                primarySelectedEngine = sole.engine,
                perEngineResults = results,
                categoryComparisons = NotationCategory.entries.map { cat ->
                    NotationCategoryComparison(
                        category = cat,
                        measuresChecked = sole.score.measures.size,
                        measuresAgreed = sole.score.measures.size,
                        agreementPercent = ver.confidencePercent,
                        conflictCount = 0
                    )
                },
                disagreements = emptyList(),
                verificationIssues = ver.issues,
                overallConfidencePercent = ver.confidencePercent,
                usedMultiEngineBackend = usedMultiEngineBackend
            )
        }

        // Choose base candidate: highest (agreementScore, validTimingRatio, -priority)
        val allMeasureNums = okResults.flatMap { r -> r.score!!.measures.map { it.number } }.distinct().sorted()
        val measureMaps = okResults.associate { r -> r.engine to r.score!!.measures.associateBy { it.number } }

        val engineAgreementScores = mutableMapOf<OmrEngineId, Int>()
        for (r in okResults) {
            val eng = r.engine
            var score = 0
            for (mNum in allMeasureNums) {
                val mSelf = measureMaps.getValue(eng)[mNum] ?: continue
                for (cat in NotationCategory.entries) {
                    val sigSelf = measureSignature(mSelf, r.score!!, cat)
                    score += okResults.count { other ->
                        other.engine != eng &&
                            measureMaps.getValue(other.engine)[mNum]?.let { om ->
                                measureSignature(om, other.score!!, cat) == sigSelf
                            } == true
                    }
                }
            }
            // Slight bonus for passing structural measure timing validation
            val ver = selfReports.getValue(eng)
            if (ver.totalMeasures > 0 && ver.measureTimingValidCount == ver.totalMeasures) {
                score += 2
            }
            engineAgreementScores[eng] = score
        }

        val chosenResult = okResults.maxWith(
            compareBy<EngineTranscriptionResult>(
                {
                    val v = selfReports.getValue(it.engine)
                    if (v.totalMeasures > 0) v.measureTimingValidCount.toDouble() / v.totalMeasures else 0.0
                },
                { -selfReports.getValue(it.engine).duplicateCount },
                { engineAgreementScores[it.engine] ?: 0 },
                { -it.engine.priorityOrder }
            )
        )
        val baseScore = chosenResult.score!!

        val disagreements = mutableListOf<EngineDisagreement>()
        val extraIssues = mutableListOf<VerificationIssue>()
        val catChecked = NotationCategory.entries.associateWith { 0 }.toMutableMap()
        val catAgreed = NotationCategory.entries.associateWith { 0 }.toMutableMap()
        val catConflicts = NotationCategory.entries.associateWith { 0 }.toMutableMap()
        val flaggedNoteIds = mutableMapOf<String, Float>()

        val updatedMeasures = baseScore.measures.toMutableList()
        val baseMeasureIndexByNum = baseScore.measures.withIndex().associate { it.value.number to it.index }

        for (mNum in allMeasureNums) {
            val baseMIdx = baseMeasureIndexByNum[mNum]
            val baseMeasure = baseMIdx?.let { updatedMeasures[it] }
            for (cat in NotationCategory.entries) {
                val sigs = linkedMapOf<OmrEngineId, String>()
                for (r in okResults) {
                    val m = measureMaps.getValue(r.engine)[mNum] ?: continue
                    sigs[r.engine] = measureSignature(m, r.score!!, cat)
                }
                if (sigs.size < 2) continue
                catChecked[cat] = (catChecked[cat] ?: 0) + 1
                val unique = sigs.values.toSet()
                if (unique.size == 1) {
                    catAgreed[cat] = (catAgreed[cat] ?: 0) + 1
                } else {
                    catConflicts[cat] = (catConflicts[cat] ?: 0) + 1
                    val grouped = sigs.entries.groupBy({ it.value }, { it.key })
                    val majority = grouped.entries.maxByOrNull { it.value.size }
                    val hasStrictMajority = majority != null && majority.value.size > sigs.size / 2.0
                    val chosenSig = baseMeasure?.let { measureSignature(it, baseScore, cat) }

                    // Never blindly invent/overwrite notes: if a strict 2-of-3 majority agrees
                    // on a DIFFERENT engine's whole measure and that measure is structurally valid,
                    // adopt ONLY the verified measure cleanly; otherwise keep base & flag uncertain!
                    val resolution = if (hasStrictMajority && majority.key != chosenSig && baseMIdx != null) {
                        val repEngine = majority.value.minByOrNull { it.priorityOrder }!!
                        val repMeasure = measureMaps.getValue(repEngine)[mNum]
                        val repReport = selfReports.getValue(repEngine)
                        val isValidHeader = repMeasure != null && when (cat) {
                            NotationCategory.KEY_SIGNATURE -> (repMeasure.keySignature?.fifths ?: 0) in -7..7
                            NotationCategory.TIME_SIGNATURE -> {
                                val ts = repMeasure.timeSignature
                                ts == null || (ts.beats in 1..16 && ts.beatType in setOf(1, 2, 4, 8, 16, 32))
                            }
                            NotationCategory.CLEF -> repMeasure.clefChanges.isNotEmpty()
                            else -> false
                        }
                        if (cat in setOf(NotationCategory.KEY_SIGNATURE, NotationCategory.TIME_SIGNATURE, NotationCategory.CLEF) && repMeasure != null && isValidHeader) {
                            updatedMeasures[baseMIdx] = applyHeaderAttribute(updatedMeasures[baseMIdx], repMeasure, cat)
                            "Adopted ${majority.value.size}/${sigs.size} valid majority (${majority.value.joinToString { it.displayName }})"
                        } else if (repMeasure != null && repReport.duplicateCount == 0 && cat == NotationCategory.PITCH) {
                            // Keep flagged so user sees dissenting reading instead of silent merge
                            "Majority (${majority.value.size}/${sigs.size}: ${majority.value.joinToString { it.displayName }}) disagrees with ${chosenResult.engine.displayName}; flagged for review"
                        } else {
                            "Flagged for review (kept ${chosenResult.engine.displayName})"
                        }
                    } else if (hasStrictMajority) {
                        "Kept ${majority.value.size}/${sigs.size} majority (${majority.value.joinToString { it.displayName }})"
                    } else {
                        "Split decision — flagged for manual review (kept ${chosenResult.engine.displayName})"
                    }

                    val conf = if (hasStrictMajority) 0.70f else 0.45f
                    val targetNoteIds = baseMeasure?.notes
                        ?.filter { !it.isRest }
                        ?.map { it.id }
                        .orEmpty()
                    val firstNoteId = targetNoteIds.firstOrNull().orEmpty()
                    for (nid in targetNoteIds) {
                        val existingConf = flaggedNoteIds[nid] ?: 1.0f
                        if (conf < existingConf) flaggedNoteIds[nid] = conf
                    }

                    disagreements.add(
                        EngineDisagreement(
                            measureNumber = mNum,
                            beatPosition = baseMeasure?.notes?.firstOrNull()?.startBeatInMeasure ?: 0.0,
                            category = cat,
                            noteId = firstNoteId,
                            engineValues = sigs,
                            resolution = resolution
                        )
                    )
                    val summary = sigs.entries.joinToString(" | ") { (eng, v) ->
                        "${eng.displayName}: ${v.ifBlank { "∅" }.take(38)}"
                    }
                    extraIssues.add(
                        VerificationIssue(
                            measureNumber = mNum,
                            beatPosition = 0.0,
                            issueType = "Engine Disagreement: ${cat.label}",
                            confidence = conf,
                            detail = "M.$mNum ${cat.label} — $summary → $resolution",
                            noteId = firstNoteId
                        )
                    )
                }
            }
        }

        // Apply uncertainty flags onto conflicting notes (never fabricating new notes)
        val finalMeasures = updatedMeasures.map { m ->
            val updatedNotes = m.notes.map { n ->
                val flaggedConf = flaggedNoteIds[n.id]
                if (flaggedConf != null && flaggedConf < n.confidence) {
                    n.copy(
                        confidence = flaggedConf,
                        isUncertain = flaggedConf < 0.72f || n.isUncertain
                    )
                } else {
                    n
                }
            }
            m.copy(notes = updatedNotes)
        }

        val mergedDoc = baseScore.copy(
            measures = finalMeasures,
            sourceProvenance = "Multi-Engine OMR (${okResults.joinToString(" + ") { it.engine.displayName }})"
        )

        // Single source of truth: verify serialized MusicXML round-trip while keeping
        // standard MusicXML clean (no custom tags) and preserving conflict/uncertainty flags in-app.
        val uncertaintyBySlot = mutableMapOf<String, Float>()
        for (m in finalMeasures) {
            for (n in m.notes) {
                if (n.isUncertain || n.confidence < 0.72f) {
                    val key = "${m.number}_${slot(n.startBeatInMeasure)}_${n.staff}_${n.pitch?.midiNumber ?: -1}"
                    val prev = uncertaintyBySlot[key] ?: 1.0f
                    if (n.confidence < prev) uncertaintyBySlot[key] = n.confidence
                }
            }
        }
        val verifiedXml = MusicXmlSerializer.serialize(mergedDoc)
        val roundTripped = runCatching {
            val parsed = MusicXmlParser.parseXmlString(verifiedXml, mergedDoc.title, mergedDoc.id)
            parsed.copy(
                sourceProvenance = mergedDoc.sourceProvenance,
                measures = parsed.measures.map { m ->
                    m.copy(
                        notes = m.notes.map { n ->
                            val key = "${m.number}_${slot(n.startBeatInMeasure)}_${n.staff}_${n.pitch?.midiNumber ?: -1}"
                            val flagged = uncertaintyBySlot[key]
                            if (flagged != null) {
                                n.copy(confidence = flagged, isUncertain = flagged < 0.72f)
                            } else n
                        }
                    )
                }
            )
        }.getOrDefault(mergedDoc)

        val rtNoteIdBySlot = mutableMapOf<String, String>()
        for (m in roundTripped.measures) {
            for (n in m.notes) {
                val key = "${m.number}_${slot(n.startBeatInMeasure)}_${n.staff}_${n.pitch?.midiNumber ?: -1}"
                rtNoteIdBySlot.putIfAbsent(key, n.id)
            }
        }
        val oldIdToSlot = mutableMapOf<String, String>()
        for (m in finalMeasures) {
            for (n in m.notes) {
                oldIdToSlot[n.id] = "${m.number}_${slot(n.startBeatInMeasure)}_${n.staff}_${n.pitch?.midiNumber ?: -1}"
            }
        }
        val remappedDisagreements = disagreements.map { d ->
            val mappedId = oldIdToSlot[d.noteId]?.let { rtNoteIdBySlot[it] } ?: d.noteId
            d.copy(noteId = mappedId)
        }
        val remappedExtraIssues = extraIssues.map { iss ->
            val mappedId = oldIdToSlot[iss.noteId]?.let { rtNoteIdBySlot[it] } ?: iss.noteId
            iss.copy(noteId = mappedId)
        }

        val selfFinal = OmrSelfVerifier.verify(roundTripped, validateXmlRoundtrip = false)
        val comparisons = NotationCategory.entries.map { cat ->
            val checked = catChecked[cat] ?: 0
            val agreed = catAgreed[cat] ?: 0
            val conflicts = catConflicts[cat] ?: 0
            val pct = if (checked == 0) 100 else ((agreed * 100.0) / checked).roundToInt()
            NotationCategoryComparison(
                category = cat,
                measuresChecked = checked,
                measuresAgreed = agreed,
                agreementPercent = pct,
                conflictCount = conflicts
            )
        }

        val avgAgreePct = comparisons.map { it.agreementPercent }.average()
        val timingRatio = if (selfFinal.totalMeasures > 0) {
            selfFinal.measureTimingValidCount.toDouble() / selfFinal.totalMeasures
        } else 1.0
        // Blind-voting guard: three agreeing engines that all fail measure timing validation
        // MUST NOT earn inflated confidence.
        val structuralCap = when {
            selfFinal.totalMeasures > 0 && selfFinal.measureTimingValidCount == 0 -> 45
            timingRatio < 0.5 -> 62
            timingRatio < 0.85 -> 78
            else -> 99
        }
        val combinedConf = (avgAgreePct * 0.50 + selfFinal.confidencePercent * 0.50)
            .roundToInt()
            .coerceIn(0, structuralCap)

        return MultiEngineConsensusResult(
            verifiedScore = roundTripped,
            verifiedMusicXml = verifiedXml,
            primarySelectedEngine = chosenResult.engine,
            perEngineResults = results,
            categoryComparisons = comparisons,
            disagreements = remappedDisagreements,
            verificationIssues = (selfFinal.issues + remappedExtraIssues).distinctBy {
                "${it.measureNumber}_${it.issueType}_${it.noteId}"
            },
            overallConfidencePercent = combinedConf,
            usedMultiEngineBackend = usedMultiEngineBackend
        )
    }

    /**
     * Benchmarks any set of real engine outputs against ground-truth MusicXML scores
     * across all 10 notation categories and reports which engine wins each category.
     */
    fun benchmark(
        pairs: List<Pair<ScoreDocument, List<EngineTranscriptionResult>>>
    ): MultiEngineBenchmarkReport {
        val hitMap = mutableMapOf<Pair<OmrEngineId, NotationCategory>, Int>()
        val totalMap = mutableMapOf<Pair<OmrEngineId, NotationCategory>, Int>()

        for ((rawTruth, engineResults) in pairs) {
            val truth = normalizePickupOffset(rawTruth)
            val truthByNum = truth.measures.associateBy { it.number }
            for (r in engineResults) {
                if (r.status != EngineRunStatus.OK || r.score == null) continue
                val normPred = normalizePickupOffset(r.score)
                val predByNum = normPred.measures.associateBy { it.number }
                for (cat in NotationCategory.entries) {
                    val key = r.engine to cat
                    for ((mNum, tm) in truthByNum) {
                        totalMap[key] = (totalMap[key] ?: 0) + 1
                        val pm = predByNum[mNum]
                        if (pm != null && measureSignature(tm, truth, cat) == measureSignature(pm, r.score, cat)) {
                            hitMap[key] = (hitMap[key] ?: 0) + 1
                        }
                    }
                }
            }
        }

        val accuracies = totalMap.keys
            .sortedWith(compareBy({ it.second.ordinal }, { it.first.priorityOrder }))
            .map { key ->
                val hit = hitMap[key] ?: 0
                val total = totalMap[key] ?: 0
                val pct = if (total == 0) 0.0 else ((hit * 10000.0) / total).roundToInt() / 100.0
                EngineCategoryAccuracy(
                    engine = key.first,
                    category = key.second,
                    matchedMeasures = hit,
                    totalMeasures = total,
                    accuracyPercent = pct
                )
            }

        val winners = NotationCategory.entries.mapNotNull { cat ->
            val best = accuracies
                .filter { it.category == cat }
                .maxWithOrNull(compareBy<EngineCategoryAccuracy>({ it.accuracyPercent }, { -it.engine.priorityOrder }))
            best?.let { cat to (it.engine to it.accuracyPercent) }
        }.toMap()

        return MultiEngineBenchmarkReport(
            pieceCount = pairs.size,
            accuracies = accuracies,
            bestEngineByCategory = winners
        )
    }

    private fun normalizePickupOffset(doc: ScoreDocument): ScoreDocument {
        val firstNum = doc.measures.firstOrNull()?.number ?: return doc
        if (firstNum != 0) return doc
        return doc.copy(
            measures = doc.measures.map { m -> m.copy(number = m.number + 1) }
        )
    }

    private fun applyHeaderAttribute(
        target: ScoreMeasure,
        donor: ScoreMeasure,
        category: NotationCategory
    ): ScoreMeasure = when (category) {
        NotationCategory.KEY_SIGNATURE -> target.copy(keySignature = donor.keySignature)
        NotationCategory.TIME_SIGNATURE -> target.copy(timeSignature = donor.timeSignature)
        NotationCategory.CLEF -> target.copy(clefChanges = donor.clefChanges)
        else -> target
    }

    internal fun measureSignature(
        measure: ScoreMeasure,
        doc: ScoreDocument,
        category: NotationCategory
    ): String {
        val effKey = measure.keySignature ?: doc.keySignature
        val effTime = measure.timeSignature ?: doc.timeSignature
        return when (category) {
            NotationCategory.KEY_SIGNATURE -> "${effKey.fifths}:${effKey.mode}"
            NotationCategory.TIME_SIGNATURE -> "${effTime.beats}/${effTime.beatType}"
            NotationCategory.CLEF -> {
                val rClef = measure.clefChanges[1] ?: measure.notes.firstOrNull { it.staff == 1 }?.clef ?: Clef.TREBLE
                val lClef = measure.clefChanges[2] ?: measure.notes.firstOrNull { it.staff == 2 }?.clef ?: Clef.BASS
                "1:${rClef.name},2:${lClef.name}"
            }
            NotationCategory.PITCH -> {
                measure.notes
                    .filter { !it.isRest && it.pitch != null }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.pitch?.octave }, { it.pitch?.step }, { it.pitch?.alter }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${it.pitch?.step}${it.pitch?.alter}" }
            }
            NotationCategory.OCTAVE -> {
                measure.notes
                    .filter { !it.isRest && it.pitch != null }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.pitch?.octave }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${it.pitch?.octave}" }
            }
            NotationCategory.CHORD -> {
                measure.notes
                    .filter { !it.isRest && it.pitch != null }
                    .groupBy { slot(it.startBeatInMeasure) to it.staff }
                    .filterValues { it.size >= 2 }
                    .entries
                    .sortedWith(compareBy({ it.key.first }, { it.key.second }))
                    .joinToString("|") { (k, group) ->
                        val tones = group.mapNotNull { it.pitch?.label }.sorted().joinToString(",")
                        "${k.first}:${k.second}=$tones"
                    }
            }
            NotationCategory.RHYTHM -> {
                measure.notes
                    .filter { !it.isRest }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.durationBeats }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${formatDur(it.durationBeats)}" }
            }
            NotationCategory.REST -> {
                measure.notes
                    .filter { it.isRest }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.durationBeats }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${formatDur(it.durationBeats)}" }
            }
            NotationCategory.TIE -> {
                measure.notes
                    .filter { !it.isRest && it.pitch != null }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.pitch?.midiNumber }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${if (it.tieStart) 1 else 0}${if (it.tieStop) 1 else 0}" }
            }
            NotationCategory.ACCIDENTAL -> {
                measure.notes
                    .filter { !it.isRest && it.pitch != null }
                    .sortedWith(compareBy({ slot(it.startBeatInMeasure) }, { it.staff }, { it.pitch?.step }, { it.pitch?.alter }))
                    .joinToString("|") { "${slot(it.startBeatInMeasure)}:${it.staff}:${it.pitch?.step}:${it.pitch?.alter}:${it.accidental.name}" }
            }
        }
    }

    private fun slot(beat: Double): Int = (beat * 240.0).roundToInt()

    private fun formatDur(beats: Double): String {
        val r = (beats * 1000.0).roundToInt() / 1000.0
        return if (abs(r - r.roundToInt()) < 1e-3) "${r.roundToInt()}" else "$r"
    }
}
