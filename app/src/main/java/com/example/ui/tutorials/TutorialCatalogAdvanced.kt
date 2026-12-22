package com.example.ui.tutorials

/**
 * Modules 7–13: MIDI Connection, Learn Piano & Player, Waterfall, Virtual Hands,
 * 3D Performance Stage, AI Music Lab, Settings & Account, Import & Export + FAQ list.
 */
internal val advancedTutorials: List<TutorialArticle> = listOf(
    // ── 7. MIDI CONNECTION ─────────────────────────────────────────────────
    TutorialArticle(
        id = "midi_setup",
        title = "Kết nối MIDI Toàn cục (USB & Bluetooth)",
        subtitle = "Quản lý dùng chung cho Learn, Waterfall & Studio, hỗ trợ thu MIDI trực tiếp",
        category = TutorialCategory.CONNECT_PIANO,
        subcategory = "MIDI Phần cứng",
        level = TutorialLevel.BEGINNER,
        availability = TutorialAvailability.AVAILABLE,
        availabilityNote = "Sử dụng Android MidiManager thật: tự phát hiện thiết bị USB MIDI và Bluetooth MIDI đã ghép đôi qua hệ thống, hỗ trợ Connect/Disconnect/Reconnect, Velocity 1–127, Pedal CC64 và ghi nốt trực tiếp vào track Studio. Không bao giờ giả lập kết nối MIDI.",
        estimatedMinutes = 4,
        summary = "Quản lý kết nối đàn điện / MIDI controller dùng chung toàn ứng dụng qua nút MIDI trong Studio hoặc Menu Thêm, đánh giá nốt thật trong Learn/Waterfall và ghi trực tiếp vào clip MIDI.",
        steps = listOf(
            TutorialStep("Mở Trình quản lý MIDI Toàn cục", "Bấm nút MIDI trên thanh đầu Studio hoặc vào Thêm → Kết nối MIDI Toàn cục."),
            TutorialStep("Kết nối USB MIDI hoặc Bluetooth đã ghép đôi", "Cắm cáp USB-OTG hoặc ghép đôi BLE MIDI trong cài đặt Android rồi bấm làm mới để thấy thiết bị thật."),
            TutorialStep("Theo dõi tín hiệu trực tiếp", "Bảng trạng thái hiển thị Note On/Off, Velocity và Pedal Sustain CC64 theo thời gian thực khi bạn nhấn phím đàn."),
            TutorialStep("Thu MIDI vào Studio", "Trong Production Studio, chọn track cần ghi rồi bấm nút tròn đỏ (Thu MIDI) trên thanh Transport để ghi nốt thật vào clip.")
        ),
        interactivePrompts = listOf(
            "Mở nút MIDI trên thanh đầu Studio để quét thiết bị.",
            "Thử bật nút Thu MIDI nếu bạn đang cắm bàn phím thật."
        ),
        commonMistakes = listOf("Quên bật chế độ MIDI / OTG trên điện thoại hoặc dùng cáp chỉ sạc không truyền dữ liệu."),
        troubleshooting = listOf(
            "Không nhận đàn USB: rút cắm lại cáp OTG, tắt/bật nguồn đàn rồi bấm nút làm mới trong bảng MIDI.",
            "Bluetooth MIDI bị trễ tiếng: ưu tiên dùng cáp USB để đạt độ trễ thấp nhất khi tập nhịp."
        ),
        relatedIds = listOf("waterfall_overview", "learn_curriculum", "hands_3d"),
        illustration = TutorialIllustrationType.MIDI_CONNECTION,
        targetNavKey = "play",
        keywords = listOf("midi", "usb", "bluetooth", "otg", "pedal", "sustain", "cc64", "thu midi", "global midi")
    ),

    // ── 8. LEARN PIANO & PIANO PLAYER ──────────────────────────────────────
    TutorialArticle(
        id = "learn_curriculum",
        title = "Học đàn — Lộ trình 36 Bài & Tự chọn bài",
        subtitle = "Nhạc lý, luyện ngón cơ bản/nâng cao & bài tập thực hành",
        category = TutorialCategory.LEARN_PIANO,
        subcategory = "Lộ trình Học",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 5,
        summary = "Sử dụng chế độ Học đàn (Learn) với 36 bài học có cấu trúc từ con số 0 đến tác phẩm cổ điển, hoặc chọn bất kỳ bài nào trong thư viện.",
        steps = listOf(
            TutorialStep("Chọn lộ trình hoặc tự chọn bài", "Mở More → Học đàn (Learn). Chọn tab Lộ trình (36 Bài) để học lần lượt từ Lesson 1 (nhạc lý, luyện ngón, Ode to Joy, bài nâng cao...) hoặc Tự chọn bài để tập bản nhạc bạn thích."),
            TutorialStep("Chọn bố cục thoải mái nhất", "Chuyển linh hoạt giữa Song song (Sheet to + phím Waterfall không vướng tay), Sheet to (đọc bản nhạc lớn) hoặc Waterfall."),
            TutorialStep("Chế độ Wait-for-Note", "Hệ thống chờ bạn bấm đúng nốt hoặc hợp âm hiện tại (hướng dẫn tay trái/phải và số ngón gợi ý). Có thể lọc tập riêng Tay phải, Tay trái hoặc Cả hai tay."),
            TutorialStep("Bài tập Nghỉ, Nhịp & Nhạc lý", "Dùng các tab bài tập để luyện nhận diện dấu lặng, gõ nhịp theo Metronome và trả lời câu hỏi đọc khuông khóa Sol/Fa, quãng, hợp âm bằng chính phím đàn!"),
            TutorialStep("Theo dõi tiến độ & sang bài mới", "Hoàn thành bài sẽ tự lưu dấu tick xanh cục bộ. Bấm Bài tiếp để đi tiếp lộ trình 36 bài.")
        ),
        interactivePrompts = listOf(
            "Vào More → Học đàn.",
            "Chọn Bài 1 trong Lộ trình (36 Bài) hoặc chọn 1 bài dễ như Ode to Joy.",
            "Thử chuyển giữa chế độ Song song và Sheet to."
        ),
        commonMistakes = listOf("Tập quá nhanh cả hai tay ngay từ đầu — hãy dùng bộ lọc từng tay và giảm tốc độ trước."),
        troubleshooting = listOf("Không thấy bàn phím đủ rộng: bấm nút đổi quãng tám (2 Q.8 / 3 Q.8 / 4 Q.8) ngay trên bàn phím học."),
        relatedIds = listOf("learn_theory", "waterfall_overview", "midi_setup"),
        illustration = TutorialIllustrationType.LEARN_PIANO,
        contextTag = TutorialModuleContext.LEARN_PIANO,
        targetNavKey = "learn",
        keywords = listOf("learn", "hoc dan", "lesson", "36 bai", "lo trinh", "ode to joy", "wait for note", "luyen ngon")
    ),
    TutorialArticle(
        id = "learn_theory",
        title = "Bài tập Nhạc lý, Dấu lặng & Nhịp",
        subtitle = "Đọc nốt, trường độ, số chỉ nhịp, quãng & hợp âm",
        category = TutorialCategory.LEARN_PIANO,
        subcategory = "Nhạc lý",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 4,
        summary = "Rèn nền tảng đọc sheet vững chắc qua các bài tập tương tác trực tiếp ngay trong chế độ Học đàn.",
        steps = listOf(
            TutorialStep("Luyện dấu lặng & nhịp", "Chọn tab Nghỉ/Nhịp trong Learn để học cách giữ im lặng đúng trường độ và bấm theo đèn đếm nhịp."),
            TutorialStep("Quiz nhạc lý bằng phím đàn", "Đọc câu hỏi về tên nốt khóa Sol/Fa, quãng hay hợp âm rồi bấm thẳng đáp án lên bàn phím piano bên dưới."),
            TutorialStep("Ôn lại gợi ý ngay khi sai", "Bật nút Gợi ý (Hints) để hiện tên nốt và tay đánh giúp bạn làm quen nhanh hơn.")
        ),
        interactivePrompts = listOf(
            "Mở Learn và chọn một bài nhạc lý đầu tiên.",
            "Trả lời câu hỏi bằng cách chạm phím trên bàn phím."
        ),
        commonMistakes = listOf("Bỏ qua dấu lặng và bấm nối liền tất cả nốt — hãy lắng nghe nhịp gõ đều."),
        troubleshooting = listOf("Nếu thấy nốt quá nhỏ: chuyển sang bố cục Sheet to để khuông nhạc phóng lớn gấp đôi."),
        relatedIds = listOf("learn_curriculum", "score_editing"),
        illustration = TutorialIllustrationType.LEARN_PIANO,
        targetNavKey = "learn",
        keywords = listOf("nhac ly", "theory", "dau lang", "nhip", "rhythm", "quang", "hop am", "khoa sol", "khoa fa")
    ),

    // ── 9. WATERFALL ───────────────────────────────────────────────────────
    TutorialArticle(
        id = "waterfall_overview",
        title = "Waterfall Player — Nốt rơi, tốc độ & lặp A-B",
        subtitle = "Tập luyện trực quan với nền tùy biến và xoay ngang",
        category = TutorialCategory.LEARN_PIANO,
        subcategory = "Waterfall",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 4,
        summary = "Theo dõi nốt rơi phân màu Tay phải (Vàng) / Tay trái (Xanh), tùy chỉnh tốc độ, lặp đoạn A-B và làm đẹp phông nền theo sở thích.",
        steps = listOf(
            TutorialStep("Mở bài hát trong Waterfall", "Từ Home chọn nút Play trên thẻ bài, hoặc mở tab Play ở thanh dưới cùng."),
            TutorialStep("Điều chỉnh tốc độ & lặp A-B", "Dùng thanh điều khiển phát để giảm tốc độ khi mới tập khó, và mở hộp thoại Loop để lặp riêng một đoạn ô nhịp khó."),
            TutorialStep("Lọc tay & Bàn đạp Sustain", "Bật riêng Tay phải / Tay trái / Cả hai. Quan sát và thử bàn đạp Sustain Console ở phía dưới."),
            TutorialStep("Xoay ngang & Hình nền nghệ thuật", "Mở Cài đặt Giao diện (biểu tượng Tune) để bật/tắt khoá ngang Waterfall, chọn GUI Luxury Noir / Falling Note, thêm ảnh nền cá nhân, chỉnh độ mờ (blur), độ trong suốt (opacity) và hiệu ứng hạt sáng."),
            TutorialStep("Phóng to tối đa", "Nhấn biểu tượng Toàn màn hình (Focus Mode) để ẩn toàn bộ thanh thừa khi luyện tập.")
        ),
        interactivePrompts = listOf(
            "Mở tab Play và chọn lặp đoạn A-B từ ô nhịp 1 đến 4.",
            "Mở Cài đặt Giao diện để thử đổi sang chế độ Falling Note."
        ),
        commonMistakes = listOf("Quên bật lại cả hai tay sau khi tập xong một tay."),
        troubleshooting = listOf(
            "Không xoay ngang tự động: kiểm tra công tắc khoá ngang Waterfall trong Appearance Settings.",
            "Âm thanh đàn chưa tải xong: bấm nút Retry bên cạnh thông báo Sample Load Status."
        ),
        relatedIds = listOf("midi_setup", "settings_appearance", "hands_3d"),
        illustration = TutorialIllustrationType.WATERFALL_PLAYER,
        contextTag = TutorialModuleContext.WATERFALL_PLAYER,
        targetNavKey = "play",
        keywords = listOf("waterfall", "not roi", "landscape", "toc do", "loop", "blur", "opacity", "particles", "background")
    ),

    // ── 10. VIRTUAL HANDS ──────────────────────────────────────────────────
    TutorialArticle(
        id = "hands_3d",
        title = "Bàn tay ảo 3D (Virtual Hands) & Số ngón 1–5",
        subtitle = "Xoay góc camera, đổi chất liệu tay & kiểm tra thế bấm",
        category = TutorialCategory.ADVANCED,
        subcategory = "Mô phỏng 3D",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 4,
        summary = "Quan sát chuyển động hai bàn tay 3D theo thời gian thực khi chơi hợp âm, rải nốt và bắt chéo tay.",
        steps = listOf(
            TutorialStep("Mở Virtual Hands", "Chọn More → Hands (trên tablet/PC bấm mục Hands ở thanh trái)."),
            TutorialStep("Chế độ 3D / 2D & Góc nhìn", "Vuốt màn hình để xoay góc pitch/yaw camera và zoom gần để soi kỹ từng khớp ngón."),
            TutorialStep("Bật số ngón & Waterfall", "Trong bảng cài đặt, bật/tắt số ngón tay 1–5 (1 = Ngón cái, 5 = Ngón út), lớp phủ nốt rơi Waterfall và chọn phạm vi phím (ví dụ 49 phím)."),
            TutorialStep("Đổi phong cách tay 3D", "Chọn chất liệu tay Studio 3D, Noel Festive, Noir Silk hoặc Crystal 3D theo sở thích.")
        ),
        interactivePrompts = listOf(
            "Mở Hands, nhấn Play và xoay nhẹ góc camera để nhìn từ trên xuống.",
            "Thử bật/tắt số ngón tay 1–5 trong menu Settings."
        ),
        commonMistakes = listOf("Để phạm vi bàn phím quá hẹp khiến nốt cao/thấp chạy ra ngoài khung hình."),
        troubleshooting = listOf("Máy cấu hình thấp hơi giật ở 3D: chuyển sang chế độ 2D hoặc tắt hiệu ứng hạt trong Cài đặt Giao diện."),
        relatedIds = listOf("stage_3d", "waterfall_overview", "settings_appearance"),
        illustration = TutorialIllustrationType.VIRTUAL_HANDS,
        contextTag = TutorialModuleContext.VIRTUAL_HANDS,
        targetNavKey = "hands",
        keywords = listOf("hands", "ban tay", "3d", "fingering", "so ngon", "arpeggio", "hand crossing", "skin")
    ),

    // ── 11. 3D PERFORMANCE STAGE ───────────────────────────────────────────
    TutorialArticle(
        id = "stage_3d",
        title = "Sân khấu 3D Performance Studio",
        subtitle = "Nghệ sĩ & khán giả GLB thực, camera preset & ánh sáng",
        category = TutorialCategory.ADVANCED,
        subcategory = "Mô phỏng 3D",
        level = TutorialLevel.ADVANCED,
        estimatedMinutes = 4,
        summary = "Biến bản nhạc hoặc file MIDI của bạn thành buổi hoà nhạc 3D sống động với nhân vật GLB có trang phục/tóc 3D và khán giả ngồi theo hàng.",
        steps = listOf(
            TutorialStep("Mở Sân khấu 3D", "Chọn More → 3D (hoặc gửi thẳng dự án từ Studio → Xuất file → 3D Stage)."),
            TutorialStep("Điều khiển Camera", "Kéo 1 ngón để xoay góc nhìn quanh cây grand piano, chụm 2 ngón để zoom, hoặc chọn nhanh góc quay preset ở tab Camera."),
            TutorialStep("5 tab tuỳ chỉnh sân khấu", "Mở bảng Settings với 5 tab: Piano · Pianist · Camera · Stage (chọn Concert Hall / khán phòng) · Hands (kiểm tra gán tay trái/phải)."),
            TutorialStep("Import MIDI trực tiếp", "Nút Import MIDI trong sân khấu cho phép nạp nhanh bài biểu diễn mới.")
        ),
        interactivePrompts = listOf(
            "Mở 3D Stage và chuyển góc nhìn sang tab Camera.",
            "Thử đổi không gian biểu diễn trong tab Stage."
        ),
        commonMistakes = listOf("Không thấy nghệ sĩ chuyển động vì bản nhạc đang ở trạng thái Pause — hãy bấm Play."),
        troubleshooting = listOf("Tải cảnh lần đầu mất vài giây để nạp mô hình GLB — vui lòng đợi hiển thị ổn định trước khi xoay nhanh."),
        relatedIds = listOf("hands_3d", "studio_projects"),
        illustration = TutorialIllustrationType.STAGE_3D,
        contextTag = TutorialModuleContext.STAGE_3D,
        targetNavKey = "3d",
        keywords = listOf("3d", "stage", "san khau", "concert hall", "pianist", "glb", "camera")
    ),

    // ── 12. AI MUSIC LAB ───────────────────────────────────────────────────
    TutorialArticle(
        id = "ai_overview",
        title = "Tổng quan AI Music Lab & Live Mic → Sheet → MIDI",
        subtitle = "Quét Sheet OMR, MIDI/Audio/Video sang Sheet & thu Mic thời gian thực",
        category = TutorialCategory.AI_TOOLS,
        subcategory = "AI Lab",
        level = TutorialLevel.INTERMEDIATE,
        availability = TutorialAvailability.AVAILABLE,
        estimatedMinutes = 4,
        summary = "Tất cả công cụ đã mở khóa: PDF OMR, MIDI sang Sheet, Audio/Video sang Sheet, và Live Mic → Sheet → MIDI dùng AudioRecord FFT thời gian thực (ưu tiên bàn phím MIDI thật khi đang kết nối).",
        steps = listOf(
            TutorialStep("Mở AI Music Lab", "Chọn Thêm → AI Music Lab."),
            TutorialStep("Chọn nguồn đầu vào", "Import PDF/ảnh OMR, Import MIDI, Audio → Sheet, Video → Sheet hoặc dùng khung Live Mic → Sheet → MIDI."),
            TutorialStep("Live Mic thời gian thực", "Bấm Bắt đầu nghe (cần cấp quyền Microphone), xem hợp âm, nốt Bass/Melody, độ tin cậy (%) và bấm Tạm dừng / Tiếp tục / Dừng bất kỳ lúc nào."),
            TutorialStep("Chuyển thành Sheet & xuất MIDI", "Bấm Mở thành Sheet để đưa nốt vào Score Studio, sau đó chỉnh sửa, luyện tập hoặc xuất file MIDI / PDF / MusicXML.")
        ),
        interactivePrompts = listOf(
            "Thử Live Mic với một giai điệu đơn giản trên đàn thật hoặc ngân nga giọng hát.",
            "Kết nối đàn MIDI để AI Lab ưu tiên dữ liệu MIDI chính xác 100%."
        ),
        commonMistakes = listOf("Thu mic trong môi trường quá ồn khiến độ tin cậy thấp và nhiều nốt bị đánh dấu chưa chắc chắn."),
        troubleshooting = listOf("OMR báo Offline: bạn vẫn dùng được bộ On-Device Studio AI và Live Mic chạy ngoại tuyến mà không cần server."),
        relatedIds = listOf("ai_omr_pdf", "ai_midi_sheet", "lib_online_import"),
        illustration = TutorialIllustrationType.AI_LAB,
        contextTag = TutorialModuleContext.AI_LAB,
        targetNavKey = "ai",
        keywords = listOf("ai", "omr", "midi to sheet", "audio to sheet", "video to sheet", "live mic", "arrangement", "fingering")
    ),
    TutorialArticle(
        id = "ai_omr_pdf",
        title = "PDF / Ảnh sang Sheet (OMR) & Kiểm tra nốt",
        subtitle = "Chuyển bản nhạc scan thành nốt nhạc chơi được",
        category = TutorialCategory.AI_TOOLS,
        subcategory = "Nhận diện Sheet",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 4,
        summary = "Quy trình quét PDF/ảnh chụp sheet nhạc sang định dạng MusicXML/MIDI có thể phát và chỉnh sửa trong ứng dụng.",
        steps = listOf(
            TutorialStep("Chọn file PDF hoặc ảnh rõ nét", "Trong AI Lab hoặc từ Home Import, chọn file PDF/ảnh sheet nhạc thẳng, đủ sáng và không bị mờ."),
            TutorialStep("Chạy nhận diện OMR", "Bộ xử lý cục bộ sẽ khử nghiêng, tách khuông nhạc, nhận diện nốt, dấu hoá và nhịp (có thể cấu hình thêm Multi-Engine backend nếu có)."),
            TutorialStep("Kiểm tra nốt nghi ngờ (Uncertain Issues)", "Rà qua danh sách nốt độ tin cậy thấp để xác nhận giữ nguyên hoặc sửa lại trong Score Studio."),
            TutorialStep("Lưu & luyện tập", "Xuất bản nhạc sạch sang .musicxml/.pdf hoặc mở ngay trong Learn/Waterfall.")
        ),
        interactivePrompts = listOf(
            "Chọn một ảnh hoặc PDF sheet rõ nét trong AI Lab.",
            "Xác nhận các nốt nghi ngờ trước khi xuất file."
        ),
        commonMistakes = listOf("Chụp ảnh nghiêng hoặc bóng đèn che khuông nhạc làm sai dấu hoá và trường độ."),
        troubleshooting = listOf("Kết quả thiếu dấu hoá: kiểm tra lại chất lượng ảnh gốc (nên >= 1200px) và xác nhận hoá biểu đầu dòng."),
        relatedIds = listOf("ai_overview", "score_editing", "io_formats"),
        illustration = TutorialIllustrationType.AI_LAB,
        targetNavKey = "ai",
        keywords = listOf("omr", "pdf", "image", "anh", "scan", "accidental", "dau hoa")
    ),
    TutorialArticle(
        id = "ai_midi_sheet",
        title = "MIDI sang Sheet & Tự động xếp ngón / hòa âm",
        subtitle = "Tách tay trái/phải, thêm số ngón 1–5 và pedal",
        category = TutorialCategory.AI_TOOLS,
        subcategory = "Phân tích MIDI",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 3,
        summary = "Biến file MIDI có sẵn thành bản nhạc đẹp mắt kèm gợi ý số ngón tay, pedal ngân và bản phối hai tay tự động.",
        steps = listOf(
            TutorialStep("Chọn file MIDI", "Trong AI Lab bấm công cụ nhập MIDI sang Sheet và chọn file .mid/.midi."),
            TutorialStep("Xem báo cáo phân tích", "Ứng dụng ước lượng giọng (key), nhịp, tốc độ BPM, tiến trình hợp âm và độ khó."),
            TutorialStep("Áp dụng Xếp ngón / Pedal / Arrangement", "Dùng các nút AI Fingering, AI Pedal hoặc Auto Arrangement để hoàn thiện bản nhạc cho việc luyện tập.")
        ),
        interactivePrompts = listOf(
            "Mở AI Lab và nạp 1 file .mid từ máy.",
            "Bấm Apply AI Fingering để thêm gợi ý ngón tay."
        ),
        commonMistakes = listOf("Kỳ vọng file MIDI trống hoặc quá nhiều nhạc cụ tạp sẽ tự ra sheet piano hoàn chỉnh mà không cần chọn track piano."),
        troubleshooting = listOf("Nếu phân chia tay trái/phải chưa ưng ý: mở 3D Stage → tab Hands để ghi đè tay đánh thủ công."),
        relatedIds = listOf("ai_overview", "hands_3d", "score_export"),
        illustration = TutorialIllustrationType.AI_LAB,
        targetNavKey = "ai",
        keywords = listOf("midi to sheet", "fingering", "pedal", "arrangement", "phan tich")
    ),

    // ── 13. SETTINGS, APPEARANCE & IMPORT/EXPORT ───────────────────────────
    TutorialArticle(
        id = "settings_appearance",
        title = "Giao diện, Phông nền, Độ mờ & Cài đặt hiển thị",
        subtitle = "Luxury Noir / Falling Note, Light/Dark & ảnh nền tùy chỉnh",
        category = TutorialCategory.GETTING_STARTED,
        subcategory = "Cài đặt",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 3,
        summary = "Cá nhân hoá toàn bộ diện mạo PIANO STUDIO từ bảng màu, chế độ sáng/tối, ảnh nền, hiệu ứng hạt đến khoá xoay ngang Waterfall.",
        steps = listOf(
            TutorialStep("Mở Cài đặt Giao diện", "Chạm nút biểu tượng thanh trượt (Tune) cạnh nút Tài khoản trên đầu màn hình Home, hoặc nút Settings trong Waterfall/Hands."),
            TutorialStep("Chọn Workspace GUI Mode", "Chuyển giữa Luxury Noir (tối sang trọng vàng champagne) và Falling Note (sáng giấy ngà sắc nét)."),
            TutorialStep("Chế độ Sáng / Tối / Tự động", "Chọn Auto (theo hệ thống), Dark hoặc Light."),
            TutorialStep("Ảnh nền, Blur, Opacity & Hạt", "Chọn preset sân khấu hoặc Pick Image từ Photo Picker (không cần cấp quyền bộ nhớ!), chỉnh độ mờ (blur), độ trong suốt và bật/tắt hạt sáng.")
        ),
        interactivePrompts = listOf(
            "Bấm nút Tune ở đầu Home để mở Appearance Settings.",
            "Thử chuyển giữa Luxury Noir và Falling Note."
        ),
        commonMistakes = listOf("Tưởng phải cấp quyền đọc toàn bộ ảnh — ứng dụng dùng Android Photo Picker bảo mật nên chọn ảnh trực tiếp."),
        troubleshooting = listOf("Nền quá rối làm khó nhìn nốt: kéo tăng thanh Blur hoặc giảm độ đậm ảnh nền."),
        relatedIds = listOf("start_account", "waterfall_overview", "start_navigation"),
        illustration = TutorialIllustrationType.SETTINGS_ACCOUNT,
        contextTag = TutorialModuleContext.APPEARANCE_SETTINGS,
        targetNavKey = "appearance",
        keywords = listOf("settings", "cai dat", "appearance", "theme", "light", "dark", "blur", "opacity", "background", "wallpaper")
    ),
    TutorialArticle(
        id = "io_formats",
        title = "Định dạng hỗ trợ Nhập & Xuất (Import / Export)",
        subtitle = "Bảng tương thích MusicXML, MIDI, PDF, WAV, JSON & MP3",
        category = TutorialCategory.SHEET_MUSIC,
        subcategory = "Nhập & Xuất",
        level = TutorialLevel.BEGINNER,
        availability = TutorialAvailability.PARTIAL,
        availabilityNote = "Hỗ trợ đầy đủ MusicXML, MIDI, PDF, WAV lossless và JSON dự án. Xuất MP3 hiện chưa được đóng gói sẵn (cần bộ mã hoá LAME/FFmpeg ngoài).",
        estimatedMinutes = 3,
        summary = "Tra cứu nhanh loại file nào có thể mở vào PIANO STUDIO và loại file nào có thể xuất ra để chia sẻ hoặc in ấn.",
        steps = listOf(
            TutorialStep("Định dạng Nhập (Import)", "• .musicxml / .mxl / .xml: Giữ đầy đủ nốt, nhịp, hoá biểu, lời, ngón tay.\n• .mid / .midi: Nhập nhanh nốt & tempo vào Library, AI Lab hoặc Studio.\n• .pdf & Ảnh (JPG/PNG): Mở trình xem Reference Viewer và chạy OMR chuyển thành nốt."),
            TutorialStep("Định dạng Xuất từ Score Studio", "• .pdf: Bản in sắc nét.\n• .mid: Dùng cho DAW khác.\n• .musicxml: Trao đổi với MuseScore/Dorico/Finale."),
            TutorialStep("Định dạng Xuất từ Production Studio", "• .wav: Âm thanh stereo không nén render trực tiếp trên máy.\n• .mid / .musicxml / .pianostudio.json (sao lưu toàn bộ dự án đa track).")
        ),
        interactivePrompts = listOf(
            "Thử xuất dự án Studio thành .pianostudio.json để sao lưu an toàn.",
            "Xuất file .wav khi bạn muốn gửi bản nghe hoàn chỉnh cho bạn bè."
        ),
        commonMistakes = listOf("Tìm tuỳ chọn xuất .mp3 — hiện chỉ hỗ trợ WAV lossless trực tiếp trên thiết bị."),
        troubleshooting = listOf("File .mid mở lên không thấy đúng khoá nhạc: mở Score Studio để kiểm tra hoá biểu và chia tay."),
        relatedIds = listOf("score_export", "io_export_studio", "lib_online_import"),
        illustration = TutorialIllustrationType.IMPORT_EXPORT,
        targetNavKey = "home",
        keywords = listOf("format", "dinh dang", "import", "export", "wav", "mp3", "json", "xml", "mid", "pdf")
    ),
    TutorialArticle(
        id = "io_export_studio",
        title = "Xuất file WAV & Gửi bài sang Learn / Play / 3D",
        subtitle = "Kết nối mượt mà giữa Studio và mọi chế độ trong app",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Nhập & Xuất",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 2,
        summary = "Hoàn thiện dự án trong Studio rồi xuất thành file âm thanh chất lượng cao hoặc gửi thẳng sang chế độ Học đàn, Waterfall và Sân khấu 3D.",
        steps = listOf(
            TutorialStep("Mở mục Xuất file", "Trong Studio, bấm Thêm ▾ → Xuất file / Gửi mode."),
            TutorialStep("Gửi sang chế độ khác", "Chạm Score, Play, Hands, 3D Stage hoặc Send to Learn Mode (Học đàn) để tập và trình diễn ngay chính bài bạn vừa sáng tác!"),
            TutorialStep("Xuất file âm thanh & dữ liệu", "Chọn Export Stereo WAV (.wav), Standard MIDI (.mid), MusicXML hoặc Project File (.json).")
        ),
        interactivePrompts = listOf(
            "Mở Thêm ▾ → Xuất file trong Studio.",
            "Nhấn Send to Learn Mode để tập thử chính giai điệu bạn vừa ghi."
        ),
        commonMistakes = listOf("Quên bỏ nút Solo trên 1 track trước khi xuất WAV làm mất tiếng các track còn lại."),
        troubleshooting = listOf("Quá trình xuất WAV mất vài giây với bài dài — hãy giữ màn hình mở cho đến khi hiện thông báo hoàn tất."),
        relatedIds = listOf("studio_mixer", "io_formats", "stage_3d"),
        illustration = TutorialIllustrationType.IMPORT_EXPORT,
        contextTag = TutorialModuleContext.STUDIO_EXPORT,
        targetNavKey = "studio",
        keywords = listOf("wav", "export", "studio", "send", "learn", "3d", "json")
    )
)

internal val studioFaqItems: List<FaqItem> = listOf(
    FaqItem(
        id = "faq_guest",
        category = TutorialCategory.GETTING_STARTED,
        question = "Tôi có bắt buộc phải đăng nhập Google mới dùng được app không?",
        answer = "Không. Chế độ Khách (Guest Mode) cho phép dùng toàn bộ thư viện trên máy, Score, Learn 36 bài, Waterfall, Hands 3D, 3D Stage và Studio. Bạn chỉ cần đăng nhập Google khi muốn sao lưu bản nhạc lên Cloud Vault."
    ),
    FaqItem(
        id = "faq_midi_no_sound",
        category = TutorialCategory.CONNECT_PIANO,
        question = "Cắm đàn MIDI vào điện thoại nhưng không thấy kêu hoặc không nhận phím?",
        answer = "Kiểm tra cáp OTG có hỗ trợ truyền dữ liệu không (nhiều cáp sạc rẻ không truyền MIDI), bật nguồn đàn trước khi mở app, rồi vào màn hình Play để kiểm tra huy hiệu thiết bị MIDI. Với Bluetooth MIDI, hãy ghép nối qua cài đặt Android trước."
    ),
    FaqItem(
        id = "faq_beat_maker",
        category = TutorialCategory.CREATE_MUSIC,
        question = "Ứng dụng đã có Beat Maker / Step Sequencer / nạp SoundFont .sf2 chưa?",
        answer = "Chưa có giao diện Step Sequencer/Beat Maker riêng hoặc trình nhập .sf2/.sfz ngoài (hiện ở trạng thái đang phát triển). Tuy nhiên bạn vẫn tạo nhịp trống đầy đủ bằng track Acoustic Drum Kit trong Studio → Piano Roll và dùng 25 nhạc cụ tích hợp sẵn."
    ),
    FaqItem(
        id = "faq_ai_audio_video",
        category = TutorialCategory.AI_TOOLS,
        question = "Tại sao tôi không thấy nút chuyển Video hoặc Audio sang Sheet trong AI Lab?",
        answer = "Hiện các nút Import Audio, Video, Camera & Live Audio đang tạm ẩn trên giao diện AI Music Lab (cờ tính năng tạm tắt). Các công cụ PDF/ảnh OMR, MIDI sang Sheet, Xếp ngón, Pedal và Auto Arrangement vẫn hoạt động đầy đủ."
    ),
    FaqItem(
        id = "faq_mp3",
        category = TutorialCategory.SHEET_MUSIC,
        question = "Tôi xuất được file MP3 không?",
        answer = "Không — mã hoá MP3 đòi hỏi thư viện LAME/FFmpeg ngoài chưa đóng gói sẵn. Thay vào đó Studio xuất thẳng file Stereo WAV (.wav) không nén chất lượng cao cùng MIDI, MusicXML và JSON."
    ),
    FaqItem(
        id = "faq_keys_bright",
        category = TutorialCategory.CREATE_MUSIC,
        question = "Làm sao đổi bàn phím Studio cho sáng hơn và rộng hơn?",
        answer = "Trong Studio → tab Keys, bấm biểu tượng Mặt trời/Trăng trên thanh phím để chuyển giữa giao diện Sáng ngọc trai (mặc định) và Tối ấm. Bấm mũi tên thu gọn bảng chọn và nút Phóng to để bàn phím rộng tối đa."
    ),
    FaqItem(
        id = "faq_replay_walkthrough",
        category = TutorialCategory.GETTING_STARTED,
        question = "Làm sao bật lại hướng dẫn tự động lần đầu cho các màn hình?",
        answer = "Mở mục Xem tất cả hướng dẫn (Tutorial Library) → bấm nút Đặt lại gợi ý lần đầu (Reset Walkthroughs)."
    )
)

object TutorialCatalog {
    val all: List<TutorialArticle> = coreTutorials + advancedTutorials
    val faqs: List<FaqItem> = studioFaqItems

    val recommendedIds: List<String> = listOf(
        "start_navigation",
        "learn_curriculum",
        "studio_keys_5roles",
        "waterfall_overview",
        "midi_setup",
        "score_overview"
    )

    fun findById(id: String): TutorialArticle? = all.firstOrNull { it.id == id }

    fun findByContext(context: TutorialModuleContext): TutorialArticle =
        findById(context.defaultTutorialId)
            ?: all.firstOrNull { it.contextTag == context }
            ?: all.first()

    fun byCategory(category: TutorialCategory): List<TutorialArticle> =
        all.filter { it.category == category }

    fun search(
        query: String,
        category: TutorialCategory? = null,
        level: TutorialLevel? = null
    ): List<TutorialArticle> {
        val q = query.trim().lowercase()
        return all.filter { art ->
            val catOk = category == null || art.category == category
            val lvlOk = level == null || art.level == level
            val qOk = q.isEmpty() ||
                art.title.lowercase().contains(q) ||
                art.subtitle.lowercase().contains(q) ||
                art.summary.lowercase().contains(q) ||
                art.subcategory.lowercase().contains(q) ||
                art.category.title.lowercase().contains(q) ||
                art.keywords.any { it.contains(q) } ||
                art.steps.any { it.title.lowercase().contains(q) || it.detail.lowercase().contains(q) }
            catOk && lvlOk && qOk
        }
    }
}
