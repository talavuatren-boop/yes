package com.example.ui.tutorials

/**
 * 7 primary Home categories grouping every PIANO STUDIO module into a beginner-friendly flow.
 */
enum class TutorialCategory(
    val title: String,
    val subtitle: String,
    val colorArgb: Long
) {
    GETTING_STARTED(
        title = "Bắt đầu",
        subtitle = "Đăng nhập, điều hướng, thư viện & cài đặt",
        colorArgb = 0xFF56D89BL
    ),
    LEARN_PIANO(
        title = "Học đàn",
        subtitle = "Lộ trình 36 bài, nhạc lý, luyện ngón & Waterfall",
        colorArgb = 0xFF6BA6FFL
    ),
    CREATE_MUSIC(
        title = "Sáng tác & Studio",
        subtitle = "Keys 5 bè, Track, Piano Roll, Mixer & nhạc cụ",
        colorArgb = 0xFFDEC186L
    ),
    SHEET_MUSIC(
        title = "Sheet nhạc",
        subtitle = "Soạn thảo, sửa nốt, chuyển giọng & nhập/xuất",
        colorArgb = 0xFF64D2D6L
    ),
    CONNECT_PIANO(
        title = "Kết nối MIDI",
        subtitle = "USB/Bluetooth MIDI, Pedal & bàn phím PC",
        colorArgb = 0xFFF2B84BL
    ),
    AI_TOOLS(
        title = "Công cụ AI",
        subtitle = "Quét Sheet OMR, MIDI sang Sheet & xếp ngón",
        colorArgb = 0xFFA78BFFL
    ),
    ADVANCED(
        title = "Nâng cao",
        subtitle = "Bàn tay 3D, Sân khấu 3D, SATB & tối ưu âm thanh",
        colorArgb = 0xFFEF6C6CL
    )
}

enum class TutorialLevel(val label: String, val colorArgb: Long) {
    BEGINNER("Cơ bản", 0xFF56D89BL),
    INTERMEDIATE("Trung cấp", 0xFFF2B84BL),
    ADVANCED("Nâng cao", 0xFFEF6C6CL)
}

/**
 * Honest implementation status so tutorials never misrepresent unavailable or in-development tools.
 */
enum class TutorialAvailability(val label: String, val colorArgb: Long) {
    AVAILABLE("Hoạt động đầy đủ", 0xFF56D89BL),
    PARTIAL("Hỗ trợ một phần", 0xFFF2B84BL),
    HIDDEN_IN_UI("Đang tạm ẩn trên UI", 0xFF8E7AD6L),
    UNDER_DEVELOPMENT("Đang phát triển", 0xFFEF6C6CL)
}

enum class TutorialIllustrationType {
    HOME_LIBRARY,
    SCORE_STUDIO,
    STUDIO_KEYS,
    STUDIO_ARRANGE,
    STUDIO_PIANO_ROLL,
    STUDIO_MIXER,
    INSTRUMENTS,
    BEAT_MAKER_ROADMAP,
    MIDI_CONNECTION,
    LEARN_PIANO,
    WATERFALL_PLAYER,
    VIRTUAL_HANDS,
    STAGE_3D,
    AI_LAB,
    SETTINGS_ACCOUNT,
    IMPORT_EXPORT
}

/**
 * Identifies the exact screen/sub-tool so contextual `?` buttons and first-time walkthroughs
 * open the right tutorial directly.
 */
enum class TutorialModuleContext(
    val defaultTutorialId: String,
    val shortTitle: String,
    val walkthroughSummary: String,
    val walkthroughBullets: List<String>
) {
    HOME_LIBRARY(
        defaultTutorialId = "lib_overview",
        shortTitle = "Thư viện Home",
        walkthroughSummary = "Quản lý toàn bộ bản nhạc, tải sheet online, tạo bản nhạc mới hoặc truy cập nhanh Học đàn & Trung tâm hướng dẫn.",
        walkthroughBullets = listOf(
            "Dùng thanh tìm kiếm và nút lọc để tìm theo thể loại hoặc độ khó.",
            "Chuyển giữa My Library (trên máy) và Online Sheets (tải trực tuyến).",
            "Bấm Import để mở file .xml, .mid, .pdf, ảnh hoặc dán URL."
        )
    ),
    SCORE_STUDIO(
        defaultTutorialId = "score_overview",
        shortTitle = "Soạn Sheet (Score)",
        walkthroughSummary = "Xem bản nhạc khắc chuẩn trên giấy nhạc, sửa nốt, chuyển giọng, nghe từng tay và xuất PDF/MIDI/MusicXML.",
        walkthroughBullets = listOf(
            "Phóng to / Fit Width / Fit Page để đọc thoải mái trên mọi màn hình.",
            "Chạm vào nốt hoặc ô nhịp để chỉnh sửa cao độ, trường độ, dấu hoá.",
            "Bấm Export để lưu file .pdf, .mid hoặc .musicxml chất lượng cao."
        )
    ),
    STUDIO_HOME(
        defaultTutorialId = "studio_projects",
        shortTitle = "Dự án Studio",
        walkthroughSummary = "Tạo dự án mới, nạp file MIDI hoặc nhập trực tiếp bản nhạc đang mở vào phòng thu đa track.",
        walkthroughBullets = listOf(
            "Chạm tiêu đề trên cùng để đổi tên dự án bất kỳ lúc nào.",
            "Dự án tự động lưu cục bộ và có nút Lưu/đồng bộ thủ công."
        )
    ),
    STUDIO_KEYS(
        defaultTutorialId = "studio_keys_5roles",
        shortTitle = "Keys 5 bè (Studio)",
        walkthroughSummary = "Chơi và thu chồng cả 5 bè trực tiếp trên bàn phím sáng ngọc trai: Đệm, Melody, Bass, Vocal và Bè phụ.",
        walkthroughBullets = listOf(
            "Chọn 1 trong 5 vai trò trên thanh trên cùng — nhạc cụ và quãng tám tự chuyển phù hợp.",
            "Bấm REC Phím để ghi đè trực tiếp theo nhịp hoặc dùng 7 pad hợp âm/bass.",
            "Nút Mặt trời/Trăng giúp đổi tông bàn phím Sáng/Tối tức thì."
        )
    ),
    STUDIO_ARRANGE(
        defaultTutorialId = "studio_arrange",
        shortTitle = "Track & Timeline",
        walkthroughSummary = "Sắp xếp các track nhạc cụ, cắt/nhân đôi clip MIDI hoặc Audio và di chuyển kim phát.",
        walkthroughBullets = listOf(
            "Bấm + Track để thêm nhạc cụ mới trong 25 nhạc cụ tích hợp.",
            "Kéo clip để dời ô nhịp; bấm Sửa nốt để mở Piano Roll."
        )
    ),
    STUDIO_PIANO_ROLL(
        defaultTutorialId = "studio_piano_roll",
        shortTitle = "Piano Roll",
        walkthroughSummary = "Vẽ, kéo thả và căn nhịp nốt MIDI chi tiết theo lưới 1/1 đến 1/16T.",
        walkthroughBullets = listOf(
            "Chọn độ chia lưới (Grid) trước khi chấm nốt.",
            "Dùng nút Undo/Redo để hoàn tác thao tác chỉnh sửa."
        )
    ),
    STUDIO_MIXER(
        defaultTutorialId = "studio_mixer",
        shortTitle = "Mixer & FX",
        walkthroughSummary = "Cân bằng âm lượng, pan trái/phải, Mute/Solo và hiệu ứng Reverb, Delay, EQ, Compressor cho từng track.",
        walkthroughBullets = listOf(
            "Theo dõi thanh mức âm Master ở thanh phát phía dưới để tránh vỡ tiếng.",
            "Bấm S (Solo) để nghe riêng một nhạc cụ khi tinh chỉnh."
        )
    ),
    STUDIO_INSTRUMENTS(
        defaultTutorialId = "inst_library",
        shortTitle = "Kho Nhạc cụ",
        walkthroughSummary = "Duyệt 25 nhạc cụ thực (Grand Salamander + bộ tổng hợp DSP cho guitar, violin, kèn, trống, synth, giọng hát).",
        walkthroughBullets = listOf(
            "Lọc theo nhóm Keys, Guitar, Bass, Orchestra, Vocal, Wind, Synth, Drums.",
            "Bấm Test để nghe thử hoặc + Track để thêm ngay vào bài."
        )
    ),
    STUDIO_VOICE_SATB(
        defaultTutorialId = "studio_voice_satb",
        shortTitle = "Vocal & SATB",
        walkthroughSummary = "Xử lý bản thu giọng hát thật bằng bộ lọc Vocal và tạo nhanh hợp xướng 4 bè SATB + Piano.",
        walkthroughBullets = listOf(
            "Dùng bộ lọc để làm sạch tạp âm bản thu mic trên máy.",
            "Tạo nhanh tiến trình 4 bè Soprano/Alto/Tenor/Bass chỉ với 1 chạm."
        )
    ),
    STUDIO_EXPORT(
        defaultTutorialId = "io_export_studio",
        shortTitle = "Xuất file Studio",
        walkthroughSummary = "Xuất nhạc sang WAV stereo lossless, MIDI, MusicXML, file dự án JSON hoặc gửi thẳng sang Score/Play/Learn/3D.",
        walkthroughBullets = listOf(
            "WAV là file âm thanh không nén render trực tiếp trên máy.",
            "Gửi bài sang chế độ Learn hoặc 3D Stage để tập & trình diễn ngay."
        )
    ),
    LEARN_PIANO(
        defaultTutorialId = "learn_curriculum",
        shortTitle = "Học đàn (Learn)",
        walkthroughSummary = "Lộ trình 36 bài từ cơ bản đến nâng cao kết hợp Sheet to, bàn phím Waterfall không vướng tay và bài tập nhạc lý.",
        walkthroughBullets = listOf(
            "Chọn Lộ trình (36 Bài) hoặc Tự chọn bài từ thư viện.",
            "Chuyển linh hoạt giữa Song song, Sheet to và Waterfall.",
            "Làm bài tập Đọc nốt, Nghỉ/Nhịp và Nhạc lý bằng chính phím đàn."
        )
    ),
    WATERFALL_PLAYER(
        defaultTutorialId = "waterfall_overview",
        shortTitle = "Waterfall Play",
        walkthroughSummary = "Luyện tập với nốt rơi phân màu Tay phải (Vàng) / Tay trái (Xanh), tốc độ, lặp A-B và bàn phím MIDI.",
        walkthroughBullets = listOf(
            "Dùng nút lọc tay để tập riêng Tay phải hoặc Tay trái.",
            "Cắm đàn MIDI USB/BT để tự động nhận diện nốt khi tập."
        )
    ),
    VIRTUAL_HANDS(
        defaultTutorialId = "hands_3d",
        shortTitle = "Bàn tay ảo 3D",
        walkthroughSummary = "Quan sát ngón tay 1–5 chính xác trên phím đàn theo góc xoay 3D tự do hoặc chế độ 2D.",
        walkthroughBullets = listOf(
            "Kéo tay để xoay góc nhìn camera và phóng to/thu nhỏ.",
            "Đổi chất liệu tay 3D và bật/tắt số ngón trong Cài đặt."
        )
    ),
    STAGE_3D(
        defaultTutorialId = "stage_3d",
        shortTitle = "Sân khấu 3D",
        walkthroughSummary = "Trình diễn bản nhạc trên sân khấu 3D với nghệ sĩ và khán giả GLB thực.",
        walkthroughBullets = listOf(
            "Kéo xoay camera, chụm 2 ngón zoom và chọn góc máy preset.",
            "Chuyển đổi giữa các tab Piano, Pianist, Camera, Stage và Hands."
        )
    ),
    AI_LAB(
        defaultTutorialId = "ai_overview",
        shortTitle = "AI Music Lab",
        walkthroughSummary = "Nhận diện sheet OMR từ PDF/ảnh, chuyển MIDI sang Sheet, kiểm tra nốt nghi ngờ, xếp ngón & hòa âm tự động.",
        walkthroughBullets = listOf(
            "Tính năng PDF/ảnh OMR và MIDI sang Sheet hoạt động ngay trên máy.",
            "Một số công cụ Audio/Video/Camera hiện đang tạm ẩn trên giao diện."
        )
    ),
    ACCOUNT_PLANS(
        defaultTutorialId = "start_account",
        shortTitle = "Tài khoản & Gói",
        walkthroughSummary = "Dùng chế độ Khách miễn phí hoặc đăng nhập Google để sao lưu Cloud Vault và xem quyền lợi các gói.",
        walkthroughBullets = listOf(
            "Guest Mode dùng ngay toàn bộ tính năng cục bộ không cần đăng nhập.",
            "Đăng nhập Google để đồng bộ bản nhạc lên Cloud Vault."
        )
    ),
    APPEARANCE_SETTINGS(
        defaultTutorialId = "settings_appearance",
        shortTitle = "Giao diện & Cài đặt",
        walkthroughSummary = "Đổi phong cách Luxury Noir / Falling Note, sáng/tối tự động, ảnh nền sân khấu, độ mờ và hiệu ứng hạt.",
        walkthroughBullets = listOf(
            "Chọn GUI Mode để thay đổi diện mạo toàn ứng dụng.",
            "Tuỳ chỉnh độ mờ ảnh nền, độ rõ phím và bật/tắt khoá ngang Waterfall."
        )
    )
}

data class TutorialStep(
    val title: String,
    val detail: String,
    val tip: String? = null
)

data class FaqItem(
    val id: String,
    val category: TutorialCategory,
    val question: String,
    val answer: String
)

data class TutorialArticle(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: TutorialCategory,
    val subcategory: String,
    val level: TutorialLevel,
    val availability: TutorialAvailability = TutorialAvailability.AVAILABLE,
    val availabilityNote: String? = null,
    val estimatedMinutes: Int = 3,
    val summary: String,
    val steps: List<TutorialStep>,
    val interactivePrompts: List<String> = emptyList(),
    val commonMistakes: List<String> = emptyList(),
    val troubleshooting: List<String> = emptyList(),
    val relatedIds: List<String> = emptyList(),
    val illustration: TutorialIllustrationType,
    val contextTag: TutorialModuleContext? = null,
    val targetNavKey: String? = null, // "home", "score", "learn", "play", "hands", "3d", "studio", "ai", "account", "appearance"
    val keywords: List<String> = emptyList(),
    val videoNote: String = "Video MP4 chưa đóng gói sẵn offline — bạn có thể xem Walkthrough tương tác từng bước ngay bên dưới."
)
