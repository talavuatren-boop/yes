package com.example.music.harmony

import com.example.music.model.Hand
import com.example.music.model.KeySignature
import com.example.music.model.NoteType
import com.example.music.model.Pitch
import com.example.music.model.ScoreDocument
import com.example.music.model.ScoreFormat
import com.example.music.model.ScoreMeasure
import com.example.music.model.ScoreNote
import com.example.music.model.TimeSignature
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ArrangementTier(
    val labelVi: String,
    val badgeVi: String,
    val descriptionVi: String
) {
    BASIC(
        labelVi = "Cơ bản",
        badgeVi = "Dễ tập",
        descriptionVi = "Hợp âm bấm nguyên khối tay phải + bass gốc tay trái, ít nốt, dễ nhìn ngón tay."
    ),
    ADVANCED_BALLAD(
        labelVi = "Ballad hay",
        badgeVi = "Nâng cao",
        descriptionVi = "Hợp âm mở màu (add9/maj7/min7), tay trái rải 1–5–8–10 mượt mà, tay phải điểm nốt treo tinh tế."
    ),
    ADVANCED_ROCK(
        labelVi = "Rock / Dồn dập",
        badgeVi = "Ít khoảng trống",
        descriptionVi = "Tay trái đánh bass quãng 8 chạy móc đơn liên tục, tay phải chặt hợp âm & đảo phách dồn dập."
    ),
    ADVANCED_GROOVE(
        labelVi = "Pop / Groove",
        badgeVi = "Nâng cao",
        descriptionVi = "Đệm nhịp hiện đại có nhấn nhá, tự thích ứng với nhịp 2/4, 3/4, 4/4 hoặc 6/8."
    )
}

data class ChordSpan(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val rootPc: Int,
    val bassPc: Int,
    val quality: ChordQuality,
    val symbol: String,
    val romanNumeral: String,
    val confidence: Float = 0.85f
)

data class ArrangedNote(
    val id: String = UUID.randomUUID().toString(),
    val midi: Int,
    val hand: Hand,
    val startBeatInMeasure: Double,
    val durationBeats: Double,
    val velocity: Int,
    val finger: Int? = null,
    val label: String = Pitch.fromMidi(midi).label.filter { !it.isDigit() }
)

data class ArrangedMeasure(
    val measureIndex: Int,
    val measureNumber: Int,
    val startMs: Long,
    val endMs: Long,
    val chord: ChordSpan,
    val notes: List<ArrangedNote>,
    val rhChordMidis: List<Int>,
    val lhBassMidis: List<Int>,
    val rhFingerByMidi: Map<Int, Int>,
    val lhFingerByMidi: Map<Int, Int>
)

data class SongArrangementPlan(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val sourceLabel: String,
    val mediaUriString: String? = null,
    val isVideo: Boolean = false,
    val estimatedKeyLabel: String,
    val keyRootPc: Int,
    val isMinor: Boolean,
    val timeSignature: TimeSignature,
    val tempoBpm: Int,
    val detectedVibe: ArrangementTier,
    val transposeSemitones: Int = 0,
    val totalDurationMs: Long,
    val tier: ArrangementTier,
    val measures: List<ArrangedMeasure>,
    val secondBySecondChords: List<ChordSpan>
) {
    /** Returns the active measure matching playback position in ms. */
    fun measureAtMs(positionMs: Long): ArrangedMeasure? {
        if (measures.isEmpty()) return null
        val clamped = positionMs.coerceIn(0L, totalDurationMs.coerceAtLeast(1L))
        return measures.firstOrNull { clamped in it.startMs until it.endMs } ?: measures.last()
    }

    /** Returns the raw 1-second chord label matching playback position in ms. */
    fun secondChordAtMs(positionMs: Long): ChordSpan? {
        if (secondBySecondChords.isEmpty()) return measureAtMs(positionMs)?.chord
        val clamped = positionMs.coerceIn(0L, totalDurationMs.coerceAtLeast(1L))
        return secondBySecondChords.firstOrNull { clamped in it.startMs until it.endMs }
            ?: secondBySecondChords.last()
    }
}

/**
 * Generates Basic and Advanced (Ballad / Rock Driving / Pop Groove) piano accompaniment
 * arrangements from detected chord timelines or existing [ScoreDocument]s.
 */
object AccompanimentStyleEngine {

    private val SHARP_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val FLAT_NAMES = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")

    fun chordSymbol(rootPc: Int, bassPc: Int, quality: ChordQuality, preferFlat: Boolean = false): String {
        val names = if (preferFlat) FLAT_NAMES else SHARP_NAMES
        val r = ((rootPc % 12) + 12) % 12
        val b = ((bassPc % 12) + 12) % 12
        val base = "${names[r]}${quality.suffix}"
        return if (b != r) "$base/${names[b]}" else base
    }

    fun transposePlan(
        source: SongArrangementPlan,
        newTransposeSemitones: Int,
        newTier: ArrangementTier = source.tier
    ): SongArrangementPlan {
        val delta = newTransposeSemitones - source.transposeSemitones
        if (delta == 0 && newTier == source.tier) return source

        val transposedKeyRoot = ((source.keyRootPc + delta) % 12 + 12) % 12
        val preferFlat = transposedKeyRoot in setOf(1, 3, 5, 8, 10)
        val names = if (preferFlat) FLAT_NAMES else SHARP_NAMES
        val newKeyLabel = "${names[transposedKeyRoot]} ${if (source.isMinor) "Minor" else "Major"}"

        val newSpans = source.measures.map { m ->
            val nr = ((m.chord.rootPc + delta) % 12 + 12) % 12
            val nb = ((m.chord.bassPc + delta) % 12 + 12) % 12
            m.chord.copy(
                rootPc = nr,
                bassPc = nb,
                symbol = chordSymbol(nr, nb, m.chord.quality, preferFlat),
                romanNumeral = HarmonyRhythmAnalyzer.toRomanNumeral(nr, m.chord.quality, transposedKeyRoot, source.isMinor)
            )
        }
        val newSeconds = source.secondBySecondChords.map { ch ->
            val nr = ((ch.rootPc + delta) % 12 + 12) % 12
            val nb = ((ch.bassPc + delta) % 12 + 12) % 12
            ch.copy(
                rootPc = nr,
                bassPc = nb,
                symbol = chordSymbol(nr, nb, ch.quality, preferFlat),
                romanNumeral = HarmonyRhythmAnalyzer.toRomanNumeral(nr, ch.quality, transposedKeyRoot, source.isMinor)
            )
        }
        val arranged = arrangeMeasures(
            chordSpans = newSpans,
            timeSignature = source.timeSignature,
            tier = newTier,
            keyRootPc = transposedKeyRoot,
            isMinor = source.isMinor
        )
        return source.copy(
            estimatedKeyLabel = newKeyLabel,
            keyRootPc = transposedKeyRoot,
            transposeSemitones = newTransposeSemitones.coerceIn(-12, 12),
            tier = newTier,
            measures = arranged,
            secondBySecondChords = newSeconds
        )
    }

    fun fromScoreDocument(
        score: ScoreDocument,
        tier: ArrangementTier = ArrangementTier.BASIC
    ): SongArrangementPlan {
        val analysis = HarmonyRhythmAnalyzer.analyzeScore(score)
        val ts = score.timeSignature
        val bpm = score.tempoBpm.coerceIn(48, 190)
        val msPerQuarter = 60_000.0 / bpm
        val barBeats = ts.measureQuarterBeats
        val barMs = (barBeats * msPerQuarter).roundToInt().toLong().coerceAtLeast(800L)

        val spans = analysis.chordsByMeasure.mapIndexed { idx, ch ->
            val start = idx * barMs
            ChordSpan(
                index = idx,
                startMs = start,
                endMs = start + barMs,
                rootPc = ch.rootPitchClass,
                bassPc = ch.bassPitchClass,
                quality = ch.quality,
                symbol = ch.symbol,
                romanNumeral = ch.romanNumeral,
                confidence = ch.confidence
            )
        }.ifEmpty {
            listOf(
                ChordSpan(
                    index = 0, startMs = 0L, endMs = barMs,
                    rootPc = analysis.keyRootPc, bassPc = analysis.keyRootPc,
                    quality = if (analysis.isMinor) ChordQuality.MINOR else ChordQuality.MAJOR,
                    symbol = chordSymbol(analysis.keyRootPc, analysis.keyRootPc, if (analysis.isMinor) ChordQuality.MINOR else ChordQuality.MAJOR),
                    romanNumeral = if (analysis.isMinor) "i" else "I",
                    confidence = 0.6f
                )
            )
        }

        val totalMs = spans.last().endMs
        val vibe = when {
            bpm >= 118 -> ArrangementTier.ADVANCED_ROCK
            bpm <= 84 -> ArrangementTier.ADVANCED_BALLAD
            else -> ArrangementTier.ADVANCED_GROOVE
        }
        val arranged = arrangeMeasures(
            chordSpans = spans,
            timeSignature = ts,
            tier = tier,
            keyRootPc = analysis.keyRootPc,
            isMinor = analysis.isMinor
        )
        val seconds = expandToSeconds(spans, totalMs)
        return SongArrangementPlan(
            title = score.title,
            sourceLabel = "Từ bản nhạc • ${ts.displayName} • $bpm BPM",
            mediaUriString = null,
            isVideo = false,
            estimatedKeyLabel = analysis.estimatedKeyLabel,
            keyRootPc = analysis.keyRootPc,
            isMinor = analysis.isMinor,
            timeSignature = ts,
            tempoBpm = bpm,
            detectedVibe = vibe,
            transposeSemitones = 0,
            totalDurationMs = totalMs,
            tier = tier,
            measures = arranged,
            secondBySecondChords = seconds
        )
    }

    fun expandToSeconds(spans: List<ChordSpan>, totalDurationMs: Long): List<ChordSpan> {
        if (spans.isEmpty() || totalDurationMs <= 0L) return emptyList()
        val out = ArrayList<ChordSpan>()
        val totalSec = ((totalDurationMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        for (sec in 0 until totalSec) {
            val midMs = sec * 1000L + 500L
            val found = spans.firstOrNull { midMs in it.startMs until it.endMs } ?: spans.last()
            out.add(found.copy(index = sec, startMs = sec * 1000L, endMs = (sec + 1) * 1000L))
        }
        return out
    }

    fun arrangeMeasures(
        chordSpans: List<ChordSpan>,
        timeSignature: TimeSignature,
        tier: ArrangementTier,
        keyRootPc: Int,
        isMinor: Boolean
    ): List<ArrangedMeasure> {
        val barBeats = timeSignature.measureQuarterBeats.coerceAtLeast(1.5)
        var prevRhCenter = 64.0
        var prevRhVoicing: List<Int> = emptyList()
        var prevLhRoot = 43

        return chordSpans.mapIndexed { idx, chord ->
            val rawIntervals = chordIntervals(chord.quality)
            val colorIntervals = if (tier == ArrangementTier.ADVANCED_BALLAD) {
                enrichBalladIntervals(chord.rootPc, chord.quality, keyRootPc, isMinor)
            } else {
                rawIntervals
            }

            // Voice-lead RH triad/color chord using common-tone retention + minimal step distance
            val rhVoicing = chooseSmoothVoicing(
                rootPc = chord.rootPc,
                intervals = colorIntervals,
                targetCenter = if (tier == ArrangementTier.ADVANCED_BALLAD) 66.0 else 63.0,
                prevCenter = prevRhCenter,
                prevVoicing = prevRhVoicing
            )
            prevRhCenter = rhVoicing.average()
            prevRhVoicing = rhVoicing

            // Pick comfortable LH bass root close to previous root (D2..F#3)
            val lhRoot = chooseBassMidi(chord.bassPc, prevLhRoot, minMidi = 38, maxMidi = 54)
            prevLhRoot = lhRoot
            val fifthSemitones = when (chord.quality) {
                ChordQuality.DIMINISHED, ChordQuality.MIN7B5 -> 6
                ChordQuality.AUGMENTED -> 8
                else -> 7
            }
            val lhFifth = (lhRoot + fifthSemitones).coerceAtMost(62)
            val lhOct = (lhRoot + 12).coerceAtMost(64)
            val nextBassPc = chordSpans.getOrNull(idx + 1)?.bassPc

            val notes = when (tier) {
                ArrangementTier.BASIC -> buildBasicMeasure(rhVoicing, lhRoot, barBeats)
                ArrangementTier.ADVANCED_BALLAD -> buildAdvancedBalladMeasure(
                    rhVoicing = rhVoicing,
                    rootPc = chord.rootPc,
                    quality = chord.quality,
                    lhRoot = lhRoot,
                    lhFifth = lhFifth,
                    lhOct = lhOct,
                    barBeats = barBeats,
                    ts = timeSignature,
                    keyRootPc = keyRootPc,
                    isMinorKey = isMinor,
                    nextBassPc = nextBassPc
                )
                ArrangementTier.ADVANCED_ROCK -> buildAdvancedRockMeasure(
                    rhVoicing = rhVoicing,
                    lhRoot = lhRoot,
                    lhFifth = lhFifth,
                    lhOct = lhOct,
                    barBeats = barBeats,
                    ts = timeSignature,
                    nextBassPc = nextBassPc
                )
                ArrangementTier.ADVANCED_GROOVE -> buildAdvancedGrooveMeasure(
                    rhVoicing = rhVoicing,
                    lhRoot = lhRoot,
                    lhFifth = lhFifth,
                    lhOct = lhOct,
                    barBeats = barBeats,
                    ts = timeSignature
                )
            }

            val rhUnique = rhVoicing.distinct().sorted()
            val lhUnique = listOf(lhRoot, lhOct).filter { it in 28..60 }.distinct().sorted()
            val rhFingers = assignBlockFingers(rhUnique, Hand.RIGHT)
            val lhFingers = assignBlockFingers(lhUnique, Hand.LEFT)

            ArrangedMeasure(
                measureIndex = idx,
                measureNumber = idx + 1,
                startMs = chord.startMs,
                endMs = chord.endMs,
                chord = chord,
                notes = notes,
                rhChordMidis = rhUnique,
                lhBassMidis = if (tier == ArrangementTier.BASIC) listOf(lhRoot) else lhUnique,
                rhFingerByMidi = rhFingers,
                lhFingerByMidi = lhFingers
            )
        }
    }

    private fun buildBasicMeasure(
        rhVoicing: List<Int>,
        lhRoot: Int,
        barBeats: Double
    ): List<ArrangedNote> {
        val out = ArrayList<ArrangedNote>()
        val rhFingers = assignBlockFingers(rhVoicing, Hand.RIGHT)
        // Clean whole/bar-length root in LH + triad in RH (mirrors "Hợp âm basic · Dễ luyện tập")
        out.add(
            ArrangedNote(
                midi = lhRoot,
                hand = Hand.LEFT,
                startBeatInMeasure = 0.0,
                durationBeats = barBeats,
                velocity = 80,
                finger = 5
            )
        )
        rhVoicing.forEach { midi ->
            out.add(
                ArrangedNote(
                    midi = midi,
                    hand = Hand.RIGHT,
                    startBeatInMeasure = 0.0,
                    durationBeats = barBeats,
                    velocity = 78,
                    finger = rhFingers[midi]
                )
            )
        }
        return out
    }

    /**
     * Lush, expressive piano ballad accompaniment:
     * - LH flows in warm 1 - 5 - 8 - 10 (or 1 - 5 - 8) broken 8ths
     * - RH plays rich add9/maj7 chord swell on beat 1 + shimmering upper-voice motion on beats 2..4
     */
    private fun buildAdvancedBalladMeasure(
        rhVoicing: List<Int>,
        rootPc: Int,
        quality: ChordQuality,
        lhRoot: Int,
        lhFifth: Int,
        lhOct: Int,
        barBeats: Double,
        ts: TimeSignature,
        keyRootPc: Int,
        isMinorKey: Boolean,
        nextBassPc: Int?
    ): List<ArrangedNote> {
        val out = ArrayList<ArrangedNote>()
        val thirdInterval = when (quality) {
            ChordQuality.MINOR, ChordQuality.MIN7, ChordQuality.DIMINISHED,
            ChordQuality.MIN7B5, ChordQuality.MIN6 -> 3
            ChordQuality.SUS2 -> 2
            ChordQuality.SUS4 -> 5
            else -> 4
        }
        val tenth = (lhRoot + 12 + thirdInterval).coerceAtMost(67)
        val top = rhVoicing.lastOrNull() ?: (60 + rootPc)
        val mid = rhVoicing.getOrElse(rhVoicing.size - 2) { top - 3 }
        val low = rhVoicing.firstOrNull() ?: (top - 7)
        val shimmerNote = nextDiatonicStepAbove(top, keyRootPc, isMinorKey).coerceAtMost(84)
        val approachBass = computePassingBassMidi(lhRoot, lhOct, nextBassPc)
        val rhFingers = assignBlockFingers(rhVoicing, Hand.RIGHT)

        if (ts.displayName == "3/4" || ts.displayName == "6/8") {
            // Flowing 6-eighth lush ballad arpeggio
            val lhSeq = listOf(lhRoot, lhFifth, lhOct, tenth, lhOct, approachBass ?: lhFifth)
            lhSeq.forEachIndexed { idx, midi ->
                val beat = idx * 0.5
                if (beat < barBeats - 0.05) {
                    out.add(ArrangedNote(midi = midi, hand = Hand.LEFT, startBeatInMeasure = beat, durationBeats = 0.55, velocity = if (idx == 0) 86 else 64 + (idx % 3) * 4, finger = if (idx == 0) 5 else 2))
                }
            }
            // Expressive RH chord on beat 1 + delicate top echo
            rhVoicing.forEach { m ->
                out.add(ArrangedNote(midi = m, hand = Hand.RIGHT, startBeatInMeasure = 0.0, durationBeats = 1.45, velocity = 82, finger = rhFingers[m]))
            }
            if (barBeats >= 2.5) {
                out.add(ArrangedNote(midi = top, hand = Hand.RIGHT, startBeatInMeasure = 1.5, durationBeats = 0.9, velocity = 72, finger = 5))
                out.add(ArrangedNote(midi = mid, hand = Hand.RIGHT, startBeatInMeasure = 2.5, durationBeats = 0.48, velocity = 66, finger = 3))
            }
            return out
        }

        // Standard 4/4 (or 2/4) lush expressive ballad:
        // LH: 1 - 5 - 8 - 5 - 10 - 8 - 5 - (approach/8)
        val lhPattern = listOf(lhRoot, lhFifth, lhOct, lhFifth, tenth, lhOct, lhFifth, approachBass ?: lhOct)
        val steps = (barBeats * 2.0).roundToInt().coerceAtLeast(2)
        for (s in 0 until steps) {
            val beat = s * 0.5
            val midi = lhPattern[s % lhPattern.size]
            val vel = when (s) {
                0 -> 88
                4 -> 78
                steps - 1 -> if (approachBass != null) 72 else 66
                else -> 62 + (s % 2) * 5
            }
            out.add(
                ArrangedNote(
                    midi = midi,
                    hand = Hand.LEFT,
                    startBeatInMeasure = beat,
                    durationBeats = if (s == 0) 1.5 else 0.55,
                    velocity = vel,
                    finger = if (midi == lhRoot) 5 else if (midi == lhFifth) 2 else 1
                )
            )
        }

        // RH: rolled warm voicing on beat 1, diatonic upper shimmer on beats 2..4 (no b9 clash)
        rhVoicing.forEachIndexed { idx, m ->
            out.add(
                ArrangedNote(
                    midi = m,
                    hand = Hand.RIGHT,
                    startBeatInMeasure = (idx * 0.04).coerceAtMost(0.16),
                    durationBeats = if (barBeats >= 3.0) 1.9 else 1.4,
                    velocity = 80 + idx * 2,
                    finger = rhFingers[m]
                )
            )
        }
        if (barBeats >= 3.0) {
            out.add(ArrangedNote(midi = mid, hand = Hand.RIGHT, startBeatInMeasure = 2.0, durationBeats = 0.48, velocity = 68, finger = 2))
            out.add(ArrangedNote(midi = top, hand = Hand.RIGHT, startBeatInMeasure = 2.5, durationBeats = 0.48, velocity = 74, finger = 4))
            out.add(ArrangedNote(midi = shimmerNote, hand = Hand.RIGHT, startBeatInMeasure = 3.0, durationBeats = 0.48, velocity = 70, finger = 5))
            out.add(ArrangedNote(midi = (low + 12).coerceAtMost(84), hand = Hand.RIGHT, startBeatInMeasure = 3.5, durationBeats = 0.48, velocity = 68, finger = 4))
        }
        return out
    }

    /**
     * High-energy driving rock / urgent accompaniment with minimal empty gaps:
     * - LH drives relentless accented 8th-note bass octaves, fifths & turnaround walk-up
     * - RH slams tight rhythmic chord stabs on strong beats & syncopated off-beat pushes
     */
    private fun buildAdvancedRockMeasure(
        rhVoicing: List<Int>,
        lhRoot: Int,
        lhFifth: Int,
        lhOct: Int,
        barBeats: Double,
        ts: TimeSignature,
        nextBassPc: Int?
    ): List<ArrangedNote> {
        val out = ArrayList<ArrangedNote>()
        val rhFingers = assignBlockFingers(rhVoicing, Hand.RIGHT)
        val steps = (barBeats * 2.0).roundToInt().coerceAtLeast(2)
        val approachBass = computePassingBassMidi(lhRoot, lhOct, nextBassPc)

        for (s in 0 until steps) {
            val beat = s * 0.5
            val isStrong = s == 0 || s == steps / 2
            val isAnticipation = s == steps - 1

            // LH: pumping 8th-note bass octaves/fifths with turnaround walk into next bar
            if (isStrong) {
                out.add(ArrangedNote(midi = lhRoot, hand = Hand.LEFT, startBeatInMeasure = beat, durationBeats = 0.46, velocity = 98, finger = 5))
                out.add(ArrangedNote(midi = lhOct, hand = Hand.LEFT, startBeatInMeasure = beat, durationBeats = 0.46, velocity = 92, finger = 1))
            } else {
                val bassNote = when {
                    isAnticipation && approachBass != null -> approachBass
                    s % 2 == 1 -> lhFifth
                    else -> lhRoot
                }
                out.add(ArrangedNote(midi = bassNote, hand = Hand.LEFT, startBeatInMeasure = beat, durationBeats = 0.44, velocity = if (isAnticipation) 94 else 78, finger = if (bassNote == lhRoot) 5 else 2))
            }

            // RH: dense rhythmic chord hits with syncopated rock push on "&" of 2 and "&" of 4
            val rhHit = when {
                ts.displayName == "3/4" -> s in setOf(0, 2, 3, 4, 5)
                ts.displayName == "6/8" -> s in setOf(0, 2, 3, 5)
                else -> s in setOf(0, 1, 2, 3, 4, 6, 7) || s == steps - 1
            }
            if (rhHit) {
                val rhVel = when {
                    s == 0 -> 96
                    s == 3 || isAnticipation -> 92 // signature rock syncopation accent!
                    s % 2 == 0 -> 86
                    else -> 74
                }
                rhVoicing.forEach { m ->
                    out.add(
                        ArrangedNote(
                            midi = m,
                            hand = Hand.RIGHT,
                            startBeatInMeasure = beat,
                            durationBeats = 0.42,
                            velocity = rhVel,
                            finger = rhFingers[m]
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Modern Pop/Groove accompaniment tailored automatically to 2/4, 3/4, 4/4 or 6/8.
     */
    private fun buildAdvancedGrooveMeasure(
        rhVoicing: List<Int>,
        lhRoot: Int,
        lhFifth: Int,
        lhOct: Int,
        barBeats: Double,
        ts: TimeSignature
    ): List<ArrangedNote> {
        val out = ArrayList<ArrangedNote>()
        val rhFingers = assignBlockFingers(rhVoicing, Hand.RIGHT)
        when (ts.displayName) {
            "3/4" -> {
                // Energetic modern Waltz/Boston bounce
                out.add(ArrangedNote(midi = lhRoot, hand = Hand.LEFT, startBeatInMeasure = 0.0, durationBeats = 0.9, velocity = 90, finger = 5))
                out.add(ArrangedNote(midi = lhFifth, hand = Hand.LEFT, startBeatInMeasure = 1.0, durationBeats = 0.48, velocity = 72, finger = 2))
                out.add(ArrangedNote(midi = lhOct, hand = Hand.LEFT, startBeatInMeasure = 2.0, durationBeats = 0.48, velocity = 76, finger = 1))
                listOf(0.0, 1.0, 1.5, 2.0).forEachIndexed { i, beat ->
                    rhVoicing.forEach { m ->
                        out.add(ArrangedNote(midi = m, hand = Hand.RIGHT, startBeatInMeasure = beat, durationBeats = 0.45, velocity = if (i == 0) 86 else 74, finger = rhFingers[m]))
                    }
                }
            }
            "6/8" -> {
                // Soaring 6/8 Slow Rock pulse
                val seq = listOf(lhRoot, lhFifth, lhOct, lhRoot, lhFifth, lhOct)
                seq.forEachIndexed { i, midi ->
                    out.add(ArrangedNote(midi = midi, hand = Hand.LEFT, startBeatInMeasure = i * 0.5, durationBeats = 0.46, velocity = if (i == 0 || i == 3) 90 else 72, finger = if (midi == lhRoot) 5 else 1))
                }
                listOf(0.0, 1.5, 2.5).forEach { beat ->
                    rhVoicing.forEach { m ->
                        out.add(ArrangedNote(midi = m, hand = Hand.RIGHT, startBeatInMeasure = beat, durationBeats = 0.85, velocity = if (beat == 0.0) 88 else 78, finger = rhFingers[m]))
                    }
                }
            }
            "2/4" -> {
                // Punchy pop/march groove
                out.add(ArrangedNote(midi = lhRoot, hand = Hand.LEFT, startBeatInMeasure = 0.0, durationBeats = 0.48, velocity = 90, finger = 5))
                out.add(ArrangedNote(midi = lhFifth, hand = Hand.LEFT, startBeatInMeasure = 1.0, durationBeats = 0.48, velocity = 82, finger = 2))
                listOf(0.0, 0.5, 1.0, 1.5).forEach { beat ->
                    rhVoicing.forEach { m ->
                        out.add(ArrangedNote(midi = m, hand = Hand.RIGHT, startBeatInMeasure = beat, durationBeats = 0.4, velocity = if (beat == 0.0 || beat == 1.0) 84 else 70, finger = rhFingers[m]))
                    }
                }
            }
            else -> {
                // 4/4 modern pop syncopation (1, 2, 2.5, 3, 4)
                out.add(ArrangedNote(midi = lhRoot, hand = Hand.LEFT, startBeatInMeasure = 0.0, durationBeats = 1.4, velocity = 90, finger = 5))
                out.add(ArrangedNote(midi = lhOct, hand = Hand.LEFT, startBeatInMeasure = 1.5, durationBeats = 0.45, velocity = 78, finger = 1))
                out.add(ArrangedNote(midi = lhFifth, hand = Hand.LEFT, startBeatInMeasure = 2.0, durationBeats = 1.4, velocity = 84, finger = 2))
                out.add(ArrangedNote(midi = lhOct, hand = Hand.LEFT, startBeatInMeasure = 3.5, durationBeats = 0.45, velocity = 80, finger = 1))
                listOf(0.0, 1.0, 1.5, 2.5, 3.0).forEachIndexed { idx, beat ->
                    if (beat < barBeats) {
                        rhVoicing.forEach { m ->
                            out.add(ArrangedNote(midi = m, hand = Hand.RIGHT, startBeatInMeasure = beat, durationBeats = 0.45, velocity = if (idx == 0 || idx == 2) 86 else 74, finger = rhFingers[m]))
                        }
                    }
                }
            }
        }
        return out
    }

    fun buildScoreDocument(plan: SongArrangementPlan): ScoreDocument {
        val preferFlat = plan.keyRootPc in setOf(1, 3, 5, 8, 10)
        val fifths = estimateFifths(plan.keyRootPc, plan.isMinor)
        val scoreMeasures = plan.measures.map { m ->
            val sortedNotes = m.notes.sortedWith(compareBy({ it.hand.ordinal }, { it.startBeatInMeasure }, { it.midi }))
            val prevBeatByHand = mutableMapOf<Hand, Double>()
            val scoreNotes = sortedNotes.mapIndexed { nIdx, n ->
                val prevBeat = prevBeatByHand[n.hand]
                val isChordWithPrev = prevBeat != null && abs(prevBeat - n.startBeatInMeasure) < 0.01
                prevBeatByHand[n.hand] = n.startBeatInMeasure
                val (noteType, isDotted) = NoteType.fromDurationBeats(n.durationBeats)
                ScoreNote(
                    id = "${plan.id}_m${m.measureNumber}_n$nIdx",
                    pitch = Pitch.fromMidi(n.midi, preferFlat = preferFlat),
                    isRest = false,
                    hand = n.hand,
                    startBeatInMeasure = n.startBeatInMeasure,
                    durationBeats = n.durationBeats,
                    noteType = noteType,
                    dotted = isDotted,
                    chordWithPrevious = isChordWithPrev,
                    finger = n.finger,
                    velocity = n.velocity
                )
            }
            ScoreMeasure(number = m.measureNumber, notes = scoreNotes)
        }
        return ScoreDocument(
            id = "chord_sync_${plan.id}",
            title = "${plan.title} (${plan.tier.labelVi})",
            composer = "Chord Sync • ${plan.estimatedKeyLabel}",
            genre = when (plan.tier) {
                ArrangementTier.ADVANCED_ROCK -> "Rock"
                ArrangementTier.ADVANCED_BALLAD -> "Ballad"
                else -> "Pop"
            },
            difficulty = if (plan.tier == ArrangementTier.BASIC) "Beginner" else "Advanced",
            keySignature = KeySignature(fifths = fifths, mode = if (plan.isMinor) "minor" else "major"),
            timeSignature = plan.timeSignature,
            tempoBpm = plan.tempoBpm,
            measures = scoreMeasures,
            sourceFormat = ScoreFormat.MIDI,
            isAiArrangement = true,
            sourceProvenance = plan.sourceLabel
        )
    }

    private fun chordIntervals(q: ChordQuality): List<Int> = when (q) {
        ChordQuality.MAJOR -> listOf(0, 4, 7)
        ChordQuality.MINOR -> listOf(0, 3, 7)
        ChordQuality.DIMINISHED -> listOf(0, 3, 6)
        ChordQuality.AUGMENTED -> listOf(0, 4, 8)
        ChordQuality.DOM7 -> listOf(0, 4, 7, 10)
        ChordQuality.MAJ7 -> listOf(0, 4, 7, 11)
        ChordQuality.MIN7 -> listOf(0, 3, 7, 10)
        ChordQuality.MIN7B5 -> listOf(0, 3, 6, 10)
        ChordQuality.SUS2 -> listOf(0, 2, 7)
        ChordQuality.SUS4 -> listOf(0, 5, 7)
        ChordQuality.ADD9 -> listOf(0, 2, 4, 7)
        ChordQuality.MAJ6 -> listOf(0, 4, 7, 9)
        ChordQuality.MIN6 -> listOf(0, 3, 7, 9)
        ChordQuality.POWER5 -> listOf(0, 7, 12)
    }

    private fun enrichBalladIntervals(rootPc: Int, q: ChordQuality, keyRootPc: Int, isMinorKey: Boolean): List<Int> {
        val rel = (rootPc - keyRootPc + 12) % 12
        return when (q) {
            ChordQuality.MAJOR -> {
                // Add lush add9 on tonic/subdominant, maj7 on IV/bVI, clean add2 on V/other major chords
                when {
                    (!isMinorKey && rel == 0) || (isMinorKey && rel == 3) -> listOf(0, 4, 7, 14)
                    (!isMinorKey && rel == 5) || (isMinorKey && rel == 8) -> listOf(0, 4, 7, 11)
                    else -> listOf(0, 2, 4, 7)
                }
            }
            ChordQuality.MINOR -> listOf(0, 3, 7, 10) // warm min7
            else -> chordIntervals(q)
        }
    }

    /** Returns the next scale-locked note strictly above [midi] to prevent dissonant b9 clashes. */
    private fun nextDiatonicStepAbove(midi: Int, keyRootPc: Int, isMinorKey: Boolean): Int {
        val scale = if (isMinorKey) setOf(0, 2, 3, 5, 7, 8, 10) else setOf(0, 2, 4, 5, 7, 9, 11)
        for (step in 1..3) {
            val cand = midi + step
            val rel = ((cand % 12) - keyRootPc + 12) % 12
            if (rel in scale) return cand
        }
        return midi + 2
    }

    /** Computes a tasteful bass passing/approach note leading into [nextBassPc] within 4 semitones. */
    private fun computePassingBassMidi(lhRoot: Int, lhOct: Int, nextBassPc: Int?): Int? {
        if (nextBassPc == null || nextBassPc == (lhRoot % 12)) return null
        val diffUp = (nextBassPc - (lhRoot % 12) + 12) % 12
        val targetAbove = lhRoot + diffUp
        val targetBelow = targetAbove - 12
        return when {
            diffUp in 2..4 -> (lhRoot + diffUp - 1).coerceIn(38, 62)
            lhRoot - targetBelow in 2..4 -> (lhRoot - 1).coerceIn(38, 62)
            diffUp == 5 -> (lhRoot + 4).coerceIn(38, 62)
            diffUp == 7 -> (lhOct - 1).coerceIn(38, 62)
            else -> null
        }
    }

    private fun chooseSmoothVoicing(
        rootPc: Int,
        intervals: List<Int>,
        targetCenter: Double,
        prevCenter: Double,
        prevVoicing: List<Int> = emptyList()
    ): List<Int> {
        val desiredCenter = (targetCenter * 0.42 + prevCenter * 0.58)
        val prevPcs = prevVoicing.map { ((it % 12) + 12) % 12 }.toSet()
        var best = emptyList<Int>()
        var bestCost = Double.MAX_VALUE
        for (octShift in 0..1) {
            val base = 48 + octShift * 12 + rootPc
            val rootPos = intervals.map { base + it }.sorted()
            // Test root position + first 3 inversions (for 7th/add9 chords)
            val candidates = mutableListOf(rootPos)
            var current = rootPos
            repeat(minOf(3, rootPos.size - 1)) {
                val dropped = current.drop(1) + (current.first() + 12)
                current = dropped.sorted()
                candidates.add(current)
            }
            for (cand in candidates) {
                if (cand.first() < 55 || cand.last() > 79) continue
                val centerCost = abs(cand.average() - desiredCenter)
                val spreadCost = (cand.last() - cand.first()) * 0.08
                // Parsimonious voice leading: reward keeping common pitches at exact same MIDI octave
                val exactShared = if (prevVoicing.isNotEmpty()) cand.count { it in prevVoicing } else 0
                val pcShared = if (prevPcs.isNotEmpty()) cand.count { ((it % 12) + 12) % 12 in prevPcs } else 0
                val voiceMoveCost = if (prevVoicing.isNotEmpty()) {
                    cand.sumOf { m -> prevVoicing.minOf { p -> abs(m - p) } }.toDouble() / cand.size * 0.55
                } else 0.0
                val cost = centerCost + spreadCost + voiceMoveCost - exactShared * 1.4 - pcShared * 0.25
                if (cost < bestCost) {
                    bestCost = cost
                    best = cand
                }
            }
        }
        return if (best.isNotEmpty()) best else intervals.map { (60 + rootPc + it).coerceIn(55, 79) }.sorted()
    }

    private fun chooseBassMidi(bassPc: Int, prevBass: Int, minMidi: Int, maxMidi: Int): Int {
        var best = 48 + bassPc
        var bestDist = Int.MAX_VALUE
        for (oct in 2..4) {
            val cand = oct * 12 + bassPc
            if (cand in minMidi..maxMidi) {
                val d = abs(cand - prevBass)
                if (d < bestDist) {
                    bestDist = d
                    best = cand
                }
            }
        }
        return best.coerceIn(minMidi, maxMidi)
    }

    private fun assignBlockFingers(sortedMidis: List<Int>, hand: Hand): Map<Int, Int> {
        val map = LinkedHashMap<Int, Int>()
        val n = sortedMidis.size
        val pattern = if (hand == Hand.RIGHT) {
            when (n) {
                1 -> listOf(3)
                2 -> listOf(1, 4)
                3 -> listOf(1, 3, 5)
                4 -> listOf(1, 2, 3, 5)
                else -> listOf(1, 2, 3, 4, 5)
            }
        } else {
            when (n) {
                1 -> listOf(5)
                2 -> listOf(5, 1)
                3 -> listOf(5, 3, 1)
                4 -> listOf(5, 3, 2, 1)
                else -> listOf(5, 4, 3, 2, 1)
            }
        }
        sortedMidis.forEachIndexed { idx, midi ->
            map[midi] = pattern.getOrElse(idx) { if (hand == Hand.RIGHT) 5 else 1 }
        }
        return map
    }

    private fun estimateFifths(rootPc: Int, isMinor: Boolean): Int {
        val relMajorPc = if (isMinor) (rootPc + 3) % 12 else rootPc
        return when (relMajorPc) {
            0 -> 0; 7 -> 1; 2 -> 2; 9 -> 3; 4 -> 4; 11 -> 5; 6 -> 6
            5 -> -1; 10 -> -2; 3 -> -3; 8 -> -4; 1 -> -5
            else -> 0
        }
    }
}
