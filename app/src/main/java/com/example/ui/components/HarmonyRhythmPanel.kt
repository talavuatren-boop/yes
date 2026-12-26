package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.MusicNote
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
import com.example.music.harmony.HarmonyRhythmAnalyzer
import com.example.music.harmony.RhythmStyleProfile
import com.example.music.model.ScoreDocument
import com.example.ui.theme.StudioTheme

/**
 * Interactive Chord Progression & Rhythm Style Analyzer panel supporting
 * 2/4, 3/4, 4/4, 6/8 and 3/8 accompaniment patterns with live audio audition.
 */
@Composable
fun HarmonyRhythmPanel(
    activeScore: ScoreDocument?,
    playingStyleId: String? = null,
    panelBg: Color = StudioTheme.colors.surface,
    onAuditionMidis: (List<Int>) -> Unit = {},
    onPlayStylePreview: (RhythmStyleProfile, Int, Boolean) -> Unit = { _, _, _ -> },
    onStopStylePreview: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val report = remember(activeScore) {
        activeScore?.let { HarmonyRhythmAnalyzer.analyzeScore(it) }
    }
    var selectedTsFilter by remember(report?.timeSignatureLabel) {
        mutableStateOf(
            report?.timeSignatureLabel?.takeIf { it in HarmonyRhythmAnalyzer.SUPPORTED_TIME_SIGNATURES }
                ?: "4/4"
        )
    }
    val stylesForFilter = remember(selectedTsFilter) {
        HarmonyRhythmAnalyzer.stylesForTimeSignature(selectedTsFilter)
    }
    val previewRootMidi = remember(report?.keyRootPc) {
        48 + (report?.keyRootPc ?: 0)
    }
    val previewIsMinor = report?.isMinor ?: false

    StudioCard(
        goldAccent = report != null,
        containerColor = panelBg,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("harmony_rhythm_panel")
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = c.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = c.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "Phân tích Hợp âm & Điệu nhạc",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Nhận diện giọng, hợp âm từng ô nhịp & nghe mẫu điệu 2/4 · 3/4 · 4/4 · 6/8",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (report != null && report.confidencePercent > 0) {
                StudioStatusBadge(
                    text = "${report.confidencePercent}% tin cậy",
                    tone = StudioBadgeTone.ONLINE
                )
            }
        }

        // Active score harmony summary
        if (report != null) {
            Surface(
                color = c.primaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, c.primary.copy(alpha = 0.28f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SummaryPill(label = "Giọng", value = report.estimatedKeyLabel, accent = c.primary)
                        SummaryPill(label = "Nhịp", value = report.timeSignatureLabel, accent = c.secondary)
                        report.detectedStyle?.let { st ->
                            SummaryPill(label = "Gợi ý điệu", value = st.nameVi, accent = c.success)
                        }
                    }

                    if (report.romanProgressionSummary != "—") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Vòng hợp âm: ${report.progressionSummary}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary
                            )
                            Text(
                                text = "Bậc La Mã: ${report.romanProgressionSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.secondary
                            )
                        }
                    }

                    if (report.chordsByMeasure.isNotEmpty()) {
                        Text(
                            text = "Chạm ô nhịp để nghe hợp âm:",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textMuted
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(report.chordsByMeasure, key = { it.measureIndex }) { chord ->
                                Surface(
                                    color = c.surface,
                                    border = BorderStroke(1.dp, c.primary.copy(alpha = 0.32f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { onAuditionMidis(chord.midis) }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = "Ô ${chord.measureNumber}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textMuted
                                        )
                                        Text(
                                            text = chord.symbol,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = c.primary
                                        )
                                        Text(
                                            text = chord.romanNumeral,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Surface(
                color = c.surfaceElevated,
                border = BorderStroke(0.8.dp, c.border),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = c.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Mở một bản nhạc để tự động phân tích hợp âm, hoặc chọn loại nhịp bên dưới để nghe mẫu các điệu đệm!",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                }
            }
        }

        // Time signature switcher chips
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kho điệu đệm theo nhịp",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
                if (playingStyleId != null) {
                    TextButton(
                        onClick = onStopStylePreview,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Dừng mẫu", color = c.error, fontWeight = FontWeight.Bold)
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(HarmonyRhythmAnalyzer.SUPPORTED_TIME_SIGNATURES) { ts ->
                    val selected = ts == selectedTsFilter
                    val isScoreTs = report?.timeSignatureLabel == ts
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTsFilter = ts },
                        label = {
                            Text(
                                text = if (isScoreTs) "$ts ★" else ts,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.primaryContainer,
                            selectedLabelColor = c.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rhythm_ts_chip_$ts")
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stylesForFilter.forEach { style ->
                    val isMatched = report?.detectedStyle?.id == style.id
                    val isPlaying = playingStyleId == style.id
                    RhythmStyleCard(
                        style = style,
                        isMatched = isMatched,
                        isPlaying = isPlaying,
                        onTogglePreview = {
                            if (isPlaying) {
                                onStopStylePreview()
                            } else {
                                onPlayStylePreview(style, previewRootMidi, previewIsMinor)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryPill(label: String, value: String, accent: Color) {
    val c = StudioTheme.colors
    Surface(
        color = c.surface,
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RhythmStyleCard(
    style: RhythmStyleProfile,
    isMatched: Boolean,
    isPlaying: Boolean,
    onTogglePreview: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        color = when {
            isPlaying -> c.primaryContainer.copy(alpha = 0.55f)
            isMatched -> c.secondaryContainer.copy(alpha = 0.32f)
            else -> c.surfaceElevated
        },
        border = BorderStroke(
            width = if (isPlaying || isMatched) 1.2.dp else 0.8.dp,
            color = when {
                isPlaying -> c.primary
                isMatched -> c.secondary.copy(alpha = 0.7f)
                else -> c.border
            }
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rhythm_style_card_${style.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = style.nameVi,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isMatched) {
                        Surface(
                            color = c.successContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "Phù hợp",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = c.success,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "${style.feelVi} · ${style.tempoRangeBpm.first}–${style.tempoRangeBpm.last} BPM",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.primary
                )
                Text(
                    text = "Tay trái: ${style.lhPatternHintVi}",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary
                )
                // Visual beat-dot strip
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    style.beatStrip.forEach { token ->
                        val isBass = token == "B"
                        val isChord = token == "H" || token == "h"
                        val sizeDp = if (token == "B" || token == "H") 20.dp else 16.dp
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(sizeDp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isBass -> c.primary
                                        isChord -> c.secondary.copy(alpha = if (token == "H") 0.85f else 0.45f)
                                        else -> c.border.copy(alpha = 0.4f)
                                    }
                                )
                        ) {
                            Text(
                                text = if (token == "·") "" else token.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isBass || isChord) Color.White else c.textMuted
                            )
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = onTogglePreview,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (isPlaying) c.error.copy(alpha = 0.16f) else c.primaryContainer,
                    contentColor = if (isPlaying) c.error else c.onPrimaryContainer
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("rhythm_play_${style.id}")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Dừng mẫu điệu" else "Nghe mẫu điệu",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (isPlaying) "Dừng" else "Nghe",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
