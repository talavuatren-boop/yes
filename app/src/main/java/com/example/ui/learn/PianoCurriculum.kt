package com.example.ui.learn

import com.example.music.model.*

enum class CurriculumStage(
    val order: Int,
    val title: String,
    val shortTitle: String,
    val description: String
) {
    FOUNDATIONS(
        1,
        "1. Nhạc lý & Luyện ngón cơ bản",
        "Cơ bản",
        "Tư thế, đọc khuông, dấu lặng, nhịp 4/4–3/4, hợp âm đầu tiên và Hanon nền tảng."
    ),
    EASY_SONGS(
        2,
        "2. Bài hát dễ nổi tiếng",
        "Bài dễ",
        "Áp dụng ngay tay phải + hợp âm tay trái với Ode to Joy và các giai điệu quen thuộc."
    ),
    ADVANCED_TECHNIQUE(
        3,
        "3. Luyện ngón nâng cao (14 bài)",
        "Nâng cao",
        "Hanon mở rộng, gam trưởng/thứ, arpeggio 2 quãng tám, trill, chromatic, đa nhịp 3:2 và etude."
    ),
    REPERTOIRE(
        4,
        "4. Tác phẩm tăng dần độ khó",
        "Tác phẩm",
        "Chinh phục các chủ đề cổ điển kinh điển từ dễ-trung bình đến nhanh và đòi hỏi kỹ thuật."
    )
}

data class PianoLesson(
    val id: String,
    val number: Int,
    val title: String,
    val subtitle: String,
    val stage: CurriculumStage,
    val defaultTab: LearnDrillTab = LearnDrillTab.NOTES,
    val theoryCategory: TheoryCategory = TheoryCategory.ALL,
    val bpm: Int = 80,
    val timeSignature: TimeSignature = TimeSignature(4, 4),
    val keySignature: KeySignature = KeySignature(0, "major"),
    val difficultyLabel: String = "Cơ bản",
    val tipVi: String
)

object PianoCurriculum {

    val allLessons: List<PianoLesson> = listOf(
        // ── Stage 1: Nhạc lý & Luyện ngón cơ bản (1..12) ──
        PianoLesson(
            "l01", 1, "Làm quen Đô giữa (Middle C4)", "Tư thế ngồi, đánh số ngón 1–5",
            CurriculumStage.FOUNDATIONS, bpm = 68, difficultyLabel = "Nhập môn",
            tipVi = "Đặt ngón cái tay phải (1) lên phím C4 (bên trái cụm 2 phím đen). Giữ cổ tay thả lỏng, ngón tay cong nhẹ như cầm quả bóng."
        ),
        PianoLesson(
            "l02", 2, "5 ngón tay phải (C4–G4)", "Cơ bản ngũ âm tay phải đi lên – đi xuống",
            CurriculumStage.FOUNDATIONS, bpm = 72, difficultyLabel = "Nhập môn",
            tipVi = "Mỗi ngón giữ đúng 1 phím: 1=C, 2=D, 3=E, 4=F, 5=G. Đánh liền mạch (legato), tránh nhấc cả cánh tay."
        ),
        PianoLesson(
            "l03", 3, "5 ngón tay trái (C3–G3)", "Làm chủ khóa Fa bằng tay trái",
            CurriculumStage.FOUNDATIONS, bpm = 72, difficultyLabel = "Nhập môn",
            tipVi = "Tay trái ngược chiều tay phải: 5=C3, 4=D3, 3=E3, 2=F3, 1=G3. Bấm nhẹ và đều lực ở ngón út (5)."
        ),
        PianoLesson(
            "l04", 4, "Nhạc lý: Đọc nốt khóa Sol & Fa", "Trắc nghiệm & nhận diện ngay trên phím đàn",
            CurriculumStage.FOUNDATIONS, defaultTab = LearnDrillTab.THEORY,
            theoryCategory = TheoryCategory.STAFF_READING, bpm = 72, difficultyLabel = "Nhạc lý",
            tipVi = "Chuyển tab Nhạc lý để luyện đọc khuông nhanh. Mẹo: dòng 2 khóa Sol là G4, dòng 4 khóa Fa là F3."
        ),
        PianoLesson(
            "l05", 5, "Trường độ nốt & Nhịp 4/4", "Nốt Tròn (4), Trắng (2), Đen (1), Móc đơn (0.5)",
            CurriculumStage.FOUNDATIONS, defaultTab = LearnDrillTab.RHYTHM_RESTS, bpm = 76, difficultyLabel = "Nhạc lý",
            tipVi = "Đếm đều '1 - 2 - 3 - 4' với phách 1 mạnh hơn. Tập gõ nhịp ở tab Nghỉ & Nhịp trước khi đánh phím."
        ),
        PianoLesson(
            "l06", 6, "Học Dấu lặng & Giữ im lặng", "Phân biệt lặng đen, lặng trắng, lặng tròn",
            CurriculumStage.FOUNDATIONS, defaultTab = LearnDrillTab.RHYTHM_RESTS, bpm = 78, difficultyLabel = "Cơ bản",
            tipVi = "Dấu lặng cũng quan trọng như nốt nhạc! Nhấc tay đúng phách lặng để giữ sự sạch sẽ và nhịp chuẩn."
        ),
        PianoLesson(
            "l07", 7, "Hanon cơ bản #1", "Phản xạ ngón 1–2–3–4–5 hai tay song song",
            CurriculumStage.FOUNDATIONS, bpm = 80, difficultyLabel = "Luyện ngón",
            tipVi = "Bỏ qua 1 phím trắng giữa ngón 1 và 2 khi đi lên để mở bàn tay đều đặn. Giữ tốc độ thật ổn định."
        ),
        PianoLesson(
            "l08", 8, "Hanon cơ bản #2 (Ngón 3–4–5)", "Làm khỏe 2 ngón yếu nhất (áp út & út)",
            CurriculumStage.FOUNDATIONS, bpm = 80, difficultyLabel = "Luyện ngón",
            tipVi = "Không gồng cổ tay khi dùng ngón 4 và 5. Tập chậm cho từng nốt có âm lượng bằng nhau."
        ),
        PianoLesson(
            "l09", 9, "Âm giai Đô trưởng (C Major)", "Kỹ thuật luồn ngón cái (Thumb-under)",
            CurriculumStage.FOUNDATIONS, bpm = 84, difficultyLabel = "Kỹ thuật",
            tipVi = "Tay phải: 1-2-3-(luồn 1)-2-3-4-5. Khi luồn ngón cái dưới lòng bàn tay, đừng vặn khuỷu tay."
        ),
        PianoLesson(
            "l10", 10, "Nhịp 3/4 & 2/4 cơ bản", "Cảm nhận nhịp Waltz (1-2-3) và hành khúc (1-2)",
            CurriculumStage.FOUNDATIONS, defaultTab = LearnDrillTab.RHYTHM_RESTS,
            timeSignature = TimeSignature(3, 4), bpm = 84, difficultyLabel = "Nhịp",
            tipVi = "Nhịp 3/4 mang cảm giác đung đưa: MẠNH - nhẹ - nhẹ. Rất hữu ích cho Happy Birthday và Minuet."
        ),
        PianoLesson(
            "l11", 11, "Hợp âm ba đầu tiên (C, F, G, Am)", "Nhạc lý hợp âm trưởng/thứ & thế tay trái",
            CurriculumStage.FOUNDATIONS, defaultTab = LearnDrillTab.THEORY,
            theoryCategory = TheoryCategory.CHORDS, bpm = 78, difficultyLabel = "Hợp âm",
            tipVi = "Hợp âm Trưởng nghe sáng (4+3 nửa cung), hợp âm Thứ nghe buồn (3+4 nửa cung). Bấm 3 nốt đồng thời."
        ),
        PianoLesson(
            "l12", 12, "Phối hợp hai tay đầu tiên", "Giai điệu tay phải trên hợp âm chặn tay trái",
            CurriculumStage.FOUNDATIONS, bpm = 76, difficultyLabel = "Cơ bản",
            tipVi = "Giữ tay trái êm hơn tay phải (p vs mf) để giai điệu luôn nổi bật rõ ràng."
        ),

        // ── Stage 2: Bài hát dễ nổi tiếng (13..17) ──
        PianoLesson(
            "l13", 13, "Ode to Joy (Beethoven)", "Giai điệu bất hủ — bài hát đầy đủ đầu tiên",
            CurriculumStage.EASY_SONGS, bpm = 96, difficultyLabel = "Dễ",
            tipVi = "Tay phải nằm gọn trong khung 5 ngón C4–G4! Đánh đều tay, nhẹ nhàng chuyển hợp âm C và G ở tay trái."
        ),
        PianoLesson(
            "l14", 14, "Twinkle Twinkle Little Star", "Luyện bước nhảy quãng 5 (C4 → G4)",
            CurriculumStage.EASY_SONGS, bpm = 90, difficultyLabel = "Dễ",
            tipVi = "Chú ý quãng nhảy từ C(1) lên G(5) và bước chuyển lên A(5) rồi trở lại G(4)."
        ),
        PianoLesson(
            "l15", 15, "Jingle Bells (Điệp khúc)", "Luyện tiết tấu nốt đen lặp & móc trắng",
            CurriculumStage.EASY_SONGS, bpm = 104, difficultyLabel = "Dễ",
            tipVi = "Đoạn 'Jingle bells, jingle bells' cần nhấc phím gọn (non-legato nhẹ) để nghe rộn ràng, tươi vui."
        ),
        PianoLesson(
            "l16", 16, "Mary Had a Little Lamb", "Luyện kết hợp tay phải mượt & bass đối ứng",
            CurriculumStage.EASY_SONGS, bpm = 94, difficultyLabel = "Rất dễ",
            tipVi = "Giữ giai điệu E-D-C-D-E-E-E liền mạch, nghe rõ độ ngân dài 2 phách ở cuối mỗi câu."
        ),
        PianoLesson(
            "l17", 17, "Happy Birthday (Nhịp 3/4)", "Bài tiệc kinh điển với nhịp Waltz 3/4",
            CurriculumStage.EASY_SONGS, timeSignature = TimeSignature(3, 4), bpm = 96, difficultyLabel = "Dễ",
            tipVi = "Để ý nhịp lấy đà 2 nốt C4-C4 trước phách mạnh D4. Bấm đều tay trái theo nhóm 1-2-3."
        ),

        // ── Stage 3: 14 Bài Luyện ngón nâng cao (18..31) ──
        PianoLesson(
            "l18", 18, "Hanon nâng cao #1 (Mở rộng quãng 6)", "Giãn khe tay & đồng bộ hai tay ở tốc độ nhanh",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 98, difficultyLabel = "Nâng cao",
            tipVi = "Giữ độ giãn thoải mái giữa ngón 1 và 2. Dùng trọng lượng cánh tay thả tự nhiên."
        ),
        PianoLesson(
            "l19", 19, "Hanon nâng cao #2 (Đảo chiều 2 Q.8)", "Tăng sức bền và kiểm soát tốc độ đều đặn",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 102, difficultyLabel = "Nâng cao",
            tipVi = "Luyện theo nhịp móc kép 1-e-and-a, nhấn thật nhẹ vào phách đầu mỗi nhóm 4 nốt."
        ),
        PianoLesson(
            "l20", 20, "Âm giai Sol trưởng (G Major — 1♯)", "Làm quen phím đen F# bằng hai tay",
            CurriculumStage.ADVANCED_TECHNIQUE, keySignature = KeySignature(1, "major"), bpm = 94, difficultyLabel = "Kỹ thuật",
            tipVi = "Luôn nhớ nâng F thành F#! Ngón áp út (4) tay phải sẽ đặt tự nhiên lên F#."
        ),
        PianoLesson(
            "l21", 21, "Âm giai Fa trưởng (F Major — 1♭)", "Đổi thế bấm luồn ngón ở B♭ (1-2-3-4-1-2-3-4)",
            CurriculumStage.ADVANCED_TECHNIQUE, keySignature = KeySignature(-1, "major"), bpm = 94, difficultyLabel = "Kỹ thuật",
            tipVi = "Khác với C/G, âm giai F trưởng tay phải KHÔNG dùng ngón út (5) ở giữa — hãy chuyển ngón cái ngay sau B♭(4)."
        ),
        PianoLesson(
            "l22", 22, "Âm giai La thứ hòa thanh (A Minor)", "Quãng 2 tăng cảm xúc (F → G#)",
            CurriculumStage.ADVANCED_TECHNIQUE, keySignature = KeySignature(0, "minor"), bpm = 92, difficultyLabel = "Kỹ thuật",
            tipVi = "Chú ý phím đen G# tạo màu sắc cổ điển đặc trưng. Mở nhẹ cổ tay giữa F và G#."
        ),
        PianoLesson(
            "l23", 23, "Hợp âm rải Đô trưởng (2 quãng tám)", "Arpeggio C–E–G mượt mà không giật cổ tay",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 96, difficultyLabel = "Arpeggio",
            tipVi = "Thế bấm tay phải: 1-2-3-1-2-3-5. Di chuyển cổ tay theo hình vòng cung ngang."
        ),
        PianoLesson(
            "l24", 24, "Arpeggio Ballad (Am–F–C–G)", "Mẫu rải tay trái thần thánh cho nhạc Pop & Đệm hát",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 86, difficultyLabel = "Đệm hát",
            tipVi = "Mẫu 1–5–8–10 nghe cực bay bổng! Có thể áp dụng ngay sang tab Keys/Đệm trong Studio."
        ),
        PianoLesson(
            "l25", 25, "Kỹ thuật Láy Trill (Ngón 2–3 & 3–4)", "Tốc độ & độ thả lỏng của từng ngón độc lập",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 92, difficultyLabel = "Nâng cao",
            tipVi = "Không đập mạnh tay xuống phím — chỉ cần nâng nhẹ đầu ngón và để nảy tự nhiên."
        ),
        PianoLesson(
            "l26", 26, "Quãng 8 vỡ tay trái (Broken Octaves)", "Tạo nền bass dồn dập cho nhạc cổ điển & rock",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 94, difficultyLabel = "Nâng cao",
            tipVi = "Xoay nhẹ cẳng tay (rotation) như vặn tay nắm cửa thay vì co cứng cổ tay."
        ),
        PianoLesson(
            "l27", 27, "Chạy bán âm (Chromatic Scale)", "Tốc độ lướt toàn bộ phím trắng & đen",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 104, difficultyLabel = "Tốc độ",
            tipVi = "Dùng ngón 3 cho mọi phím đen và ngón 1 cho phím trắng (trừ cặp trắng liền nhau E-F / B-C dùng 1-2)."
        ),
        PianoLesson(
            "l28", 28, "Quãng 3 đôi song song (Double 3rds)", "Cân bằng lực đều 2 nốt cùng lúc",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 84, difficultyLabel = "Nâng cao",
            tipVi = "Lắng nghe xem hai nốt trong mỗi quãng 3 có vang lên cùng một tích tắc không."
        ),
        PianoLesson(
            "l29", 29, "Đa nhịp 3 đấu 2 (Polyrhythm 3 vs 2)", "Tay phải chùm 3, tay trái móc đơn đều",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 76, difficultyLabel = "Khó",
            tipVi = "Khẩu quyết cực dễ nhớ: 'CÙNG - phải - trái - phải' (Not dif-fi-cult!)."
        ),
        PianoLesson(
            "l30", 30, "Vòng Jazz II–V–I (Hợp âm 7)", "Dm7 → G7 → Cmaj7 dẫn âm mượt mà",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 88, difficultyLabel = "Hòa âm",
            tipVi = "Thử nghe nốt 7 rơi nửa cung xuống nốt 3 của hợp âm kế tiếp — bí quyết sang trọng của Jazz."
        ),
        PianoLesson(
            "l31", 31, "Etude móc kép kiểu Czerny", "Tổng hợp chạy ngón nhanh + đệm Alberti bass",
            CurriculumStage.ADVANCED_TECHNIQUE, bpm = 108, difficultyLabel = "Etude",
            tipVi = "Tập chắc tay trái Alberti bass (C-G-E-G) đều như đồng hồ trước khi tăng tốc tay phải."
        ),

        // ── Stage 4: Tác phẩm tăng dần độ khó (32..36) ──
        PianoLesson(
            "l32", 32, "Für Elise (Chủ đề mở đầu)", "Beethoven — kỹ thuật lướt E–D#–E & rải Am–E",
            CurriculumStage.REPERTOIRE, timeSignature = TimeSignature(3, 8), bpm = 104, difficultyLabel = "Trung cấp",
            tipVi = "Chữ E–D#–E mềm mại, không gấp gáp. Chuyển mượt vào hợp âm rải A–E–A ở tay trái."
        ),
        PianoLesson(
            "l33", 33, "Canon in D (Pachelbel)", "Vòng bass 8 hợp âm huyền thoại & biến tấu",
            CurriculumStage.REPERTOIRE, keySignature = KeySignature(2, "major"), bpm = 78, difficultyLabel = "Trung cấp",
            tipVi = "Nhớ kỹ hai dấu thăng F# và C#! Giữ nền bass D–A–Bm–F#m–G–D–G–A thật đều."
        ),
        PianoLesson(
            "l34", 34, "Minuet in G (J.S. Bach)", "Độc lập hai tay đối âm thời kỳ Baroque",
            CurriculumStage.REPERTOIRE, keySignature = KeySignature(1, "major"),
            timeSignature = TimeSignature(3, 4), bpm = 106, difficultyLabel = "Trung cấp",
            tipVi = "Cả hai tay đều hát giai điệu ngang hàng nhau. Giữ nhịp 3/4 tươi sáng, thanh lịch."
        ),
        PianoLesson(
            "l35", 35, "Moonlight Sonata (Chủ đề chùm 3)", "Beethoven — cân bằng 3 tầng âm thanh",
            CurriculumStage.REPERTOIRE, keySignature = KeySignature(4, "minor"), bpm = 60, difficultyLabel = "Khá khó",
            tipVi = "Giữ bè chùm 3 thật êm (pp) và ngân dài bè bass quãng 8 — đúng tinh thần Ánh Trăng."
        ),
        PianoLesson(
            "l36", 36, "Turkish March Theme (Mozart)", "Rondo Alla Turca — tốc độ & ngón linh hoạt",
            CurriculumStage.REPERTOIRE, keySignature = KeySignature(0, "minor"),
            timeSignature = TimeSignature(2, 4), bpm = 116, difficultyLabel = "Nâng cao",
            tipVi = "Nhấn nốt G#–A–C rõ nét và dứt khoát. Tập chậm từng cụm 4 móc kép trước khi chạy nhanh."
        )
    )

    fun lessonsForStage(stage: CurriculumStage): List<PianoLesson> =
        allLessons.filter { it.stage == stage }

    fun nextLessonAfter(lessonId: String): PianoLesson? {
        val idx = allLessons.indexOfFirst { it.id == lessonId }
        return if (idx in 0 until allLessons.lastIndex) allLessons[idx + 1] else null
    }

    fun buildScore(lesson: PianoLesson): ScoreDocument =
        PianoCurriculumScores.buildScoreForLesson(lesson)
}
