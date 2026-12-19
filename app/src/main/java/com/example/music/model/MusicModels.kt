package com.example.music.model

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Hand {
    RIGHT,
    LEFT
}

enum class Accidental(val symbol: String, val alterValue: Int?) {
    NONE("", null),
    SHARP("♯", 1),
    FLAT("♭", -1),
    NATURAL("♮", 0),
    DOUBLE_SHARP("𝄪", 2),
    DOUBLE_FLAT("𝄫", -2)
}

enum class NoteType(
    val baseBeats: Double,
    val displayName: String,
    val xmlName: String,
    val beamCount: Int
) {
    WHOLE(4.0, "Whole", "whole", 0),
    HALF(2.0, "Half", "half", 0),
    QUARTER(1.0, "Quarter", "quarter", 0),
    EIGHTH(0.5, "Eighth", "eighth", 1),
    SIXTEENTH(0.25, "16th", "16th", 2),
    THIRTY_SECOND(0.125, "32nd", "32nd", 3);

    companion object {
        fun fromXml(type: String?): NoteType = when (type?.lowercase()) {
            "whole", "breve" -> WHOLE
            "half" -> HALF
            "quarter" -> QUARTER
            "eighth" -> EIGHTH
            "16th" -> SIXTEENTH
            "32nd", "64th" -> THIRTY_SECOND
            else -> QUARTER
        }

        fun fromDurationBeats(beats: Double): Pair<NoteType, Boolean> {
            val (t, dots) = fromDurationWithDots(beats)
            return t to (dots > 0)
        }

        fun fromDurationWithDots(beats: Double): Pair<NoteType, Int> {
            val candidates = listOf(
                Triple(WHOLE, 2, 7.0),
                Triple(WHOLE, 1, 6.0),
                Triple(WHOLE, 0, 4.0),
                Triple(HALF, 2, 3.5),
                Triple(HALF, 1, 3.0),
                Triple(HALF, 0, 2.0),
                Triple(QUARTER, 2, 1.75),
                Triple(QUARTER, 1, 1.5),
                Triple(QUARTER, 0, 1.0),
                Triple(EIGHTH, 2, 0.875),
                Triple(EIGHTH, 1, 0.75),
                Triple(EIGHTH, 0, 0.5),
                Triple(SIXTEENTH, 2, 0.4375),
                Triple(SIXTEENTH, 1, 0.375),
                Triple(SIXTEENTH, 0, 0.25),
                Triple(THIRTY_SECOND, 2, 0.21875),
                Triple(THIRTY_SECOND, 1, 0.1875),
                Triple(THIRTY_SECOND, 0, 0.125)
            )
            val best = candidates.minByOrNull { (_, _, target) -> abs(target - beats) }
                ?: return QUARTER to 0
            return best.first to best.second
        }

        fun exactDurationFor(
            type: NoteType,
            dotCount: Int = 0,
            tupletActual: Int? = null,
            tupletNormal: Int? = null
        ): Double {
            val dotted = when (dotCount.coerceIn(0, 2)) {
                2 -> type.baseBeats * 1.75
                1 -> type.baseBeats * 1.5
                else -> type.baseBeats
            }
            return if (tupletActual != null && tupletNormal != null && tupletActual > 0 && tupletNormal > 0) {
                dotted * (tupletNormal.toDouble() / tupletActual.toDouble())
            } else {
                dotted
            }
        }
    }
}

enum class Clef {
    TREBLE,
    BASS,
    ALTO,
    TENOR
}

enum class ScoreFormat(val label: String) {
    MUSIC_XML("MusicXML"),
    MIDI("MIDI"),
    PDF_REFERENCE("PDF Reference"),
    IMAGE_REFERENCE("Image Reference")
}

data class KeySignature(
    val fifths: Int = 0,
    val mode: String = "major"
) {
    val displayName: String
        get() {
            val clamped = fifths.coerceIn(-7, 7)
            return if (mode.equals("minor", ignoreCase = true)) {
                val minorNames = mapOf(
                    -7 to "Ab Minor", -6 to "Eb Minor", -5 to "Bb Minor",
                    -4 to "F Minor", -3 to "C Minor", -2 to "G Minor",
                    -1 to "D Minor", 0 to "A Minor", 1 to "E Minor",
                    2 to "B Minor", 3 to "F# Minor", 4 to "C# Minor",
                    5 to "G# Minor", 6 to "D# Minor", 7 to "A# Minor"
                )
                minorNames[clamped] ?: "A Minor"
            } else {
                val majorNames = mapOf(
                    -7 to "Cb Major", -6 to "Gb Major", -5 to "Db Major",
                    -4 to "Ab Major", -3 to "Eb Major", -2 to "Bb Major",
                    -1 to "F Major", 0 to "C Major", 1 to "G Major",
                    2 to "D Major", 3 to "A Major", 4 to "E Major",
                    5 to "B Major", 6 to "F# Major", 7 to "C# Major"
                )
                majorNames[clamped] ?: "C Major"
            }
        }

    fun keyAlterForStep(step: Char): Int {
        val sharpOrder = listOf('F', 'C', 'G', 'D', 'A', 'E', 'B')
        val flatOrder = listOf('B', 'E', 'A', 'D', 'G', 'C', 'F')
        val upper = step.uppercaseChar()
        return when {
            fifths > 0 && sharpOrder.take(fifths.coerceAtMost(7)).contains(upper) -> 1
            fifths < 0 && flatOrder.take((-fifths).coerceAtMost(7)).contains(upper) -> -1
            else -> 0
        }
    }
}

data class TimeSignature(
    val beats: Int = 4,
    val beatType: Int = 4
) {
    val measureQuarterBeats: Double
        get() = beats * (4.0 / beatType.coerceAtLeast(1))

    val displayName: String
        get() = "$beats/$beatType"

    val metronomeBeatsPerBar: Int
        get() = when {
            beatType == 8 && beats % 3 == 0 && beats >= 6 -> (beats / 3).coerceAtLeast(1)
            else -> beats.coerceAtLeast(1)
        }

    val metronomeStepQuarterBeats: Double
        get() = when {
            beatType == 8 && beats % 3 == 0 && beats >= 6 -> 1.5
            else -> 4.0 / beatType.coerceAtLeast(1)
        }
}

data class Pitch(
    val step: Char,
    val alter: Int = 0,
    val octave: Int
) {
    val midiNumber: Int
        get() {
            val baseSemitone = when (step.uppercaseChar()) {
                'C' -> 0
                'D' -> 2
                'E' -> 4
                'F' -> 5
                'G' -> 7
                'A' -> 9
                'B' -> 11
                else -> 0
            }
            return ((octave + 1) * 12 + baseSemitone + alter).coerceIn(21, 108)
        }

    /**
     * Diatonic step index where C0 = 0, D0 = 1, ..., C4 (Middle C) = 28, E4 = 30, etc.
     */
    val diatonicIndex: Int
        get() {
            val idx = when (step.uppercaseChar()) {
                'C' -> 0
                'D' -> 1
                'E' -> 2
                'F' -> 3
                'G' -> 4
                'A' -> 5
                'B' -> 6
                else -> 0
            }
            return octave * 7 + idx
        }

    val label: String
        get() {
            val acc = when (alter) {
                1 -> "#"
                -1 -> "b"
                2 -> "##"
                -2 -> "bb"
                else -> ""
            }
            return "${step.uppercaseChar()}$acc$octave"
        }

    companion object {
        fun fromMidi(midi: Int, preferFlat: Boolean = false): Pitch {
            val clamped = midi.coerceIn(21, 108)
            val octave = (clamped / 12) - 1
            val semitone = clamped % 12
            val sharpTable = arrayOf(
                'C' to 0, 'C' to 1, 'D' to 0, 'D' to 1,
                'E' to 0, 'F' to 0, 'F' to 1, 'G' to 0,
                'G' to 1, 'A' to 0, 'A' to 1, 'B' to 0
            )
            val flatTable = arrayOf(
                'C' to 0, 'D' to -1, 'D' to 0, 'E' to -1,
                'E' to 0, 'F' to 0, 'G' to -1, 'G' to 0,
                'A' to -1, 'A' to 0, 'B' to -1, 'B' to 0
            )
            val (step, alter) = if (preferFlat) flatTable[semitone] else sharpTable[semitone]
            return Pitch(step = step, alter = alter, octave = octave)
        }

        fun fromDiatonicIndex(index: Int, alter: Int = 0): Pitch {
            val clamped = index.coerceIn(5, 75) // A0 (5) to C8 (56)
            val octave = clamped / 7
            val steps = charArrayOf('C', 'D', 'E', 'F', 'G', 'A', 'B')
            val step = steps[clamped % 7]
            return Pitch(step = step, alter = alter, octave = octave)
        }
    }
}

data class ScoreNote(
    val id: String,
    val pitch: Pitch?,
    val isRest: Boolean,
    val hand: Hand,
    val staff: Int = if (hand == Hand.RIGHT) 1 else 2,
    val voice: Int = if (hand == Hand.RIGHT) 1 else 2,
    val startBeatInMeasure: Double,
    val durationBeats: Double,
    val noteType: NoteType,
    val dotted: Boolean = false,
    val accidental: Accidental = Accidental.NONE,
    val tieStart: Boolean = false,
    val tieStop: Boolean = false,
    val chordWithPrevious: Boolean = false,
    val finger: Int? = null,
    val velocity: Int = 84,
    val isGrace: Boolean = false,
    val confidence: Float = 1.0f,
    val isUncertain: Boolean = false,
    val tupletActual: Int? = null,
    val tupletNormal: Int? = null,
    val dotCount: Int = if (dotted) 1 else 0,
    val clef: Clef? = null,
    val slurStart: Boolean = false,
    val slurStop: Boolean = false,
    val articulation: String? = null,
    val dynamicMark: String? = null,
    val userVerified: Boolean = false
) {
    /**
     * Exact augmentation dot count (0, 1, or 2) honoring both explicit dotCount and legacy dotted/durationBeats.
     */
    val effectiveDotCount: Int
        get() = when {
            dotCount >= 2 -> 2
            !isGrace && tupletActual == null && abs(durationBeats - noteType.baseBeats * 1.75) < 0.02 -> 2
            dotCount == 1 || dotted -> 1
            !isGrace && tupletActual == null && abs(durationBeats - noteType.baseBeats * 1.5) < 0.02 -> 1
            else -> 0
        }
}

data class ScoreMeasure(
    val number: Int,
    val notes: List<ScoreNote>,
    val keySignature: KeySignature? = null,
    val timeSignature: TimeSignature? = null,
    val tempoBpm: Int? = null,
    val repeatStart: Boolean = false,
    val repeatEnd: Boolean = false,
    val repeatTimes: Int = 2,
    val endingNumbers: List<Int> = emptyList(),
    val endingStop: Boolean = false,
    val navigationMarker: String? = null,
    val isPickup: Boolean = false,
    val actualDurationBeats: Double? = null,
    val clefChanges: Map<Int, Clef> = emptyMap()
)

data class PlaybackNoteEvent(
    val noteId: String,
    val midiNumber: Int,
    val startBeatGlobal: Double,
    val durationBeats: Double,
    val hand: Hand,
    val velocity: Int,
    val measureIndex: Int,
    val pitchLabel: String,
    val finger: Int? = null,
    val playbackInstanceId: String = noteId
)

data class MeasureTimeline(
    val measureIndex: Int,
    val measureNumber: Int,
    val startBeatGlobal: Double,
    val durationBeats: Double,
    val tempoBpm: Int,
    val timeSignature: TimeSignature,
    val keySignature: KeySignature
)

data class PlaybackSegment(
    val writtenMeasureIndex: Int,
    val measureNumber: Int,
    val startBeatGlobal: Double,
    val durationBeats: Double,
    val tempoBpm: Int,
    val timeSignature: TimeSignature,
    val keySignature: KeySignature,
    val passNumber: Int = 1
)

enum class PedalType(val ccNumber: Int, val label: String, val startMark: String, val stopMark: String) {
    SUSTAIN(64, "Sustain", "Ped.", "*"),
    SOSTENUTO(66, "Sostenuto", "Sost.", "*"),
    UNA_CORDA(67, "Soft (Una Corda)", "una corda", "tre corde")
}

data class PedalEvent(
    val beatGlobal: Double,
    val isDown: Boolean,
    val pedalType: PedalType = PedalType.SUSTAIN
)

data class ScoreDocument(
    val id: String,
    val title: String,
    val composer: String,
    val genre: String = "Classical",
    val difficulty: String = "Intermediate",
    val keySignature: KeySignature = KeySignature(),
    val timeSignature: TimeSignature = TimeSignature(),
    val tempoBpm: Int = 100,
    val measures: List<ScoreMeasure> = emptyList(),
    val pedalEvents: List<PedalEvent> = emptyList(),
    val sourceFormat: ScoreFormat = ScoreFormat.MUSIC_XML,
    val isEditable: Boolean = true,
    val pageCount: Int = 1,
    val isAiArrangement: Boolean = false,
    val sourceProvenance: String = "Original"
) {
    /**
     * Written 1-to-1 measure timeline used for engraving layout, MusicXML serialization, and written offsets.
     */
    val measureTimelines: List<MeasureTimeline> by lazy {
        var cursorBeat = 0.0
        var activeTime = timeSignature
        var activeKey = keySignature
        var activeTempo = tempoBpm
        measures.mapIndexed { idx, m ->
            m.timeSignature?.let { activeTime = it }
            m.keySignature?.let { activeKey = it }
            m.tempoBpm?.let { activeTempo = it }
            val dur = (m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.measureQuarterBeats)
            val tl = MeasureTimeline(
                measureIndex = idx,
                measureNumber = m.number,
                startBeatGlobal = cursorBeat,
                durationBeats = dur,
                tempoBpm = activeTempo,
                timeSignature = activeTime,
                keySignature = activeKey
            )
            cursorBeat += dur
            tl
        }
    }

    /**
     * Performed timeline expanding forward/backward repeat barlines, [1./[2. volta brackets,
     * and D.C. al Fine markers cleanly with infinite-loop protection.
     */
    val playbackSegments: List<PlaybackSegment> by lazy {
        if (measures.isEmpty()) return@lazy emptyList()
        val written = measureTimelines
        val hasRepeatsOrNav = measures.any {
            it.repeatEnd || it.endingNumbers.isNotEmpty() || !it.navigationMarker.isNullOrBlank()
        }
        if (!hasRepeatsOrNav) {
            return@lazy written.map { tl ->
                PlaybackSegment(
                    writtenMeasureIndex = tl.measureIndex,
                    measureNumber = tl.measureNumber,
                    startBeatGlobal = tl.startBeatGlobal,
                    durationBeats = tl.durationBeats,
                    tempoBpm = tl.tempoBpm,
                    timeSignature = tl.timeSignature,
                    keySignature = tl.keySignature,
                    passNumber = 1
                )
            }
        }

        val out = ArrayList<PlaybackSegment>(measures.size * 2)
        val repeatPassesDone = HashMap<Int, Int>()
        var repeatStartIdx = 0
        var currentPass = 1
        var daCapoTriggered = false
        var beatCursor = 0.0
        var idx = 0
        val maxSegments = maxOf(64, measures.size * 6)

        while (idx in measures.indices && out.size < maxSegments) {
            val m = measures[idx]
            val tl = written[idx]

            if (m.repeatStart && !daCapoTriggered) {
                repeatStartIdx = idx
            }

            if (!daCapoTriggered && m.endingNumbers.isNotEmpty() && currentPass !in m.endingNumbers) {
                idx++
                continue
            }

            out.add(
                PlaybackSegment(
                    writtenMeasureIndex = idx,
                    measureNumber = m.number,
                    startBeatGlobal = beatCursor,
                    durationBeats = tl.durationBeats,
                    tempoBpm = tl.tempoBpm,
                    timeSignature = tl.timeSignature,
                    keySignature = tl.keySignature,
                    passNumber = currentPass
                )
            )
            beatCursor += tl.durationBeats

            val nav = m.navigationMarker?.trim().orEmpty()
            if (daCapoTriggered && nav.equals("Fine", ignoreCase = true)) {
                break
            }
            if (!daCapoTriggered && nav.contains("D.C.", ignoreCase = true)) {
                daCapoTriggered = true
                currentPass = 1
                repeatStartIdx = 0
                idx = 0
                continue
            }

            if (!daCapoTriggered && m.repeatEnd) {
                val done = repeatPassesDone[idx] ?: 0
                val needed = (m.repeatTimes.coerceIn(2, 8)) - 1
                if (done < needed) {
                    repeatPassesDone[idx] = done + 1
                    currentPass = done + 2
                    idx = repeatStartIdx.coerceIn(0, measures.lastIndex)
                    continue
                } else {
                    currentPass = 1
                    repeatStartIdx = (idx + 1).coerceAtMost(measures.size)
                }
            } else if (m.endingNumbers.isNotEmpty()) {
                val nextEnding = measures.getOrNull(idx + 1)?.endingNumbers.orEmpty()
                if (m.endingStop || nextEnding != m.endingNumbers) {
                    currentPass = 1
                    if (!m.repeatEnd) {
                        repeatStartIdx = (idx + 1).coerceAtMost(measures.size)
                    }
                }
            }

            idx++
        }
        out
    }

    val playbackMeasureTimelines: List<MeasureTimeline> by lazy {
        playbackSegments.map { seg ->
            MeasureTimeline(
                measureIndex = seg.writtenMeasureIndex,
                measureNumber = seg.measureNumber,
                startBeatGlobal = seg.startBeatGlobal,
                durationBeats = seg.durationBeats,
                tempoBpm = seg.tempoBpm,
                timeSignature = seg.timeSignature,
                keySignature = seg.keySignature
            )
        }
    }

    val totalBeats: Double by lazy {
        playbackSegments.sumOf { it.durationBeats }.coerceAtLeast(4.0)
    }

    val performedPedalEvents: List<PedalEvent> by lazy {
        if (pedalEvents.isEmpty() || measures.isEmpty()) return@lazy pedalEvents
        val segs = playbackSegments
        if (segs.size == measures.size && segs.indices.all { segs[it].writtenMeasureIndex == it }) {
            return@lazy pedalEvents
        }
        val written = measureTimelines
        val segsByMeasure = segs.groupBy { it.writtenMeasureIndex }
        val expanded = ArrayList<PedalEvent>(pedalEvents.size * 2)
        for (ped in pedalEvents) {
            val wIdx = written.indexOfLast { it.startBeatGlobal <= ped.beatGlobal + 1e-6 }.coerceAtLeast(0)
            val wTl = written.getOrNull(wIdx) ?: continue
            val localOffset = (ped.beatGlobal - wTl.startBeatGlobal).coerceAtLeast(0.0)
            segsByMeasure[wIdx].orEmpty().forEach { seg ->
                expanded.add(ped.copy(beatGlobal = seg.startBeatGlobal + localOffset))
            }
        }
        expanded.sortedWith(compareBy({ it.beatGlobal }, { if (it.isDown) 1 else 0 }))
    }

    val playbackEvents: List<PlaybackNoteEvent> by lazy {
        val segs = playbackSegments
        val events = mutableListOf<PlaybackNoteEvent>()
        val openTies = mutableMapOf<Pair<Int, Hand>, MutableList<PlaybackNoteEvent>>()
        var prevWrittenIdx = -1

        segs.forEachIndexed { segIdx, seg ->
            val mIdx = seg.writtenMeasureIndex
            if (segIdx > 0 && mIdx != prevWrittenIdx + 1) {
                openTies.clear()
            }
            prevWrittenIdx = mIdx
            val measure = measures[mIdx]
            val mStart = seg.startBeatGlobal
            measure.notes.forEach { note ->
                if (!note.isRest && note.pitch != null) {
                    val midi = note.pitch.midiNumber
                    val globalStart = if (note.isGrace) {
                        (mStart + note.startBeatInMeasure - 0.055).coerceAtLeast(0.0)
                    } else {
                        mStart + note.startBeatInMeasure
                    }
                    val noteDur = if (note.isGrace) 0.065 else note.durationBeats.coerceAtLeast(1.0 / 16.0)
                    val key = midi to note.hand
                    if (!note.isGrace && note.tieStop) {
                        val pending = openTies[key]?.removeFirstOrNull()
                        if (pending != null) {
                            val merged = pending.copy(
                                durationBeats = ((globalStart + noteDur) - pending.startBeatGlobal).coerceAtLeast(0.125)
                            )
                            val idx = events.indexOfFirst { it.playbackInstanceId == pending.playbackInstanceId }
                            if (idx >= 0) events[idx] = merged
                            if (note.tieStart) {
                                openTies.getOrPut(key) { mutableListOf() }.add(merged)
                            }
                            return@forEach
                        }
                    }
                    val ev = PlaybackNoteEvent(
                        noteId = note.id,
                        midiNumber = midi,
                        startBeatGlobal = globalStart,
                        durationBeats = noteDur,
                        hand = note.hand,
                        velocity = if (note.isGrace) (note.velocity * 0.85f).roundToInt().coerceIn(20, 127) else note.velocity,
                        measureIndex = mIdx,
                        pitchLabel = note.pitch.label,
                        finger = note.finger,
                        playbackInstanceId = "${note.id}_seg$segIdx"
                    )
                    events.add(ev)
                    if (!note.isGrace && note.tieStart) {
                        openTies.getOrPut(key) { mutableListOf() }.add(ev)
                    }
                }
            }
        }
        events.sortedBy { it.startBeatGlobal }
    }

    fun firstPlaybackBeatForMeasure(measureIndex: Int): Double {
        return playbackSegments.firstOrNull { it.writtenMeasureIndex == measureIndex }?.startBeatGlobal
            ?: measureTimelines.getOrNull(measureIndex)?.startBeatGlobal
            ?: 0.0
    }

    fun measureEndBeatInPlayback(endMeasureIndex: Int, minStartBeat: Double = 0.0): Double {
        val seg = playbackSegments.firstOrNull {
            it.writtenMeasureIndex == endMeasureIndex && it.startBeatGlobal + it.durationBeats > minStartBeat + 1e-6
        } ?: playbackSegments.lastOrNull { it.writtenMeasureIndex == endMeasureIndex }
        if (seg != null) return seg.startBeatGlobal + seg.durationBeats
        val tl = measureTimelines.getOrNull(endMeasureIndex) ?: return 4.0
        return tl.startBeatGlobal + tl.durationBeats
    }

    fun effectiveTempoAtBeat(globalBeat: Double): Int {
        val seg = playbackSegments.lastOrNull { it.startBeatGlobal <= globalBeat + 1e-6 }
        return seg?.tempoBpm ?: tempoBpm
    }

    fun measureIndexAtBeat(globalBeat: Double): Int {
        val seg = playbackSegments.lastOrNull { it.startBeatGlobal <= globalBeat + 1e-6 }
        return seg?.writtenMeasureIndex ?: 0
    }

    /**
     * Maps a global quarter-note beat position onto the exact time-signature-aware metronome grid.
     * Returns (globalTickIndex, beatIndexInMeasure) where beatIndexInMeasure == 0 is the downbeat.
     */
    fun metronomeTickAtBeat(globalBeat: Double): Pair<Int, Int> {
        val segs = playbackSegments
        if (segs.isEmpty()) return 0 to 0
        val segIdx = segs.indexOfLast { it.startBeatGlobal <= globalBeat + 1e-6 }.coerceAtLeast(0)
        var ticksBefore = 0
        for (i in 0 until segIdx) {
            ticksBefore += segs[i].timeSignature.metronomeBeatsPerBar
        }
        val seg = segs[segIdx]
        val step = seg.timeSignature.metronomeStepQuarterBeats.coerceAtLeast(0.25)
        val maxIdx = (seg.timeSignature.metronomeBeatsPerBar - 1).coerceAtLeast(0)
        val beatInBar = kotlin.math.floor(((globalBeat - seg.startBeatGlobal) + 1e-6) / step)
            .toInt()
            .coerceIn(0, maxIdx)
        return (ticksBefore + beatInBar) to beatInBar
    }
}

fun isBlackMidiKey(midi: Int): Boolean {
    return when (midi % 12) {
        1, 3, 6, 8, 10 -> true
        else -> false
    }
}

fun midiNoteName(midi: Int): String {
    val names = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")
    val octave = (midi / 12) - 1
    return "${names[midi.coerceIn(0, 127) % 12]}$octave"
}

fun snapBeat(beat: Double): Double = (beat * 240.0).roundToInt() / 240.0
