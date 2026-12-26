package com.example.music.harmony

import com.example.music.model.Hand
import com.example.music.model.ScoreDocument
import com.example.music.model.TimeSignature
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ChordQuality(val suffix: String, val labelVi: String) {
    MAJOR("", "Trưởng"),
    MINOR("m", "Thứ"),
    DIMINISHED("dim", "Giảm"),
    AUGMENTED("aug", "Tăng"),
    DOM7("7", "Bảy át"),
    MAJ7("maj7", "Bảy trưởng"),
    MIN7("m7", "Bảy thứ"),
    SUS2("sus2", "Treo 2"),
    SUS4("sus4", "Treo 4"),
    POWER5("5", "Quãng 5")
}

data class AnalyzedChord(
    val measureIndex: Int,
    val measureNumber: Int,
    val beatOffset: Double,
    val symbol: String,
    val rootPitchClass: Int,
    val bassPitchClass: Int,
    val quality: ChordQuality,
    val romanNumeral: String,
    val midis: List<Int>,
    val confidence: Float
)

data class RhythmPatternEvent(
    val beatOffset: Double,
    val durationBeats: Double,
    /** Intervals relative to chord root: 0=root, 3=third(3 or 4 by minor/major), 7=fifth, 12=octave. */
    val intervals: List<Int>,
    val isBass: Boolean,
    val velocity: Int = 78
)

data class RhythmStyleProfile(
    val id: String,
    val nameVi: String,
    val timeSignatureLabel: String,
    val tempoRangeBpm: IntRange,
    val defaultBpm: Int,
    val feelVi: String,
    val descriptionVi: String,
    val lhPatternHintVi: String,
    val patternBeats: Double,
    val beatStrip: List<String>,
    val events: List<RhythmPatternEvent>
)

data class PlayablePatternNote(
    val midi: Int,
    val startMs: Long,
    val durationMs: Long,
    val velocity: Int
)

data class HarmonyRhythmReport(
    val estimatedKeyLabel: String,
    val keyRootPc: Int,
    val isMinor: Boolean,
    val timeSignatureLabel: String,
    val chordsByMeasure: List<AnalyzedChord>,
    val progressionSummary: String,
    val romanProgressionSummary: String,
    val detectedStyle: RhythmStyleProfile?,
    val suggestedStyles: List<RhythmStyleProfile>,
    val measureCount: Int,
    val confidencePercent: Int
)

/**
 * Deterministic music-theory analyzer for key estimation (Krumhansl-Schmuckler),
 * measure-by-measure chord & inversion recognition, Roman numerals, and
 * time-signature accompaniment style classification (2/4, 3/4, 4/4, 6/8, 3/8).
 */
object HarmonyRhythmAnalyzer {

    private val NOTE_NAMES_SHARP = arrayOf(
        "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
    )
    private val NOTE_NAMES_FLAT = arrayOf(
        "C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B"
    )

    // Krumhansl-Schmuckler tonal hierarchy profiles
    private val MAJOR_PROFILE = doubleArrayOf(
        6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88
    )
    private val MINOR_PROFILE = doubleArrayOf(
        6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17
    )

    private data class ChordTemplate(
        val quality: ChordQuality,
        val intervals: IntArray,
        val complexityPenalty: Double
    )

    private val CHORD_TEMPLATES = listOf(
        ChordTemplate(ChordQuality.MAJOR, intArrayOf(0, 4, 7), 0.0),
        ChordTemplate(ChordQuality.MINOR, intArrayOf(0, 3, 7), 0.0),
        ChordTemplate(ChordQuality.DIMINISHED, intArrayOf(0, 3, 6), 0.14),
        ChordTemplate(ChordQuality.AUGMENTED, intArrayOf(0, 4, 8), 0.18),
        ChordTemplate(ChordQuality.SUS4, intArrayOf(0, 5, 7), 0.16),
        ChordTemplate(ChordQuality.SUS2, intArrayOf(0, 2, 7), 0.18),
        ChordTemplate(ChordQuality.DOM7, intArrayOf(0, 4, 7, 10), 0.08),
        ChordTemplate(ChordQuality.MAJ7, intArrayOf(0, 4, 7, 11), 0.10),
        ChordTemplate(ChordQuality.MIN7, intArrayOf(0, 3, 7, 10), 0.09),
        ChordTemplate(ChordQuality.POWER5, intArrayOf(0, 7), 0.25)
    )

    val SUPPORTED_TIME_SIGNATURES = listOf("2/4", "3/4", "4/4", "6/8", "3/8")

    val STYLE_CATALOG: List<RhythmStyleProfile> = listOf(
        // === 2/4 ===
        RhythmStyleProfile(
            id = "march_2_4",
            nameVi = "Hành khúc (March)",
            timeSignatureLabel = "2/4",
            tempoRangeBpm = 104..128,
            defaultBpm = 114,
            feelVi = "Khỏe khoắn · Đều nhịp",
            descriptionVi = "Điệu hành quân dứt khoát, nhấn mạnh phách 1 với bass trầm và hợp âm bật gọn phách 2.",
            lhPatternHintVi = "Bass (1) – Hợp âm (2)",
            patternBeats = 2.0,
            beatStrip = listOf("B", "H", "B", "H"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.75, listOf(0), isBass = true, velocity = 92),
                RhythmPatternEvent(1.0, 0.55, listOf(12, 16, 19), isBass = false, velocity = 76),
                RhythmPatternEvent(2.0, 0.75, listOf(7), isBass = true, velocity = 86),
                RhythmPatternEvent(3.0, 0.55, listOf(12, 16, 19), isBass = false, velocity = 76)
            )
        ),
        RhythmStyleProfile(
            id = "polka_2_4",
            nameVi = "Polka vui nhộn",
            timeSignatureLabel = "2/4",
            tempoRangeBpm = 116..142,
            defaultBpm = 126,
            feelVi = "Nảy · Vui tươi",
            descriptionVi = "Kiểu oom-pah nhảy nhót của nhạc dân gian châu Âu và các bài thiếu nhi nhanh.",
            lhPatternHintVi = "Bass (1) – Chặt móc (1.5) – Bass (2) – Chặt móc (2.5)",
            patternBeats = 2.0,
            beatStrip = listOf("B", "h", "B", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.45, listOf(0), isBass = true, velocity = 90),
                RhythmPatternEvent(0.5, 0.35, listOf(12, 16, 19), isBass = false, velocity = 74),
                RhythmPatternEvent(1.0, 0.45, listOf(7), isBass = true, velocity = 84),
                RhythmPatternEvent(1.5, 0.35, listOf(12, 16, 19), isBass = false, velocity = 74)
            )
        ),
        RhythmStyleProfile(
            id = "ballad_2_4",
            nameVi = "Ballad nhẹ 2/4",
            timeSignatureLabel = "2/4",
            tempoRangeBpm = 68..88,
            defaultBpm = 76,
            feelVi = "Êm ái · Rải móc đơn",
            descriptionVi = "Rải nốt móc đơn đều đặn (1–5–8–5), dễ áp dụng cho bài hát Việt nhịp 2/4 trữ tình.",
            lhPatternHintVi = "1 – 5 – 8 – 5 (móc đơn)",
            patternBeats = 2.0,
            beatStrip = listOf("B", "·", "h", "·"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.48, listOf(0), isBass = true, velocity = 82),
                RhythmPatternEvent(0.5, 0.48, listOf(7), isBass = false, velocity = 68),
                RhythmPatternEvent(1.0, 0.48, listOf(12), isBass = false, velocity = 72),
                RhythmPatternEvent(1.5, 0.48, listOf(7), isBass = false, velocity = 66)
            )
        ),

        // === 3/4 ===
        RhythmStyleProfile(
            id = "waltz_3_4",
            nameVi = "Valse (Waltz)",
            timeSignatureLabel = "3/4",
            tempoRangeBpm = 110..150,
            defaultBpm = 126,
            feelVi = "Bồng bềnh · Xoay tròn",
            descriptionVi = "Điệu 3/4 kinh điển: 'Bùm – Chát – Chát' với phách 1 vững và 2 phách sau nhẹ nhàng.",
            lhPatternHintVi = "Bass (1) – Hợp âm (2) – Hợp âm (3)",
            patternBeats = 3.0,
            beatStrip = listOf("B", "H", "H"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.88, listOf(0), isBass = true, velocity = 92),
                RhythmPatternEvent(1.0, 0.65, listOf(12, 16, 19), isBass = false, velocity = 70),
                RhythmPatternEvent(2.0, 0.65, listOf(12, 16, 19), isBass = false, velocity = 68)
            )
        ),
        RhythmStyleProfile(
            id = "boston_3_4",
            nameVi = "Boston (Chậm trữ tình)",
            timeSignatureLabel = "3/4",
            tempoRangeBpm = 68..96,
            defaultBpm = 80,
            feelVi = "Sâu lắng · Dạt dào",
            descriptionVi = "Phiên bản rải chậm của Valse, rất hợp tình ca và nhạc phim nhịp 3/4.",
            lhPatternHintVi = "Rải móc đơn: 1 – 5 – 8 – 3 – 5 – 3",
            patternBeats = 3.0,
            beatStrip = listOf("B", "h", "h", "h", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.50, listOf(0), isBass = true, velocity = 82),
                RhythmPatternEvent(0.5, 0.45, listOf(7), isBass = false, velocity = 66),
                RhythmPatternEvent(1.0, 0.45, listOf(12), isBass = false, velocity = 70),
                RhythmPatternEvent(1.5, 0.45, listOf(16), isBass = false, velocity = 72),
                RhythmPatternEvent(2.0, 0.45, listOf(19), isBass = false, velocity = 68),
                RhythmPatternEvent(2.5, 0.45, listOf(16), isBass = false, velocity = 64)
            )
        ),
        RhythmStyleProfile(
            id = "minuet_3_4",
            nameVi = "Minuet (Cổ điển)",
            timeSignatureLabel = "3/4",
            tempoRangeBpm = 92..118,
            defaultBpm = 104,
            feelVi = "Thanh lịch · Cổ điển",
            descriptionVi = "Nhịp điệu quý tộc nhẹ nhàng thời Baroque & Cổ điển (Bach, Mozart).",
            lhPatternHintVi = "Bass (1) – Nốt 3 (2) – Nốt 5 (3)",
            patternBeats = 3.0,
            beatStrip = listOf("B", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.90, listOf(0, 12), isBass = true, velocity = 80),
                RhythmPatternEvent(1.0, 0.85, listOf(16), isBass = false, velocity = 66),
                RhythmPatternEvent(2.0, 0.85, listOf(19), isBass = false, velocity = 68)
            )
        ),

        // === 4/4 ===
        RhythmStyleProfile(
            id = "pop_ballad_4_4",
            nameVi = "Pop Ballad",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 66..88,
            defaultBpm = 76,
            feelVi = "Tự sự · Phổ biến nhất",
            descriptionVi = "Hợp âm mở đều đặn kết hợp bass giữ nền, phù hợp đệm hát piano hiện đại và nhạc phim.",
            lhPatternHintVi = "Bass+5 (1) – Hợp âm (2, 3, 4)",
            patternBeats = 4.0,
            beatStrip = listOf("B", "H", "B", "H"),
            events = listOf(
                RhythmPatternEvent(0.0, 1.9, listOf(0, 7), isBass = true, velocity = 84),
                RhythmPatternEvent(1.0, 0.85, listOf(12, 16, 19), isBass = false, velocity = 68),
                RhythmPatternEvent(2.0, 0.85, listOf(0, 12), isBass = true, velocity = 76),
                RhythmPatternEvent(3.0, 0.85, listOf(12, 16, 19), isBass = false, velocity = 72)
            )
        ),
        RhythmStyleProfile(
            id = "arpeggio_ballad_4_4",
            nameVi = "Rải Arpeggio 4/4",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 62..86,
            defaultBpm = 74,
            feelVi = "Mượt mà · Bay bổng",
            descriptionVi = "Mẫu rải tay trái 1–5–8–10–8–5 (Broken Chord) tạo độ vang liền mạch cho ballad sâu lắng.",
            lhPatternHintVi = "1 – 5 – 8 – 5 – 10 – 5 – 8 – 5",
            patternBeats = 4.0,
            beatStrip = listOf("B", "h", "h", "h", "H", "h", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.48, listOf(0), isBass = true, velocity = 84),
                RhythmPatternEvent(0.5, 0.45, listOf(7), isBass = false, velocity = 66),
                RhythmPatternEvent(1.0, 0.45, listOf(12), isBass = false, velocity = 70),
                RhythmPatternEvent(1.5, 0.45, listOf(7), isBass = false, velocity = 64),
                RhythmPatternEvent(2.0, 0.48, listOf(16), isBass = false, velocity = 74),
                RhythmPatternEvent(2.5, 0.45, listOf(7), isBass = false, velocity = 64),
                RhythmPatternEvent(3.0, 0.45, listOf(12), isBass = false, velocity = 68),
                RhythmPatternEvent(3.5, 0.45, listOf(7), isBass = false, velocity = 62)
            )
        ),
        RhythmStyleProfile(
            id = "bolero_4_4",
            nameVi = "Bolero",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 60..76,
            defaultBpm = 66,
            feelVi = "Trầm lắng · Nghêu ngao",
            descriptionVi = "Điệu nhạc vàng & trữ tình Việt Nam: bass nhấn phách 1, chặt hợp âm rải nhẹ ở phách 2–3–4.",
            lhPatternHintVi = "Bass (1) – Hợp âm (2, 2.5, 3, 4)",
            patternBeats = 4.0,
            beatStrip = listOf("B", "·", "H", "h", "B", "·", "H", "·"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.85, listOf(0), isBass = true, velocity = 88),
                RhythmPatternEvent(1.0, 0.42, listOf(12, 16, 19), isBass = false, velocity = 70),
                RhythmPatternEvent(1.5, 0.42, listOf(12, 16, 19), isBass = false, velocity = 62),
                RhythmPatternEvent(2.0, 0.78, listOf(7), isBass = true, velocity = 80),
                RhythmPatternEvent(3.0, 0.65, listOf(12, 16, 19), isBass = false, velocity = 72)
            )
        ),
        RhythmStyleProfile(
            id = "alberti_4_4",
            nameVi = "Alberti Bass (Cổ điển)",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 96..132,
            defaultBpm = 112,
            feelVi = "Sáng · Cân đối",
            descriptionVi = "Kiểu đệm cổ điển đặc trưng của Mozart & Haydn: thấp – cao – giữa – cao liên tục.",
            lhPatternHintVi = "1 – 5 – 3 – 5 (lặp 2 lần)",
            patternBeats = 4.0,
            beatStrip = listOf("B", "h", "h", "h", "B", "h", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.46, listOf(0), isBass = true, velocity = 82),
                RhythmPatternEvent(0.5, 0.44, listOf(7), isBass = false, velocity = 68),
                RhythmPatternEvent(1.0, 0.44, listOf(4), isBass = false, velocity = 72),
                RhythmPatternEvent(1.5, 0.44, listOf(7), isBass = false, velocity = 68),
                RhythmPatternEvent(2.0, 0.46, listOf(0), isBass = true, velocity = 80),
                RhythmPatternEvent(2.5, 0.44, listOf(7), isBass = false, velocity = 68),
                RhythmPatternEvent(3.0, 0.44, listOf(4), isBass = false, velocity = 72),
                RhythmPatternEvent(3.5, 0.44, listOf(7), isBass = false, velocity = 68)
            )
        ),
        RhythmStyleProfile(
            id = "bossa_4_4",
            nameVi = "Bossa Nova",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 112..138,
            defaultBpm = 124,
            feelVi = "Đảo phách · Thư giãn",
            descriptionVi = "Tiết tấu Brazil nhẹ nhàng với các hợp âm đảo phách lơ lửng tinh tế.",
            lhPatternHintVi = "Bass (1, 2.5) · Hợp âm (1, 2.5, 4)",
            patternBeats = 4.0,
            beatStrip = listOf("B", "·", "·", "H", "B", "·", "H", "·"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.72, listOf(0), isBass = true, velocity = 82),
                RhythmPatternEvent(0.0, 0.50, listOf(12, 16, 19), isBass = false, velocity = 64),
                RhythmPatternEvent(1.5, 0.50, listOf(12, 16, 19), isBass = false, velocity = 72),
                RhythmPatternEvent(2.0, 0.72, listOf(7), isBass = true, velocity = 78),
                RhythmPatternEvent(3.0, 0.55, listOf(12, 16, 19), isBass = false, velocity = 70)
            )
        ),
        RhythmStyleProfile(
            id = "pop_pulse_4_4",
            nameVi = "Pop 4 phách (Chặt đều)",
            timeSignatureLabel = "4/4",
            tempoRangeBpm = 92..126,
            defaultBpm = 110,
            feelVi = "Năng động · Hiện đại",
            descriptionVi = "Nhấn hợp âm đều cả 4 phách mạnh để tạo lực đẩy rõ ràng cho điệp khúc Pop/Rock.",
            lhPatternHintVi = "Bass giữ 1–3 · Hợp âm đánh 1–2–3–4",
            patternBeats = 4.0,
            beatStrip = listOf("B", "H", "B", "H"),
            events = listOf(
                RhythmPatternEvent(0.0, 1.8, listOf(0), isBass = true, velocity = 88),
                RhythmPatternEvent(0.0, 0.72, listOf(12, 16, 19), isBass = false, velocity = 76),
                RhythmPatternEvent(1.0, 0.72, listOf(12, 16, 19), isBass = false, velocity = 70),
                RhythmPatternEvent(2.0, 1.8, listOf(0), isBass = true, velocity = 84),
                RhythmPatternEvent(2.0, 0.72, listOf(12, 16, 19), isBass = false, velocity = 76),
                RhythmPatternEvent(3.0, 0.72, listOf(12, 16, 19), isBass = false, velocity = 70)
            )
        ),

        // === 6/8 ===
        RhythmStyleProfile(
            id = "slow_rock_6_8",
            nameVi = "Slow Rock 6/8",
            timeSignatureLabel = "6/8",
            tempoRangeBpm = 56..78,
            defaultBpm = 66,
            feelVi = "Dập dìu · Mãnh liệt",
            descriptionVi = "Điệu rải 6 nốt mỗi ô nhịp (1-2-3 / 4-5-6), cực hợp ballad cao trào và Slow Rock Việt.",
            lhPatternHintVi = "1 – 5 – 8 – 10 – 8 – 5 (liên tục)",
            patternBeats = 3.0, // 6/8 = 3 quarter beats
            beatStrip = listOf("B", "h", "h", "H", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.48, listOf(0), isBass = true, velocity = 90),
                RhythmPatternEvent(0.5, 0.45, listOf(7), isBass = false, velocity = 68),
                RhythmPatternEvent(1.0, 0.45, listOf(12), isBass = false, velocity = 72),
                RhythmPatternEvent(1.5, 0.48, listOf(16), isBass = false, velocity = 80),
                RhythmPatternEvent(2.0, 0.45, listOf(12), isBass = false, velocity = 70),
                RhythmPatternEvent(2.5, 0.45, listOf(7), isBass = false, velocity = 66)
            )
        ),
        RhythmStyleProfile(
            id = "barcarolle_6_8",
            nameVi = "Barcarolle (Thuyền ca)",
            timeSignatureLabel = "6/8",
            tempoRangeBpm = 64..92,
            defaultBpm = 76,
            feelVi = "Chao đảo · Dịu dàng",
            descriptionVi = "2 cụm ba phách đều đặn gợi cảm giác thuyền lướt trên mặt nước.",
            lhPatternHintVi = "Bass (1) – Hợp âm (2,3) · Bass (4) – Hợp âm (5,6)",
            patternBeats = 3.0,
            beatStrip = listOf("B", "h", "h", "B", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.48, listOf(0), isBass = true, velocity = 82),
                RhythmPatternEvent(0.5, 0.42, listOf(12, 16), isBass = false, velocity = 64),
                RhythmPatternEvent(1.0, 0.42, listOf(16, 19), isBass = false, velocity = 66),
                RhythmPatternEvent(1.5, 0.48, listOf(7), isBass = true, velocity = 78),
                RhythmPatternEvent(2.0, 0.42, listOf(12, 16), isBass = false, velocity = 64),
                RhythmPatternEvent(2.5, 0.42, listOf(16, 19), isBass = false, velocity = 62)
            )
        ),

        // === 3/8 ===
        RhythmStyleProfile(
            id = "valse_3_8",
            nameVi = "Valse nhỏ 3/8",
            timeSignatureLabel = "3/8",
            tempoRangeBpm = 90..132,
            defaultBpm = 112,
            feelVi = "Nhẹ · Thanh thoát",
            descriptionVi = "Dạng thu gọn của nhịp 3/4 với ba móc đơn gọn gàng mỗi ô nhịp.",
            lhPatternHintVi = "Bass (1) – Hợp âm (2) – Hợp âm (3)",
            patternBeats = 1.5,
            beatStrip = listOf("B", "h", "h"),
            events = listOf(
                RhythmPatternEvent(0.0, 0.48, listOf(0), isBass = true, velocity = 84),
                RhythmPatternEvent(0.5, 0.42, listOf(12, 16), isBass = false, velocity = 68),
                RhythmPatternEvent(1.0, 0.42, listOf(16, 19), isBass = false, velocity = 66)
            )
        )
    )

    fun stylesForTimeSignature(label: String): List<RhythmStyleProfile> {
        val exact = STYLE_CATALOG.filter { it.timeSignatureLabel == label }
        return if (exact.isNotEmpty()) exact else STYLE_CATALOG.filter { it.timeSignatureLabel == "4/4" }
    }

    /**
     * Converts a [RhythmStyleProfile] into timestamped MIDI notes ready for live piano preview.
     */
    fun buildPreviewNotes(
        style: RhythmStyleProfile,
        rootMidi: Int = 48, // C3
        isMinor: Boolean = false,
        bpm: Int = style.defaultBpm,
        bars: Int = 2
    ): List<PlayablePatternNote> {
        val safeBpm = bpm.coerceIn(40, 200)
        val msPerQuarter = 60_000.0 / safeBpm
        val baseRoot = rootMidi.coerceIn(36, 60)
        val notes = ArrayList<PlayablePatternNote>()

        for (bar in 0 until bars) {
            val barOffsetBeats = bar * style.patternBeats
            for (ev in style.events) {
                if (ev.beatOffset >= style.patternBeats - 0.01 && style.id == "march_2_4") continue
                val startMs = ((barOffsetBeats + ev.beatOffset) * msPerQuarter).roundToInt().toLong()
                val durMs = (ev.durationBeats * msPerQuarter).roundToInt().toLong().coerceAtLeast(110L)
                for (interval in ev.intervals) {
                    // Automatically adjust major 3rd intervals (4, 16) down a semitone for minor chord preview
                    val adjusted = if (isMinor && (interval == 4 || interval == 16)) {
                        interval - 1
                    } else {
                        interval
                    }
                    notes.add(
                        PlayablePatternNote(
                            midi = (baseRoot + adjusted).coerceIn(21, 108),
                            startMs = startMs,
                            durationMs = durMs,
                            velocity = ev.velocity
                        )
                    )
                }
            }
        }
        return notes.sortedBy { it.startMs }
    }

    /**
     * Analyzes a full [ScoreDocument] into key, measure-by-measure chords, Roman numerals,
     * and matched accompaniment styles.
     */
    fun analyzeScore(score: ScoreDocument): HarmonyRhythmReport {
        val ts = score.timeSignature
        val tsLabel = ts.displayName
        val allSoundingNotes = score.measures.flatMap { m ->
            m.notes.filter { !it.isRest && it.pitch != null }
        }

        if (allSoundingNotes.isEmpty()) {
            val fallbackStyles = stylesForTimeSignature(tsLabel)
            val isMinor = score.keySignature.mode.equals("minor", ignoreCase = true)
            val rootPc = keyRootPitchClass(score.keySignature.fifths, isMinor)
            return HarmonyRhythmReport(
                estimatedKeyLabel = score.keySignature.displayName,
                keyRootPc = rootPc,
                isMinor = isMinor,
                timeSignatureLabel = tsLabel,
                chordsByMeasure = emptyList(),
                progressionSummary = "Chưa có nốt nhạc để phân tích",
                romanProgressionSummary = "—",
                detectedStyle = fallbackStyles.firstOrNull(),
                suggestedStyles = fallbackStyles,
                measureCount = score.measures.size,
                confidencePercent = 0
            )
        }

        val preferFlat = score.keySignature.fifths < 0
        val (keyRootPc, isMinor, keyConfidence) = estimateKey(allSoundingNotes.map {
            (it.pitch!!.midiNumber % 12) to it.durationBeats.coerceAtLeast(0.1)
        })
        val keyLabel = formatKeyLabel(keyRootPc, isMinor, preferFlat)

        val chords = score.measures.mapIndexedNotNull { idx, measure ->
            val sounding = measure.notes.filter { !it.isRest && it.pitch != null }
            if (sounding.isEmpty()) return@mapIndexedNotNull null
            detectChordForMeasure(
                measureIndex = idx,
                measureNumber = measure.number,
                notes = sounding.map { Triple(it.pitch!!.midiNumber, it.durationBeats, it.hand) },
                keyRootPc = keyRootPc,
                isMinorKey = isMinor,
                preferFlat = preferFlat
            )
        }

        // Collapse consecutive duplicates for clean progression summary
        val collapsedSymbols = ArrayList<String>()
        val collapsedRomans = ArrayList<String>()
        for (ch in chords) {
            if (collapsedSymbols.lastOrNull() != ch.symbol) {
                collapsedSymbols.add(ch.symbol)
                collapsedRomans.add(ch.romanNumeral)
            }
        }

        val detectedStyle = detectRhythmStyle(score, ts)
        val suggestedStyles = stylesForTimeSignature(tsLabel)
        val avgChordConf = if (chords.isNotEmpty()) chords.map { it.confidence }.average() else 0.0
        val confPct = ((keyConfidence * 0.45 + avgChordConf * 0.55) * 100.0).roundToInt().coerceIn(25, 99)

        return HarmonyRhythmReport(
            estimatedKeyLabel = keyLabel,
            keyRootPc = keyRootPc,
            isMinor = isMinor,
            timeSignatureLabel = tsLabel,
            chordsByMeasure = chords,
            progressionSummary = collapsedSymbols.take(12).joinToString(" → "),
            romanProgressionSummary = collapsedRomans.take(12).joinToString(" – "),
            detectedStyle = detectedStyle,
            suggestedStyles = suggestedStyles,
            measureCount = score.measures.size,
            confidencePercent = confPct
        )
    }

    /**
     * Krumhansl-Schmuckler major/minor key correlation across all 12 pitch classes.
     */
    fun estimateKey(pitchClassWeights: List<Pair<Int, Double>>): Triple<Int, Boolean, Double> {
        val weights = DoubleArray(12)
        for ((pc, w) in pitchClassWeights) {
            weights[((pc % 12) + 12) % 12] += w.coerceAtLeast(0.05)
        }
        val total = weights.sum()
        if (total <= 0.0) return Triple(0, false, 0.0)

        var bestRoot = 0
        var bestMinor = false
        var bestCorr = -2.0
        var secondCorr = -2.0

        for (root in 0..11) {
            val majCorr = pearsonCorrelation(weights, rotateProfile(MAJOR_PROFILE, root))
            if (majCorr > bestCorr) {
                secondCorr = bestCorr
                bestCorr = majCorr
                bestRoot = root
                bestMinor = false
            } else if (majCorr > secondCorr) {
                secondCorr = majCorr
            }

            val minCorr = pearsonCorrelation(weights, rotateProfile(MINOR_PROFILE, root))
            if (minCorr > bestCorr) {
                secondCorr = bestCorr
                bestCorr = minCorr
                bestRoot = root
                bestMinor = true
            } else if (minCorr > secondCorr) {
                secondCorr = minCorr
            }
        }
        val margin = (bestCorr - secondCorr).coerceAtLeast(0.0)
        val confidence = ((bestCorr.coerceIn(0.0, 1.0) * 0.72) + (margin * 1.4).coerceIn(0.0, 0.28)).coerceIn(0.2, 0.99)
        return Triple(bestRoot, bestMinor, confidence)
    }

    private fun detectChordForMeasure(
        measureIndex: Int,
        measureNumber: Int,
        notes: List<Triple<Int, Double, Hand>>,
        keyRootPc: Int,
        isMinorKey: Boolean,
        preferFlat: Boolean
    ): AnalyzedChord {
        val pcWeights = DoubleArray(12)
        var lowestMidi = Int.MAX_VALUE
        var bassWeightBoostPc = -1

        for ((midi, dur, hand) in notes) {
            val pc = ((midi % 12) + 12) % 12
            val handBoost = if (hand == Hand.LEFT) 1.55 else 1.0
            pcWeights[pc] += dur.coerceAtLeast(0.1) * handBoost
            if (midi < lowestMidi) {
                lowestMidi = midi
                bassWeightBoostPc = pc
            }
        }
        val totalWeight = pcWeights.sum().coerceAtLeast(0.001)
        val bassPc = if (bassWeightBoostPc >= 0) bassWeightBoostPc else 0

        var bestRoot = bassPc
        var bestTemplate = CHORD_TEMPLATES.first()
        var bestScore = -10.0

        for (root in 0..11) {
            for (tpl in CHORD_TEMPLATES) {
                val chordPcs = tpl.intervals.map { (root + it) % 12 }.toSet()
                var matched = 0.0
                var outside = 0.0
                for (pc in 0..11) {
                    if (pc in chordPcs) matched += pcWeights[pc] else outside += pcWeights[pc]
                }
                val coverage = matched / totalWeight
                val noisePenalty = (outside / totalWeight) * 0.58
                val bassBonus = if (root == bassPc) 0.16 else if (bassPc in chordPcs) 0.04 else -0.10
                val rootPresentBonus = if (pcWeights[root] > 0.0) 0.10 else -0.25
                val missingThirdPenalty = if (tpl.intervals.size >= 3 && pcWeights[(root + tpl.intervals[1]) % 12] <= 0.0) 0.14 else 0.0
                val diatonicBonus = if (isChordDiatonic(root, tpl.quality, keyRootPc, isMinorKey)) 0.08 else 0.0

                val score = coverage - noisePenalty + bassBonus + rootPresentBonus - missingThirdPenalty - tpl.complexityPenalty + diatonicBonus
                if (score > bestScore) {
                    bestScore = score
                    bestRoot = root
                    bestTemplate = tpl
                }
            }
        }

        val names = if (preferFlat) NOTE_NAMES_FLAT else NOTE_NAMES_SHARP
        val rootName = names[bestRoot]
        val baseSymbol = "$rootName${bestTemplate.quality.suffix}"
        val symbol = if (bassPc != bestRoot && (bassPc - bestRoot + 12) % 12 in bestTemplate.intervals) {
            "$baseSymbol/${names[bassPc]}"
        } else {
            baseSymbol
        }
        val roman = toRomanNumeral(bestRoot, bestTemplate.quality, keyRootPc, isMinorKey)
        val previewMidis = buildChordPreviewMidis(bestRoot, bassPc, bestTemplate.intervals)
        val confidence = ((bestScore + 0.35) / 1.35).toFloat().coerceIn(0.25f, 0.99f)

        return AnalyzedChord(
            measureIndex = measureIndex,
            measureNumber = measureNumber,
            beatOffset = 0.0,
            symbol = symbol,
            rootPitchClass = bestRoot,
            bassPitchClass = bassPc,
            quality = bestTemplate.quality,
            romanNumeral = roman,
            midis = previewMidis,
            confidence = confidence
        )
    }

    private fun buildChordPreviewMidis(rootPc: Int, bassPc: Int, intervals: IntArray): List<Int> {
        val bassMidi = 48 + bassPc // octave 3
        val chordBase = 60 + rootPc // octave 4
        val result = ArrayList<Int>()
        result.add(if (bassMidi > 55) bassMidi - 12 else bassMidi)
        for (i in intervals) {
            result.add((chordBase + i).coerceIn(48, 84))
        }
        return result.distinct().sorted()
    }

    private fun isChordDiatonic(rootPc: Int, quality: ChordQuality, keyRootPc: Int, isMinor: Boolean): Boolean {
        val rel = (rootPc - keyRootPc + 12) % 12
        return if (!isMinor) {
            when (rel) {
                0, 5, 7 -> quality == ChordQuality.MAJOR || quality == ChordQuality.MAJ7 || quality == ChordQuality.DOM7
                2, 4, 9 -> quality == ChordQuality.MINOR || quality == ChordQuality.MIN7
                11 -> quality == ChordQuality.DIMINISHED
                else -> false
            }
        } else {
            when (rel) {
                0, 5 -> quality == ChordQuality.MINOR || quality == ChordQuality.MIN7
                3, 8, 10 -> quality == ChordQuality.MAJOR || quality == ChordQuality.MAJ7 || quality == ChordQuality.DOM7
                7 -> quality == ChordQuality.MAJOR || quality == ChordQuality.MINOR || quality == ChordQuality.DOM7
                2 -> quality == ChordQuality.DIMINISHED
                else -> false
            }
        }
    }

    fun toRomanNumeral(rootPc: Int, quality: ChordQuality, keyRootPc: Int, isMinor: Boolean): String {
        val rel = (rootPc - keyRootPc + 12) % 12
        val degreeMajor = mapOf(
            0 to "I", 1 to "bII", 2 to "II", 3 to "bIII", 4 to "III", 5 to "IV",
            6 to "#IV", 7 to "V", 8 to "bVI", 9 to "VI", 10 to "bVII", 11 to "VII"
        )
        val base = degreeMajor[rel] ?: "I"
        val cased = when (quality) {
            ChordQuality.MINOR, ChordQuality.MIN7, ChordQuality.DIMINISHED -> base.lowercase()
            else -> base
        }
        val suffix = when (quality) {
            ChordQuality.DIMINISHED -> "°"
            ChordQuality.AUGMENTED -> "+"
            ChordQuality.DOM7, ChordQuality.MIN7 -> "7"
            ChordQuality.MAJ7 -> "maj7"
            ChordQuality.SUS2 -> "sus2"
            ChordQuality.SUS4 -> "sus4"
            ChordQuality.POWER5 -> "5"
            else -> ""
        }
        // Keep minor keys displaying 'i' / 'iv' clearly
        return if (isMinor && rel == 0 && quality == ChordQuality.MINOR) "i" else "$cased$suffix"
    }

    private fun detectRhythmStyle(score: ScoreDocument, ts: TimeSignature): RhythmStyleProfile? {
        val tsLabel = ts.displayName
        val candidates = stylesForTimeSignature(tsLabel)
        if (candidates.isEmpty()) return null

        val lhNotes = score.measures.flatMap { m ->
            m.notes.filter { !it.isRest && it.pitch != null && it.hand == Hand.LEFT }
        }
        val measureCount = score.measures.size.coerceAtLeast(1)
        val avgLhOnsetsPerBar = lhNotes
            .groupBy { note -> note.startBeatInMeasure }
            .values.sumOf { it.size }.toDouble() / measureCount
        val uniqueLhSlotsPerBar = score.measures.map { m ->
            m.notes.filter { !it.isRest && it.hand == Hand.LEFT }
                .map { (it.startBeatInMeasure * 2.0).roundToInt() }.distinct().size
        }.average()
        val hasOffBeatEighths = lhNotes.any { abs((it.startBeatInMeasure % 1.0) - 0.5) < 0.12 }
        val bpm = score.tempoBpm

        val targetId = when (tsLabel) {
            "2/4" -> when {
                bpm >= 118 && uniqueLhSlotsPerBar >= 3.0 -> "polka_2_4"
                bpm <= 92 && hasOffBeatEighths -> "ballad_2_4"
                else -> "march_2_4"
            }
            "3/4" -> when {
                bpm <= 94 && hasOffBeatEighths -> "boston_3_4"
                bpm in 90..118 && avgLhOnsetsPerBar <= 3.2 && !hasOffBeatEighths -> "minuet_3_4"
                else -> "waltz_3_4"
            }
            "6/8" -> when {
                uniqueLhSlotsPerBar >= 4.5 -> "slow_rock_6_8"
                else -> "barcarolle_6_8"
            }
            "3/8" -> "valse_3_8"
            else -> when { // 4/4 and fallback
                hasOffBeatEighths && bpm in 94..136 && uniqueLhSlotsPerBar >= 5.5 -> "alberti_4_4"
                hasOffBeatEighths && bpm <= 92 && uniqueLhSlotsPerBar >= 4.0 -> "arpeggio_ballad_4_4"
                bpm <= 76 && !hasOffBeatEighths && uniqueLhSlotsPerBar >= 3.0 -> "bolero_4_4"
                bpm >= 112 && hasOffBeatEighths -> "bossa_4_4"
                bpm >= 96 && !hasOffBeatEighths -> "pop_pulse_4_4"
                else -> "pop_ballad_4_4"
            }
        }
        return candidates.firstOrNull { it.id == targetId } ?: candidates.first()
    }

    private fun keyRootPitchClass(fifths: Int, isMinor: Boolean): Int {
        val majorPc = ((fifths * 7) % 12 + 12) % 12
        return if (isMinor) (majorPc + 9) % 12 else majorPc
    }

    private fun formatKeyLabel(rootPc: Int, isMinor: Boolean, preferFlat: Boolean): String {
        val names = if (preferFlat) NOTE_NAMES_FLAT else NOTE_NAMES_SHARP
        return "${names[((rootPc % 12) + 12) % 12]} ${if (isMinor) "Minor" else "Major"}"
    }

    private fun rotateProfile(profile: DoubleArray, shift: Int): DoubleArray {
        val out = DoubleArray(12)
        for (i in 0..11) {
            out[(i + shift) % 12] = profile[i]
        }
        return out
    }

    private fun pearsonCorrelation(x: DoubleArray, y: DoubleArray): Double {
        val n = x.size
        val meanX = x.average()
        val meanY = y.average()
        var num = 0.0
        var denX = 0.0
        var denY = 0.0
        for (i in 0 until n) {
            val dx = x[i] - meanX
            val dy = y[i] - meanY
            num += dx * dy
            denX += dx * dx
            denY += dy * dy
        }
        val denom = sqrt(denX * denY)
        return if (denom <= 1e-9) 0.0 else num / denom
    }
}
