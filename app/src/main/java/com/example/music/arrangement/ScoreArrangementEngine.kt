package com.example.music.arrangement

import com.example.ai.PianoHarmonyAnalyzer
import com.example.music.ScoreSanitizer
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.*
import java.util.UUID
import kotlin.math.abs

/**
 * Generates playable Left-Hand + Right-Hand Piano Arrangements from any ScoreDocument
 * while strictly marking `isAiArrangement = true` and `sourceProvenance = "AI Arrangement · LH/RH"`
 * so arrangements remain clearly separated from original faithful transcriptions.
 */
object ScoreArrangementEngine {

    fun generateLhRhArrangement(source: ScoreDocument): ScoreDocument {
        val arrId = "arr_${UUID.randomUUID().toString().take(8)}"
        val keySig = source.keySignature
        val preferFlat = keySig.fifths < 0
        val keyTonicMidi = 36 + tonicSemitoneOffset(keySig) // C2..B2 bass anchor

        var noteSeq = 0
        val arrangedMeasures = source.measures.map { m ->
            val ts = m.timeSignature ?: source.timeSignature
            val barBeats = ts.measureQuarterBeats.coerceAtLeast(1.0)
            val realNotes = m.notes.filter { !it.isRest && it.pitch != null }

            val outNotes = ArrayList<ScoreNote>()

            // 1. Right Hand: preserve melody voice + keep treble accompaniment concise (<= 3 notes per chord)
            val rhCandidates = realNotes.filter { it.hand == Hand.RIGHT }
            val fallbackMelody = if (rhCandidates.isEmpty()) {
                realNotes.filter { (it.pitch?.midiNumber ?: 0) >= 60 }
            } else rhCandidates

            fallbackMelody.groupBy { (it.startBeatInMeasure * 12).toInt() }.values.forEach { onsetNotes ->
                val sorted = onsetNotes.sortedByDescending { it.pitch!!.midiNumber }
                // Keep top melody + balanced 1-2 harmony tones inside 12-semitone comfortable span
                val topMidi = sorted.first().pitch!!.midiNumber
                val voiced = sorted.filter { abs(topMidi - it.pitch!!.midiNumber) <= 12 }.take(3)
                voiced.forEachIndexed { idx, n ->
                    outNotes.add(
                        n.copy(
                            id = "${arrId}_rh_${m.number}_${noteSeq++}",
                            hand = Hand.RIGHT,
                            staff = 1,
                            voice = 1,
                            chordWithPrevious = idx > 0,
                            velocity = if (idx == 0) (n.velocity + 8).coerceAtMost(112) else (n.velocity - 8).coerceAtLeast(58)
                        )
                    )
                }
            }

            // 2. Left Hand: synthesize broken chord / root-fifth-octave accompaniment anchored to detected chord
            val detectedChord = PianoHarmonyAnalyzer.inferChordSymbol(realNotes, keySig)
            val rootPc = chordRootPc(detectedChord) ?: (keyTonicMidi % 12)
            val rootMidi = ((36 + rootPc).let { if (it < 36) it + 12 else it }).coerceIn(36, 52)
            val fifthMidi = (rootMidi + 7).coerceIn(40, 60)
            val thirdMidi = (rootMidi + if (detectedChord?.contains("m") == true && !detectedChord.contains("maj")) 3 else 4).coerceIn(40, 62)
            val octMidi = (rootMidi + 12).coerceIn(48, 64)

            val existingLh = realNotes.filter { it.hand == Hand.LEFT }
            val lhPattern = if (existingLh.size >= 2) {
                // Ergonomically voice existing LH within <= 12 semitones & keep clear bass anchors
                val grouped = existingLh.groupBy { (it.startBeatInMeasure * 8).toInt() }
                grouped.values.flatMap { group ->
                    val bass = group.minByOrNull { it.pitch!!.midiNumber }!!
                    val kept = group.sortedBy { it.pitch!!.midiNumber }
                        .filter { abs(it.pitch!!.midiNumber - bass.pitch!!.midiNumber) <= 12 }
                        .take(3)
                    kept.mapIndexed { i, n ->
                        n.copy(
                            id = "${arrId}_lh_${m.number}_${noteSeq++}",
                            hand = Hand.LEFT,
                            staff = 2,
                            voice = 2,
                            chordWithPrevious = i > 0,
                            velocity = (n.velocity - 10).coerceIn(48, 86)
                        )
                    }
                }
            } else {
                // Build idiomatic broken piano pattern across the bar (Alberti / Arpeggio)
                val stepBeats = if (barBeats >= 3.0) 0.5 else 0.5
                val patternMidis = listOf(rootMidi, fifthMidi, thirdMidi, fifthMidi, rootMidi, fifthMidi, octMidi, fifthMidi)
                val generated = ArrayList<ScoreNote>()
                var cursor = 0.0
                var stepIdx = 0
                while (cursor + 0.25 <= barBeats + 1e-6) {
                    val dur = minOf(stepBeats, barBeats - cursor).coerceAtLeast(0.25)
                    val (nt, dot) = NoteType.fromDurationBeats(dur)
                    val pitch = Pitch.fromMidi(patternMidis[stepIdx % patternMidis.size], preferFlat = preferFlat)
                    val keyAlter = keySig.keyAlterForStep(pitch.step)
                    val acc = if (pitch.alter != keyAlter) {
                        when (pitch.alter) {
                            1 -> Accidental.SHARP
                            -1 -> Accidental.FLAT
                            0 -> Accidental.NATURAL
                            else -> Accidental.NONE
                        }
                    } else Accidental.NONE
                    generated.add(
                        ScoreNote(
                            id = "${arrId}_lh_gen_${m.number}_${noteSeq++}",
                            pitch = pitch,
                            isRest = false,
                            hand = Hand.LEFT,
                            staff = 2,
                            voice = 2,
                            startBeatInMeasure = cursor,
                            durationBeats = if (dot) nt.baseBeats * 1.5 else nt.baseBeats,
                            noteType = nt,
                            dotted = dot,
                            accidental = acc,
                            velocity = if (stepIdx % 4 == 0) 76 else 64
                        )
                    )
                    cursor += dur
                    stepIdx++
                }
                generated
            }
            outNotes.addAll(lhPattern)

            if (outNotes.none { it.hand == Hand.RIGHT }) {
                val (wr, wd) = NoteType.fromDurationBeats(barBeats)
                outNotes.add(
                    ScoreNote(
                        id = "${arrId}_m${m.number}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = barBeats,
                        noteType = wr,
                        dotted = wd
                    )
                )
            }

            m.copy(
                notes = outNotes.sortedWith(
                    compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
                )
            )
        }

        val cleanTitle = if (source.title.contains("(AI Arrangement)")) source.title else "${source.title} (AI Arrangement)"
        val prelim = source.copy(
            id = arrId,
            title = cleanTitle,
            composer = "${source.composer} · AI LH/RH Arr.",
            measures = arrangedMeasures,
            isEditable = true,
            isAiArrangement = true,
            sourceProvenance = "AI Arrangement · LH/RH"
        )
        val withPedals = prelim.copy(pedalEvents = PianoHarmonyAnalyzer.generateSmartPedalEvents(prelim))
        val withFingers = FingeringAnalyzer.applyAiFingeringToScore(withPedals, overwriteExisting = true)
        return ScoreSanitizer.clean(withFingers)
    }

    private fun tonicSemitoneOffset(key: KeySignature): Int {
        val majorRoots = mapOf(
            -7 to 11, -6 to 6, -5 to 1, -4 to 8, -3 to 3, -2 to 10, -1 to 5,
            0 to 0, 1 to 7, 2 to 2, 3 to 9, 4 to 4, 5 to 11, 6 to 6, 7 to 1
        )
        val maj = majorRoots[key.fifths.coerceIn(-7, 7)] ?: 0
        return if (key.mode.equals("minor", ignoreCase = true)) (maj + 9) % 12 else maj
    }

    private fun chordRootPc(symbol: String?): Int? {
        if (symbol.isNullOrBlank()) return null
        val letter = symbol.firstOrNull()?.uppercaseChar() ?: return null
        val base = when (letter) {
            'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11
            else -> return null
        }
        val mod = when {
            symbol.length >= 2 && symbol[1] == '#' -> 1
            symbol.length >= 2 && symbol[1] == 'b' -> -1
            else -> 0
        }
        return ((base + mod) % 12 + 12) % 12
    }
}
