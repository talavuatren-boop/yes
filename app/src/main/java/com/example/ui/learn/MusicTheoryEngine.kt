package com.example.ui.learn

import com.example.music.model.Clef
import com.example.music.model.Hand
import com.example.music.model.NoteType
import com.example.music.model.ScoreDocument
import com.example.music.model.midiNoteName
import kotlin.math.abs

object MusicTheoryEngine {

    private val SOLFEGE_VI = arrayOf("Đô", "Đô#", "Rê", "Rê#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si")

    fun solfegeLabel(midi: Int): String {
        val m = midi.coerceIn(0, 127)
        val oct = (m / 12) - 1
        return "${SOLFEGE_VI[m % 12]} $oct"
    }

    fun noteFullLabel(midi: Int): String = "${midiNoteName(midi)} (${solfegeLabel(midi)})"

    fun restVietnameseName(type: NoteType): String = when (type) {
        NoteType.WHOLE -> "Lặng tròn"
        NoteType.HALF -> "Lặng trắng"
        NoteType.QUARTER -> "Lặng đen"
        NoteType.EIGHTH -> "Lặng móc đơn"
        NoteType.SIXTEENTH -> "Lặng móc kép"
        NoteType.THIRTY_SECOND -> "Lặng móc ba"
    }

    fun noteVietnameseName(type: NoteType): String = when (type) {
        NoteType.WHOLE -> "Nốt tròn"
        NoteType.HALF -> "Nốt trắng"
        NoteType.QUARTER -> "Nốt đen"
        NoteType.EIGHTH -> "Nốt móc đơn"
        NoteType.SIXTEENTH -> "Nốt móc kép"
        NoteType.THIRTY_SECOND -> "Nốt móc ba"
    }

    /**
     * Converts a score into chronological practice steps (chords grouped per onset beat)
     * plus detected rest intervals so both Note Practice and Rest/Rhythm drills follow
     * the exact engraved music sheet.
     */
    fun buildPracticeSteps(
        score: ScoreDocument,
        handFilter: LearnHandFilter = LearnHandFilter.BOTH
    ): List<PracticeStep> {
        val timelines = score.measureTimelines
        if (timelines.isEmpty()) return emptyList()

        data class RawItem(
            val measureIndex: Int,
            val measureNumber: Int,
            val globalBeat: Double,
            val beatInMeasure: Double,
            val durationBeats: Double,
            val isRest: Boolean,
            val noteType: NoteType,
            val midi: Int?,
            val noteId: String,
            val hand: Hand,
            val finger: Int?
        )

        val items = ArrayList<RawItem>()
        for (tl in timelines) {
            val measure = score.measures.getOrNull(tl.measureIndex) ?: continue
            val filteredNotes = measure.notes.filter { n ->
                when (handFilter) {
                    LearnHandFilter.BOTH -> true
                    LearnHandFilter.RIGHT -> n.hand == Hand.RIGHT
                    LearnHandFilter.LEFT -> n.hand == Hand.LEFT
                }
            }
            for (n in filteredNotes) {
                if (n.isGrace) continue
                if (n.isRest) {
                    items.add(
                        RawItem(
                            measureIndex = tl.measureIndex,
                            measureNumber = tl.measureNumber,
                            globalBeat = tl.startBeatGlobal + n.startBeatInMeasure,
                            beatInMeasure = n.startBeatInMeasure,
                            durationBeats = n.durationBeats.coerceAtLeast(0.25),
                            isRest = true,
                            noteType = n.noteType,
                            midi = null,
                            noteId = n.id,
                            hand = n.hand,
                            finger = null
                        )
                    )
                } else {
                    val pitch = n.pitch ?: continue
                    items.add(
                        RawItem(
                            measureIndex = tl.measureIndex,
                            measureNumber = tl.measureNumber,
                            globalBeat = tl.startBeatGlobal + n.startBeatInMeasure,
                            beatInMeasure = n.startBeatInMeasure,
                            durationBeats = n.durationBeats.coerceAtLeast(0.125),
                            isRest = false,
                            noteType = n.noteType,
                            midi = pitch.midiNumber,
                            noteId = n.id,
                            hand = n.hand,
                            finger = n.finger
                        )
                    )
                }
            }
        }

        if (items.isEmpty()) return emptyList()
        val sorted = items.sortedWith(compareBy({ it.globalBeat }, { if (it.isRest) 1 else 0 }, { it.midi ?: 0 }))

        val steps = ArrayList<PracticeStep>()
        var i = 0
        while (i < sorted.size) {
            val anchor = sorted[i]
            val group = ArrayList<RawItem>()
            group.add(anchor)
            var j = i + 1
            while (j < sorted.size && abs(sorted[j].globalBeat - anchor.globalBeat) < 0.06) {
                group.add(sorted[j])
                j++
            }
            i = j

            val played = group.filter { !it.isRest && it.midi != null }
            if (played.isNotEmpty()) {
                val midis = played.mapNotNull { it.midi }.distinct().sorted()
                val noteIds = played.map { it.noteId }.toSet()
                val hand = if (played.any { it.hand == Hand.RIGHT }) Hand.RIGHT else Hand.LEFT
                val finger = played.firstOrNull { it.hand == hand && it.finger != null }?.finger
                    ?: played.firstNotNullOfOrNull { it.finger }
                val hasRight = played.any { it.hand == Hand.RIGHT }
                val hasLeft = played.any { it.hand == Hand.LEFT }
                val label = when {
                    midis.size == 1 -> noteFullLabel(midis.first())
                    hasRight && hasLeft -> "Hai tay: ${midis.joinToString(" + ") { midiNoteName(it) }}"
                    else -> "Hợp âm: ${midis.joinToString(" + ") { midiNoteName(it) }}"
                }
                steps.add(
                    PracticeStep(
                        index = steps.size,
                        measureIndex = anchor.measureIndex,
                        measureNumber = anchor.measureNumber,
                        startBeatGlobal = anchor.globalBeat,
                        beatInMeasure = anchor.beatInMeasure,
                        durationBeats = played.maxOf { it.durationBeats },
                        isRest = false,
                        noteType = played.first().noteType,
                        midis = midis,
                        noteIds = noteIds,
                        primaryHand = hand,
                        primaryFinger = finger,
                        label = label
                    )
                )
            } else {
                // Only add rest step if all hands present in filter are resting at this beat
                val restItem = group.first()
                steps.add(
                    PracticeStep(
                        index = steps.size,
                        measureIndex = restItem.measureIndex,
                        measureNumber = restItem.measureNumber,
                        startBeatGlobal = restItem.globalBeat,
                        beatInMeasure = restItem.beatInMeasure,
                        durationBeats = restItem.durationBeats,
                        isRest = true,
                        noteType = restItem.noteType,
                        midis = emptyList(),
                        noteIds = group.map { it.noteId }.toSet(),
                        primaryHand = restItem.hand,
                        primaryFinger = null,
                        label = "${restVietnameseName(restItem.noteType)} (${formatBeats(restItem.durationBeats)} phách)"
                    )
                )
            }
        }
        return steps
    }

    fun formatBeats(beats: Double): String {
        val rounded = (beats * 100.0).toInt() / 100.0
        return if (abs(rounded - rounded.toInt()) < 0.01) {
            rounded.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    fun buildQuizBank(category: TheoryCategory = TheoryCategory.ALL): List<TheoryQuestion> {
        val all = listOf(
            // ── Đọc nốt trên khuông nhạc (Treble & Bass) ──
            TheoryQuestion(
                id = "staff_t_c4", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt trên khuông khóa Sol này là nốt nào? (Hoặc bấm trực tiếp trên phím đàn)",
                options = listOf("C4 (Đô 4)", "D4 (Rê 4)", "E4 (Mi 4)", "B3 (Si 3)"),
                correctIndex = 0,
                explanation = "C4 (Đô giữa) nằm trên dòng kẻ phụ thứ nhất bên dưới khuông khóa Sol.",
                clef = Clef.TREBLE, staffMidis = listOf(60), answerMidis = listOf(60)
            ),
            TheoryQuestion(
                id = "staff_t_e4", category = TheoryCategory.STAFF_READING,
                prompt = "Đọc nốt nằm trên dòng kẻ 1 của khóa Sol:",
                options = listOf("D4 (Rê 4)", "E4 (Mi 4)", "F4 (Fa 4)", "G4 (Sol 4)"),
                correctIndex = 1,
                explanation = "5 dòng kẻ khóa Sol từ dưới lên là E-G-B-D-F (Mi - Sol - Si - Rê - Fa).",
                clef = Clef.TREBLE, staffMidis = listOf(64), answerMidis = listOf(64)
            ),
            TheoryQuestion(
                id = "staff_t_g4", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt nằm trên dòng kẻ 2 của khóa Sol là gì?",
                options = listOf("F4 (Fa 4)", "A4 (La 4)", "G4 (Sol 4)", "C5 (Đô 5)"),
                correctIndex = 2,
                explanation = "Khóa Sol (G clef) quấn quanh dòng kẻ thứ 2 — chính là nốt G4 (Sol 4).",
                clef = Clef.TREBLE, staffMidis = listOf(67), answerMidis = listOf(67)
            ),
            TheoryQuestion(
                id = "staff_t_a4", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt trong khe thứ 2 khóa Sol là nốt nào?",
                options = listOf("G4 (Sol 4)", "A4 (La 4)", "B4 (Si 4)", "C5 (Đô 5)"),
                correctIndex = 1,
                explanation = "4 khe khóa Sol từ dưới lên tạo thành chữ F-A-C-E (Fa - La - Đô - Mi).",
                clef = Clef.TREBLE, staffMidis = listOf(69), answerMidis = listOf(69)
            ),
            TheoryQuestion(
                id = "staff_t_c5", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt trong khe thứ 3 khóa Sol là nốt nào?",
                options = listOf("A4 (La 4)", "B4 (Si 4)", "C5 (Đô 5)", "D5 (Rê 5)"),
                correctIndex = 2,
                explanation = "Khe 3 khóa Sol là C5 (Đô 5), cao hơn Đô giữa 1 quãng 8.",
                clef = Clef.TREBLE, staffMidis = listOf(72), answerMidis = listOf(72)
            ),
            TheoryQuestion(
                id = "staff_b_f3", category = TheoryCategory.STAFF_READING,
                prompt = "Đọc nốt nằm trên dòng kẻ 4 của khóa Fa:",
                options = listOf("D3 (Rê 3)", "E3 (Mi 3)", "F3 (Fa 3)", "G3 (Sol 3)"),
                correctIndex = 2,
                explanation = "Khóa Fa (F clef) có 2 dấu chấm kẹp lấy dòng kẻ thứ 4 — chính là nốt F3 (Fa 3).",
                clef = Clef.BASS, staffMidis = listOf(53), answerMidis = listOf(53)
            ),
            TheoryQuestion(
                id = "staff_b_c3", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt trong khe thứ 2 của khóa Fa là nốt nào?",
                options = listOf("A2 (La 2)", "B2 (Si 2)", "C3 (Đô 3)", "D3 (Rê 3)"),
                correctIndex = 2,
                explanation = "4 khe khóa Fa từ dưới lên là A-C-E-G (La - Đô - Mi - Sol). Khe 2 là C3.",
                clef = Clef.BASS, staffMidis = listOf(48), answerMidis = listOf(48)
            ),
            TheoryQuestion(
                id = "staff_b_g2", category = TheoryCategory.STAFF_READING,
                prompt = "Nốt nằm trên dòng kẻ 1 của khóa Fa là gì?",
                options = listOf("F2 (Fa 2)", "G2 (Sol 2)", "A2 (La 2)", "B2 (Si 2)"),
                correctIndex = 1,
                explanation = "5 dòng kẻ khóa Fa từ dưới lên là G-B-D-F-A (Sol - Si - Rê - Fa - La).",
                clef = Clef.BASS, staffMidis = listOf(43), answerMidis = listOf(43)
            ),

            // ── Trường độ nốt & dấu lặng ──
            TheoryQuestion(
                id = "val_whole_rest", category = TheoryCategory.NOTE_REST_VALUES,
                prompt = "Trong nhịp 4/4, dấu Lặng tròn (Whole rest) nghỉ bao nhiêu phách?",
                options = listOf("1 phách", "2 phách", "3 phách", "4 phách (cả ô nhịp)"),
                correctIndex = 3,
                explanation = "Dấu lặng tròn treo bên dưới dòng kẻ 4, tương đương 4 phách trong nhịp 4/4.",
                restType = NoteType.WHOLE, isNoteRestSymbol = true
            ),
            TheoryQuestion(
                id = "val_half_rest", category = TheoryCategory.NOTE_REST_VALUES,
                prompt = "Dấu Lặng trắng (Half rest) đặt trên dòng kẻ 3 có giá trị mấy phách?",
                options = listOf("1 phách", "2 phách", "1.5 phách", "4 phách"),
                correctIndex = 1,
                explanation = "Dấu lặng trắng nằm TRÊN dòng kẻ 3 (giống chiếc mũ), nghỉ bằng 1 nốt trắng = 2 phách.",
                restType = NoteType.HALF, isNoteRestSymbol = true
            ),
            TheoryQuestion(
                id = "val_quarter_rest", category = TheoryCategory.NOTE_REST_VALUES,
                prompt = "Gặp dấu Lặng đen (Quarter rest) trong nhịp 4/4, bạn nhấc tay giữ im lặng trong:",
                options = listOf("0.5 phách", "1 phách", "2 phách", "3 phách"),
                correctIndex = 1,
                explanation = "1 dấu lặng đen tương đương đúng 1 phách (bằng 1 nốt đen).",
                restType = NoteType.QUARTER, isNoteRestSymbol = true
            ),
            TheoryQuestion(
                id = "val_eighth_rest", category = TheoryCategory.NOTE_REST_VALUES,
                prompt = "Hai dấu Lặng móc đơn cộng lại bằng mấy dấu Lặng đen?",
                options = listOf("0.5 dấu", "1 dấu (1 phách)", "2 dấu", "4 dấu"),
                correctIndex = 1,
                explanation = "Mỗi dấu lặng móc đơn bằng 0.5 phách, nên 2 dấu lặng móc đơn = 1 phách.",
                restType = NoteType.EIGHTH, isNoteRestSymbol = true
            ),
            TheoryQuestion(
                id = "val_dotted_half", category = TheoryCategory.NOTE_REST_VALUES,
                prompt = "Nốt trắng chấm dôi (Dotted Half) ngân dài bao nhiêu phách ở nhịp 3/4 hoặc 4/4?",
                options = listOf("2 phách", "2.5 phách", "3 phách", "4 phách"),
                correctIndex = 2,
                explanation = "Dấu chấm dôi cộng thêm 1/2 giá trị nốt gốc: 2 + (2 × 0.5) = 3 phách.",
                restType = NoteType.HALF, isNoteRestSymbol = false
            ),

            // ── Số chỉ nhịp ──
            TheoryQuestion(
                id = "ts_44", category = TheoryCategory.TIME_SIGNATURES,
                prompt = "Nhịp 4/4 có cấu trúc phách mạnh - nhẹ như thế nào?",
                options = listOf(
                    "Mạnh - Nhẹ - Nhẹ",
                    "Mạnh - Nhẹ - Mạnh vừa - Nhẹ",
                    "Mạnh - Nhẹ",
                    "Mạnh - Mạnh - Nhẹ"
                ),
                correctIndex = 1,
                explanation = "Nhịp 4/4 gồm 4 phách đen: phách 1 Mạnh, phách 2 Nhẹ, phách 3 Mạnh vừa, phách 4 Nhẹ.",
                timeSigLabel = "4/4"
            ),
            TheoryQuestion(
                id = "ts_34", category = TheoryCategory.TIME_SIGNATURES,
                prompt = "Nhịp 3/4 thường gặp trong điệu Waltz có bao nhiêu phách đen mỗi ô nhịp?",
                options = listOf("2 phách", "3 phách (Mạnh - Nhẹ - Nhẹ)", "4 phách", "6 phách"),
                correctIndex = 1,
                explanation = "Số trên (3) cho biết có 3 phách mỗi ô nhịp; số dưới (4) cho biết đơn vị phách là nốt đen.",
                timeSigLabel = "3/4"
            ),
            TheoryQuestion(
                id = "ts_68", category = TheoryCategory.TIME_SIGNATURES,
                prompt = "Trong nhịp 6/8 (nhịp kép), mỗi ô nhịp chứa tổng cộng bao nhiêu nốt móc đơn?",
                options = listOf("3 nốt móc đơn", "4 nốt móc đơn", "6 nốt móc đơn (2 cụm × 3)", "8 nốt móc đơn"),
                correctIndex = 2,
                explanation = "Nhịp 6/8 chia thành 2 phách lớn (phách 1 và 4 mạnh), mỗi phách gồm 3 nốt móc đơn.",
                timeSigLabel = "6/8"
            ),
            TheoryQuestion(
                id = "ts_24", category = TheoryCategory.TIME_SIGNATURES,
                prompt = "Nhịp hành khúc 2/4 có bao nhiêu phách mỗi ô nhịp?",
                options = listOf("2 phách đen (Mạnh - Nhẹ)", "3 phách đen", "4 phách móc đơn", "2 phách trắng"),
                correctIndex = 0,
                explanation = "Nhịp 2/4 rất rõ ràng: phách 1 Mạnh, phách 2 Nhẹ — dễ đếm 1 - 2.",
                timeSigLabel = "2/4"
            ),

            // ── Quãng (Intervals) ──
            TheoryQuestion(
                id = "int_m3", category = TheoryCategory.INTERVALS,
                prompt = "Nghe hoặc nhìn hai nốt C4 và E♭4 — đây là quãng gì?",
                options = listOf("Quãng 2 trưởng", "Quãng 3 thứ", "Quãng 3 trưởng", "Quãng 4 đúng"),
                correctIndex = 1,
                explanation = "Từ C4 đến E♭4 cách nhau 3 nửa cung (1.5 cung) → Quãng 3 thứ (Minor 3rd).",
                clef = Clef.TREBLE, staffMidis = listOf(60, 63), answerMidis = listOf(60, 63)
            ),
            TheoryQuestion(
                id = "int_M3", category = TheoryCategory.INTERVALS,
                prompt = "Khoảng cách giữa C4 và E4 tạo thành quãng nào?",
                options = listOf("Quãng 3 thứ", "Quãng 3 trưởng", "Quãng 4 đúng", "Quãng 5 đúng"),
                correctIndex = 1,
                explanation = "C4 → E4 cách nhau 4 nửa cung (2 cung) → Quãng 3 trưởng (Major 3rd), âm sắc tươi sáng.",
                clef = Clef.TREBLE, staffMidis = listOf(60, 64), answerMidis = listOf(60, 64)
            ),
            TheoryQuestion(
                id = "int_P5", category = TheoryCategory.INTERVALS,
                prompt = "Hai nốt C4 và G4 cách nhau 7 nửa cung gọi là quãng gì?",
                options = listOf("Quãng 4 đúng", "Quãng 5 đúng", "Quãng 6 trưởng", "Quãng 8 đúng"),
                correctIndex = 1,
                explanation = "C4 → G4 là Quãng 5 đúng (Perfect 5th), nền tảng của hợp âm 3 trưởng và thứ.",
                clef = Clef.TREBLE, staffMidis = listOf(60, 67), answerMidis = listOf(60, 67)
            ),

            // ── Hợp âm (Chords) ──
            TheoryQuestion(
                id = "ch_C", category = TheoryCategory.CHORDS,
                prompt = "Hợp âm Đô trưởng (C Major) gồm 3 nốt nào?",
                options = listOf("C - E - G", "C - E♭ - G", "C - F - A", "C - D - G"),
                correctIndex = 0,
                explanation = "Hợp âm trưởng = Gốc + Quãng 3 trưởng + Quãng 5 đúng → C4, E4, G4.",
                clef = Clef.TREBLE, staffMidis = listOf(60, 64, 67), answerMidis = listOf(60, 64, 67)
            ),
            TheoryQuestion(
                id = "ch_Am", category = TheoryCategory.CHORDS,
                prompt = "Hợp âm La thứ (A Minor) gồm 3 nốt nào? (Có thể bấm thử trên đàn)",
                options = listOf("A - C# - E", "A - C - E", "A - D - E", "A - B - E"),
                correctIndex = 1,
                explanation = "Hợp âm thứ = Gốc + Quãng 3 thứ + Quãng 5 đúng → A4, C5, E5 (hoặc A3-C4-E4).",
                clef = Clef.TREBLE, staffMidis = listOf(57, 60, 64), answerMidis = listOf(57, 60, 64)
            ),
            TheoryQuestion(
                id = "ch_F", category = TheoryCategory.CHORDS,
                prompt = "Hợp âm Fa trưởng (F Major) ở thể gốc gồm những nốt nào?",
                options = listOf("F - A♭ - C", "F - G - C", "F - A - C", "F - B♭ - D"),
                correctIndex = 2,
                explanation = "F4 → A4 (3 trưởng) → C5 (5 đúng) tạo nên hợp âm F Major.",
                clef = Clef.TREBLE, staffMidis = listOf(65, 69, 72), answerMidis = listOf(65, 69, 72)
            ),
            TheoryQuestion(
                id = "ch_G", category = TheoryCategory.CHORDS,
                prompt = "Hợp âm Sol trưởng (G Major) gồm 3 nốt nào?",
                options = listOf("G - B - D", "G - B♭ - D", "G - C - D", "G - A - D"),
                correctIndex = 0,
                explanation = "G4 - B4 - D5 đều là phím trắng, tạo thành hợp âm G Major quen thuộc.",
                clef = Clef.TREBLE, staffMidis = listOf(67, 71, 74), answerMidis = listOf(67, 71, 74)
            )
        )
        return if (category == TheoryCategory.ALL) all else all.filter { it.category == category }
    }
}
