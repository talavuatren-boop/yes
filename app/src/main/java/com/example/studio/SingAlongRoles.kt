package com.example.studio

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Multi-layer production roles played directly on the horizontal Studio keyboard (`Keys / Đệm`).
 * Each role maps to its own dedicated track name, color accent, default instrument, and octave range.
 */
enum class KeyboardRole(
    val label: String,
    val trackName: String,
    val colorArgb: Long,
    val defaultInstrument: StudioInstrumentType,
    val defaultOctaveShift: Int,
    val instrumentChoices: List<Pair<StudioInstrumentType, String>>
) {
    CHORDS(
        label = "Đệm hợp âm",
        trackName = "Đệm",
        colorArgb = 0xFFDEC186L, // Champagne Gold
        defaultInstrument = StudioInstrumentType.ACOUSTIC_GRAND,
        defaultOctaveShift = 0,
        instrumentChoices = listOf(
            StudioInstrumentType.ACOUSTIC_GRAND to "Grand",
            StudioInstrumentType.UPRIGHT_PIANO to "Upright",
            StudioInstrumentType.ELECTRIC_PIANO to "E-Piano",
            StudioInstrumentType.ACOUSTIC_GUITAR to "Guitar gỗ",
            StudioInstrumentType.ELECTRIC_GUITAR_CLEAN to "E-Guitar",
            StudioInstrumentType.ELECTRIC_GUITAR_DRIVE to "Drive Gtr",
            StudioInstrumentType.ORGAN to "Organ",
            StudioInstrumentType.STRINGS to "Strings",
            StudioInstrumentType.SYNTH_PAD to "Pad"
        )
    ),
    MELODY(
        label = "Melody",
        trackName = "Melody",
        colorArgb = 0xFF6BA6FFL, // Cobalt
        defaultInstrument = StudioInstrumentType.ELECTRIC_PIANO,
        defaultOctaveShift = 1,
        instrumentChoices = listOf(
            StudioInstrumentType.ACOUSTIC_GRAND to "Grand",
            StudioInstrumentType.ELECTRIC_PIANO to "E-Piano",
            StudioInstrumentType.ACOUSTIC_GUITAR to "Guitar gỗ",
            StudioInstrumentType.ELECTRIC_GUITAR_CLEAN to "E-Guitar",
            StudioInstrumentType.VIOLIN to "Violin",
            StudioInstrumentType.FLUTE to "Flute",
            StudioInstrumentType.TENOR_SAX to "Sax",
            StudioInstrumentType.TRUMPET to "Trumpet",
            StudioInstrumentType.SYNTHESIZER to "Synth Lead"
        )
    ),
    BASS(
        label = "Bass",
        trackName = "Bass",
        colorArgb = 0xFF56D89BL, // Emerald
        defaultInstrument = StudioInstrumentType.BASS,
        defaultOctaveShift = -1,
        instrumentChoices = listOf(
            StudioInstrumentType.BASS to "Finger Bass",
            StudioInstrumentType.SLAP_BASS to "Slap Bass",
            StudioInstrumentType.UPRIGHT_BASS to "Upright Bass",
            StudioInstrumentType.CELLO to "Cello"
        )
    ),
    LEAD_VOCAL(
        label = "Vocal chính",
        trackName = "Vocal chính",
        colorArgb = 0xFFEF6C6CL, // Coral
        defaultInstrument = StudioInstrumentType.VOCAL_SOPRANO,
        defaultOctaveShift = 1,
        instrumentChoices = listOf(
            StudioInstrumentType.VOCAL_SOPRANO to "Soprano",
            StudioInstrumentType.VOCAL_ALTO to "Alto",
            StudioInstrumentType.VOCAL_TENOR to "Tenor",
            StudioInstrumentType.VOCAL_BASS to "Bass Vox"
        )
    ),
    BACKING_VOCAL(
        label = "Vocal phụ",
        trackName = "Vocal phụ",
        colorArgb = 0xFF8E7AD6L, // Midnight Purple
        defaultInstrument = StudioInstrumentType.VOCAL_ALTO,
        defaultOctaveShift = 0,
        instrumentChoices = listOf(
            StudioInstrumentType.VOCAL_ALTO to "Alto",
            StudioInstrumentType.VOCAL_TENOR to "Tenor",
            StudioInstrumentType.VOCAL_SOPRANO to "Soprano",
            StudioInstrumentType.VOCAL_BASS to "Bass Vox",
            StudioInstrumentType.SYNTH_PAD to "Pad Bè"
        )
    )
}

enum class AccompPlayStyle(val label: String) {
    BLOCK("Chặn"),
    ARPEGGIO("Rải chậm"),
    BALLAD("Ballad 1-5-8"),
    STRUM("Quạt Guitar")
}

enum class BassGrooveStyle(val label: String) {
    ROOT("Nốt gốc"),
    ROOT_FIFTH("1–5–8"),
    POP_EIGHTH("Pop 8th"),
    WALKING("Walking")
}

enum class VocalHarmonyMode(val label: String, val diatonicOffsets: List<Int>) {
    OFF("Đơn", listOf(0)),
    THIRD_UP("Bè +3", listOf(2)),
    THIRD_DOWN("Bè -3", listOf(-2)),
    FIFTH_UP("Bè +5", listOf(4)),
    DUET_3_5("Dày 3+5", listOf(2, 4))
}

internal data class AccompKeyDef(
    val label: String,
    val rootPc: Int,
    val isMinor: Boolean
)

internal data class DiatonicChord(
    val roman: String,
    val name: String,
    val midis: List<Int>
)

internal object SingAlongTheory {

    val keyDefs: List<AccompKeyDef> = listOf(
        AccompKeyDef("C", 0, false),
        AccompKeyDef("G", 7, false),
        AccompKeyDef("D", 2, false),
        AccompKeyDef("A", 9, false),
        AccompKeyDef("E", 4, false),
        AccompKeyDef("F", 5, false),
        AccompKeyDef("Bb", 10, false),
        AccompKeyDef("Am", 9, true),
        AccompKeyDef("Em", 4, true),
        AccompKeyDef("Dm", 2, true)
    )

    private val NOTE_NAMES_SHARP = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val NOTE_NAMES_FLAT = arrayOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
    private val MAJOR_SCALE = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val MINOR_SCALE = intArrayOf(0, 2, 3, 5, 7, 8, 10)

    fun scalePitchClasses(key: AccompKeyDef): Set<Int> {
        val intervals = if (key.isMinor) MINOR_SCALE else MAJOR_SCALE
        return intervals.map { (key.rootPc + it) % 12 }.toSet()
    }

    /**
     * Shifts a MIDI note by `diatonicSteps` inside the active major/natural-minor scale
     * so backing vocals always harmonize cleanly in key!
     */
    fun transposeDiatonic(midi: Int, key: AccompKeyDef, diatonicSteps: Int): Int {
        if (diatonicSteps == 0) return midi.coerceIn(24, 96)
        val intervals = if (key.isMinor) MINOR_SCALE else MAJOR_SCALE
        val pc = ((midi % 12) + 12) % 12
        val relPc = ((pc - key.rootPc) % 12 + 12) % 12
        val degreeIdx = intervals.indices.minByOrNull { idx ->
            val d = abs(intervals[idx] - relPc)
            minOf(d, 12 - d)
        } ?: 0
        val totalDegree = degreeIdx + diatonicSteps
        val octDelta = Math.floorDiv(totalDegree, 7)
        val newDeg = Math.floorMod(totalDegree, 7)
        val targetPc = (key.rootPc + intervals[newDeg]) % 12
        val rawDiff = targetPc - pc
        val baseMidi = midi + octDelta * 12 + when {
            diatonicSteps > 0 && rawDiff < 0 -> rawDiff + 12
            diatonicSteps < 0 && rawDiff > 0 -> rawDiff - 12
            else -> rawDiff
        }
        return baseMidi.coerceIn(28, 96)
    }

    fun buildDiatonicChords(key: AccompKeyDef): List<DiatonicChord> {
        val names = if (key.rootPc == 5 || key.rootPc == 10 || (key.rootPc == 2 && key.isMinor)) NOTE_NAMES_FLAT else NOTE_NAMES_SHARP
        val base = 48 + if (key.rootPc >= 9) key.rootPc - 12 else key.rootPc
        return if (!key.isMinor) {
            val steps = listOf(0, 2, 4, 5, 7, 9)
            val qualities = listOf("", "m", "m", "", "", "m")
            val romans = listOf("I", "ii", "iii", "IV", "V", "vi")
            val thirds = listOf(4, 3, 3, 4, 4, 3)
            val list = steps.indices.map { i ->
                val r = base + steps[i]
                val nm = names[(key.rootPc + steps[i]) % 12] + qualities[i]
                DiatonicChord(romans[i], nm, listOf(r, r + thirds[i], r + 7, r + 12))
            }
            val vRoot = base + 7
            list + DiatonicChord("V7", names[(key.rootPc + 7) % 12] + "7", listOf(vRoot, vRoot + 4, vRoot + 7, vRoot + 10))
        } else {
            val steps = listOf(0, 2, 3, 5, 7, 8)
            val qualities = listOf("m", "dim", "", "m", "m", "")
            val romans = listOf("i", "ii°", "III", "iv", "v", "VI")
            val thirds = listOf(3, 3, 4, 3, 3, 4)
            val fifths = listOf(7, 6, 7, 7, 7, 7)
            val list = steps.indices.map { i ->
                val r = base + steps[i]
                val nm = names[(key.rootPc + steps[i]) % 12] + qualities[i]
                DiatonicChord(romans[i], nm, listOf(r, r + thirds[i], r + fifths[i], r + 12))
            }
            val vRoot = base + 7
            list + DiatonicChord("V7", names[(key.rootPc + 7) % 12] + "7", listOf(vRoot, vRoot + 4, vRoot + 7, vRoot + 10))
        }
    }

    fun buildBassPatternMidis(chord: DiatonicChord, key: AccompKeyDef, style: BassGrooveStyle): List<Pair<Double, Int>> {
        val root = (chord.midis.first() - 12).coerceIn(28, 52) // Deep warm C2..E3 register
        val fifth = root + 7
        val oct = (root + 12).coerceAtMost(60)
        val walk2 = transposeDiatonic(root, key, 1)
        val walk3 = transposeDiatonic(root, key, 2)
        return when (style) {
            BassGrooveStyle.ROOT -> listOf(0.0 to root)
            BassGrooveStyle.ROOT_FIFTH -> listOf(0.0 to root, 1.0 to fifth, 2.0 to oct, 3.0 to fifth)
            BassGrooveStyle.POP_EIGHTH -> listOf(
                0.0 to root, 0.5 to root, 1.0 to root, 1.5 to root,
                2.0 to fifth, 2.5 to fifth, 3.0 to root, 3.5 to fifth
            )
            BassGrooveStyle.WALKING -> listOf(0.0 to root, 1.0 to walk2, 2.0 to walk3, 3.0 to fifth)
        }
    }

    fun buildBackingVocalNotes(
        sourceNotes: List<StudioMidiNote>,
        key: AccompKeyDef,
        harmonyMode: VocalHarmonyMode
    ): List<StudioMidiNote> {
        val offsets = if (harmonyMode == VocalHarmonyMode.OFF) listOf(-2) else harmonyMode.diatonicOffsets
        return sourceNotes.flatMap { src ->
            offsets.map { step ->
                StudioMidiNote(
                    midi = transposeDiatonic(src.midi, key, step),
                    startBeat = src.startBeat,
                    durationBeats = src.durationBeats,
                    velocity = (src.velocity * 0.78f).roundToInt().coerceIn(45, 108)
                )
            }
        }
    }

    fun quantizeBeat(beat: Double, gridBeats: Double = 0.25): Double =
        ((beat / gridBeats).roundToInt() * gridBeats).coerceAtLeast(0.0)
}
