package ai.notation

import ai.core.music_data.*

/**
 * Music-theory interpreter enforcing standard accidental scope rules:
 * - Key signature defines default alter for every diatonic step.
 * - Local accidentals (♯, ♭, ♮, 𝄪, 𝄫) persist for (staff, step, octave) until the barline.
 * - Natural sign (♮) cancels any prevailing sharp or flat back to alter = 0.
 * - Tied continuations across barlines carry the previous pitch without reprinting redundant accidentals.
 * - Clef mapping supports Treble (G4 on line 2), Bass (F3 on line 4), Alto (C4 on line 3), Tenor (C4 on line 4).
 */
class MeasureAccidentalTracker(private val keySig: CanonicalKeySig) {
    private val activeAlters = HashMap<Triple<Int, Char, Int>, Int>()

    fun prevailingAlter(staff: Int, step: Char, octave: Int): Int =
        activeAlters[Triple(staff, step.uppercaseChar(), octave)] ?: keySig.alterForStep(step)

    fun resolvePrintedAccidental(
        staff: Int,
        pitch: CanonicalPitch,
        isTieContinuation: Boolean
    ): CanonicalAccidental {
        val key = Triple(staff, pitch.step.uppercaseChar(), pitch.octave)
        if (isTieContinuation) {
            activeAlters[key] = pitch.alter
            return CanonicalAccidental.NONE
        }
        val prev = prevailingAlter(staff, pitch.step, pitch.octave)
        return if (pitch.alter != prev) {
            activeAlters[key] = pitch.alter
            alterToAccidental(pitch.alter)
        } else {
            CanonicalAccidental.NONE
        }
    }

    fun applyExplicitAccidental(staff: Int, step: Char, octave: Int, accidental: CanonicalAccidental): Int {
        val key = Triple(staff, step.uppercaseChar(), octave)
        val alter = accidental.alterValue ?: prevailingAlter(staff, step, octave)
        if (accidental != CanonicalAccidental.NONE) {
            activeAlters[key] = alter
        }
        return alter
    }

    fun reset() = activeAlters.clear()

    companion object {
        fun alterToAccidental(alter: Int): CanonicalAccidental = when (alter) {
            2 -> CanonicalAccidental.DOUBLE_SHARP
            1 -> CanonicalAccidental.SHARP
            0 -> CanonicalAccidental.NATURAL
            -1 -> CanonicalAccidental.FLAT
            -2 -> CanonicalAccidental.DOUBLE_FLAT
            else -> CanonicalAccidental.NONE
        }

        /**
         * Convert a half-step offset measured upward from the bottom staff line (line 0 = 0, space 0 = 1, ..., top line = 8)
         * into a diatonic pitch index (C0 = 0, ..., C4 = 28).
         */
        fun diatonicIndexFromStaffStep(stepFromBottomLine: Int, clef: CanonicalClef): Int {
            val bottomLineDiatonic = when (clef) {
                CanonicalClef.TREBLE -> 4 * 7 + 2 // E4 = 30
                CanonicalClef.BASS -> 2 * 7 + 4   // G2 = 18
                CanonicalClef.ALTO -> 3 * 7 + 3   // F3 = 24
                CanonicalClef.TENOR -> 3 * 7 + 1  // D3 = 22
            }
            return bottomLineDiatonic + stepFromBottomLine
        }

        fun pitchForStaffStep(
            stepFromBottomLine: Int,
            clef: CanonicalClef,
            tracker: MeasureAccidentalTracker,
            staff: Int,
            explicitAccidental: CanonicalAccidental?
        ): CanonicalPitch {
            val base = CanonicalPitch.fromDiatonicIndex(diatonicIndexFromStaffStep(stepFromBottomLine, clef))
            val alter = if (explicitAccidental != null && explicitAccidental != CanonicalAccidental.NONE) {
                tracker.applyExplicitAccidental(staff, base.step, base.octave, explicitAccidental)
            } else {
                tracker.prevailingAlter(staff, base.step, base.octave)
            }
            return CanonicalPitch(base.step, alter, base.octave)
        }
    }
}
