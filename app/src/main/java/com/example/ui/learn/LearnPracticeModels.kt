package com.example.ui.learn

import com.example.music.model.Clef
import com.example.music.model.Hand
import com.example.music.model.NoteType

enum class LearnLayoutMode(val label: String) {
    SPLIT("Song song"),
    BIG_SHEET("Sheet to"),
    KEYS_FOCUS("Waterfall")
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
