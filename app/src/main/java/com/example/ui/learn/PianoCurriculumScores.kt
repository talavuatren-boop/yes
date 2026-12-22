package com.example.ui.learn

import com.example.music.model.*

/**
 * Generates real, musically accurate Grand Staff [ScoreDocument]s (treble & bass notes,
 * rests, finger numbers, key/time signatures, BPM) for every one of the 36 curriculum lessons.
 */
internal object PianoCurriculumScores {

    private var idSeq = 0

    private fun n(
        midi: Int,
        beat: Double,
        dur: Double,
        hand: Hand,
        finger: Int? = null,
        chordWithPrev: Boolean = false,
        preferFlat: Boolean = false
    ): ScoreNote {
        val (nt, dots) = NoteType.fromDurationWithDots(dur)
        val pitch = Pitch.fromMidi(midi, preferFlat)
        val acc = when (pitch.alter) {
            1 -> Accidental.SHARP
            -1 -> Accidental.FLAT
            else -> Accidental.NONE
        }
        return ScoreNote(
            id = "cur_${++idSeq}",
            pitch = pitch,
            isRest = false,
            hand = hand,
            staff = if (hand == Hand.RIGHT) 1 else 2,
            voice = if (hand == Hand.RIGHT) 1 else 2,
            startBeatInMeasure = beat,
            durationBeats = dur,
            noteType = nt,
            dotted = dots > 0,
            dotCount = dots,
            accidental = acc,
            chordWithPrevious = chordWithPrev,
            finger = finger,
            velocity = if (hand == Hand.RIGHT) 92 else 74
        )
    }

    private fun r(beat: Double, dur: Double, hand: Hand): ScoreNote {
        val (nt, dots) = NoteType.fromDurationWithDots(dur)
        return ScoreNote(
            id = "cur_${++idSeq}",
            pitch = null,
            isRest = true,
            hand = hand,
            staff = if (hand == Hand.RIGHT) 1 else 2,
            voice = if (hand == Hand.RIGHT) 1 else 2,
            startBeatInMeasure = beat,
            durationBeats = dur,
            noteType = nt,
            dotted = dots > 0,
            dotCount = dots
        )
    }

    private fun chord(midis: List<Int>, beat: Double, dur: Double, hand: Hand, preferFlat: Boolean = false): List<ScoreNote> =
        midis.mapIndexed { idx, m -> n(m, beat, dur, hand, chordWithPrev = idx > 0, preferFlat = preferFlat) }

    private fun rhSeq(
        midis: List<Int>,
        step: Double = 1.0,
        startBeat: Double = 0.0,
        fingers: List<Int>? = null,
        preferFlat: Boolean = false
    ): List<ScoreNote> = midis.mapIndexed { i, m ->
        if (m < 0) r(startBeat + i * step, step, Hand.RIGHT)
        else n(m, startBeat + i * step, step, Hand.RIGHT, fingers?.getOrNull(i), preferFlat = preferFlat)
    }

    private fun lhSeq(
        midis: List<Int>,
        step: Double = 1.0,
        startBeat: Double = 0.0,
        fingers: List<Int>? = null,
        preferFlat: Boolean = false
    ): List<ScoreNote> = midis.mapIndexed { i, m ->
        if (m < 0) r(startBeat + i * step, step, Hand.LEFT)
        else n(m, startBeat + i * step, step, Hand.LEFT, fingers?.getOrNull(i), preferFlat = preferFlat)
    }

    private fun meas(num: Int, notes: List<ScoreNote>): ScoreMeasure =
        ScoreMeasure(number = num, notes = notes.sortedWith(compareBy({ it.hand.ordinal }, { it.startBeatInMeasure })))

    fun buildScoreForLesson(lesson: PianoLesson): ScoreDocument {
        idSeq = 0
        val pf = lesson.keySignature.fifths < 0
        val measures: List<ScoreMeasure> = when (lesson.id) {
            // ── Stage 1: Foundations (1..12) ──
            "l01" -> listOf(
                meas(1, listOf(n(60, 0.0, 2.0, Hand.RIGHT, 1), n(60, 2.0, 2.0, Hand.RIGHT, 1), n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(2, listOf(n(62, 0.0, 2.0, Hand.RIGHT, 2), n(60, 2.0, 2.0, Hand.RIGHT, 1), n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(3, listOf(n(60, 0.0, 1.0, Hand.RIGHT, 1), n(62, 1.0, 1.0, Hand.RIGHT, 2), n(64, 2.0, 2.0, Hand.RIGHT, 3), n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(4, listOf(n(60, 0.0, 4.0, Hand.RIGHT, 1), n(48, 0.0, 4.0, Hand.LEFT, 5)))
            )
            "l02" -> listOf(
                meas(1, rhSeq(listOf(60, 62, 64, 65), 1.0, fingers = listOf(1, 2, 3, 4)) + listOf(n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(2, rhSeq(listOf(67, 65, 64, 62), 1.0, fingers = listOf(5, 4, 3, 2)) + listOf(n(55, 0.0, 4.0, Hand.LEFT, 1))),
                meas(3, rhSeq(listOf(60, 64, 62, 65), 1.0, fingers = listOf(1, 3, 2, 4)) + listOf(n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(4, listOf(n(64, 0.0, 1.0, Hand.RIGHT, 3), n(67, 1.0, 1.0, Hand.RIGHT, 5), n(60, 2.0, 2.0, Hand.RIGHT, 1), n(48, 0.0, 4.0, Hand.LEFT, 5)))
            )
            "l03" -> listOf(
                meas(1, lhSeq(listOf(48, 50, 52, 53), 1.0, fingers = listOf(5, 4, 3, 2)) + listOf(n(60, 0.0, 4.0, Hand.RIGHT, 1))),
                meas(2, lhSeq(listOf(55, 53, 52, 50), 1.0, fingers = listOf(1, 2, 3, 4)) + listOf(n(67, 0.0, 4.0, Hand.RIGHT, 5))),
                meas(3, lhSeq(listOf(48, 52, 55, 52), 1.0, fingers = listOf(5, 3, 1, 3)) + listOf(n(64, 0.0, 4.0, Hand.RIGHT, 3))),
                meas(4, listOf(n(48, 0.0, 4.0, Hand.LEFT, 5), n(60, 0.0, 4.0, Hand.RIGHT, 1)))
            )
            "l04" -> listOf(
                meas(1, rhSeq(listOf(64, 67, 71, 74, 77), 0.75) + lhSeq(listOf(43, 47, 50, 53), 1.0)),
                meas(2, rhSeq(listOf(65, 69, 72, 76), 1.0) + lhSeq(listOf(45, 48, 52, 55), 1.0))
            )
            "l05" -> listOf(
                meas(1, listOf(n(60, 0.0, 4.0, Hand.RIGHT, 1), n(48, 0.0, 4.0, Hand.LEFT, 5))),
                meas(2, listOf(n(62, 0.0, 2.0, Hand.RIGHT, 2), n(64, 2.0, 2.0, Hand.RIGHT, 3), n(50, 0.0, 2.0, Hand.LEFT, 4), n(52, 2.0, 2.0, Hand.LEFT, 3))),
                meas(3, rhSeq(listOf(65, 64, 62, 60), 1.0) + listOf(n(53, 0.0, 2.0, Hand.LEFT), n(48, 2.0, 2.0, Hand.LEFT))),
                meas(4, rhSeq(listOf(60, 62, 64, 65, 67, 65, 64, 62), 0.5) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT))
            )
            "l06" -> listOf(
                meas(1, rhSeq(listOf(60, -1, 64, -1), 1.0) + lhSeq(listOf(48, -1, 48, -1), 1.0)),
                meas(2, listOf(n(67, 0.0, 2.0, Hand.RIGHT, 5), r(2.0, 2.0, Hand.RIGHT), n(55, 0.0, 2.0, Hand.LEFT, 1), r(2.0, 2.0, Hand.LEFT))),
                meas(3, rhSeq(listOf(65, 64, -1, 62), 1.0) + lhSeq(listOf(53, 52, -1, 50), 1.0)),
                meas(4, listOf(n(60, 0.0, 2.0, Hand.RIGHT, 1), r(2.0, 2.0, Hand.RIGHT), n(48, 0.0, 4.0, Hand.LEFT, 5)))
            )
            "l07" -> (0..3).map { bar ->
                val baseR = 60 + bar * 2
                val baseL = 48 + bar * 2
                val patR = listOf(baseR, baseR + 4, baseR + 5, baseR + 7, baseR + 9, baseR + 7, baseR + 5, baseR + 4)
                val patL = patR.map { it - 12 }
                meas(bar + 1, rhSeq(patR, 0.5, fingers = listOf(1, 2, 3, 4, 5, 4, 3, 2)) + lhSeq(patL, 0.5, fingers = listOf(5, 4, 3, 2, 1, 2, 3, 4)))
            }
            "l08" -> (0..3).map { bar ->
                val b = 60 + bar
                val pat = listOf(b, b + 4, b + 7, b + 5, b + 7, b + 5, b + 4, b + 2)
                meas(bar + 1, rhSeq(pat, 0.5, fingers = listOf(1, 3, 5, 4, 5, 4, 3, 2)) + lhSeq(pat.map { it - 12 }, 0.5))
            }
            "l09" -> listOf(
                meas(1, rhSeq(listOf(60, 62, 64, 65, 67, 69, 71, 72), 0.5, fingers = listOf(1, 2, 3, 1, 2, 3, 4, 5)) +
                    lhSeq(listOf(48, 50, 52, 53, 55, 57, 59, 60), 0.5, fingers = listOf(5, 4, 3, 2, 1, 3, 2, 1))),
                meas(2, rhSeq(listOf(72, 71, 69, 67, 65, 64, 62, 60), 0.5, fingers = listOf(5, 4, 3, 2, 1, 3, 2, 1)) +
                    lhSeq(listOf(60, 59, 57, 55, 53, 52, 50, 48), 0.5, fingers = listOf(1, 2, 3, 1, 2, 3, 4, 5)))
            )
            "l10" -> listOf(
                meas(1, rhSeq(listOf(64, 67, 64), 1.0) + listOf(n(48, 0.0, 1.0, Hand.LEFT)) + chord(listOf(55, 60), 1.0, 1.0, Hand.LEFT) + chord(listOf(55, 60), 2.0, 1.0, Hand.LEFT)),
                meas(2, rhSeq(listOf(65, 69, 65), 1.0) + listOf(n(53, 0.0, 1.0, Hand.LEFT)) + chord(listOf(57, 60), 1.0, 1.0, Hand.LEFT) + chord(listOf(57, 60), 2.0, 1.0, Hand.LEFT)),
                meas(3, rhSeq(listOf(67, 65, 62), 1.0) + listOf(n(43, 0.0, 1.0, Hand.LEFT)) + chord(listOf(55, 59), 1.0, 1.0, Hand.LEFT) + chord(listOf(55, 59), 2.0, 1.0, Hand.LEFT)),
                meas(4, listOf(n(60, 0.0, 3.0, Hand.RIGHT, 1)) + chord(listOf(48, 52, 55), 0.0, 3.0, Hand.LEFT))
            )
            "l11" -> listOf(
                meas(1, chord(listOf(60, 64, 67), 0.0, 2.0, Hand.RIGHT) + chord(listOf(65, 69, 72), 2.0, 2.0, Hand.RIGHT) +
                    listOf(n(48, 0.0, 2.0, Hand.LEFT), n(41, 2.0, 2.0, Hand.LEFT))),
                meas(2, chord(listOf(67, 71, 74), 0.0, 2.0, Hand.RIGHT) + chord(listOf(57, 60, 64), 2.0, 2.0, Hand.RIGHT) +
                    listOf(n(43, 0.0, 2.0, Hand.LEFT), n(45, 2.0, 2.0, Hand.LEFT)))
            )
            "l12" -> listOf(
                meas(1, rhSeq(listOf(60, 62, 64, 67), 1.0) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, rhSeq(listOf(69, 67, 65, 64), 1.0) + chord(listOf(45, 48, 52), 0.0, 4.0, Hand.LEFT)),
                meas(3, rhSeq(listOf(65, 64, 62, 65), 1.0) + chord(listOf(41, 45, 48), 0.0, 4.0, Hand.LEFT)),
                meas(4, listOf(n(64, 0.0, 2.0, Hand.RIGHT), n(60, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT))
            )

            // ── Stage 2: Easy Famous Songs (13..17) ──
            "l13" -> listOf( // Ode to Joy (Beethoven)
                meas(1, rhSeq(listOf(64, 64, 65, 67), 1.0, fingers = listOf(3, 3, 4, 5)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, rhSeq(listOf(67, 65, 64, 62), 1.0, fingers = listOf(5, 4, 3, 2)) + chord(listOf(43, 47, 50), 0.0, 4.0, Hand.LEFT)),
                meas(3, rhSeq(listOf(60, 60, 62, 64), 1.0, fingers = listOf(1, 1, 2, 3)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(4, listOf(n(64, 0.0, 1.5, Hand.RIGHT, 3), n(62, 1.5, 0.5, Hand.RIGHT, 2), n(62, 2.0, 2.0, Hand.RIGHT, 2)) + chord(listOf(43, 47, 50), 0.0, 4.0, Hand.LEFT)),
                meas(5, rhSeq(listOf(64, 64, 65, 67), 1.0, fingers = listOf(3, 3, 4, 5)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(6, rhSeq(listOf(67, 65, 64, 62), 1.0, fingers = listOf(5, 4, 3, 2)) + chord(listOf(43, 47, 50), 0.0, 4.0, Hand.LEFT)),
                meas(7, rhSeq(listOf(60, 60, 62, 64), 1.0, fingers = listOf(1, 1, 2, 3)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(8, listOf(n(62, 0.0, 1.5, Hand.RIGHT, 2), n(60, 1.5, 0.5, Hand.RIGHT, 1), n(60, 2.0, 2.0, Hand.RIGHT, 1)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT))
            )
            "l14" -> listOf( // Twinkle Twinkle
                meas(1, rhSeq(listOf(60, 60, 67, 67), 1.0) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, listOf(n(69, 0.0, 1.0, Hand.RIGHT), n(69, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 2.0, Hand.RIGHT)) + listOf(n(53, 0.0, 2.0, Hand.LEFT), n(48, 2.0, 2.0, Hand.LEFT))),
                meas(3, rhSeq(listOf(65, 65, 64, 64), 1.0) + listOf(n(53, 0.0, 2.0, Hand.LEFT), n(48, 2.0, 2.0, Hand.LEFT))),
                meas(4, listOf(n(62, 0.0, 1.0, Hand.RIGHT), n(62, 1.0, 1.0, Hand.RIGHT), n(60, 2.0, 2.0, Hand.RIGHT)) + listOf(n(43, 0.0, 2.0, Hand.LEFT), n(48, 2.0, 2.0, Hand.LEFT)))
            )
            "l15" -> listOf( // Jingle Bells Chorus
                meas(1, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(64, 1.0, 1.0, Hand.RIGHT), n(64, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(64, 1.0, 1.0, Hand.RIGHT), n(64, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(3, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(67, 1.0, 1.0, Hand.RIGHT), n(60, 2.0, 1.5, Hand.RIGHT), n(62, 3.5, 0.5, Hand.RIGHT)) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(4, listOf(n(64, 0.0, 4.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(5, listOf(n(65, 0.0, 1.0, Hand.RIGHT), n(65, 1.0, 1.0, Hand.RIGHT), n(65, 2.0, 1.5, Hand.RIGHT), n(65, 3.5, 0.5, Hand.RIGHT)) + chord(listOf(41, 45, 48), 0.0, 4.0, Hand.LEFT)),
                meas(6, listOf(n(65, 0.0, 1.0, Hand.RIGHT), n(64, 1.0, 1.0, Hand.RIGHT), n(64, 2.0, 1.0, Hand.RIGHT), n(64, 3.0, 0.5, Hand.RIGHT), n(64, 3.5, 0.5, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT)),
                meas(7, rhSeq(listOf(64, 62, 62, 64), 1.0) + chord(listOf(43, 47, 50), 0.0, 4.0, Hand.LEFT)),
                meas(8, listOf(n(62, 0.0, 2.0, Hand.RIGHT), n(67, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(43, 47, 50), 0.0, 4.0, Hand.LEFT))
            )
            "l16" -> listOf( // Mary Had a Little Lamb
                meas(1, rhSeq(listOf(64, 62, 60, 62), 1.0) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(64, 1.0, 1.0, Hand.RIGHT), n(64, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(3, listOf(n(62, 0.0, 1.0, Hand.RIGHT), n(62, 1.0, 1.0, Hand.RIGHT), n(62, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(43, 50), 0.0, 4.0, Hand.LEFT)),
                meas(4, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(67, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 2.0, Hand.RIGHT)) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(5, rhSeq(listOf(64, 62, 60, 62), 1.0) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(6, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(64, 1.0, 1.0, Hand.RIGHT), n(64, 2.0, 1.0, Hand.RIGHT), n(64, 3.0, 1.0, Hand.RIGHT)) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(7, rhSeq(listOf(62, 62, 64, 62), 1.0) + chord(listOf(43, 50), 0.0, 4.0, Hand.LEFT)),
                meas(8, listOf(n(60, 0.0, 4.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 4.0, Hand.LEFT))
            )
            "l17" -> listOf( // Happy Birthday (3/4)
                meas(1, listOf(r(0.0, 2.0, Hand.RIGHT), n(60, 2.0, 0.5, Hand.RIGHT), n(60, 2.5, 0.5, Hand.RIGHT), r(0.0, 3.0, Hand.LEFT))),
                meas(2, listOf(n(62, 0.0, 1.0, Hand.RIGHT), n(60, 1.0, 1.0, Hand.RIGHT), n(65, 2.0, 1.0, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 3.0, Hand.LEFT)),
                meas(3, listOf(n(64, 0.0, 2.0, Hand.RIGHT), n(60, 2.0, 0.5, Hand.RIGHT), n(60, 2.5, 0.5, Hand.RIGHT)) + chord(listOf(43, 47, 50), 0.0, 3.0, Hand.LEFT)),
                meas(4, listOf(n(62, 0.0, 1.0, Hand.RIGHT), n(60, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 1.0, Hand.RIGHT)) + chord(listOf(43, 47, 50), 0.0, 3.0, Hand.LEFT)),
                meas(5, listOf(n(65, 0.0, 2.0, Hand.RIGHT), n(60, 2.0, 0.5, Hand.RIGHT), n(60, 2.5, 0.5, Hand.RIGHT)) + chord(listOf(48, 52, 55), 0.0, 3.0, Hand.LEFT)),
                meas(6, listOf(n(72, 0.0, 1.0, Hand.RIGHT), n(69, 1.0, 1.0, Hand.RIGHT), n(65, 2.0, 1.0, Hand.RIGHT)) + chord(listOf(41, 45, 48), 0.0, 3.0, Hand.LEFT)),
                meas(7, listOf(n(64, 0.0, 1.0, Hand.RIGHT), n(62, 1.0, 1.0, Hand.RIGHT), n(70, 2.0, 0.5, Hand.RIGHT, preferFlat = true), n(70, 2.5, 0.5, Hand.RIGHT, preferFlat = true)) + chord(listOf(41, 45, 48), 0.0, 3.0, Hand.LEFT)),
                meas(8, listOf(n(69, 0.0, 1.0, Hand.RIGHT), n(65, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 1.0, Hand.RIGHT)) + chord(listOf(43, 47, 50), 0.0, 3.0, Hand.LEFT)),
                meas(9, listOf(n(65, 0.0, 3.0, Hand.RIGHT)) + chord(listOf(41, 45, 48), 0.0, 3.0, Hand.LEFT))
            )

            // ── Stage 3: 14 Advanced Technique Lessons (18..31) ──
            "l18" -> (0..3).map { b ->
                val r0 = 60 + b * 2
                val p = listOf(r0, r0 + 5, r0 + 7, r0 + 9, r0 + 11, r0 + 9, r0 + 7, r0 + 5)
                meas(b + 1, rhSeq(p, 0.5) + lhSeq(p.map { it - 12 }, 0.5))
            }
            "l19" -> (0..3).map { b ->
                val p = listOf(60 + b, 64 + b, 67 + b, 72 + b, 76 + b, 72 + b, 67 + b, 64 + b)
                meas(b + 1, rhSeq(p, 0.5) + lhSeq(p.map { it - 24 }, 0.5))
            }
            "l20" -> listOf( // G Major scale
                meas(1, rhSeq(listOf(67, 69, 71, 72, 74, 76, 78, 79), 0.5, fingers = listOf(1, 2, 3, 1, 2, 3, 4, 5)) +
                    lhSeq(listOf(43, 45, 47, 48, 50, 52, 54, 55), 0.5)),
                meas(2, rhSeq(listOf(79, 78, 76, 74, 72, 71, 69, 67), 0.5) +
                    lhSeq(listOf(55, 54, 52, 50, 48, 47, 45, 43), 0.5))
            )
            "l21" -> listOf( // F Major scale
                meas(1, rhSeq(listOf(65, 67, 69, 70, 72, 74, 76, 77), 0.5, fingers = listOf(1, 2, 3, 4, 1, 2, 3, 4), preferFlat = true) +
                    lhSeq(listOf(41, 43, 45, 46, 48, 50, 52, 53), 0.5, preferFlat = true)),
                meas(2, rhSeq(listOf(77, 76, 74, 72, 70, 69, 67, 65), 0.5, preferFlat = true) +
                    lhSeq(listOf(53, 52, 50, 48, 46, 45, 43, 41), 0.5, preferFlat = true))
            )
            "l22" -> listOf( // A Harmonic Minor
                meas(1, rhSeq(listOf(69, 71, 72, 74, 76, 77, 80, 81), 0.5) + lhSeq(listOf(45, 47, 48, 50, 52, 53, 56, 57), 0.5)),
                meas(2, rhSeq(listOf(81, 80, 77, 76, 74, 72, 71, 69), 0.5) + lhSeq(listOf(57, 56, 53, 52, 50, 48, 47, 45), 0.5))
            )
            "l23" -> listOf( // C Major 2-octave arpeggio
                meas(1, rhSeq(listOf(60, 64, 67, 72, 76, 79, 84, 79), 0.5, fingers = listOf(1, 2, 3, 1, 2, 3, 5, 3)) +
                    lhSeq(listOf(36, 40, 43, 48, 52, 55, 60, 55), 0.5)),
                meas(2, rhSeq(listOf(76, 72, 67, 64, 60, 64, 67, 72), 0.5) +
                    lhSeq(listOf(52, 48, 43, 40, 36, 40, 43, 48), 0.5))
            )
            "l24" -> { // Ballad Arpeggio Am-F-C-G
                val progs = listOf(
                    listOf(45, 52, 57, 60, 57, 52, 57, 52) to 72,
                    listOf(41, 48, 53, 57, 53, 48, 53, 48) to 69,
                    listOf(48, 55, 60, 64, 60, 55, 60, 55) to 72,
                    listOf(43, 50, 55, 59, 55, 50, 55, 50) to 71
                )
                progs.mapIndexed { idx, (arp, top) ->
                    meas(idx + 1, listOf(n(top, 0.0, 2.0, Hand.RIGHT), n(top - 2, 2.0, 2.0, Hand.RIGHT)) + lhSeq(arp, 0.5))
                }
            }
            "l25" -> listOf( // Trills 2-3 & 3-4
                meas(1, rhSeq(List(16) { if (it % 2 == 0) 64 else 65 }, 0.25, fingers = List(16) { if (it % 2 == 0) 2 else 3 }) +
                    chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, rhSeq(List(16) { if (it % 2 == 0) 67 else 69 }, 0.25, fingers = List(16) { if (it % 2 == 0) 3 else 4 }) +
                    chord(listOf(43, 50), 0.0, 4.0, Hand.LEFT))
            )
            "l26" -> listOf( // Broken octaves LH
                meas(1, lhSeq(listOf(36, 48, 36, 48, 41, 53, 41, 53), 0.5) + chord(listOf(60, 64, 67), 0.0, 2.0, Hand.RIGHT) + chord(listOf(60, 65, 69), 2.0, 2.0, Hand.RIGHT)),
                meas(2, lhSeq(listOf(43, 55, 43, 55, 36, 48, 36, 48), 0.5) + chord(listOf(62, 65, 67), 0.0, 2.0, Hand.RIGHT) + chord(listOf(60, 64, 67), 2.0, 2.0, Hand.RIGHT))
            )
            "l27" -> listOf( // Chromatic scale
                meas(1, rhSeq((60..71).toList() + listOf(72, 71, 70, 69), 0.25) + chord(listOf(48, 55), 0.0, 4.0, Hand.LEFT)),
                meas(2, rhSeq((68 downTo 60).toList() + listOf(61, 62, 63, 64, 65, 66, 67), 0.25) + chord(listOf(43, 50), 0.0, 4.0, Hand.LEFT))
            )
            "l28" -> listOf( // Parallel double thirds
                meas(1, (0..3).flatMap { i -> chord(listOf(60 + listOf(0, 2, 4, 5)[i], 64 + listOf(0, 2, 4, 5)[i]), i.toDouble(), 1.0, Hand.RIGHT) } +
                    lhSeq(listOf(48, 50, 52, 53), 1.0)),
                meas(2, (0..3).flatMap { i -> chord(listOf(67 - listOf(0, 2, 3, 5)[i], 71 - listOf(0, 2, 3, 5)[i]), i.toDouble(), 1.0, Hand.RIGHT) } +
                    lhSeq(listOf(55, 53, 52, 48), 1.0))
            )
            "l29" -> listOf( // Polyrhythm 3 vs 2
                meas(1, rhSeq(listOf(64, 67, 72, 64, 67, 72), 2.0 / 3.0) + lhSeq(listOf(48, 55, 48, 55), 1.0)),
                meas(2, rhSeq(listOf(65, 69, 72, 67, 71, 74), 2.0 / 3.0) + lhSeq(listOf(41, 48, 43, 50), 1.0))
            )
            "l30" -> listOf( // II-V-I 7th chords
                meas(1, chord(listOf(65, 69, 72, 76), 0.0, 2.0, Hand.RIGHT) + chord(listOf(65, 69, 71, 76), 2.0, 2.0, Hand.RIGHT) +
                    listOf(n(50, 0.0, 2.0, Hand.LEFT), n(43, 2.0, 2.0, Hand.LEFT))),
                meas(2, chord(listOf(64, 67, 71, 74), 0.0, 4.0, Hand.RIGHT) + listOf(n(48, 0.0, 4.0, Hand.LEFT)))
            )
            "l31" -> (0..3).map { b -> // Czerny-style 16th Etude
                val top = listOf(72, 71, 69, 67)[b]
                val run = listOf(60, 64, 67, top, 67, 64, 60, 64, 67, 72, 76, 72, 67, 64, 62, 65)
                val alberti = listOf(48, 55, 52, 55, 48, 55, 52, 55)
                meas(b + 1, rhSeq(run, 0.25) + lhSeq(alberti, 0.5))
            }

            // ── Stage 4: Progressive Classical Repertoire (32..36) ──
            "l32" -> listOf( // Für Elise opening (3/8 -> 1.5 quarter beats per bar)
                meas(1, rhSeq(listOf(76, 75, 76), 0.5) + r(0.0, 1.5, Hand.LEFT)),
                meas(2, rhSeq(listOf(75, 76, 71), 0.5) + r(0.0, 1.5, Hand.LEFT)),
                meas(3, rhSeq(listOf(74, 72, 69), 0.5) + lhSeq(listOf(45, 52, 57), 0.5)),
                meas(4, listOf(r(0.0, 0.5, Hand.RIGHT), n(60, 0.5, 0.5, Hand.RIGHT), n(64, 1.0, 0.5, Hand.RIGHT)) + r(0.0, 1.5, Hand.LEFT)),
                meas(5, listOf(n(69, 0.0, 0.5, Hand.RIGHT), n(71, 0.5, 1.0, Hand.RIGHT)) + lhSeq(listOf(40, 52, 56), 0.5)),
                meas(6, listOf(r(0.0, 0.5, Hand.RIGHT), n(64, 0.5, 0.5, Hand.RIGHT), n(68, 1.0, 0.5, Hand.RIGHT)) + r(0.0, 1.5, Hand.LEFT)),
                meas(7, listOf(n(71, 0.0, 0.5, Hand.RIGHT), n(72, 0.5, 1.0, Hand.RIGHT)) + lhSeq(listOf(45, 52, 57), 0.5))
            )
            "l33" -> listOf( // Canon in D
                meas(1, listOf(n(66, 0.0, 2.0, Hand.RIGHT), n(64, 2.0, 2.0, Hand.RIGHT)) +
                    lhSeq(listOf(50, 57, 62, 57, 45, 52, 57, 52), 0.5)),
                meas(2, listOf(n(62, 0.0, 2.0, Hand.RIGHT), n(61, 2.0, 2.0, Hand.RIGHT)) +
                    lhSeq(listOf(47, 54, 59, 54, 42, 49, 54, 49), 0.5)),
                meas(3, listOf(n(59, 0.0, 2.0, Hand.RIGHT), n(57, 2.0, 2.0, Hand.RIGHT)) +
                    lhSeq(listOf(43, 50, 55, 50, 50, 57, 62, 57), 0.5)),
                meas(4, listOf(n(59, 0.0, 2.0, Hand.RIGHT), n(61, 2.0, 2.0, Hand.RIGHT)) +
                    lhSeq(listOf(43, 50, 55, 50, 45, 52, 57, 52), 0.5))
            )
            "l34" -> listOf( // Minuet in G (3/4)
                meas(1, listOf(n(74, 0.0, 1.0, Hand.RIGHT), n(67, 1.0, 0.5, Hand.RIGHT), n(69, 1.5, 0.5, Hand.RIGHT), n(71, 2.0, 0.5, Hand.RIGHT), n(72, 2.5, 0.5, Hand.RIGHT)) +
                    listOf(n(55, 0.0, 2.0, Hand.LEFT), n(57, 2.0, 1.0, Hand.LEFT))),
                meas(2, listOf(n(74, 0.0, 1.0, Hand.RIGHT), n(67, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 1.0, Hand.RIGHT)) +
                    listOf(n(59, 0.0, 3.0, Hand.LEFT))),
                meas(3, listOf(n(76, 0.0, 1.0, Hand.RIGHT), n(72, 1.0, 0.5, Hand.RIGHT), n(74, 1.5, 0.5, Hand.RIGHT), n(76, 2.0, 0.5, Hand.RIGHT), n(78, 2.5, 0.5, Hand.RIGHT)) +
                    listOf(n(60, 0.0, 3.0, Hand.LEFT))),
                meas(4, listOf(n(79, 0.0, 1.0, Hand.RIGHT), n(67, 1.0, 1.0, Hand.RIGHT), n(67, 2.0, 1.0, Hand.RIGHT)) +
                    listOf(n(59, 0.0, 3.0, Hand.LEFT)))
            )
            "l35" -> listOf( // Moonlight Sonata opening triplets (C# minor)
                meas(1, rhSeq(listOf(56, 61, 64, 56, 61, 64, 56, 61, 64, 56, 61, 64), 1.0 / 3.0) +
                    chord(listOf(37, 49), 0.0, 4.0, Hand.LEFT)),
                meas(2, rhSeq(listOf(56, 61, 64, 56, 61, 64, 56, 61, 64, 56, 61, 64), 1.0 / 3.0) +
                    chord(listOf(35, 47), 0.0, 4.0, Hand.LEFT)),
                meas(3, rhSeq(listOf(57, 61, 64, 57, 61, 64, 57, 62, 66, 57, 62, 66), 1.0 / 3.0) +
                    chord(listOf(33, 45), 0.0, 4.0, Hand.LEFT)),
                meas(4, rhSeq(listOf(56, 61, 64, 56, 60, 64, 56, 61, 63, 54, 60, 63), 1.0 / 3.0) +
                    chord(listOf(32, 44), 0.0, 4.0, Hand.LEFT))
            )
            else -> listOf( // l36 Turkish March Theme (2/4)
                meas(1, rhSeq(listOf(71, 69, 68, 69), 0.25, startBeat = 1.0) + r(0.0, 1.0, Hand.RIGHT) + r(0.0, 2.0, Hand.LEFT)),
                meas(2, listOf(n(72, 0.0, 1.0, Hand.RIGHT), r(1.0, 1.0, Hand.RIGHT)) +
                    lhSeq(listOf(45, 52, 57, 52), 0.5)),
                meas(3, rhSeq(listOf(74, 72, 71, 72), 0.25, startBeat = 0.0) + listOf(n(76, 1.0, 1.0, Hand.RIGHT)) +
                    lhSeq(listOf(45, 52, 57, 52), 0.5)),
                meas(4, rhSeq(listOf(77, 76, 75, 76, 83, 81, 80, 81), 0.25) +
                    lhSeq(listOf(45, 52, 57, 52), 0.5))
            )
        }

        return ScoreDocument(
            id = "lesson_${lesson.id}",
            title = "Bài ${lesson.number}: ${lesson.title}",
            composer = lesson.stage.shortTitle,
            genre = "Curriculum",
            difficulty = lesson.difficultyLabel,
            keySignature = lesson.keySignature,
            timeSignature = lesson.timeSignature,
            tempoBpm = lesson.bpm,
            measures = measures,
            sourceFormat = ScoreFormat.MUSIC_XML,
            isEditable = false,
            pageCount = 1,
            sourceProvenance = "Piano Curriculum"
        )
    }
}
