package ai.core.music_data

import kotlin.math.abs
import kotlin.math.roundToInt

enum class CanonicalHand { RIGHT, LEFT }

enum class CanonicalClef(val xmlSign: String, val xmlLine: Int) {
    TREBLE("G", 2),
    BASS("F", 4),
    ALTO("C", 3),
    TENOR("C", 4)
}

enum class CanonicalAccidental(val symbol: String, val xmlName: String?, val alterValue: Int?) {
    NONE("", null, null),
    SHARP("♯", "sharp", 1),
    FLAT("♭", "flat", -1),
    NATURAL("♮", "natural", 0),
    DOUBLE_SHARP("𝄪", "double-sharp", 2),
    DOUBLE_FLAT("𝄫", "flat-flat", -2)
}

enum class CanonicalNoteType(val baseBeats: Double, val xmlName: String) {
    WHOLE(4.0, "whole"),
    HALF(2.0, "half"),
    QUARTER(1.0, "quarter"),
    EIGHTH(0.5, "eighth"),
    SIXTEENTH(0.25, "16th"),
    THIRTY_SECOND(0.125, "32nd");

    companion object {
        fun fromXml(name: String?): CanonicalNoteType = when (name?.lowercase()) {
            "whole", "breve" -> WHOLE
            "half" -> HALF
            "quarter" -> QUARTER
            "eighth" -> EIGHTH
            "16th" -> SIXTEENTH
            "32nd", "64th" -> THIRTY_SECOND
            else -> QUARTER
        }

        fun decomposeDuration(beats: Double): Pair<CanonicalNoteType, Int> {
            val candidates = listOf(
                Triple(WHOLE, 2, 7.0), Triple(WHOLE, 1, 6.0), Triple(WHOLE, 0, 4.0),
                Triple(HALF, 2, 3.5), Triple(HALF, 1, 3.0), Triple(HALF, 0, 2.0),
                Triple(QUARTER, 2, 1.75), Triple(QUARTER, 1, 1.5), Triple(QUARTER, 0, 1.0),
                Triple(EIGHTH, 2, 0.875), Triple(EIGHTH, 1, 0.75), Triple(EIGHTH, 0, 0.5),
                Triple(SIXTEENTH, 2, 0.4375), Triple(SIXTEENTH, 1, 0.375), Triple(SIXTEENTH, 0, 0.25),
                Triple(THIRTY_SECOND, 2, 0.21875), Triple(THIRTY_SECOND, 1, 0.1875), Triple(THIRTY_SECOND, 0, 0.125)
            )
            val best = candidates.minByOrNull { abs(it.third - beats) } ?: return QUARTER to 0
            return best.first to best.second
        }
    }
}

enum class CanonicalPedalType(val ccNumber: Int) {
    SUSTAIN(64),
    SOSTENUTO(66),
    UNA_CORDA(67)
}

enum class CanonicalSourceKind {
    MUSIC_XML,
    MXL,
    PDF_VECTOR,
    PDF_SCANNED,
    PDF_HYBRID,
    IMAGE_OMR,
    MIDI,
    AUDIO,
    VIDEO_AUDIO,
    VIDEO_SHEET_FRAME
}

data class CanonicalPitch(
    val step: Char,
    val alter: Int = 0,
    val octave: Int
) {
    val midiNumber: Int
        get() {
            val base = when (step.uppercaseChar()) {
                'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11; else -> 0
            }
            return ((octave + 1) * 12 + base + alter).coerceIn(21, 108)
        }

    val diatonicIndex: Int
        get() {
            val idx = when (step.uppercaseChar()) {
                'C' -> 0; 'D' -> 1; 'E' -> 2; 'F' -> 3; 'G' -> 4; 'A' -> 5; 'B' -> 6; else -> 0
            }
            return octave * 7 + idx
        }

    val label: String
        get() {
            val acc = when (alter) {
                2 -> "##"; 1 -> "#"; -1 -> "b"; -2 -> "bb"; else -> ""
            }
            return "${step.uppercaseChar()}$acc$octave"
        }

    companion object {
        private val SHARP_TABLE = arrayOf(
            'C' to 0, 'C' to 1, 'D' to 0, 'D' to 1, 'E' to 0, 'F' to 0,
            'F' to 1, 'G' to 0, 'G' to 1, 'A' to 0, 'A' to 1, 'B' to 0
        )
        private val FLAT_TABLE = arrayOf(
            'C' to 0, 'D' to -1, 'D' to 0, 'E' to -1, 'E' to 0, 'F' to 0,
            'G' to -1, 'G' to 0, 'A' to -1, 'A' to 0, 'B' to -1, 'B' to 0
        )
        private val STEPS = charArrayOf('C', 'D', 'E', 'F', 'G', 'A', 'B')

        fun fromMidi(midi: Int, preferFlat: Boolean = false): CanonicalPitch {
            val c = midi.coerceIn(21, 108)
            val (s, a) = if (preferFlat) FLAT_TABLE[c % 12] else SHARP_TABLE[c % 12]
            return CanonicalPitch(s, a, (c / 12) - 1)
        }

        fun fromDiatonicIndex(index: Int, alter: Int = 0): CanonicalPitch {
            val c = index.coerceIn(5, 75)
            return CanonicalPitch(STEPS[c % 7], alter, c / 7)
        }
    }
}

data class CanonicalKeySig(val fifths: Int = 0, val mode: String = "major") {
    fun alterForStep(step: Char): Int {
        val sharpOrder = "FCGDAEB"
        val flatOrder = "BEADGCF"
        val u = step.uppercaseChar()
        return when {
            fifths > 0 && sharpOrder.take(fifths.coerceAtMost(7)).contains(u) -> 1
            fifths < 0 && flatOrder.take((-fifths).coerceAtMost(7)).contains(u) -> -1
            else -> 0
        }
    }
}

data class CanonicalTimeSig(val beats: Int = 4, val beatType: Int = 4) {
    val quarterBeats: Double get() = beats * (4.0 / beatType.coerceAtLeast(1))
    val displayName: String get() = "$beats/$beatType"
}

data class CanonicalPedalEvent(
    val globalBeat: Double,
    val isDown: Boolean,
    val pedalType: CanonicalPedalType = CanonicalPedalType.SUSTAIN
)

enum class ValidationStatus {
    VERIFIED,
    UNCERTAIN,
    ERROR_DETECTED,
    CORRECTED_PASS2,
    USER_VERIFIED
}

data class SourceNoteAnchor(
    val pageIndex: Int,
    val systemIndex: Int,
    val staffIndex: Int, // 1 = top/treble, 2 = bottom/bass
    val measureIndex: Int,
    val xCenter: Double,
    val yCenter: Double,
    val boxLeft: Int,
    val boxTop: Int,
    val boxRight: Int,
    val boxBottom: Int,
    val staffSpacing: Double,
    val staffTopY: Int,
    val staffBottomY: Int,
    val rawStaffStep: Int,
    val clefUsed: CanonicalClef,
    val stemUp: Boolean? = null,
    val beamCountObserved: Int = 0,
    val dotCountObserved: Int = 0,
    val accidentalBox: IntArray? = null // [x0, y0, x1, y1]
)

data class NoteConfidenceBreakdown(
    val visualDetection: Float,
    val pitchConfidence: Float,
    val rhythmConfidence: Float,
    val validationStatus: ValidationStatus
)

data class CanonicalNote(
    val id: String,
    val pitch: CanonicalPitch?,
    val isRest: Boolean,
    val hand: CanonicalHand,
    val staff: Int = if (hand == CanonicalHand.RIGHT) 1 else 2,
    val voice: Int = if (hand == CanonicalHand.RIGHT) 1 else 2,
    val startBeat: Double,
    val durationBeats: Double,
    val noteType: CanonicalNoteType,
    val dotCount: Int = 0,
    val accidental: CanonicalAccidental = CanonicalAccidental.NONE,
    val tieStart: Boolean = false,
    val tieStop: Boolean = false,
    val chordWithPrevious: Boolean = false,
    val tupletActual: Int? = null,
    val tupletNormal: Int? = null,
    val isGrace: Boolean = false,
    val clef: CanonicalClef? = null,
    val velocity: Int = 82,
    val finger: Int? = null,
    val articulation: String? = null,
    val dynamicMark: String? = null,
    val slurStart: Boolean = false,
    val slurStop: Boolean = false,
    val confidence: Float = 1.0f,
    val isUncertain: Boolean = false,
    val userVerified: Boolean = false,
    val anchor: SourceNoteAnchor? = null,
    val confidenceBreakdown: NoteConfidenceBreakdown? = null
)

data class CanonicalMeasure(
    val number: Int,
    val notes: List<CanonicalNote>,
    val keySignature: CanonicalKeySig? = null,
    val timeSignature: CanonicalTimeSig? = null,
    val tempoBpm: Int? = null,
    val isPickup: Boolean = false,
    val actualDurationBeats: Double? = null,
    val repeatStart: Boolean = false,
    val repeatEnd: Boolean = false,
    val repeatTimes: Int = 2,
    val endingNumbers: List<Int> = emptyList(),
    val endingStop: Boolean = false,
    val navigationMarker: String? = null,
    val clefChanges: Map<Int, CanonicalClef> = emptyMap(),
    val pageIndex: Int = 0
)

data class CanonicalScore(
    val id: String,
    val title: String,
    val composer: String,
    val keySignature: CanonicalKeySig = CanonicalKeySig(0, "major"),
    val timeSignature: CanonicalTimeSig = CanonicalTimeSig(4, 4),
    val tempoBpm: Int = 100,
    val measures: List<CanonicalMeasure>,
    val pedalEvents: List<CanonicalPedalEvent> = emptyList(),
    val sourceKind: CanonicalSourceKind = CanonicalSourceKind.MUSIC_XML,
    val sourceEngine: String = "AI Trans",
    val sourceDetail: String = "",
    val pageCount: Int = 1,
    val warnings: List<String> = emptyList()
) {
    val soundingNoteCount: Int
        get() = measures.sumOf { m -> m.notes.count { !it.isRest && it.pitch != null } }

    val totalBeats: Double
        get() {
            var activeTime = timeSignature
            var sum = 0.0
            for (m in measures) {
                m.timeSignature?.let { activeTime = it }
                sum += m.actualDurationBeats?.takeIf { it > 0.05 } ?: activeTime.quarterBeats
            }
            return sum
        }
}

enum class IssueSeverity { ERROR, WARNING, INFO }

data class ValidationIssue(
    val measureNumber: Int,
    val beatPosition: Double,
    val code: String,
    val severity: IssueSeverity,
    val detail: String,
    val confidence: Float,
    val noteId: String? = null,
    val staff: Int? = null
)

data class ValidationReport(
    val confidencePercent: Int,
    val issues: List<ValidationIssue>,
    val totalMeasures: Int,
    val validTimingMeasures: Int,
    val duplicateCount: Int,
    val accidentalErrorCount: Int,
    val uncertainNoteCount: Int,
    val missingStaffCount: Int,
    val tieMismatchCount: Int,
    val xmlRoundtripValid: Boolean,
    val pageCountObserved: Int
)

data class EngineExecutionSummary(
    val engineId: String,
    val displayName: String,
    val license: String,
    val status: String, // OK, UNAVAILABLE, NOT_CONFIGURED, ERROR
    val elapsedMs: Long = 0L,
    val detail: String = ""
)

data class TranscriptionOutput(
    val score: CanonicalScore,
    val musicXml: String,
    val validation: ValidationReport,
    val enginesUsed: List<EngineExecutionSummary>,
    val diagnostics: List<String> = emptyList()
)

fun snapCanonicalBeat(beat: Double): Double = (beat * 240.0).roundToInt() / 240.0
