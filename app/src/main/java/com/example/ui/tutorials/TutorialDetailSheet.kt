package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StudioTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TutorialDetailSheet(
    article: TutorialArticle,
    isCompleted: Boolean,
    onToggleCompleted: () -> Unit,
    onOpenRelated: (TutorialArticle) -> Unit,
    onJumpToFeature: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val c = StudioTheme.colors
    val catAccent = Color(article.category.colorArgb)
    val availAccent = Color(article.availability.colorArgb)
    var walkthroughStep by remember(article.id) { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        contentColor = c.textPrimary,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TutorialTagBadge(article.category.title, catAccent)
                        TutorialTagBadge(article.level.label, Color(article.level.colorArgb))
                        TutorialTagBadge(article.availability.label, availAccent)
                    }
                    Text(
                        text = article.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "${article.subtitle} · ~${article.estimatedMinutes} phút đọc",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("tutorial_detail_close")) {
                    Icon(Icons.Filled.Close, contentDescription = "Đóng", tint = c.textSecondary)
                }
            }

            // Honest Availability Callout (when partial / hidden / under development)
            if (article.availability != TutorialAvailability.AVAILABLE && !article.availabilityNote.isNullOrBlank()) {
                Surface(
                    color = availAccent.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.9.dp, availAccent.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Outlined.Info, contentDescription = null, tint = availAccent, modifier = Modifier.size(18.dp))
                        Text(
                            text = article.availabilityNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            // Schematic UI Illustration matching real screen layout
            TutorialUiIllustration(type = article.illustration, accent = catAccent)

            // Short Explanation
            Text(
                text = article.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textPrimary,
                lineHeight = 20.sp
            )

            // Primary Actions (Open feature + Mark Complete)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (article.targetNavKey != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onJumpToFeature(article.targetNavKey)
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = catAccent, contentColor = Color(0xFF0E1118)),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("tutorial_open_feature_btn")
                    ) {
                        Text("Mở tính năng này", fontWeight = FontWeight.Bold, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                OutlinedButton(
                    onClick = onToggleCompleted,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (isCompleted) Color(0xFF56D89B) else c.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (isCompleted) Color(0xFF56D89B) else c.textPrimary
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("tutorial_mark_done_btn")
                ) {
                    Icon(
                        if (isCompleted) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(if (isCompleted) "Đã học xong" else "Đánh dấu xong", maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
            }

            // Interactive Walkthrough Card Deck
            if (article.interactivePrompts.isNotEmpty()) {
                val safeIdx = walkthroughStep.coerceIn(0, article.interactivePrompts.lastIndex)
                Surface(
                    color = c.surfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.9.dp, catAccent.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Outlined.TouchApp, contentDescription = null, tint = catAccent, modifier = Modifier.size(16.dp))
                                Text(
                                    "Thực hành nhanh (${safeIdx + 1}/${article.interactivePrompts.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = catAccent
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                article.interactivePrompts.indices.forEach { i ->
                                    Box(
                                        modifier = Modifier
                                            .size(if (i == safeIdx) 8.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(if (i == safeIdx) catAccent else c.border)
                                    )
                                }
                            }
                        }
                        Text(
                            text = article.interactivePrompts[safeIdx],
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(
                                onClick = { walkthroughStep = (safeIdx - 1).coerceAtLeast(0) },
                                enabled = safeIdx > 0
                            ) { Text("Trước") }
                            TextButton(
                                onClick = {
                                    if (safeIdx < article.interactivePrompts.lastIndex) {
                                        walkthroughStep = safeIdx + 1
                                    } else {
                                        onToggleCompleted()
                                    }
                                }
                            ) {
                                Text(
                                    if (safeIdx < article.interactivePrompts.lastIndex) "Bước tiếp →" else "Hoàn tất",
                                    fontWeight = FontWeight.Bold,
                                    color = catAccent
                                )
                            }
                        }
                    }
                }
            }

            // Video status honesty note
            Surface(
                color = c.bg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(0.7.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.VideoLibrary, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(18.dp))
                    Text(article.videoNote, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
            }

            // Step-by-Step Guide
            Text("Hướng dẫn từng bước", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = c.textPrimary)
            article.steps.forEachIndexed { idx, step ->
                Surface(
                    color = c.surfaceElevated,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.7.dp, c.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(catAccent.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("${idx + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = catAccent)
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(step.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
                            Text(step.detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, lineHeight = 18.sp)
                        }
                    }
                }
            }

            // Common Mistakes & Troubleshooting
            if (article.commonMistakes.isNotEmpty() || article.troubleshooting.isNotEmpty()) {
                Surface(
                    color = c.surfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.7.dp, c.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Build, contentDescription = null, tint = Color(0xFFF2B84B), modifier = Modifier.size(16.dp))
                            Text("Lỗi thường gặp & Khắc phục", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
                        }
                        article.commonMistakes.forEach { m ->
                            Text("• Lưu ý: $m", style = MaterialTheme.typography.bodySmall, color = c.textSecondary, lineHeight = 18.sp)
                        }
                        article.troubleshooting.forEach { t ->
                            Text("• Cách sửa: $t", style = MaterialTheme.typography.bodySmall, color = c.textPrimary, lineHeight = 18.sp)
                        }
                    }
                }
            }

            // Related Tutorials
            val related = remember(article.id) { article.relatedIds.mapNotNull { TutorialCatalog.findById(it) } }
            if (related.isNotEmpty()) {
                Text("Hướng dẫn liên quan", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    related.forEach { rel ->
                        val rCol = Color(rel.category.colorArgb)
                        Surface(
                            onClick = { onOpenRelated(rel) },
                            color = rCol.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.8.dp, rCol.copy(alpha = 0.4f)),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text(rel.title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TutorialTagBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}
