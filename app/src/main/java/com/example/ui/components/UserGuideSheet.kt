package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StudioTheme

private data class GuideSection(
    val icon: ImageVector,
    val title: String,
    val badge: String,
    val accent: Color,
    val bullets: List<String>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserGuideSheet(
    onDismiss: () -> Unit,
    onJumpToLearn: () -> Unit = {},
    onJumpToStudio: () -> Unit = {},
    onJumpToPlay: () -> Unit = {},
    onJumpToStage3D: () -> Unit = {}
) {
    val c = StudioTheme.colors
    val sections = listOf(
        GuideSection(
            icon = Icons.Default.RocketLaunch,
            title = "Bắt đầu nhanh trong 3 bước",
            badge = "BƯỚC ĐẦU",
            accent = c.primary,
            bullets = listOf(
                "1. Chọn một bản nhạc trong Thư viện hoặc nhấn Import để mở file MusicXML / MIDI của riêng bạn.",
                "2. Vào chế độ Học đàn (Learn) để tập từng nốt trên Sheet lớn kết hợp phím Waterfall không vướng tay.",
                "3. Chuyển sang Studio hoặc Sân khấu 3D để phối khí đa track, trộn âm và trình diễn cùng nghệ sĩ 3D."
            )
        ),
        GuideSection(
            icon = Icons.Default.School,
            title = "Học đàn (Learn Mode)",
            badge = "MỚI",
            accent = c.secondary,
            bullets = listOf(
                "Chọn bài trước: mở danh sách bài ngay trên đầu màn hình để học đúng bản bạn muốn.",
                "Tuỳ biến bố cục: chuyển linh hoạt giữa Song song (Sheet + Phím), Sheet to, hoặc Waterfall.",
                "Bấm nốt: hệ thống chờ bạn bấm đúng nốt/hợp âm trên đàn (chỉ rõ tay trái/phải và ngón gợi ý).",
                "Nghỉ & Nhịp: theo dõi dấu lặng (giữ im lặng), đèn nhịp Metronome và gõ nhịp trực tiếp.",
                "Nhạc lý: bài tập đọc khuông khóa Sol/Fa, trường độ, dấu lặng, số chỉ nhịp, quãng và hợp âm — có thể trả lời bằng phím đàn!"
            )
        ),
        GuideSection(
            icon = Icons.Default.MusicNote,
            title = "Waterfall Play & Bàn phím",
            badge = "LUYỆN TẬP",
            accent = Color(0xFF4C9EFF),
            bullets = listOf(
                "Phát lại mượt mà với thanh nốt rơi phân màu tay phải (Vàng) và tay trái (Xanh).",
                "Chạm trực tiếp bàn phím cảm ứng đa điểm để nghe tiếng đàn grand piano thật.",
                "Điều chỉnh tốc độ, lặp đoạn A-B, tắt/bật từng tay và chọn chế độ hiển thị."
            )
        ),
        GuideSection(
            icon = Icons.AutoMirrored.Filled.MenuBook,
            title = "Soạn Sheet (Score Studio)",
            badge = "BIÊN TẬP",
            accent = Color(0xFF3FD39A),
            bullets = listOf(
                "Xem bản nhạc khắc chuẩn chuyên nghiệp trên nền giấy nhạc sắc nét.",
                "Chạm vào nốt hoặc ô nhịp để chọn, sửa cao độ, trường độ, ngón tay hoặc dấu hoá.",
                "Gửi thẳng bản nhạc sang chế độ Học đàn, Waterfall Play hoặc xuất sang DAW Studio."
            )
        ),
        GuideSection(
            icon = Icons.Default.GraphicEq,
            title = "Phòng thu DAW Studio",
            badge = "SẢN XUẤT",
            accent = Color(0xFFFFB24D),
            bullets = listOf(
                "Đổi tên dự án bằng cách nhấn vào tiêu đề dự án trên thanh đầu trang.",
                "Arrange: thêm track nhạc cụ, ghi âm hoặc vẽ clip MIDI trên timeline.",
                "Keys / Rack: chơi trực tiếp với bộ nhạc cụ nhanh hoặc tinh chỉnh hiệu ứng âm thanh.",
                "Mixer: cân chỉnh âm lượng, pan, Mute/Solo cho từng track và Master Bus.",
                "Export: gửi bài sang Score, Play, Learn, Hands hoặc Sân khấu 3D; lưu dự án mọi lúc."
            )
        ),
        GuideSection(
            icon = Icons.Default.ViewInAr,
            title = "Sân khấu 3D Performance",
            badge = "3D",
            accent = Color(0xFFE07A9F),
            bullets = listOf(
                "Kéo để xoay góc camera, chụm 2 ngón để phóng to/thu nhỏ quanh cây đàn.",
                "Dùng mô hình nhân vật 3D GLB gốc 100% cho cả pianist và hàng ghế khán giả cổ vũ.",
                "Chuyển đổi giữa Concert Hall, Theatre Stage, Warm Classical và nhiều không gian khác."
            )
        ),
        GuideSection(
            icon = Icons.Default.Keyboard,
            title = "Phím tắt bàn phím PC / MIDI",
            badge = "MẸO HAY",
            accent = Color(0xFF9EA7B8),
            bullets = listOf(
                "Hàng phím trắng: A S D F G H J K L ; ' (tương ứng C4 → F5).",
                "Hàng phím đen: W E · T Y U · O P (các nốt thăng/giáng).",
                "Giữ Shift để đạp pedal ngân (Sustain Pedal) khi chơi đàn hoặc luyện tập."
            )
        )
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        contentColor = c.textPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(c.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.HelpOutline,
                            contentDescription = null,
                            tint = c.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Hướng dẫn sử dụng",
                            style = MaterialTheme.typography.titleLarge,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tất cả tính năng từ Học đàn đến Phòng thu 3D",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("guide_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng hướng dẫn",
                        tint = c.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Quick Jump Chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickGuideChip("Học đàn", Icons.Default.School, c.secondary, Modifier.weight(1f)) {
                    onDismiss()
                    onJumpToLearn()
                }
                QuickGuideChip("Waterfall", Icons.Default.Piano, c.primary, Modifier.weight(1f)) {
                    onDismiss()
                    onJumpToPlay()
                }
                QuickGuideChip("Studio", Icons.Default.GraphicEq, Color(0xFFFFB24D), Modifier.weight(1f)) {
                    onDismiss()
                    onJumpToStudio()
                }
                QuickGuideChip("3D Stage", Icons.Default.ViewInAr, Color(0xFFE07A9F), Modifier.weight(1f)) {
                    onDismiss()
                    onJumpToStage3D()
                }
            }

            Spacer(Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(sections) { section ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surfaceElevated)
                            .border(0.7.dp, c.border, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(section.accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = section.icon,
                                    contentDescription = null,
                                    tint = section.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = section.accent.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = section.badge,
                                    color = section.accent,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        section.bullets.forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("guide_got_it_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.primary,
                    contentColor = c.onPrimary
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Đã hiểu, bắt đầu thôi!", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun QuickGuideChip(
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        onClick = onClick,
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(0.7.dp, tint.copy(alpha = 0.35f)),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 10.sp,
                color = c.textPrimary,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
