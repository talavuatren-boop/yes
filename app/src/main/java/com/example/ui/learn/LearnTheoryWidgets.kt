package com.example.ui.learn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ScoreEntity
import com.example.music.model.Clef
import com.example.music.model.NoteType
import com.example.ui.theme.StudioTheme

@Composable
internal fun LearnSongPickerPanel(
    scores: List<ScoreEntity>,
    activeScoreId: String?,
    activeLessonId: String?,
    completedLessonIds: Set<String>,
    onSelectLesson: (PianoLesson) -> Unit,
    onSelectScore: (ScoreEntity) -> Unit,
    onContinueCurrent: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var showCurriculum by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
    val totalLessons = PianoCurriculum.allLessons.size
    val doneCount = completedLessonIds.count { id -> PianoCurriculum.allLessons.any { it.id == id } }
    val overallProgress = if (totalLessons > 0) doneCount.toFloat() / totalLessons else 0f

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 2-Tab Mode Switcher: Lộ trình (36 Bài) vs Tự chọn bài
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(c.surfaceElevated)
                .border(0.7.dp, c.border, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(true to "Lộ trình ($totalLessons Bài)", false to "Tự chọn bài (${scores.size})").forEach { (isCur, label) ->
                val selected = showCurriculum == isCur
                Surface(
                    onClick = { showCurriculum = isCur },
                    color = if (selected) c.primary else Color.Transparent,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(if (isCur) "learn_picker_tab_curriculum" else "learn_picker_tab_library")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(
                            text = label,
                            color = if (selected) c.onPrimary else c.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (onContinueCurrent != null) {
            Button(
                onClick = onContinueCurrent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("learn_continue_current_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.primary.copy(alpha = 0.16f),
                    contentColor = c.primary
                ),
                border = androidx.compose.foundation.BorderStroke(0.9.dp, c.primary.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Tiếp tục bài đang mở", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }

        if (showCurriculum) {
            // Overall Progress Card
            Surface(
                color = c.surfaceElevated,
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(0.8.dp, c.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Lộ trình Piano từ số 0 → Nâng cao",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Nhạc lý → Cơ bản → Bài dễ → 14 Luyện ngón → Tác phẩm",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = c.primary.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                "$doneCount/$totalLessons",
                                color = c.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { overallProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = c.primary,
                        trackColor = c.border
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                CurriculumStage.entries.forEach { stage ->
                    val stageLessons = PianoCurriculum.lessonsForStage(stage)
                    val stageDone = stageLessons.count { it.id in completedLessonIds }
                    item(key = "stage_hdr_${stage.name}") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stage.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = c.secondary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                MetaPill("$stageDone/${stageLessons.size} hoàn thành", if (stageDone == stageLessons.size) Color(0xFF45E0A0) else c.primary)
                            }
                            Text(
                                text = stage.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                        }
                    }
                    items(stageLessons, key = { it.id }) { lesson ->
                        val isDone = lesson.id in completedLessonIds
                        val isActive = lesson.id == activeLessonId
                        Surface(
                            onClick = { onSelectLesson(lesson) },
                            color = when {
                                isActive -> c.primary.copy(alpha = 0.14f)
                                isDone -> Color(0xFF172D24)
                                else -> c.surfaceElevated
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isActive) 1.3.dp else 0.7.dp,
                                when {
                                    isActive -> c.primary
                                    isDone -> Color(0xFF3FD39A).copy(alpha = 0.55f)
                                    else -> c.border
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("learn_lesson_card_${lesson.number}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            when {
                                                isDone -> Color(0xFF235A43)
                                                isActive -> c.primary.copy(alpha = 0.24f)
                                                else -> c.surface
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isDone) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = "Đã hoàn thành",
                                            tint = Color(0xFF5CE8AF),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Text(
                                            "${lesson.number}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 15.sp,
                                            color = if (isActive) c.primary else c.textPrimary
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Bài ${lesson.number}: ${lesson.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = lesson.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        MetaPill(lesson.difficultyLabel, c.secondary)
                                        MetaPill(lesson.timeSignature.displayName, c.textSecondary)
                                        MetaPill("${lesson.bpm} BPM", c.textMuted)
                                        if (lesson.defaultTab != LearnDrillTab.NOTES) {
                                            MetaPill(lesson.defaultTab.label, c.primary)
                                        }
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Học bài ${lesson.number}",
                                    tint = if (isActive) c.primary else c.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (scores.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.MusicOff, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(42.dp))
                        Text("Chưa có bài nhạc nào trong thư viện.", color = c.textSecondary, style = MaterialTheme.typography.bodyMedium)
                        Text("Hãy quay lại Trang chủ để nhập file MIDI/MusicXML.", color = c.textMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(scores, key = { it.id }) { item ->
                        val isSelected = item.id == activeScoreId && activeLessonId == null
                        Surface(
                            onClick = { onSelectScore(item) },
                            color = if (isSelected) c.primary.copy(alpha = 0.12f) else c.surfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isSelected) 1.2.dp else 0.7.dp,
                                if (isSelected) c.primary else c.border
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("learn_song_card_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSelected) c.primary.copy(alpha = 0.22f)
                                            else c.surface
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Piano,
                                        contentDescription = null,
                                        tint = if (isSelected) c.primary else c.secondary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.composer} • ${item.difficulty}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MetaPill(item.timeLabel, c.secondary)
                                        MetaPill(item.keyLabel, c.textSecondary)
                                        MetaPill("${item.measureCount} ô nhịp", c.textMuted)
                                    }
                                }
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Chọn bài",
                                    tint = if (isSelected) c.primary else c.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaPill(text: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun LearnTheoryQuizCard(
    category: TheoryCategory,
    question: TheoryQuestion,
    selectedIndex: Int?,
    isCorrect: Boolean?,
    scoreCount: Int,
    answeredCount: Int,
    onCategorySelected: (TheoryCategory) -> Unit,
    onAnswerSelected: (Int) -> Unit,
    onAudition: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Category chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(TheoryCategory.entries) { cat ->
                val active = cat == category
                FilterChip(
                    selected = active,
                    onClick = { onCategorySelected(cat) },
                    label = { Text(cat.label, fontSize = 11.sp, maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.primary.copy(alpha = 0.22f),
                        selectedLabelColor = c.primary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("theory_cat_${cat.name.lowercase()}")
                )
            }
        }

        // Question card
        Surface(
            color = c.surfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(0.8.dp, c.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        color = c.secondary.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            question.category.label.uppercase(),
                            color = c.secondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Đúng: $scoreCount/$answeredCount",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (question.answerMidis.isNotEmpty()) {
                            FilledTonalIconButton(
                                onClick = onAudition,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("theory_audition_btn")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Nghe mẫu",
                                    tint = c.primary
                                )
                            }
                        }
                    }
                }

                // Visual Engraving Prompt (Staff / Rest / Time Signature)
                if (question.clef != null && question.staffMidis.isNotEmpty()) {
                    MiniStaffPromptView(
                        clef = question.clef,
                        midis = question.staffMidis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                    )
                } else if (question.restType != null && question.isNoteRestSymbol) {
                    RestSymbolPromptView(
                        noteType = question.restType,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(84.dp)
                    )
                } else if (question.timeSigLabel != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(74.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF9F4E8)),
                        contentAlignment = Alignment.Center
                    ) {
                        val parts = question.timeSigLabel.split("/")
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(parts.getOrElse(0) { "4" }, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1A1714), lineHeight = 26.sp)
                            Box(Modifier.width(28.dp).height(2.dp).background(Color(0xFF1A1714)))
                            Text(parts.getOrElse(1) { "4" }, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1A1714), lineHeight = 26.sp)
                        }
                    }
                }

                Text(
                    question.prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textPrimary,
                    fontWeight = FontWeight.Medium
                )

                // Answer choices (2x2 grid)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0..1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (col in 0..1) {
                                val idx = row * 2 + col
                                val opt = question.options.getOrNull(idx) ?: continue
                                val chosen = selectedIndex == idx
                                val isRightChoice = idx == question.correctIndex
                                val bg = when {
                                    selectedIndex == null -> c.surface
                                    isRightChoice -> Color(0xFF1D4F38)
                                    chosen -> Color(0xFF5A2226)
                                    else -> c.surface
                                }
                                val borderCol = when {
                                    selectedIndex == null -> c.border
                                    isRightChoice -> Color(0xFF3FD39A)
                                    chosen -> Color(0xFFFF6B6B)
                                    else -> c.border.copy(alpha = 0.5f)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bg)
                                        .border(1.dp, borderCol, RoundedCornerShape(12.dp))
                                        .clickable(enabled = selectedIndex == null) { onAnswerSelected(idx) }
                                        .padding(horizontal = 10.dp, vertical = 10.dp)
                                        .testTag("theory_option_$idx"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = opt,
                                        color = c.textPrimary,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }

                // Feedback & Explanation
                if (selectedIndex != null) {
                    val ok = isCorrect == true
                    Surface(
                        color = if (ok) Color(0xFF1A4030) else Color(0xFF4A2024),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                if (ok) Icons.Default.CheckCircle else Icons.Default.Info,
                                contentDescription = null,
                                tint = if (ok) Color(0xFF45E0A0) else Color(0xFFFF8585)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (ok) "Chính xác!" else "Chưa đúng rồi",
                                    color = if (ok) Color(0xFF7CF0BE) else Color(0xFFFFB2B2),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    question.explanation,
                                    color = Color(0xFFF0EEEA),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(
                                onClick = onNext,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("theory_next_btn")
                            ) {
                                Text("Câu tiếp", color = c.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else if (question.answerMidis.isNotEmpty()) {
                    Text(
                        "Mẹo: Bạn cũng có thể bấm đúng phím đàn bên dưới để trả lời!",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.secondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStaffPromptView(
    clef: Clef,
    midis: List<Int>,
    modifier: Modifier = Modifier
) {
    val paper = Color(0xFFF9F4E8)
    val ink = Color(0xFF1C1814)
    val accent = Color(0xFFD9941E)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(paper)
            .border(0.8.dp, Color(0xFFD9CFB8), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val lineGap = size.height / 7.5f
            val topY = (size.height - lineGap * 4f) / 2f
            val bottomY = topY + lineGap * 4f

            // 5 crisp staff lines
            for (i in 0..4) {
                val y = topY + i * lineGap
                drawLine(
                    color = ink.copy(alpha = 0.78f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2.0f
                )
            }

            // Clef glyph
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.rgb(28, 24, 20)
                isAntiAlias = true
                textSize = lineGap * (if (clef == Clef.TREBLE) 5.6f else 4.0f)
                textAlign = android.graphics.Paint.Align.LEFT
            }
            val clefSymbol = if (clef == Clef.TREBLE) "𝄞" else "𝄢"
            val clefY = if (clef == Clef.TREBLE) bottomY + lineGap * 0.55f else bottomY - lineGap * 0.4f
            drawContext.canvas.nativeCanvas.drawText(clefSymbol, 8f, clefY, paint)

            // Reference diatonic step for bottom line: Treble E4 = 30, Bass G2 = 18
            val bottomLineDiatonic = if (clef == Clef.TREBLE) 30 else 18
            val noteStartX = size.width * 0.44f
            val stepSpacingX = if (midis.size > 1) 42f else 0f

            midis.forEachIndexed { idx, midi ->
                val (diatonic, hasSharp) = midiToDiatonicSharp(midi)
                val stepFromBottom = diatonic - bottomLineDiatonic
                val ny = bottomY - stepFromBottom * (lineGap / 2f)
                val nx = noteStartX + idx * stepSpacingX

                // Ledger lines below/above staff
                if (stepFromBottom < 0) {
                    var s = -2
                    while (s >= stepFromBottom) {
                        val ly = bottomY - s * (lineGap / 2f)
                        drawLine(ink, Offset(nx - lineGap * 0.9f, ly), Offset(nx + lineGap * 0.9f, ly), strokeWidth = 2.2f)
                        s -= 2
                    }
                } else if (stepFromBottom > 8) {
                    var s = 10
                    while (s <= stepFromBottom) {
                        val ly = bottomY - s * (lineGap / 2f)
                        drawLine(ink, Offset(nx - lineGap * 0.9f, ly), Offset(nx + lineGap * 0.9f, ly), strokeWidth = 2.2f)
                        s += 2
                    }
                }

                // Accidental label if sharp/flat
                if (hasSharp) {
                    val accPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.rgb(217, 148, 30)
                        isAntiAlias = true
                        textSize = lineGap * 1.6f
                    }
                    drawContext.canvas.nativeCanvas.drawText("♭", nx - lineGap * 1.25f, ny + lineGap * 0.35f, accPaint)
                }

                // Oval notehead
                drawOval(
                    color = if (midis.size == 1) accent else ink,
                    topLeft = Offset(nx - lineGap * 0.65f, ny - lineGap * 0.46f),
                    size = Size(lineGap * 1.30f, lineGap * 0.92f)
                )
                // Stem
                val stemUp = stepFromBottom < 4
                val sx = if (stemUp) nx + lineGap * 0.58f else nx - lineGap * 0.58f
                val syEnd = if (stemUp) ny - lineGap * 3.0f else ny + lineGap * 3.0f
                drawLine(
                    color = ink,
                    start = Offset(sx, ny),
                    end = Offset(sx, syEnd),
                    strokeWidth = 2.5f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun RestSymbolPromptView(noteType: NoteType, modifier: Modifier = Modifier) {
    val paper = Color(0xFFF9F4E8)
    val ink = Color(0xFF1C1814)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(paper)
            .border(0.8.dp, Color(0xFFD9CFB8), RoundedCornerShape(12.dp))
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gap = size.height / 6f
            val top = (size.height - gap * 4f) / 2f
            for (i in 0..4) {
                val y = top + i * gap
                drawLine(ink.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.6f)
            }
            val cx = size.width / 2f
            when (noteType) {
                NoteType.WHOLE -> drawRect(ink, Offset(cx - 16f, top + gap), Size(32f, gap * 0.6f))
                NoteType.HALF -> drawRect(ink, Offset(cx - 16f, top + gap * 1.4f), Size(32f, gap * 0.6f))
                NoteType.QUARTER -> {
                    val p = Path().apply {
                        moveTo(cx - 5f, top + gap * 0.8f)
                        lineTo(cx + 8f, top + gap * 1.8f)
                        lineTo(cx - 6f, top + gap * 2.5f)
                        lineTo(cx + 7f, top + gap * 3.4f)
                    }
                    drawPath(p, ink, style = Stroke(width = 5f, cap = StrokeCap.Round))
                }
                else -> {
                    drawCircle(ink, radius = 6.5f, center = Offset(cx - 6f, top + gap * 1.7f))
                    drawLine(ink, Offset(cx - 4f, top + gap * 2.1f), Offset(cx + 8f, top + gap * 1.2f), strokeWidth = 3f)
                    drawLine(ink, Offset(cx + 8f, top + gap * 1.2f), Offset(cx - 2f, top + gap * 3.4f), strokeWidth = 3.5f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

private fun midiToDiatonicSharp(midi: Int): Pair<Int, Boolean> {
    val octave = (midi / 12) - 1
    // Use flat spellings for Eb (3), Bb (10), Ab (8) to read naturally in music theory questions
    return when (midi % 12) {
        0 -> (octave * 7 + 0) to false // C
        1 -> (octave * 7 + 1) to true  // Db
        2 -> (octave * 7 + 1) to false // D
        3 -> (octave * 7 + 2) to true  // Eb
        4 -> (octave * 7 + 2) to false // E
        5 -> (octave * 7 + 3) to false // F
        6 -> (octave * 7 + 4) to true  // Gb
        7 -> (octave * 7 + 4) to false // G
        8 -> (octave * 7 + 5) to true  // Ab
        9 -> (octave * 7 + 5) to false // A
        10 -> (octave * 7 + 6) to true // Bb
        else -> (octave * 7 + 6) to false // B
    }
}
