package com.example.ui.tutorials

/**
 * Modules 1–6: Getting Started, Home Library, Score Studio, Production Studio,
 * Instrument & Sound Library, and Beat Maker (honest availability status).
 */
internal val coreTutorials: List<TutorialArticle> = listOf(
    // ── 1. GETTING STARTED ─────────────────────────────────────────────────
    TutorialArticle(
        id = "start_navigation",
        title = "Điều hướng & Bố cục ứng dụng",
        subtitle = "Thanh công cụ điện thoại, máy tính bảng và PC",
        category = TutorialCategory.GETTING_STARTED,
        subcategory = "Làm quen",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 2,
        summary = "Hiểu cách chuyển nhanh giữa Home, Score, Play (Waterfall), Studio, Learn, Hands 3D, Sân khấu 3D và AI Music Lab trên mọi kích thước màn hình.",
        steps = listOf(
            TutorialStep("Trên điện thoại (thanh dưới)", "Chạm 4 nút chính: Home (thư viện), Score (soạn sheet), Play (Waterfall) và Studio (phòng thu đa track)."),
            TutorialStep("Mở công cụ khác", "Chạm nút More ở góc phải thanh dưới để vào Học đàn (Learn), Bàn tay 3D (Hands), Sân khấu 3D và AI Music Lab."),
            TutorialStep("Trên máy tính bảng / xoay ngang", "Ứng dụng tự chuyển sang thanh Navigation Rail bên trái hiển thị đầy đủ tất cả 8 mục cùng lúc."),
            TutorialStep("Chế độ Tập trung (Focus Mode)", "Bấm biểu tượng Toàn màn hình trong Play, Score, Hands, 3D hoặc Studio để ẩn thanh điều hướng. Bấm nút Show UI (hoặc phím Esc) để hiện lại.")
        ),
        interactivePrompts = listOf(
            "Tìm 4 mục chính trên thanh điều hướng dưới màn hình.",
            "Chạm More để xem Học đàn, Bàn tay 3D, 3D Stage và AI Lab.",
            "Bấm nút ? ở bất kỳ màn hình nào để mở hướng dẫn đúng tính năng đó."
        ),
        commonMistakes = listOf("Tưởng app thiếu chế độ Học đàn hoặc 3D vì chúng nằm trong mục More trên màn hình dọc."),
        troubleshooting = listOf("Nếu bị kẹt ở chế độ toàn màn hình: nhấn viên thuốc Show UI ở góc trên phải hoặc phím Esc trên bàn phím PC."),
        relatedIds = listOf("start_account", "lib_overview", "settings_appearance"),
        illustration = TutorialIllustrationType.HOME_LIBRARY,
        targetNavKey = "home",
        keywords = listOf("nav", "dieu huong", "more", "focus", "man hinh")
    ),
    TutorialArticle(
        id = "start_account",
        title = "Tài khoản, Google Login, Khách & Gói",
        subtitle = "Guest Mode, đăng nhập Google và Cloud Vault",
        category = TutorialCategory.GETTING_STARTED,
        subcategory = "Tài khoản",
        level = TutorialLevel.BEGINNER,
        availability = TutorialAvailability.PARTIAL,
        availabilityNote = "Guest Mode, đăng nhập Google & sao lưu Cloud Vault hoạt động. Thanh toán trực tiếp qua Google Play Billing chưa tích hợp — nút chọn gói dùng để xem/chuyển tier trải nghiệm.",
        estimatedMinutes = 3,
        summary = "Phân biệt chế độ Khách (Guest) với tài khoản Google và cách sao lưu bản nhạc lên Cloud Vault.",
        steps = listOf(
            TutorialStep("Mở bảng Tài khoản", "Chạm chip Guest / tên gói ở góc trên màn hình Home để mở Account & Studio Plans."),
            TutorialStep("Chế độ Khách (Guest Mode)", "Dùng ngay toàn bộ thư viện offline, Score, Learn, Waterfall và Studio mà không cần tạo tài khoản."),
            TutorialStep("Đăng nhập Google", "Chạm Sign in with Google để đồng bộ hồ sơ và mở kho sao lưu Cloud Vault."),
            TutorialStep("Sao lưu bản nhạc", "Khi đang mở một bản nhạc và đã đăng nhập, bấm Backup Score trong bảng tài khoản để lưu bản sao lên Cloud Vault."),
            TutorialStep("Đăng xuất / xem gói", "Nút Sign Out nằm cạnh tên tài khoản. Danh sách Free, Basic, Pro, Ultra hiển thị hạn mức tính năng tương ứng.")
        ),
        interactivePrompts = listOf(
            "Mở nút Tài khoản ở góc trên Home.",
            "Kiểm tra số Cloud Scores và AI Runs hiện tại của bạn.",
            "Chọn dùng Guest Mode hoặc đăng nhập Google nếu muốn đồng bộ."
        ),
        commonMistakes = listOf("Đăng ký mới: app dùng Google Sign-In thay vì biểu mẫu mật khẩu truyền thống nên bạn không cần tự tạo mật khẩu riêng."),
        troubleshooting = listOf(
            "Không hiện cửa sổ Google Sign-In: kiểm tra mạng Internet và dịch vụ Google Play trên máy.",
            "Nút Backup Score bị mờ: bạn cần đăng nhập Google và mở một bản nhạc trước."
        ),
        relatedIds = listOf("settings_appearance", "lib_overview"),
        illustration = TutorialIllustrationType.SETTINGS_ACCOUNT,
        contextTag = TutorialModuleContext.ACCOUNT_PLANS,
        targetNavKey = "account",
        keywords = listOf("login", "google", "guest", "khach", "goi", "subscription", "cloud", "profile")
    ),

    // ── 2. HOME LIBRARY ────────────────────────────────────────────────────
    TutorialArticle(
        id = "lib_overview",
        title = "Quản lý Thư viện Home (My Library)",
        subtitle = "Tìm kiếm, lọc thể loại, yêu thích và tạo bài mới",
        category = TutorialCategory.GETTING_STARTED,
        subcategory = "Thư viện",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 3,
        summary = "Khám phá Piano Atelier — nơi lưu trữ, tìm kiếm, phân loại và mở nhanh toàn bộ bản nhạc của bạn.",
        steps = listOf(
            TutorialStep("Tìm kiếm nhanh", "Gõ tên bài, nhà soạn nhạc vào ô Search pieces or composers... và nhấn dấu X để xoá bộ lọc."),
            TutorialStep("Lọc thể loại & độ khó", "Bấm biểu tượng bộ lọc bên cạnh ô tìm kiếm để lọc theo Classical, Pop, Vietnamese Pop, Game Music, Beginner, Intermediate, Advanced..."),
            TutorialStep("Chuyển nhóm bộ sưu tập", "Chọn tab All, Favorites (yêu thích), Recent (gần đây) hoặc Personal (bài bạn tự tạo/nhập)."),
            TutorialStep("Mở bản nhạc", "Mỗi thẻ bài cho phép mở thẳng vào Score Studio, mở vào Waterfall Play, đánh dấu trái tim yêu thích hoặc xoá bài cá nhân.")
        ),
        interactivePrompts = listOf(
            "Thử gõ 'Ode' hoặc 'Mozart' vào ô tìm kiếm Home.",
            "Bấm biểu tượng bộ lọc để chọn độ khó Beginner.",
            "Chạm biểu tượng trái tim để thêm bài vào Favorites."
        ),
        commonMistakes = listOf("Tìm bản nhạc vừa tải nhưng đang đứng ở tab Favorites nên không thấy — hãy chuyển về All hoặc Personal."),
        troubleshooting = listOf("Danh sách trống: bấm Reset Filters khi thấy màn hình rỗng để xoá toàn bộ điều kiện lọc."),
        relatedIds = listOf("lib_online_import", "score_overview", "io_formats"),
        illustration = TutorialIllustrationType.HOME_LIBRARY,
        contextTag = TutorialModuleContext.HOME_LIBRARY,
        targetNavKey = "home",
        keywords = listOf("library", "thu vien", "search", "filter", "favorites", "recent")
    ),
    TutorialArticle(
        id = "lib_online_import",
        title = "Tải Online Sheets, Import file & URL",
        subtitle = "MusicXML, MIDI, PDF, ảnh sheet và tải từ đường dẫn",
        category = TutorialCategory.SHEET_MUSIC,
        subcategory = "Thư viện",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 3,
        summary = "Thêm bài mới vào thư viện từ kho Online Sheets có sẵn, từ file trên thiết bị hoặc từ đường dẫn URL.",
        steps = listOf(
            TutorialStep("Tạo bản nhạc trắng", "Bấm nút New / New Score trên đầu trang Home, đặt tên và mở thẳng trong Score Studio."),
            TutorialStep("Import file từ máy", "Bấm nút Import → chọn Import File (.xml / .mid / .pdf / image) để mở file sheet hoặc MIDI."),
            TutorialStep("Tải từ URL trực tiếp", "Bấm Import → Download from URL, dán đường dẫn file MusicXML/MIDI, nhập tên bài, tác giả và thể loại."),
            TutorialStep("Kho Online Sheets", "Chuyển thanh gạt trên Home sang Online Sheets, lọc theo định dạng/từ khoá và tải về dùng offline ngay.")
        ),
        interactivePrompts = listOf(
            "Chuyển từ My Library sang tab Online Sheets trên đầu Home.",
            "Thử lọc các bản MusicXML hoặc MIDI trong danh mục.",
            "Bấm nút Import để xem 2 tuỳ chọn nhập file từ máy và URL."
        ),
        commonMistakes = listOf("Dán link trang web thường thay vì link tải trực tiếp file .xml / .musicxml / .mid."),
        troubleshooting = listOf("Không mở được file PDF/ảnh thành nốt ngay: vào AI Music Lab hoặc bấm nút Convert trên trình xem PDF để chạy OMR."),
        relatedIds = listOf("io_formats", "ai_omr_pdf", "score_overview"),
        illustration = TutorialIllustrationType.IMPORT_EXPORT,
        targetNavKey = "home",
        keywords = listOf("online", "import", "url", "download", "musicxml", "midi", "pdf")
    ),

    // ── 3. SCORE STUDIO ────────────────────────────────────────────────────
    TutorialArticle(
        id = "score_overview",
        title = "Tổng quan Score Studio & Đọc bản nhạc",
        subtitle = "Phóng to, chế độ vừa trang, phát lại & lọc tay",
        category = TutorialCategory.SHEET_MUSIC,
        subcategory = "Score Studio",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 4,
        summary = "Đọc và phát lại bản nhạc khắc chuẩn chuyên nghiệp trên Grand Staff (khóa Sol & khóa Fa) với tốc độ mượt mà.",
        steps = listOf(
            TutorialStep("Chọn chế độ hiển thị trang", "Chuyển đổi giữa Fit Width (vừa chiều ngang), Fit Page (vừa khung hình) hoặc kéo zoom tuỳ chỉnh."),
            TutorialStep("Phát lại & lọc tay", "Dùng thanh điều khiển phát để Play/Pause, chọn tốc độ BPM, bật/tắt Tay phải (RH), Tay trái (LH) hoặc Cả hai tay."),
            TutorialStep("Pedal & Toàn màn hình", "Quan sát bàn đạp Sustain phía dưới khi bài có ký hiệu pedal; bấm Toàn màn hình để đọc sheet tối đa."),
            TutorialStep("Chuyển nhanh sang Play / AI", "Từ Score Studio bạn có thể gửi bản nhạc sang Waterfall Play hoặc mở AI Lab để phân tích và xếp ngón.")
        ),
        interactivePrompts = listOf(
            "Mở một bài bất kỳ vào Score.",
            "Chuyển giữa Fit Width và Fit Page để xem bố cục dễ đọc nhất.",
            "Bấm nút Play và theo dõi con trỏ chạy theo từng ô nhịp."
        ),
        commonMistakes = listOf("Mở Score khi chưa chọn bài sẽ thấy màn hình No Score Selected — hãy bấm Go to Library."),
        troubleshooting = listOf("Nếu sheet hiển thị là PDF/ảnh gốc (Reference Viewer): bấm nút chuyển đổi OMR để tạo bản nhạc số có thể phát và sửa nốt."),
        relatedIds = listOf("score_editing", "score_export", "ai_omr_pdf"),
        illustration = TutorialIllustrationType.SCORE_STUDIO,
        contextTag = TutorialModuleContext.SCORE_STUDIO,
        targetNavKey = "score",
        keywords = listOf("score", "sheet", "grand staff", "zoom", "fit width", "pedal")
    ),
    TutorialArticle(
        id = "score_editing",
        title = "Biên tập nốt, dấu hoá, hợp âm & chuyển giọng",
        subtitle = "Chỉnh sửa cao độ, trường độ, dấu lặng, sắc thái & khóa",
        category = TutorialCategory.SHEET_MUSIC,
        subcategory = "Biên tập",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 5,
        summary = "Sử dụng bộ công cụ biên tập của Score Studio để thêm/sửa nốt, dấu lặng, dấu thăng/giáng, ngón tay, nhịp, hóa biểu và dịch giọng.",
        steps = listOf(
            TutorialStep("Chọn nốt hoặc ô nhịp", "Chạm trực tiếp vào nốt trên khuông nhạc để chọn. Nốt được chọn sẽ nổi bật để chỉnh sửa."),
            TutorialStep("Thay đổi cao độ & trường độ", "Điều chỉnh nốt lên/xuống nửa cung hoặc chọn nốt tròn, trắng, đen, móc đơn, móc kép hay dấu lặng tương ứng."),
            TutorialStep("Hóa biểu, nhịp & dấu hoá", "Chỉnh khoá (Sol/Fa), số chỉ nhịp (4/4, 3/4, 6/8...), dấu thăng (#), giáng (b), bình (♮) và xếp chồng nốt thành hợp âm."),
            TutorialStep("Sắc thái, kỹ thuật & dịch giọng", "Thêm ký hiệu sắc thái (p, f, crescendo), ngắt/luyến (staccato/legato) và dịch giọng toàn bài lên/xuống theo nửa cung khi hỗ trợ."),
            TutorialStep("Kiểm tra nốt OMR nghi ngờ", "Với bản nhạc nhận diện từ ảnh/PDF, mở danh sách nốt nghi ngờ (Uncertain Issues) để xác nhận hoặc chỉnh lại cho chính xác.")
        ),
        interactivePrompts = listOf(
            "Chạm chọn 1 nốt trong ô nhịp đầu tiên của bản nhạc.",
            "Đổi trường độ hoặc cao độ rồi bấm Play để nghe khác biệt ngay.",
            "Thử mở bảng cài đặt hiển thị trong Score Studio."
        ),
        commonMistakes = listOf("Chỉnh nhầm trường độ làm dư/thiếu phách trong ô nhịp 4/4."),
        troubleshooting = listOf("Nếu tổng phách một ô nhịp không khớp: rà lại dấu lặng hoặc dùng Undo để quay lại bước ổn định trước đó."),
        relatedIds = listOf("score_overview", "score_export", "learn_theory"),
        illustration = TutorialIllustrationType.SCORE_STUDIO,
        targetNavKey = "score",
        keywords = listOf("edit", "sua not", "clef", "key signature", "time signature", "transpose", "chord", "rest", "dynamics", "articulation")
    ),
    TutorialArticle(
        id = "score_export",
        title = "Xuất PDF, MIDI & MusicXML từ Score Studio",
        subtitle = "Lưu và chia sẻ bản nhạc chuẩn công nghiệp",
        category = TutorialCategory.SHEET_MUSIC,
        subcategory = "Nhập & Xuất",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 2,
        summary = "Xuất bản nhạc đang biên tập thành PDF để in ấn, MIDI để đưa vào DAW khác hoặc MusicXML cho MuseScore/Dorico/Finale.",
        steps = listOf(
            TutorialStep("Mở menu Export", "Trong Score Studio, chọn mục Export và chọn định dạng mong muốn (.pdf, .mid hoặc .musicxml)."),
            TutorialStep("Chọn nơi lưu trên thiết bị", "Hệ thống mở trình lưu file chuẩn của Android — bạn có thể đặt tên và lưu vào Downloads hoặc Google Drive."),
            TutorialStep("Kiểm tra file sau khi xuất", "Thông báo xác nhận sẽ hiện ở thanh Snackbar dưới cùng khi file lưu thành công.")
        ),
        interactivePrompts = listOf(
            "Mở menu Export trong một bản nhạc đã nạp.",
            "Thử xuất file .musicxml để sao lưu giữ đầy đủ ký hiệu."
        ),
        commonMistakes = listOf("Dùng định dạng MIDI khi muốn giữ dấu hoá, lời hoặc ký hiệu ngón tay — hãy ưu tiên MusicXML nếu cần giữ trọn bản nhạc."),
        troubleshooting = listOf("Tên file bị lỗi ký tự đặc biệt: app tự lọc ký tự lạ, bạn chỉ cần đặt tên chữ và số đơn giản."),
        relatedIds = listOf("io_formats", "io_export_studio"),
        illustration = TutorialIllustrationType.IMPORT_EXPORT,
        targetNavKey = "score",
        keywords = listOf("export", "pdf", "midi", "musicxml", "in ban nhac")
    ),

    // ── 4. PRODUCTION STUDIO (DAW) ─────────────────────────────────────────
    TutorialArticle(
        id = "studio_projects",
        title = "Làm chủ thanh 5 mục & Quản lý Dự án Studio",
        subtitle = "Bố cục gọn gàng Keys · Track · Roll · Mix · Thêm ▾",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Production Studio",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 3,
        summary = "Hiểu quy trình sản xuất âm nhạc trong Studio mới được tối giản thành 5 nút chính gọn gàng, cùng thanh phát nhạc cố định bên dưới.",
        steps = listOf(
            TutorialStep("Đổi tên dự án", "Chạm trực tiếp vào tên dự án (kèm biểu tượng bút chì) trên đầu Studio để đổi tên."),
            TutorialStep("5 khu vực làm việc chính", "Keys (chơi & ghi 5 bè) · Track (timeline sắp xếp) · Roll (Piano Roll vẽ nốt) · Mix (cân chỉnh âm lượng/FX) · Thêm ▾ (Kho Nhạc cụ, Vocal & SATB, Dự án, Xuất file)."),
            TutorialStep("Tạo mới / Nạp bài", "Vào Thêm ▾ → Dự án của tôi để tạo New Project, Import MIDI hoặc nạp thẳng bản nhạc đang mở (Load Active Score)."),
            TutorialStep("Thanh phát nhạc (Transport)", "Luôn hiển thị ở đáy màn hình kể cả khi phóng to: Dừng, Phát/Tạm dừng, Thu Mic, Số ô nhịp.phách, chỉnh BPM (−/+), Lặp (Loop), Click (Metronome) và đèn mức âm master.")
        ),
        interactivePrompts = listOf(
            "Chạm tiêu đề dự án để đổi tên thử bài hát của bạn.",
            "Chuyển qua lại giữa Keys, Track, Roll, Mix và menu Thêm ▾.",
            "Bấm biểu tượng ? trên đầu Studio để xem nhanh hướng dẫn đúng tab đang mở."
        ),
        commonMistakes = listOf("Tìm nút Export hoặc Nhạc cụ bên ngoài mà quên rằng chúng nằm gọn trong menu Thêm ▾."),
        troubleshooting = listOf("Dự án tự động lưu cục bộ sau mỗi 1,2 giây. Bấm biểu tượng Đĩa mềm (Lưu) nếu muốn đồng bộ ngay."),
        relatedIds = listOf("studio_keys_5roles", "studio_arrange", "io_export_studio"),
        illustration = TutorialIllustrationType.STUDIO_ARRANGE,
        contextTag = TutorialModuleContext.STUDIO_HOME,
        targetNavKey = "studio",
        keywords = listOf("studio", "daw", "project", "du an", "transport", "bpm")
    ),
    TutorialArticle(
        id = "studio_keys_5roles",
        title = "Bàn phím sáng 5 bè (Keys) — Đệm, Melody, Bass & Vocal",
        subtitle = "Thu chồng trực tiếp 5 lớp nhạc cụ trên 1 bàn phím ngọc trai",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Production Studio",
        level = TutorialLevel.BEGINNER,
        estimatedMinutes = 5,
        summary = "Chơi và thu âm trực tiếp cả 5 bè riêng biệt: Đệm hợp âm, Melody, Bass, Vocal chính và Vocal phụ (tự động hòa âm) trên bàn phím sáng ngà trắng thanh lịch.",
        steps = listOf(
            TutorialStep("Chọn vai trò trên thanh trên cùng", "Chuyển giữa 5 nút: Đệm · Melody · Bass · Vocal · Bè phụ. Mỗi vai trò tự chọn nhạc cụ, quãng tám và màu đèn riêng."),
            TutorialStep("Menu chọn Nhạc cụ, Tone & Kiểu", "Dùng 2 nút dropdown gọn gàng để đổi nhạc cụ (Grand, Guitar gỗ, E-Guitar, Violin, Sax, Bass, Soprano/Alto/Tenor...) và Tone bài (C, G, D, Am, Em, Dm...)."),
            TutorialStep("Pad hợp âm & Groove Bass", "Ở tab Đệm và Bass, chạm 7 pad bậc I–V7 để nghe thử & xếp chuỗi hợp âm (Ballad 1-5-8, Rải chậm, Quạt Guitar, Walking Bass...) rồi bấm Lưu Đệm / Lưu Bass."),
            TutorialStep("Thu chồng trực tiếp (REC Phím)", "Bấm REC Phím trên thanh bàn phím — nhạc nền sẽ chạy và mỗi phím bạn bấm được ghi vào track màu riêng (bật Snap để tự căn lưới 1/16)."),
            TutorialStep("Vocal chính & Bè phụ tự động", "Ở tab Vocal có nút Thu Mic thật. Ở tab Bè phụ, chọn Bè +3 / -3 / +5 / Dày 3+5 để bấm 1 nốt ra hòa âm, hoặc bấm Tạo Bè tự động từ track Melody/Vocal chính!"),
            TutorialStep("Đổi giao diện Sáng / Tối & Tắt layer", "Bấm biểu tượng Mặt trời/Trăng để chuyển tông phím Sáng ngọc trai / Tối ấm. Mở menu Track (N) để tắt/mở tiếng từng lớp khi đang thu lớp mới.")
        ),
        interactivePrompts = listOf(
            "Chọn tab Đệm, bấm chuỗi I - V - vi - IV rồi bấm Lưu Đệm.",
            "Chuyển sang Bass và bấm 4 pad gốc rồi Lưu Bass.",
            "Chuyển sang Melody, bật Chấm gợi ý nốt, bấm REC Phím và phiêu theo chấm sáng.",
            "Vào Bè phụ và nhấn Tạo Bè tự động!"
        ),
        commonMistakes = listOf("Quên bấm Lưu (N) sau khi thu REC Phím khiến nốt chưa được đẩy thành clip trên Track."),
        troubleshooting = listOf(
            "Không thấy các chấm gợi ý âm giai: chấm gợi ý hiển thị ở Melody, Bass, Vocal và Bè phụ khi nút Chấm gợi ý nốt đang bật.",
            "Bàn phím hơi nhỏ khi xoay dọc: bấm mũi tên thu gọn bảng chọn hoặc nút Phóng to ở góc phải thanh phím."
        ),
        relatedIds = listOf("studio_arrange", "studio_piano_roll", "studio_mixer"),
        illustration = TutorialIllustrationType.STUDIO_KEYS,
        contextTag = TutorialModuleContext.STUDIO_KEYS,
        targetNavKey = "studio",
        keywords = listOf("keys", "dem", "melody", "bass", "vocal", "be phu", "harmony", "rec phim", "ban phim sang")
    ),
    TutorialArticle(
        id = "studio_arrange",
        title = "Sắp xếp Track & Timeline (Arrange)",
        subtitle = "Thêm track, tạo/kéo/nhân đôi/cắt đôi clip",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Production Studio",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 4,
        summary = "Quản lý bố cục tổng thể của bài hát theo dòng thời gian, thao tác trên clip MIDI/Audio và điều khiển kim phát.",
        steps = listOf(
            TutorialStep("Thêm và tuỳ chỉnh track", "Bấm + Track để chọn nhạc cụ. Chạm tên track để đổi tên, đổi màu sắc hoặc xoá track. Dùng nút M (Mute) / S (Solo) ngay trên đầu track."),
            TutorialStep("Thao tác clip gọn gàng", "Chọn track rồi bấm + Clip để tạo đoạn 4 phách trống. Chọn clip để Sửa nốt (mở Piano Roll), Nhân đôi, Cắt đôi hoặc Xoá."),
            TutorialStep("Di chuyển clip & tua nhanh", "Kéo ngang clip trên timeline để dời sang ô nhịp khác (tự bắt lưới 0.5 phách). Chạm số ô nhịp trên thước trên cùng để nhảy kim phát.")
        ),
        interactivePrompts = listOf(
            "Bấm + Track và chọn một nhạc cụ mới.",
            "Tạo 1 clip và thử kéo sang ô nhịp 3.",
            "Chạm icon Cắt đôi clip để tách làm 2 đoạn."
        ),
        commonMistakes = listOf("Bấm Sửa nốt mà chưa chọn clip MIDI nào (nút sẽ mờ khi clip là Audio hoặc chưa chọn)."),
        troubleshooting = listOf("Không nghe thấy tiếng track mới: kiểm tra xem có track nào khác đang bật nút S (Solo) hoặc track đó đang bị M (Mute) không."),
        relatedIds = listOf("studio_piano_roll", "studio_mixer", "studio_keys_5roles"),
        illustration = TutorialIllustrationType.STUDIO_ARRANGE,
        contextTag = TutorialModuleContext.STUDIO_ARRANGE,
        targetNavKey = "studio",
        keywords = listOf("arrange", "timeline", "track", "clip", "split", "duplicate")
    ),
    TutorialArticle(
        id = "studio_piano_roll",
        title = "Soạn nốt chi tiết trong Piano Roll",
        subtitle = "Lưới 1/1–1/16T, độ mạnh velocity và Undo/Redo",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Production Studio",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 4,
        summary = "Chỉnh sửa từng nốt nhạc trong clip MIDI một cách chính xác về cao độ, vị trí phách, độ dài và lực nhấn.",
        steps = listOf(
            TutorialStep("Mở Piano Roll", "Từ tab Track chọn clip MIDI → bấm Sửa nốt, hoặc chuyển sang tab Roll trên thanh 5 mục."),
            TutorialStep("Chọn độ chia lưới (Grid)", "Hỗ trợ đầy đủ 1/1, 1/2, 1/4, 1/8, 1/16, 1/32 và liên ba 1/4T, 1/8T, 1/16T."),
            TutorialStep("Thêm, sửa & nghe thử nốt", "Chạm vào lưới để chấm nốt mới hoặc chỉnh nốt đã có — mỗi thao tác phát âm thanh thực để bạn kiểm tra ngay."),
            TutorialStep("Hoàn tác (Undo / Redo)", "Dùng nút Undo/Redo (hoặc Ctrl+Z / Ctrl+Y trên PC) để thoải mái thử nghiệm ý tưởng.")
        ),
        interactivePrompts = listOf(
            "Mở tab Roll khi đang chọn một clip MIDI.",
            "Đổi lưới sang 1/8 hoặc 1/16 và chấm thêm vài nốt giai điệu."
        ),
        commonMistakes = listOf("Vào Roll khi dự án chưa có clip nào — hãy bấm Create Clip ngay trên thông báo hoặc thu bằng Keys trước."),
        troubleshooting = listOf("Nếu lỡ xoá nốt quan trọng: bấm Undo ngay để khôi phục (bộ nhớ lưu tối đa 25 bước hoàn tác)."),
        relatedIds = listOf("studio_arrange", "studio_mixer"),
        illustration = TutorialIllustrationType.STUDIO_PIANO_ROLL,
        contextTag = TutorialModuleContext.STUDIO_PIANO_ROLL,
        targetNavKey = "studio",
        keywords = listOf("piano roll", "midi", "grid", "quantize", "velocity", "undo")
    ),
    TutorialArticle(
        id = "studio_mixer",
        title = "Trộn âm (Mixer), Hiệu ứng FX & Master Bus",
        subtitle = "Volume, Pan, Reverb, Delay, EQ 3 dải & Compressor",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Production Studio",
        level = TutorialLevel.INTERMEDIATE,
        availability = TutorialAvailability.PARTIAL,
        availabilityNote = "Volume, Pan, Mute/Solo, Reverb, Delay, EQ Low/Mid/High, Compressor & Master Peak hoạt động đầy đủ. Vẽ đường Automation theo thời gian thực hiện chưa được triển khai.",
        estimatedMinutes = 4,
        summary = "Cân bằng âm lượng giữa Piano, Bass, Guitar, Trống và Vocal để bản phối sạch sẽ, ấm và không bị vỡ tiếng.",
        steps = listOf(
            TutorialStep("Cân bằng âm lượng & Pan", "Kéo thanh Volume từng track để Bass/Đệm làm nền, Melody/Vocal nổi bật. Kéo Pan sang trái/phải nhẹ để tạo không gian rộng."),
            TutorialStep("Dùng Mute (M) & Solo (S)", "Cô lập nhanh từng cặp nhạc cụ (ví dụ Bass + Đệm) để nghe độ ăn khớp."),
            TutorialStep("Hiệu ứng Master & Track FX", "Điều chỉnh Reverb (độ vang), Delay (tiếng vọng), EQ Low/Mid/High và Compressor cho từng track hoặc Master Bus."),
            TutorialStep("Tránh vỡ tiếng (Clipping)", "Quan sát đèn mức âm thanh (OUT) trên thanh transport đáy: giữ thanh màu xanh, hạn chế chạm vùng đỏ.")
        ),
        interactivePrompts = listOf(
            "Mở tab Mix và phát bài.",
            "Thử kéo Pan của Guitar nhẹ sang phải và thêm một chút Reverb."
        ),
        commonMistakes = listOf("Tăng tất cả thanh Volume lên 100% khiến đèn OUT báo đỏ và âm thanh bị rè."),
        troubleshooting = listOf("Âm thanh quá bé khi xuất WAV: tăng nhẹ Master Volume và Compressor nhưng vẫn giữ mức đỉnh dưới 85%."),
        relatedIds = listOf("studio_arrange", "io_export_studio", "studio_voice_satb"),
        illustration = TutorialIllustrationType.STUDIO_MIXER,
        contextTag = TutorialModuleContext.STUDIO_MIXER,
        targetNavKey = "studio",
        keywords = listOf("mixer", "fx", "reverb", "delay", "eq", "compressor", "pan", "volume", "automation")
    ),
    TutorialArticle(
        id = "studio_voice_satb",
        title = "Vocal Filter & Hợp xướng 4 bè SATB",
        subtitle = "Làm sạch giọng hát mic & tạo nhanh Soprano-Alto-Tenor-Bass",
        category = TutorialCategory.ADVANCED,
        subcategory = "Vocal & Hợp xướng",
        level = TutorialLevel.INTERMEDIATE,
        estimatedMinutes = 3,
        summary = "Sử dụng bảng Vocal & SATB (nằm trong Thêm ▾) để xử lý bản thu giọng hát thật và dựng nhanh dàn hợp xướng 4 bè kèm Piano.",
        steps = listOf(
            TutorialStep("Mở Vocal & SATB", "Trong Studio, bấm Thêm ▾ → Vocal & SATB."),
            TutorialStep("Lọc giọng hát thật", "Thu hoặc xử lý file giọng hát bằng bộ lọc Vocal Filter tích hợp trên máy rồi thêm thành track Audio vào timeline."),
            TutorialStep("Dựng hợp xướng SATB 1 chạm", "Chọn tiến trình hợp âm và bấm thêm để ứng dụng tạo sẵn track Grand Piano cùng 4 bè Soprano, Alto, Tenor, Bass để bạn nghe và tinh chỉnh trong Mixer.")
        ),
        interactivePrompts = listOf(
            "Mở Thêm ▾ → Vocal & SATB.",
            "Bấm nghe thử các quãng giọng Soprano, Alto, Tenor và Bass."
        ),
        commonMistakes = listOf("Thu mic ở môi trường quá ồn — hãy đeo tai nghe khi thu để tiếng nhạc nền không lọt vào mic."),
        troubleshooting = listOf("Không thu được âm thanh: kiểm tra quyền Microphone (RECORD_AUDIO) đã được cấp trong cài đặt Android."),
        relatedIds = listOf("studio_keys_5roles", "studio_mixer"),
        illustration = TutorialIllustrationType.STUDIO_MIXER,
        contextTag = TutorialModuleContext.STUDIO_VOICE_SATB,
        targetNavKey = "studio",
        keywords = listOf("satb", "vocal", "choir", "hop xuong", "mic", "filter")
    ),

    // ── 5. INSTRUMENT & SOUND LIBRARY ──────────────────────────────────────
    TutorialArticle(
        id = "inst_library",
        title = "Kho 66 Nhạc cụ, Tìm kiếm, Yêu thích & SoundFont",
        subtitle = "Salamander Grand, Nhạc cụ Việt Nam, Thế giới, Dàn nhạc, Synth & Drums",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Nhạc cụ",
        level = TutorialLevel.BEGINNER,
        availability = TutorialAvailability.PARTIAL,
        availabilityNote = "Tất cả 66 nhạc cụ tích hợp đều phát âm thanh thực: Piano mộc dùng Salamander Sample Bank, 64 nhạc cụ còn lại dùng DSP tổng hợp thời gian thực (bao gồm Đàn tranh, Đàn bầu, Đàn nguyệt, Tỳ bà, Nhị, Sáo trúc, Tiêu, Guzheng, Erhu, Pipa, Koto, Shakuhachi, 808/909...). Nhập file SoundFont .sf2/.sfz ngoài hiện chưa hỗ trợ.",
        estimatedMinutes = 3,
        summary = "Tìm kiếm, lưu yêu thích và nghe thử toàn bộ 66 nhạc cụ thực trong Production Studio với nhãn công nghệ trung thực (Salamander / Built-in DSP / SF2 Ready).",
        steps = listOf(
            TutorialStep("Mở Kho Nhạc cụ", "Vào Studio → Thêm ▾ → Kho Nhạc cụ (66)."),
            TutorialStep("Tìm kiếm & Yêu thích", "Gõ tên nhạc cụ (ví dụ: Đàn tranh, Sáo trúc, 808, Guitar) hoặc nhấn ngôi sao để lưu danh sách Yêu thích."),
            TutorialStep("Lọc theo nhóm", "Chọn Keys, Strings, Bass, Vocal, Woodwinds, Brass, Vietnamese, World, Percussion hoặc Electronic."),
            TutorialStep("Nghe thử & Thêm track", "Bấm Nghe để test âm thực tế, sau đó bấm + Track để chèn vào dự án.")
        ),
        interactivePrompts = listOf(
            "Mở Kho Nhạc cụ và lọc nhóm Vietnamese.",
            "Bấm Nghe trên Đàn tranh hoặc Sáo trúc và đánh dấu Yêu thích."
        ),
        commonMistakes = listOf("Tìm chỗ nạp file .sf2 / .sfz — hiện ứng dụng chưa hỗ trợ import SoundFont ngoài, nhưng đã gắn nhãn SF2 Ready cho các slot mở rộng sau."),
        troubleshooting = listOf("Nhạc cụ chưa vang khi bấm ở tab Keys: kiểm tra thanh âm lượng thiết bị và nút Ngân (Sustain)."),
        relatedIds = listOf("studio_keys_5roles", "beat_maker_status"),
        illustration = TutorialIllustrationType.INSTRUMENTS,
        contextTag = TutorialModuleContext.STUDIO_INSTRUMENTS,
        targetNavKey = "studio",
        keywords = listOf("instrument", "nhac cu", "piano", "guitar", "dan tranh", "dan bau", "sao truc", "violin", "cello", "synth", "drums", "soundfont", "sf2", "66")
    ),

    // ── 6. BEAT MAKER ──────────────────────────────────────────────────────
    TutorialArticle(
        id = "beat_maker_status",
        title = "Beat Maker, Drum Machine & 16-Step Sequencer",
        subtitle = "10 thể loại có sẵn, chỉnh Swing & chèn thẳng vào Track Timeline",
        category = TutorialCategory.CREATE_MUSIC,
        subcategory = "Beat & Trống",
        level = TutorialLevel.INTERMEDIATE,
        availability = TutorialAvailability.AVAILABLE,
        estimatedMinutes = 3,
        summary = "Tự tạo nhịp trống & bass 16 bước ngay trong Studio với 10 preset (Hip-hop, Trap, Pop, Ballad, Rock, EDM, House, R&B, Jazz, Lo-fi), thanh trượt Swing và xuất thẳng thành clip MIDI có thể sửa tiếp.",
        steps = listOf(
            TutorialStep("Mở Beat Maker", "Vào Studio → Thêm ▾ → Beat Maker & Drum Machine."),
            TutorialStep("Chọn thể loại & BPM", "Chạm một trong 10 preset (Hip-hop, Trap, Pop, Ballad, Rock, EDM, House, R&B, Jazz, Lo-fi) để nạp pattern tức thì."),
            TutorialStep("Vẽ nhịp 16 bước & Swing", "Bấm trực tiếp các ô Kick, Snare, Clap, Rim, Hi-hat, Open H và Bass để bật/tắt; kéo thanh Swing để tạo độ nảy groove."),
            TutorialStep("Nghe thử & Chèn Track", "Bấm Nghe thử để kiểm tra vòng lặp thời gian thực, rồi bấm Chèn Track để đưa pattern trống và bass thật vào Timeline.")
        ),
        interactivePrompts = listOf(
            "Mở Beat Maker và thử preset Lo-fi hoặc Trap.",
            "Chèn pattern vào Timeline và chỉnh nốt thêm trong Piano Roll."
        ),
        commonMistakes = listOf("Để trống tất cả ô Bass hoặc quên bấm Chèn Track sau khi chỉnh nhịp."),
        troubleshooting = listOf("Nếu tiếng trống nhỏ hơn đàn: mở tab Mix và kéo tăng thanh Volume của track Drums."),
        relatedIds = listOf("studio_piano_roll", "studio_keys_5roles", "inst_library"),
        illustration = TutorialIllustrationType.BEAT_MAKER_ROADMAP,
        targetNavKey = "studio",
        keywords = listOf("beat maker", "drum", "trong", "step sequencer", "loop", "swing", "hip-hop", "trap", "lofi", "edm")
    )
)
