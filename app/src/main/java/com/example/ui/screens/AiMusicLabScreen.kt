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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiModuleCapability
import com.example.ai.AiTranscriptionReport
import com.example.ai.AiTranscriptionUiState
import com.example.ai.LocalPianoAiCapabilities
import com.example.ai.SeparatedStemResult
import com.example.ai.StemType
import com.example.ai.TranscriptionEngineMode
import com.example.ai.VerificationIssue
import com.example.music.audio.LiveMicSnapshot
import com.example.music.audio.LiveMicState
import com.example.music.model.Pitch
import com.example.music.omr.EngineHealthInfo
import com.example.music.omr.MultiEngineConsensusResult
import com.example.ui.components.MultiEngineOmrCard
import com.example.ui.components.StudioBadgeTone
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioSecondaryButton
import com.example.ui.components.StudioSectionHeader
import com.example.ui.components.StudioStatusBadge
import com.example.ui.components.StudioTokens
import com.example.ui.theme.StudioTheme
import com.example.ui.viewmodel.AudioImportInfo

/**
 * Feature flag: Audio, Video & Live Microphone transcription controls enabled.
 */
private const val ENABLE_AUDIO_VIDEO_CAMERA_IMPORTS = true

@Composable
fun AiMusicLabScreen(
    audioImportInfo: AudioImportInfo?,
    transcriptionState: AiTranscriptionUiState,
    pendingSharedFileName: String?,
    activeScoreTitle: String = "No Score",
    hasActiveNotationScore: Boolean = false,
    activeScoreIsAiArrangement: Boolean = false,
    activeScoreProvenance: String = "Original",
    uncertainIssues: List<VerificationIssue> = emptyList(),
    separatedStems: List<SeparatedStemResult> = emptyList(),
    isSeparatingStems: Boolean = false,
    playingStemType: StemType? = null,
    hasStageBackdrop: Boolean = false,
    engineMode: TranscriptionEngineMode = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI,
    onEngineModeChange: (TranscriptionEngineMode) -> Unit = {},
    onRetryOfflineMedia: () -> Unit = {},
    onBack: () -> Unit = {},
    onPickSheetFileForOmr: () -> Unit = {},
    onPickVideoForTranscription: () -> Unit,
    onPickMediaFileForTranscription: () -> Unit,
    onPickMidiToSheet: () -> Unit = {},
    onPickAudioForStems: () -> Unit = {},
    onSeparateLoadedAudioStems: () -> Unit = {},
    onTogglePlayStem: (SeparatedStemResult) -> Unit = {},
    onTranscribeStem: (SeparatedStemResult) -> Unit = {},
    onTranscribeLoadedAudio: () -> Unit,
    onAnalyzeActiveScore: () -> Unit = {},
    onApplyAiFingering: () -> Unit = {},
    onApplyAiPedal: () -> Unit = {},
    onGenerateAutoArrangement: () -> Unit = {},
    onConfirmUncertainNote: (Int, String, Boolean) -> Unit = { _, _, _ -> },
    onExportActiveXml: () -> Unit = {},
    onExportActiveMidi: () -> Unit = {},
    onExportActivePdf: () -> Unit = {},
    onClearTranscription: () -> Unit,
    onOpenTranscribedInScore: () -> Unit,
    onOpenTranscribedInWaterfall: () -> Unit,
    onOpenTranscribedInHands: () -> Unit,
    onImportAudioClick: () -> Unit,
    onToggleAudioPreview: () -> Unit,
    omrBackendUrl: String = "",
    engineStatuses: List<EngineHealthInfo> = emptyList(),
    lastConsensusResult: MultiEngineConsensusResult? = null,
    onSaveOmrBackendUrl: (String) -> Unit = {},
    onRefreshOmrStatuses: () -> Unit = {},
    onSendActiveToStudio: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    liveMicSnapshot: LiveMicSnapshot = LiveMicSnapshot(),
    connectedMidiCount: Int = 0,
    onStartLiveMic: () -> Unit = {},
    onPauseLiveMic: () -> Unit = {},
    onResumeLiveMic: () -> Unit = {},
    onStopLiveMic: () -> Unit = {},
    onClearLiveMic: () -> Unit = {},
    onConvertLiveMicToScore: () -> Unit = {},
    onOpenMidiSheet: () -> Unit = {}
) {
    val c = StudioTheme.colors
    val capabilities = LocalPianoAiCapabilities.modules
    val isBusy = isSeparatingStems ||
        transcriptionState is AiTranscriptionUiState.PreparingMedia ||
        transcriptionState is AiTranscriptionUiState.Transcribing

    val panelBg = if (hasStageBackdrop) c.surface.copy(alpha = 0.92f) else c.surface
    val cardCorner = RoundedCornerShape(8.dp)
    val btnCorner = RoundedCornerShape(6.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasStageBackdrop) Color.Transparent else c.bg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 960.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Clean Commercial AI Music Lab Header & Active Import Deck (PDF + MIDI)
            item {
                StudioCard(
                    goldAccent = true,
                    containerColor = panelBg,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ai_lab_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = c.textPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "AI Music Lab",
                                style = MaterialTheme.typography.headlineMedium,
                                color = c.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Sheet OMR, MIDI analysis & score intelligence",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val backendOnline = omrBackendUrl.isNotBlank() && engineStatuses.any { it.available }
                        StudioStatusBadge(
                            text = if (backendOnline) "Online" else if (omrBackendUrl.isBlank()) "Not configured" else "Offline",
                            tone = if (backendOnline) StudioBadgeTone.ONLINE else if (omrBackendUrl.isBlank()) StudioBadgeTone.NOT_CONFIGURED else StudioBadgeTone.OFFLINE,
                            showDot = true,
                            modifier = Modifier.testTag("engine_mode_${engineMode.name.lowercase()}")
                        )
                        IconButton(
                            onClick = onOpenGuide,
                            modifier = Modifier.size(48.dp).testTag("ai_lab_guide_button")
                        ) {
                            Icon(Icons.Outlined.HelpOutline, contentDescription = "Hướng dẫn AI Music Lab", tint = c.primary)
                        }
                    }

                    HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border.copy(alpha = 0.7f))

                    StudioSectionHeader(
                        label = "Import & Recognition",
                        subtitle = "PDF OMR, MIDI, Audio, Video & Live Mic → Sheet → MIDI đều đã sẵn sàng hoạt động."
                    )

                    if (ENABLE_AUDIO_VIDEO_CAMERA_IMPORTS) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioPrimaryButton(
                                text = "Video → Sheet",
                                icon = Icons.Outlined.VideoLibrary,
                                onClick = onPickVideoForTranscription,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).testTag("pick_video_transcribe_button")
                            )
                            StudioSecondaryButton(
                                text = "Audio → Sheet",
                                icon = Icons.Outlined.AudioFile,
                                onClick = onPickMediaFileForTranscription,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).testTag("pick_media_transcribe_button")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioPrimaryButton(
                            text = "Import PDF",
                            icon = Icons.Outlined.PictureAsPdf,
                            onClick = onPickSheetFileForOmr,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).testTag("pick_sheet_omr_button")
                        )
                        StudioSecondaryButton(
                            text = "Import MIDI",
                            icon = Icons.Outlined.Piano,
                            onClick = onPickMidiToSheet,
                            enabled = !isBusy,
                            modifier = Modifier.weight(1f).testTag("pick_midi_transcribe_button")
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tags = listOf(
                            "Audiveris OMR (PDF)",
                            "Direct MIDI Import",
                            "Key & Meter Detection",
                            "Viterbi Fingerings 1–5",
                            "Uncertain Note Review"
                        )
                        items(tags) { tag ->
                            StudioStatusBadge(text = tag, tone = StudioBadgeTone.INFO)
                        }
                    }
                }
            }

            // AI Trans Live Voice (Firebase AI Logic + App Check + SpeechRecognizer / Gemini Audio + TTS)
            item {
                AiLiveVoicePanel(
                    hasStageBackdrop = hasStageBackdrop,
                    modifier = Modifier.fillMaxWidth().testTag("ai_live_voice_panel")
                )
            }

            // Live Microphone -> Live Sheet -> MIDI Card
            item {
                val micListening = liveMicSnapshot.state == LiveMicState.LISTENING
                val micPaused = liveMicSnapshot.state == LiveMicState.PAUSED
                val hasCaptured = liveMicSnapshot.capturedNotes.isNotEmpty()
                val bassCount = liveMicSnapshot.capturedNotes.count { it.isBass }
                val melodyCount = liveMicSnapshot.capturedNotes.size - bassCount
                StudioCard(
                    goldAccent = micListening,
                    containerColor = panelBg,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Mic → Sheet → MIDI",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary
                            )
                            Text(
                                text = "AudioRecord FFT thời gian thực · Tách Bass (<C4) / Melody (≥C4) & cảnh báo nốt chưa chắc chắn",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary
                            )
                        }
                        StudioStatusBadge(
                            text = when (liveMicSnapshot.state) {
                                LiveMicState.LISTENING -> "Đang nghe"
                                LiveMicState.PAUSED -> "Tạm dừng"
                                LiveMicState.ERROR -> "Lỗi Mic"
                                LiveMicState.IDLE -> "Sẵn sàng"
                            },
                            tone = when (liveMicSnapshot.state) {
                                LiveMicState.LISTENING -> StudioBadgeTone.ONLINE
                                LiveMicState.PAUSED -> StudioBadgeTone.INFO
                                LiveMicState.ERROR -> StudioBadgeTone.OFFLINE
                                LiveMicState.IDLE -> StudioBadgeTone.NOT_CONFIGURED
                            },
                            showDot = true
                        )
                    }

                    if (connectedMidiCount > 0) {
                        Surface(
                            color = c.successContainer,
                            border = BorderStroke(1.dp, c.success.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.Cable, contentDescription = null, tint = c.success, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "Đã kết nối $connectedMidiCount bàn phím MIDI — ưu tiên dữ liệu MIDI thật chính xác 100% thay vì ước lượng mic.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.success,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onOpenMidiSheet,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("MIDI", fontWeight = FontWeight.Bold, color = c.success)
                                }
                            }
                        }
                    }

                    liveMicSnapshot.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.error
                        )
                    }

                    // Live RMS bar & Chord / Confidence telemetry
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { liveMicSnapshot.rmsLevel.coerceIn(0f, 1f) },
                            color = if (micListening) c.primary else c.textMuted,
                            trackColor = c.surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hợp âm: ${liveMicSnapshot.activeChordLabel}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = c.primary
                            )
                            Text(
                                text = "Tin cậy: ${(liveMicSnapshot.averageConfidence * 100).toInt()}% · $melodyCount Melody · $bassCount Bass",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary
                            )
                        }
                        if (liveMicSnapshot.activeMidis.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(liveMicSnapshot.activeMidis) { midi ->
                                    val isBass = midi < 60
                                    Surface(
                                        color = if (isBass) c.secondaryContainer else c.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "${Pitch.fromMidi(midi).label} (${if (isBass) "Bass" else "Mel"})",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isBass) c.secondary else c.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!micListening && !micPaused) {
                            StudioPrimaryButton(
                                text = "Bắt đầu nghe",
                                icon = Icons.Outlined.Mic,
                                onClick = onStartLiveMic,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_start_button")
                            )
                        } else if (micListening) {
                            StudioSecondaryButton(
                                text = "Tạm dừng",
                                icon = Icons.Outlined.Pause,
                                onClick = onPauseLiveMic,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_pause_button")
                            )
                            StudioPrimaryButton(
                                text = "Dừng",
                                icon = Icons.Outlined.Stop,
                                onClick = onStopLiveMic,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_stop_button")
                            )
                        } else {
                            StudioPrimaryButton(
                                text = "Tiếp tục",
                                icon = Icons.Outlined.PlayArrow,
                                onClick = onResumeLiveMic,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_resume_button")
                            )
                            StudioSecondaryButton(
                                text = "Dừng",
                                icon = Icons.Outlined.Stop,
                                onClick = onStopLiveMic,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_stop_button")
                            )
                        }
                    }

                    if (hasCaptured) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioPrimaryButton(
                                text = "Mở thành Sheet (${liveMicSnapshot.capturedNotes.size} nốt)",
                                icon = Icons.Outlined.MusicNote,
                                onClick = onConvertLiveMicToScore,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_mic_to_score_button")
                            )
                            IconButton(
                                onClick = onClearLiveMic,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("live_mic_clear_button")
                            ) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Xoá bản thu", tint = c.error)
                            }
                        }
                    }
                }
            }

            // Multi-Engine OMR Server, License & Consensus Status Card
            item {
                MultiEngineOmrCard(
                    backendUrl = omrBackendUrl,
                    engineStatuses = engineStatuses,
                    lastConsensus = lastConsensusResult,
                    panelBg = panelBg,
                    onSaveBackendUrl = onSaveOmrBackendUrl,
                    onRefreshStatuses = onRefreshOmrStatuses
                )
            }

            // Active Transcription / Separation Progress, Error or Success Report
            item {
                AnimatedVisibility(
                    visible = transcriptionState !is AiTranscriptionUiState.Idle || pendingSharedFileName != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    when (transcriptionState) {
                        is AiTranscriptionUiState.PreparingMedia -> {
                            TranscriptionProgressCard(
                                title = "Preparing media: ${transcriptionState.fileName}",
                                subtitle = transcriptionState.detail,
                                progressPct = 10,
                                onCancel = onClearTranscription
                            )
                        }
                        is AiTranscriptionUiState.Transcribing -> {
                            TranscriptionProgressCard(
                                title = "Processing: ${transcriptionState.fileName}",
                                subtitle = transcriptionState.stageLabel,
                                progressPct = transcriptionState.streamedChars,
                                onCancel = onClearTranscription
                            )
                        }
                        is AiTranscriptionUiState.Error -> {
                            Surface(
                                color = c.errorSurface,
                                border = BorderStroke(1.dp, c.error.copy(alpha = 0.7f)),
                                shape = cardCorner,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = c.error)
                                        Text(
                                            text = "Analysis Could Not Complete",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = c.textPrimary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    if (transcriptionState.fileName != null) {
                                        Text(
                                            text = transcriptionState.fileName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textMuted
                                        )
                                    }
                                    Text(
                                        text = transcriptionState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = c.textSecondary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = onClearTranscription,
                                            shape = btnCorner,
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Dismiss")
                                        }
                                        Button(
                                            onClick = onRetryOfflineMedia,
                                            shape = btnCorner,
                                            colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Retry")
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
                                    title = "Shared media received: $pendingSharedFileName",
                                    subtitle = "Starting Studio AI pipeline...",
                                    progressPct = 5,
                                    onCancel = onClearTranscription
                                )
                            }
                        }
                    }
                }
            }

            // Vocal & Instrument Stem Separation Deck (hidden with Audio/Video flag; engine retained)
            if (ENABLE_AUDIO_VIDEO_CAMERA_IMPORTS) {
                item {
                Surface(
                    color = panelBg,
                    border = BorderStroke(0.9.dp, c.border),
                    shape = cardCorner,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "VOCAL & INSTRUMENT STEM SEPARATOR",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.secondary
                                )
                                Text(
                                    text = "Isolate center vocals, stereo piano accompaniment, bass & percussive stems into playable WAV tracks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textSecondary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onPickAudioForStems,
                                enabled = !isBusy,
                                shape = btnCorner,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.primaryContainer,
                                    contentColor = c.onPrimaryContainer
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("separate_stems_button")
                            ) {
                                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Separate Stems (File)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                            if (audioImportInfo != null) {
                                OutlinedButton(
                                    onClick = onSeparateLoadedAudioStems,
                                    enabled = !isBusy,
                                    shape = btnCorner,
                                    border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.7f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("Split Loaded Track", style = MaterialTheme.typography.labelMedium, color = c.secondary, maxLines = 1)
                                }
                            }
                        }

                        if (separatedStems.isNotEmpty()) {
                            HorizontalDivider(thickness = 0.6.dp, color = c.border.copy(alpha = 0.65f))
                            separatedStems.forEach { stem ->
                                val isPlaying = playingStemType == stem.stemType
                                Surface(
                                    color = c.surfaceElevated,
                                    border = BorderStroke(
                                        0.9.dp,
                                        if (isPlaying) c.secondary else c.border
                                    ),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledIconButton(
                                            onClick = { onTogglePlayStem(stem) },
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = if (isPlaying) c.secondary else c.surfaceHighest,
                                                contentColor = if (isPlaying) c.onSecondary else c.textPrimary
                                            ),
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = "Play ${stem.stemType.label} stem"
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stem.stemType.label,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = c.textPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${stem.outputFile.name} · ${stem.sampleRateHz} Hz WAV",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = c.textMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onTranscribeStem(stem) },
                                            enabled = !isBusy,
                                            shape = btnCorner,
                                            border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.7f)),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("→ Sheet", style = MaterialTheme.typography.labelSmall, color = c.secondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }

            // Active Score Console: Original vs AI Arrangement, Harmony, Fingering, Pedal & Exports
            if (hasActiveNotationScore) {
                item {
                    Surface(
                        color = panelBg,
                        border = BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.55f)),
                        shape = cardCorner
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "ACTIVE SCORE ARRANGEMENT & EXPORTS",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = c.secondary
                                    )
                                    Text(
                                        text = activeScoreTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    color = if (activeScoreIsAiArrangement) c.secondaryContainer else c.primaryContainer,
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (activeScoreIsAiArrangement) c.secondary else c.primary
                                    ),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = if (activeScoreIsAiArrangement) "AI Arrangement" else activeScoreProvenance.ifBlank { "Original" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (activeScoreIsAiArrangement) c.onSecondaryContainer else c.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onAnalyzeActiveScore,
                                    enabled = !isBusy,
                                    shape = btnCorner,
                                    border = BorderStroke(1.dp, c.primary.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_analyze_active_button")
                                ) {
                                    Text("Analyze", style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onApplyAiFingering,
                                    enabled = !isBusy,
                                    shape = btnCorner,
                                    border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_refinger_active_button")
                                ) {
                                    Text("Fingers", style = MaterialTheme.typography.labelSmall, color = c.onSecondaryContainer, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onApplyAiPedal,
                                    enabled = !isBusy,
                                    shape = btnCorner,
                                    border = BorderStroke(1.dp, c.success.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_pedal_active_button")
                                ) {
                                    Text("Pedal", style = MaterialTheme.typography.labelSmall, color = c.success, maxLines = 1)
                                }
                                Button(
                                    onClick = onGenerateAutoArrangement,
                                    enabled = !isBusy,
                                    shape = btnCorner,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.secondary,
                                        contentColor = c.onSecondary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_auto_arrange_button")
                                ) {
                                    Text("Auto LH/RH", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onExportActiveXml,
                                    shape = btnCorner,
                                    border = BorderStroke(0.9.dp, c.border),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text("Export XML", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onExportActiveMidi,
                                    shape = btnCorner,
                                    border = BorderStroke(0.9.dp, c.border),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text("Export MIDI", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onExportActivePdf,
                                    shape = btnCorner,
                                    border = BorderStroke(0.9.dp, c.border),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Text("Export PDF", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                            StudioPrimaryButton(
                                text = "Send to Studio (Multi-Track)",
                                icon = Icons.Outlined.Tune,
                                onClick = onSendActiveToStudio,
                                modifier = Modifier.fillMaxWidth().testTag("ai_send_to_studio_button")
                            )
                        }
                    }
                }
            }

            // Flagged Uncertain Notes Review Panel
            if (uncertainIssues.isNotEmpty()) {
                item {
                    Surface(
                        color = c.warningSurface,
                        border = BorderStroke(1.dp, c.warning.copy(alpha = 0.75f)),
                        shape = cardCorner,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.ReportProblem, contentDescription = null, tint = c.warning, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "FLAGGED UNCERTAIN NOTES (${uncertainIssues.size})",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.warning
                                )
                            }
                            Text(
                                text = "Low-confidence detections are preserved & highlighted instead of guessed. Confirm or remove each note:",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                            uncertainIssues.take(8).forEach { issue ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "M.${issue.measureNumber} Beat ${"%.1f".format(issue.beatPosition)} · ${(issue.confidence * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = c.textPrimary
                                        )
                                        Text(
                                            text = issue.detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onConfirmUncertainNote(issue.measureNumber, issue.noteId, true) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = "Confirm note", tint = c.success)
                                    }
                                    IconButton(
                                        onClick = { onConfirmUncertainNote(issue.measureNumber, issue.noteId, false) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove note", tint = c.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Local Audio Inspector & Previewer (hidden while Audio/Video imports are disabled; engine preserved)
            if (ENABLE_AUDIO_VIDEO_CAMERA_IMPORTS) {
                item {
                Surface(
                    color = panelBg,
                    border = BorderStroke(0.9.dp, c.border),
                    shape = cardCorner
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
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
                                Icon(Icons.Outlined.GraphicEq, contentDescription = null, tint = c.secondary)
                                Text(
                                    text = "AUDIO TRACK INSPECTOR",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.secondary
                                )
                            }
                            Button(
                                onClick = onImportAudioClick,
                                shape = btnCorner,
                                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("import_audio_lab_button")
                            ) {
                                Text("Load Audio", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (audioImportInfo == null) {
                            Text(
                                text = "Inspect sample rate, channels, and duration of MP3, WAV, or M4A tracks, preview playback, split stems, or transcribe to piano notation.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                        } else {
                            val secs = audioImportInfo.durationMs / 1000
                            val durStr = "%d:%02d".format(secs / 60, secs % 60)
                            Surface(
                                color = c.surfaceElevated,
                                border = BorderStroke(0.9.dp, c.border),
                                shape = RoundedCornerShape(6.dp)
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
                                                color = c.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "$durStr · ${audioImportInfo.sampleRateHz} Hz · ${audioImportInfo.channelCount}ch",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = c.onPrimaryContainer
                                            )
                                        }
                                        FilledIconButton(
                                            onClick = onToggleAudioPreview,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = c.primary,
                                                contentColor = c.onPrimary
                                            ),
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                if (audioImportInfo.isPlayingPreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = "Preview imported audio"
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = onTranscribeLoadedAudio,
                                        enabled = !isBusy,
                                        shape = btnCorner,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = c.secondaryContainer,
                                            contentColor = c.onSecondaryContainer
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Transcribe Loaded Audio to Sheet", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }

            // Engine Architecture Specs
            items(capabilities, key = { it.id }) { cap ->
                val icon = when (cap.id) {
                    "audio_dsp" -> Icons.Outlined.AutoAwesome
                    "vision_omr" -> Icons.Outlined.DocumentScanner
                    else -> Icons.Outlined.Tune
                }
                AiCapabilityCard(capability = cap, icon = icon, panelBg = panelBg)
            }
        }
    }
}

@Composable
private fun TranscriptionProgressCard(
    title: String,
    subtitle: String,
    progressPct: Int,
    onCancel: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        color = c.surfaceElevated,
        border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(8.dp),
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        color = c.secondary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                    }
                }
                TextButton(onClick = onCancel, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text("Cancel", color = c.textMuted)
                }
            }
            if (progressPct in 1..100) {
                LinearProgressIndicator(
                    progress = { (progressPct / 100f).coerceIn(0.05f, 1f) },
                    color = c.secondary,
                    trackColor = c.bg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )
                Text(
                    text = "Studio AI progress: $progressPct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.secondary
                )
            } else {
                LinearProgressIndicator(
                    color = c.secondary,
                    trackColor = c.bg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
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
    val c = StudioTheme.colors
    Surface(
        color = c.surfaceElevated,
        border = BorderStroke(1.dp, c.success.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_transcription_success_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(c.success)
                        )
                        Text(
                            text = "STUDIO AI REPORT · ${report.confidencePercent}% CONFIDENCE",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.success,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = report.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "${report.composer} · ${report.sourceLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                }
                IconButton(onClick = onClear, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss report", tint = c.textMuted)
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val badges = listOf(
                    Triple("Key: ${report.detectedKey}", c.secondaryContainer, c.onSecondaryContainer),
                    Triple("Meter ${report.timeSignatureLabel}", c.primaryContainer, c.onPrimaryContainer),
                    Triple("${report.tempoBpm} BPM", c.surfaceHighest, c.textPrimary),
                    Triple(report.difficultyEstimate, c.successContainer, c.success),
                    Triple("${report.rhNoteCount} RH / ${report.lhNoteCount} LH", c.surfaceHighest, c.textSecondary),
                    Triple("Range ${report.pitchRangeLabel}", c.surfaceHighest, c.textSecondary),
                    Triple("${report.pedalEventCount} Pedal", c.surfaceHighest, c.onSecondaryContainer)
                )
                items(badges) { (label, bg, fg) ->
                    Surface(color = bg, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = fg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (report.chordProgression.isNotEmpty()) {
                Text(
                    text = "Harmony: ${report.chordProgression.joinToString(" → ")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.secondary
                )
            }

            Text(
                text = report.musicalAnalysis,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary
            )

            if (report.practiceTips.isNotEmpty()) {
                Surface(
                    color = c.bg.copy(alpha = 0.72f),
                    border = BorderStroke(0.7.dp, c.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Practice Notes",
                            style = MaterialTheme.typography.labelMedium,
                            color = c.secondary,
                            fontWeight = FontWeight.Bold
                        )
                        report.practiceTips.forEach { tip ->
                            Text(
                                text = "• $tip",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenScore,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Article, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Score", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Button(
                    onClick = onOpenWaterfall,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = c.secondary, contentColor = c.onSecondary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.Piano, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Waterfall", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenHands,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, c.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.PanTool, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("3D Hands", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AiCapabilityCard(
    capability: AiModuleCapability,
    icon: ImageVector,
    panelBg: Color
) {
    val c = StudioTheme.colors
    val (badgeLabel, badgeTone) = when (capability.id) {
        "audio_dsp" -> "Disabled" to StudioBadgeTone.DISABLED
        "vision_omr" -> "Offline Draft" to StudioBadgeTone.NOT_CONFIGURED
        else -> "On-Device" to StudioBadgeTone.ONLINE
    }
    StudioCard(
        containerColor = panelBg,
        contentPadding = PaddingValues(12.dp)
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
                Icon(icon, contentDescription = null, tint = c.secondary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        capability.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        capability.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            StudioStatusBadge(text = badgeLabel, tone = badgeTone, showDot = true)
        }
        Text(capability.algorithmSummary, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}
