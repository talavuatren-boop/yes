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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiModuleCapability
import com.example.ai.AiTranscriptionReport
import com.example.ai.AiTranscriptionUiState
import com.example.ai.LocalPianoAiCapabilities
import com.example.ai.TranscriptionEngineMode
import com.example.ui.theme.*
import com.example.ui.viewmodel.AudioImportInfo

@Composable
fun AiMusicLabScreen(
    audioImportInfo: AudioImportInfo?,
    transcriptionState: AiTranscriptionUiState,
    pendingSharedFileName: String?,
    activeScoreTitle: String = "No Score",
    hasActiveNotationScore: Boolean = false,
    engineMode: TranscriptionEngineMode = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI,
    onEngineModeChange: (TranscriptionEngineMode) -> Unit = {},
    onRetryOfflineMedia: () -> Unit = {},
    onBack: () -> Unit = {},
    onPickSheetFileForOmr: () -> Unit = {},
    onPickVideoForTranscription: () -> Unit,
    onPickMediaFileForTranscription: () -> Unit,
    onTranscribeLoadedAudio: () -> Unit,
    onAnalyzeActiveScore: () -> Unit = {},
    onApplyAiFingering: () -> Unit = {},
    onApplyAiPedal: () -> Unit = {},
    onClearTranscription: () -> Unit,
    onOpenTranscribedInScore: () -> Unit,
    onOpenTranscribedInWaterfall: () -> Unit,
    onOpenTranscribedInHands: () -> Unit,
    onImportAudioClick: () -> Unit,
    onToggleAudioPreview: () -> Unit
) {
    val capabilities = LocalPianoAiCapabilities.modules
    val isBusy = transcriptionState is AiTranscriptionUiState.PreparingMedia ||
        transcriptionState is AiTranscriptionUiState.Transcribing

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 900.dp)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Self-Built Studio AI Card
            item {
                Surface(
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioHairlineGold.copy(alpha = 0.8f)),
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
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                                    tint = StudioTextPrimary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(ChampagneGoldContainer, MuseBlueContainer)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.AutoAwesome,
                                    contentDescription = "Studio AI Lab",
                                    tint = ChampagneGoldBright,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Studio AI Lab",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = StudioTextPrimary
                                )
                                Text(
                                    text = "In-House Neural-DSP & Vision OMR → Sheet, Waterfall & 3D Hands",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChampagneGoldBright
                                )
                            }
                        }

                        Surface(
                            color = StudioSuccessContainer,
                            border = BorderStroke(0.8.dp, StudioSuccess.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("engine_mode_${engineMode.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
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
                                    text = "${engineMode.label} · 100% On-Device",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioSuccess,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Text(
                            text = "Custom-built on-device piano intelligence: 8192-pt polyphonic pitch DSP, camera-deskew Vision OMR, Viterbi ergonomic fingering (1–5), extended chord recognition & harmonic pedaling.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onPickVideoForTranscription,
                                enabled = !isBusy,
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
                                Text("Pick Video", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            }

                            OutlinedButton(
                                onClick = onPickMediaFileForTranscription,
                                enabled = !isBusy,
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
                                Text("Audio / Media", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        OutlinedButton(
                            onClick = onPickSheetFileForOmr,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = ChampagneGoldContainer.copy(alpha = 0.45f),
                                contentColor = ChampagneGoldBright
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("pick_sheet_omr_button")
                        ) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Scan PDF / Sheet Photo → Editable Score",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val tags = listOf(
                                "8192-pt FFT DSP",
                                "Auto Key & Meter",
                                "Viterbi RH/LH Split",
                                "DP Fingerings 1–5",
                                "Photo Deskew OMR",
                                "Smart Ped. / *"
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

            // Active Transcription / Analysis Pipeline State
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
                                title = "Analyzing: ${transcriptionState.fileName}",
                                subtitle = transcriptionState.stageLabel,
                                progressPct = transcriptionState.streamedChars,
                                onCancel = onClearTranscription
                            )
                        }
                        is AiTranscriptionUiState.Error -> {
                            Surface(
                                color = StudioErrorSurface,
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
                                            text = "Analysis Could Not Complete",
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
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("Dismiss")
                                        }
                                        Button(
                                            onClick = onRetryOfflineMedia,
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MuseBlue),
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
                                    subtitle = "Starting on-device transcription...",
                                    progressPct = 5,
                                    onCancel = onClearTranscription
                                )
                            }
                        }
                    }
                }
            }

            // Active Score AI Enhancer & Practice Coach
            if (hasActiveNotationScore) {
                item {
                    Surface(
                        color = StudioSurface,
                        border = BorderStroke(0.9.dp, ChampagneGold.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                    Icon(Icons.Outlined.Psychology, contentDescription = null, tint = ChampagneGoldBright)
                                    Column {
                                        Text(
                                            text = "Active Score AI Enhancer",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = StudioTextPrimary
                                        )
                                        Text(
                                            text = activeScoreTitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChampagneGoldBright,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Run our on-device conservatory AI on your currently open score to compute chords & practice coaching, optimize ergonomic 1–5 fingerings, or generate harmonic sustain pedals.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onAnalyzeActiveScore,
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MuseBlue.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_analyze_active_button")
                                ) {
                                    Text("Analyze", style = MaterialTheme.typography.labelMedium, color = MuseBlueBright, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onApplyAiFingering,
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, ChampagneGold.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_refinger_active_button")
                                ) {
                                    Text("AI Fingers", style = MaterialTheme.typography.labelMedium, color = ChampagneGoldBright, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onApplyAiPedal,
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, StudioSuccess.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_pedal_active_button")
                                ) {
                                    Text("AI Pedal", style = MaterialTheme.typography.labelMedium, color = StudioSuccess, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Local Audio Inspector & Previewer
            item {
                Surface(
                    color = StudioSurface,
                    border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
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
                                    text = "Audio Track Inspector",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = StudioTextPrimary
                                )
                            }
                            Button(
                                onClick = onImportAudioClick,
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("import_audio_lab_button")
                            ) {
                                Text("Load Audio", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (audioImportInfo == null) {
                            Text(
                                text = "Inspect sample rate, channels, and duration of MP3, WAV, or M4A tracks, preview playback, or transcribe directly into piano notation.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
                            )
                        } else {
                            val secs = audioImportInfo.durationMs / 1000
                            val durStr = "%d:%02d".format(secs / 60, secs % 60)
                            Surface(
                                color = StudioSurfaceElevated,
                                border = BorderStroke(1.dp, StudioBorder),
                                shape = RoundedCornerShape(16.dp)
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
                                                text = "$durStr · ${audioImportInfo.sampleRateHz} Hz · ${audioImportInfo.channelCount}ch",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MuseBlueBright
                                            )
                                        }
                                        FilledIconButton(
                                            onClick = onToggleAudioPreview,
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = MuseBlue,
                                                contentColor = StudioTextPrimary
                                            ),
                                            modifier = Modifier.minimumInteractiveComponentSize()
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
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ChampagneGoldContainer,
                                            contentColor = ChampagneGoldBright
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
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

            // Custom On-Device AI Engine Architecture Cards
            items(capabilities, key = { it.id }) { cap ->
                val icon = when (cap.id) {
                    "audio_dsp" -> Icons.Outlined.AutoAwesome
                    "vision_omr" -> Icons.Outlined.DocumentScanner
                    else -> Icons.Outlined.Tune
                }
                AiCapabilityCard(capability = cap, icon = icon)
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
                TextButton(onClick = onCancel, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text("Cancel", color = StudioTextMuted)
                }
            }
            if (progressPct in 1..100) {
                LinearProgressIndicator(
                    progress = { (progressPct / 100f).coerceIn(0.05f, 1f) },
                    color = ChampagneGoldBright,
                    trackColor = StudioBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                )
                Text(
                    text = "On-device Studio AI progress: $progressPct%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MuseBlueBright
                )
            } else {
                LinearProgressIndicator(
                    color = ChampagneGoldBright,
                    trackColor = StudioBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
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
                            text = "STUDIO AI REPORT · ${report.confidencePercent}% CONFIDENCE",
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
                IconButton(onClick = onClear, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Outlined.Close, contentDescription = "Dismiss report", tint = StudioTextMuted)
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val badges = listOf(
                    Triple("Key: ${report.detectedKey}", ChampagneGoldContainer, ChampagneGoldBright),
                    Triple("Meter ${report.timeSignatureLabel}", MuseBlueContainer, MuseBlueBright),
                    Triple("${report.tempoBpm} BPM", StudioSurfaceHighest, StudioTextPrimary),
                    Triple(report.difficultyEstimate, StudioSuccessContainer, StudioSuccess),
                    Triple("${report.rhNoteCount} RH / ${report.lhNoteCount} LH", StudioSurfaceHighest, StudioTextSecondary),
                    Triple("Range ${report.pitchRangeLabel}", StudioSurfaceHighest, StudioTextSecondary),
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
                    text = "Harmony: ${report.chordProgression.joinToString(" → ")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = ChampagneGoldBright
                )
            }

            Text(
                text = report.musicalAnalysis,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )

            if (report.practiceTips.isNotEmpty()) {
                Surface(
                    color = StudioBg.copy(alpha = 0.65f),
                    border = BorderStroke(0.7.dp, StudioBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "AI Practice Coach",
                            style = MaterialTheme.typography.labelMedium,
                            color = ChampagneGoldBright,
                            fontWeight = FontWeight.Bold
                        )
                        report.practiceTips.forEach { tip ->
                            Text(
                                text = "• $tip",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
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
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Article, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Score", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                Button(
                    onClick = onOpenWaterfall,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = StudioBg),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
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
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.PanTool, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Hands", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun AiCapabilityCard(
    capability: AiModuleCapability,
    icon: ImageVector
) {
    Surface(
        color = StudioSurface,
        border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.65f)),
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
                    Icon(icon, contentDescription = null, tint = ChampagneGoldBright)
                    Column {
                        Text(capability.title, style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                        Text(capability.subtitle, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                    }
                }
                Surface(
                    color = StudioSuccessContainer,
                    border = BorderStroke(1.dp, StudioSuccess),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = capability.statusBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioSuccess,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
            Text(capability.algorithmSummary, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
        }
    }
}
