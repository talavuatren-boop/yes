package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiTranscriptionReport
import com.example.ai.AiTranscriptionUiState
import com.example.ai.TranscriptionEngineMode
import com.example.ai.UnconfiguredBackendRegistry
import com.example.ui.theme.*
import com.example.ui.viewmodel.AudioImportInfo

@Composable
fun AiMusicLabScreen(
    audioImportInfo: AudioImportInfo?,
    transcriptionState: AiTranscriptionUiState,
    pendingSharedFileName: String?,
    engineMode: TranscriptionEngineMode = TranscriptionEngineMode.OFFLINE_FREE,
    onEngineModeChange: (TranscriptionEngineMode) -> Unit = {},
    onRetryOfflineMedia: () -> Unit = {},
    onBack: () -> Unit = {},
    onPickSheetFileForOmr: () -> Unit = {},
    onPickVideoForTranscription: () -> Unit,
    onPickMediaFileForTranscription: () -> Unit,
    onTranscribeLoadedAudio: () -> Unit,
    onClearTranscription: () -> Unit,
    onOpenTranscribedInScore: () -> Unit,
    onOpenTranscribedInWaterfall: () -> Unit,
    onOpenTranscribedInHands: () -> Unit,
    onImportAudioClick: () -> Unit,
    onToggleAudioPreview: () -> Unit
) {
    val registry = remember { UnconfiguredBackendRegistry() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero AI Video/Audio -> Piano Score Studio Card
        item {
            Surface(
                color = StudioSurface,
                border = BorderStroke(1.dp, StudioHairlineGold.copy(alpha = 0.75f)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(StudioHeroTop, StudioSurface, StudioHeroBottom)
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("ai_lab_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Quay về",
                                    tint = StudioTextPrimary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(ChampagneGoldContainer, MuseBlueContainer)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = "AI Piano Transcriber",
                                    tint = ChampagneGoldBright,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "AI Piano Transcription",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = StudioTextPrimary
                                )
                                Text(
                                    text = "Video / PDF / Ảnh Sheet / Audio → Sheet, Waterfall & Bàn tay",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGoldBright
                                )
                            }
                        }
                    }

                    Text(
                        text = "Chọn PDF/Ảnh bản nhạc, Video chơi đàn hoặc Audio để dịch sang Sheet, Waterfall & Bàn tay. Mặc định dùng bộ giải mã Offline trên máy (100% miễn phí, không cần mạng hay API trả phí).",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TranscriptionEngineMode.entries.forEach { mode ->
                            val selected = engineMode == mode
                            FilterChip(
                                selected = selected,
                                onClick = { onEngineModeChange(mode) },
                                shape = RoundedCornerShape(50),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = if (mode == TranscriptionEngineMode.OFFLINE_FREE) {
                                        StudioSuccess.copy(alpha = 0.2f)
                                    } else {
                                        ChampagneGoldContainer
                                    },
                                    selectedLabelColor = if (mode == TranscriptionEngineMode.OFFLINE_FREE) {
                                        StudioSuccess
                                    } else {
                                        ChampagneGoldBright
                                    }
                                ),
                                label = {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                modifier = Modifier.testTag("engine_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onPickVideoForTranscription,
                            enabled = transcriptionState !is AiTranscriptionUiState.PreparingMedia &&
                                transcriptionState !is AiTranscriptionUiState.Transcribing,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ChampagneGold,
                                contentColor = StudioBg
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pick_video_transcribe_button")
                        ) {
                            Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Chọn Video", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = onPickMediaFileForTranscription,
                            enabled = transcriptionState !is AiTranscriptionUiState.PreparingMedia &&
                                transcriptionState !is AiTranscriptionUiState.Transcribing,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MuseBlue.copy(alpha = 0.75f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MuseBlueContainer.copy(alpha = 0.45f),
                                contentColor = MuseBlueBright
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pick_media_transcribe_button")
                        ) {
                            Icon(Icons.Outlined.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("File Audio/Video", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    OutlinedButton(
                        onClick = onPickSheetFileForOmr,
                        enabled = transcriptionState !is AiTranscriptionUiState.PreparingMedia &&
                            transcriptionState !is AiTranscriptionUiState.Transcribing,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = ChampagneGoldContainer.copy(alpha = 0.45f),
                            contentColor = ChampagneGoldBright
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("pick_sheet_omr_button")
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Chuyển PDF / Ảnh Sheet → Waterfall & Bàn tay",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    // Feature capability badges
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tags = listOf(
                            "Đúng Key & Hóa biểu",
                            "Tách Tay Phải / Trái",
                            "Ngón tay 1–5",
                            "Ped. / * Markings",
                            "Share trực tiếp"
                        )
                        items(tags) { tag ->
                            Surface(
                                color = StudioSurfaceHighest.copy(alpha = 0.85f),
                                border = BorderStroke(0.6.dp, StudioBorder),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Incoming Shared Media / Active Transcription Pipeline State
        item {
            AnimatedVisibility(
                visible = transcriptionState !is AiTranscriptionUiState.Idle || pendingSharedFileName != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                when (transcriptionState) {
                    is AiTranscriptionUiState.PreparingMedia -> {
                        TranscriptionProgressCard(
                            title = "Đang chuẩn bị media: ${transcriptionState.fileName}",
                            subtitle = transcriptionState.detail,
                            charsStreamed = 0,
                            indeterminate = true,
                            onCancel = onClearTranscription
                        )
                    }
                    is AiTranscriptionUiState.Transcribing -> {
                        TranscriptionProgressCard(
                            title = "Đang dịch sang bản nhạc: ${transcriptionState.fileName}",
                            subtitle = transcriptionState.stageLabel,
                            charsStreamed = transcriptionState.streamedChars,
                            indeterminate = true,
                            onCancel = onClearTranscription
                        )
                    }
                    is AiTranscriptionUiState.Error -> {
                        Surface(
                            color = Color(0xFF241317),
                            border = BorderStroke(1.dp, StudioError.copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = StudioError)
                                    Text(
                                        text = "Phiên âm chưa thành công",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StudioTextPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (transcriptionState.fileName != null) {
                                    Text(
                                        text = transcriptionState.fileName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioTextMuted
                                    )
                                }
                                Text(
                                    text = transcriptionState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioTextSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onClearTranscription,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text("Đóng")
                                    }
                                    if (engineMode == TranscriptionEngineMode.GEMINI_CLOUD) {
                                        Button(
                                            onClick = onRetryOfflineMedia,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = StudioSuccess.copy(alpha = 0.24f),
                                                contentColor = StudioSuccess
                                            )
                                        ) {
                                            Text("Dịch Offline (Miễn phí)")
                                        }
                                    } else {
                                        Button(
                                            onClick = onPickVideoForTranscription,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MuseBlue)
                                        ) {
                                            Text("Thử file khác")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is AiTranscriptionUiState.Success -> {
                        TranscriptionSuccessCard(
                            report = transcriptionState.report,
                            onOpenScore = onOpenTranscribedInScore,
                            onOpenWaterfall = onOpenTranscribedInWaterfall,
                            onOpenHands = onOpenTranscribedInHands,
                            onClear = onClearTranscription
                        )
                    }
                    AiTranscriptionUiState.Idle -> {
                        if (pendingSharedFileName != null) {
                            TranscriptionProgressCard(
                                title = "Đã nhận video chia sẻ: $pendingSharedFileName",
                                subtitle = "Đang khởi tạo AI phiên âm...",
                                charsStreamed = 0,
                                indeterminate = true,
                                onCancel = onClearTranscription
                            )
                        }
                    }
                }
            }
        }

        // Local Audio File Inspector & Previewer (MediaMetadataRetriever + MediaExtractor + MediaPlayer)
        item {
            Surface(
                color = StudioSurface,
                border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = MuseBlueBright)
                            Text(
                                text = "Local Audio Inspector",
                                style = MaterialTheme.typography.titleMedium,
                                color = StudioTextPrimary
                            )
                        }
                        Button(
                            onClick = onImportAudioClick,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary),
                            modifier = Modifier.testTag("import_audio_lab_button")
                        ) {
                            Text("Load Audio", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (audioImportInfo == null) {
                        Text(
                            text = "Chọn tệp MP3, WAV hoặc M4A để kiểm tra tần số lấy mẫu, số kênh, nghe thử hoặc dịch trực tiếp sang bản nhạc Piano.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    } else {
                        val secs = audioImportInfo.durationMs / 1000
                        val durStr = "%d:%02d".format(secs / 60, secs % 60)
                        Surface(
                            color = StudioSurfaceElevated,
                            border = BorderStroke(1.dp, StudioBorder),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = audioImportInfo.fileName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = StudioTextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$durStr · ${audioImportInfo.sampleRateHz} Hz · ${audioImportInfo.channelCount}ch · ${audioImportInfo.mimeType}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MuseBlueBright
                                        )
                                    }
                                    FilledIconButton(
                                        onClick = onToggleAudioPreview,
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = MuseBlue,
                                            contentColor = StudioTextPrimary
                                        )
                                    ) {
                                        Icon(
                                            if (audioImportInfo.isPlayingPreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = "Preview imported audio"
                                        )
                                    }
                                }

                                Button(
                                    onClick = onTranscribeLoadedAudio,
                                    enabled = transcriptionState !is AiTranscriptionUiState.PreparingMedia &&
                                        transcriptionState !is AiTranscriptionUiState.Transcribing,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ChampagneGoldContainer,
                                        contentColor = ChampagneGoldBright
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Dịch bản âm thanh này sang Sheet Piano", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Studio Pipeline Status Cards
        item {
            BackendIntegrationCard(
                title = "Gemini Multimodal Piano Transcription",
                subtitle = "Video / Audio / Share → MusicXML (Key, BPM, RH/LH, Pedal)",
                icon = Icons.Outlined.AutoAwesome,
                isConfigured = registry.audioTranscription.isConfigured,
                requirement = registry.audioTranscription.requiredBackendDescription,
                credentialsNeeded = "Firebase AI Logic + App Check Active"
            )
        }
        item {
            BackendIntegrationCard(
                title = "PDF Optical Music Recognition (OMR)",
                subtitle = "PDF / Sheet Image -> Editable MusicXML",
                icon = Icons.Outlined.DocumentScanner,
                isConfigured = registry.pdfOmr.isConfigured,
                requirement = registry.pdfOmr.requiredBackendDescription,
                credentialsNeeded = "OMR worker endpoint (Audiveris / Oemer) returning MusicXML 3.1."
            )
        }
        item {
            BackendIntegrationCard(
                title = "Stem Separation",
                subtitle = "Vocals · Piano · Bass · Drums",
                icon = Icons.Outlined.Tune,
                isConfigured = registry.stemSeparation.isConfigured,
                requirement = registry.stemSeparation.requiredBackendDescription,
                credentialsNeeded = "Backend endpoint URL + Bearer API token for Demucs worker."
            )
        }
    }
}

@Composable
private fun TranscriptionProgressCard(
    title: String,
    subtitle: String,
    charsStreamed: Int,
    indeterminate: Boolean,
    onCancel: () -> Unit
) {
    Surface(
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, MuseBlue.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        color = ChampagneGoldBright,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )
                    }
                }
                TextButton(onClick = onCancel) {
                    Text("Hủy", color = StudioTextMuted)
                }
            }
            if (indeterminate) {
                LinearProgressIndicator(
                    color = ChampagneGoldBright,
                    trackColor = StudioBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
            if (charsStreamed > 0) {
                val msg = if (charsStreamed <= 100) {
                    "Tiến độ phân tích trên máy: $charsStreamed%"
                } else {
                    "Đã giải mã $charsStreamed ký tự dữ liệu nốt nhạc..."
                }
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MuseBlueBright
                )
            }
        }
    }
}

@Composable
private fun TranscriptionSuccessCard(
    report: AiTranscriptionReport,
    onOpenScore: () -> Unit,
    onOpenWaterfall: () -> Unit,
    onOpenHands: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        color = StudioSurfaceElevated,
        border = BorderStroke(1.dp, StudioSuccess.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_transcription_success_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(StudioSuccess)
                        )
                        Text(
                            text = "ĐÃ LƯU VÀO MY LIBRARY",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioSuccess,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = report.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = StudioTextPrimary
                    )
                    Text(
                        text = "${report.composer} · ${report.sourceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary
                    )
                }
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss report", tint = StudioTextMuted)
                }
            }

            // Key, Time, BPM, Bars, Notes, Pedal specs
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val badges = listOf(
                    Triple("Key: ${report.detectedKey}", ChampagneGoldContainer, ChampagneGoldBright),
                    Triple("Nhịp ${report.timeSignatureLabel}", MuseBlueContainer, MuseBlueBright),
                    Triple("${report.tempoBpm} BPM", StudioSurfaceHighest, StudioTextPrimary),
                    Triple("${report.measureCount} ô nhịp", StudioSurfaceHighest, StudioTextSecondary),
                    Triple("${report.noteCount} nốt", StudioSurfaceHighest, StudioTextSecondary),
                    Triple("${report.pedalEventCount} Pedal", StudioSurfaceHighest, ChampagneGoldBright)
                )
                items(badges) { (label, bg, fg) ->
                    Surface(color = bg, shape = RoundedCornerShape(50)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (report.chordProgression.isNotEmpty()) {
                Text(
                    text = "Hòa âm: ${report.chordProgression.joinToString(" → ")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ChampagneGoldBright
                )
            }

            Text(
                text = report.musicalAnalysis,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )

            // Instant jump to Score / Waterfall / 3D Hands
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenScore,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Article, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Mở Sheet", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Button(
                    onClick = onOpenWaterfall,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = StudioBg),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Icon(Icons.Outlined.Piano, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Waterfall", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenHands,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StudioBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Icon(Icons.Outlined.PanTool, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bàn Tay", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BackendIntegrationCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isConfigured: Boolean,
    requirement: String,
    credentialsNeeded: String
) {
    Surface(
        color = StudioSurface,
        border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(icon, contentDescription = null, tint = if (isConfigured) ChampagneGoldBright else StudioTextSecondary)
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                    }
                }
                Surface(
                    color = if (isConfigured) StudioSuccess.copy(alpha = 0.2f) else StudioSurfaceHighest,
                    border = BorderStroke(1.dp, if (isConfigured) StudioSuccess else StudioBorder),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = if (isConfigured) "Active" else "Offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isConfigured) StudioSuccess else StudioTextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
            Text(requirement, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            Text(
                text = "Status: $credentialsNeeded",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTextMuted
            )
        }
    }
}
