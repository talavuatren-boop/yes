package com.example.ui.learn

import com.example.music.model.Clef
import com.example.music.model.Hand
import com.example.music.model.NoteType

enum class LearnLayoutMode(val label: String, val shortLabel: String) {
    KEYS_2_3("Sheet 1/3 · Phím 2/3", "Phím 2/3"),
    SHEET_2_3("Sheet 2/3 · Phím 1/3", "Sheet 2/3"),
    SPLIT_WATERFALL("Sheet · Waterfall · Phím", "Waterfall")
}

/**
 * Relative vertical layout fractions for Piano Learning (sum strictly equals 1.0f).
 * Ensures sheet music occupies ~1/3 by default while the keyboard toggles cleanly
 * between 1/3 and 2/3 of available vertical screen space.
 */
data class LearnLayoutWeights(
    val sheetWeight: Float,
    val waterfallWeight: Float,
    val keyboardWeight: Float
) {
    companion object {
        fun forMode(mode: LearnLayoutMode): LearnLayoutWeights = when (mode) {
            LearnLayoutMode.KEYS_2_3 -> LearnLayoutWeights(
                sheetWeight = 0.33f,
                waterfallWeight = 0f,
                keyboardWeight = 0.67f
            )
            LearnLayoutMode.SHEET_2_3 -> LearnLayoutWeights(
                sheetWeight = 0.67f,
                waterfallWeight = 0f,
                keyboardWeight = 0.33f
            )
            LearnLayoutMode.SPLIT_WATERFALL -> LearnLayoutWeights(
                sheetWeight = 0.33f,
                waterfallWeight = 0.33f,
                keyboardWeight = 0.34f
            )
        }
    }
}

enum class LearnDrillTab(val label: String) {
    NOTES("Bấm nốt"),
    RHYTHM_RESTS("Nghỉ & Nhịp"),
    THEORY("Nhạc lý")
}

enum class LearnHandFilter(val label: String) {
    BOTH("Hai tay"),
    RIGHT("Tay phải"),
    LEFT("Tay trái")
}

enum class TheoryCategory(val label: String) {
    ALL("Tất cả"),
    STAFF_READING("Đọc nốt"),
    NOTE_REST_VALUES("Trường độ & Nghỉ"),
    TIME_SIGNATURES("Số chỉ nhịp"),
    INTERVALS("Quãng"),
    CHORDS("Hợp âm")
}

enum class RhythmJudgement(val label: String, val deltaLabel: String) {
    PERFECT("Chuẩn nhịp", "Rất tốt!"),
    GOOD("Khá chuẩn", "Ổn định"),
    EARLY("Hơi sớm", "Chậm lại chút"),
    LATE("Hơi trễ", "Bám phách mạnh hơn"),
    HOLD_REST("Đang nghỉ!", "Giữ im lặng")
}

/**
 * Represents one chronological beat step inside a score for Wait-for-Note
 * and Rest/Rhythm drills. Simultaneous notes (chords) are grouped together.
 */
data class PracticeStep(
    val index: Int,
    val measureIndex: Int,
    val measureNumber: Int,
    val startBeatGlobal: Double,
    val beatInMeasure: Double,
    val durationBeats: Double,
    val isRest: Boolean,
    val noteType: NoteType,
    val midis: List<Int>,
    val noteIds: Set<String>,
    val primaryHand: Hand,
    val primaryFinger: Int?,
    val label: String
)

data class TheoryQuestion(
    val id: String,
    val category: TheoryCategory,
    val prompt: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val clef: Clef? = null,
    val staffMidis: List<Int> = emptyList(),
    val answerMidis: List<Int> = emptyList(),
    val restType: NoteType? = null,
    val timeSigLabel: String? = null,
    val isNoteRestSymbol: Boolean = false
)
