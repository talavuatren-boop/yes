package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiLiveVoiceTranslator
import com.example.ai.LiveVoiceLanguage
import com.example.ai.LiveVoiceStatus
import com.example.ai.TranslationTone
import com.example.ai.VoiceCaptureMode
import com.example.ui.components.StudioBadgeTone
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioStatusBadge
import com.example.ui.theme.StudioTheme

@Composable
fun AiLiveVoicePanel(
    hasStageBackdrop: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val c = StudioTheme.colors
    val translator = remember(context) { AiLiveVoiceTranslator(context) }
    DisposableEffect(translator) {
        onDispose { translator.release() }
    }

    val state by translator.uiState.collectAsStateWithLifecycle()
    var showSourcePicker by remember { mutableStateOf(false) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var copiedBanner by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) translator.startListening()
    }

    val onMicTap: () -> Unit = {
        when (state.status) {
            LiveVoiceStatus.LISTENING -> translator.stopAndFinalize()
            LiveVoiceStatus.PAUSED -> translator.resumeListening()
            LiveVoiceStatus.SPEAKING -> translator.stopSpeaking()
            LiveVoiceStatus.PROCESSING -> Unit
            LiveVoiceStatus.IDLE, LiveVoiceStatus.ERROR -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    translator.startListening()
                } else {
                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    val isListening = state.status == LiveVoiceStatus.LISTENING
    val isPaused = state.status == LiveVoiceStatus.PAUSED
    val isProcessing = state.status == LiveVoiceStatus.PROCESSING
    val isSpeaking = state.status == LiveVoiceStatus.SPEAKING

    val pulse = rememberInfiniteTransition(label = "voice_pulse")
    val micScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.12f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 680),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mic_scale"
    )
    val micColor by animateColorAsState(
        targetValue = when (state.status) {
            LiveVoiceStatus.LISTENING -> c.error
            LiveVoiceStatus.PROCESSING -> c.secondary
            LiveVoiceStatus.SPEAKING -> c.success
            else -> c.primary
        },
        label = "mic_bg"
    )

    val panelBg = if (hasStageBackdrop) c.surface.copy(alpha = 0.94f) else c.surface

    StudioCard(
        goldAccent = isListening || isProcessing,
        containerColor = panelBg,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(c.primary, c.secondary))),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = "AI Live Voice",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "AI Trans Live Voice",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Dịch giọng nói thời gian thực · Gemini AI + TTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StudioStatusBadge(
                text = when (state.status) {
                    LiveVoiceStatus.LISTENING -> "Đang thu"
                    LiveVoiceStatus.PAUSED -> "Tạm dừng"
                    LiveVoiceStatus.PROCESSING -> "Đang dịch"
                    LiveVoiceStatus.SPEAKING -> "Đang đọc"
                    LiveVoiceStatus.ERROR -> "Lỗi"
                    LiveVoiceStatus.IDLE -> "Sẵn sàng"
                },
                tone = when (state.status) {
                    LiveVoiceStatus.LISTENING -> StudioBadgeTone.ONLINE
                    LiveVoiceStatus.PROCESSING, LiveVoiceStatus.PAUSED -> StudioBadgeTone.INFO
                    LiveVoiceStatus.SPEAKING -> StudioBadgeTone.ONLINE
                    LiveVoiceStatus.ERROR -> StudioBadgeTone.OFFLINE
                    LiveVoiceStatus.IDLE -> StudioBadgeTone.NOT_CONFIGURED
                },
                showDot = true
            )
        }

        // Language selector bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { showSourcePicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("live_voice_source_lang")
                ) {
                    Text(
                        text = state.sourceLang.labelVi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                DropdownMenu(expanded = showSourcePicker, onDismissRequest = { showSourcePicker = false }) {
                    LiveVoiceLanguage.sourceOptions.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text("${lang.labelVi} (${lang.englishName})") },
                            onClick = {
                                translator.setSourceLanguage(lang)
                                showSourcePicker = false
                            }
                        )
                    }
                }
            }

            IconButton(
                onClick = { translator.swapLanguages() },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(c.surfaceElevated)
                    .testTag("live_voice_swap_lang")
            ) {
                Icon(Icons.Default.SwapHoriz, contentDescription = "Đổi ngôn ngữ", tint = c.primary)
            }

            Box(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { showTargetPicker = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("live_voice_target_lang")
                ) {
                    Text(
                        text = state.targetLang.labelVi,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                DropdownMenu(expanded = showTargetPicker, onDismissRequest = { showTargetPicker = false }) {
                    LiveVoiceLanguage.targetOptions.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text("${lang.labelVi} (${lang.englishName})") },
                            onClick = {
                                translator.setTargetLanguage(lang)
                                showTargetPicker = false
                            }
                        )
                    }
                }
            }
        }

        // Capture mode + Auto-speak toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(VoiceCaptureMode.entries) { mode ->
                    val selected = state.captureMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { translator.setCaptureMode(mode) },
                        label = { Text(mode.label, maxLines = 1) },
                        enabled = mode != VoiceCaptureMode.SPEECH_RECOGNIZER || state.speechAvailable,
                        modifier = Modifier.testTag("voice_mode_${mode.name.lowercase()}")
                    )
                }
            }
            IconButton(
                onClick = { translator.setAutoSpeak(!state.autoSpeak) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("live_voice_autospeak_toggle")
            ) {
                Icon(
                    imageVector = if (state.autoSpeak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff,
                    contentDescription = if (state.autoSpeak) "Tắt tự động đọc bản dịch" else "Bật tự động đọc bản dịch",
                    tint = if (state.autoSpeak) c.primary else c.textMuted
                )
            }
        }

        // Translation tone selector (context-aware style)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(TranslationTone.entries) { tone ->
                FilterChip(
                    selected = state.tone == tone,
                    onClick = { translator.setTone(tone) },
                    label = { Text(tone.labelVi, maxLines = 1) },
                    modifier = Modifier.testTag("voice_tone_${tone.name.lowercase()}")
                )
            }
        }

        // Animated Waveform + Big Mic Button
        Surface(
            color = c.surfaceElevated,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (isListening) c.error.copy(alpha = 0.45f) else c.border
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Waveform Canvas
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    val bars = state.waveformBars
                    val count = bars.size.coerceAtLeast(1)
                    val gap = 4.dp.toPx()
                    val totalGap = gap * (count - 1)
                    val barW = ((size.width - totalGap) / count).coerceAtLeast(2f)
                    val centerY = size.height / 2f
                    bars.forEachIndexed { idx, value ->
                        val h = (value.coerceIn(0.08f, 1f) * size.height * 0.92f).coerceAtLeast(4f)
                        val x = idx * (barW + gap)
                        drawRoundRect(
                            color = when {
                                isListening -> c.error
                                isProcessing -> c.secondary
                                isSpeaking -> c.success
                                else -> c.primary.copy(alpha = 0.45f)
                            },
                            topLeft = Offset(x, centerY - h / 2f),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }

                // Controls row: Pause / Big Mic / Stop-Clear
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { if (isPaused) translator.resumeListening() else translator.pauseListening() },
                        enabled = isListening || isPaused,
                        modifier = Modifier.size(48.dp).testTag("live_voice_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Tiếp tục" else "Tạm dừng"
                        )
                    }

                    Box(contentAlignment = Alignment.Center) {
                        if (isListening) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .scale(micScale)
                                    .clip(CircleShape)
                                    .background(micColor.copy(alpha = 0.18f))
                            )
                        }
                        Surface(
                            color = micColor,
                            shape = CircleShape,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .size(68.dp)
                                .clickable(enabled = !isProcessing, onClick = onMicTap)
                                .testTag("live_voice_mic_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isProcessing) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                                        contentDescription = if (isListening) "Dừng và dịch" else "Bắt đầu nói",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    FilledTonalIconButton(
                        onClick = { translator.clearSession() },
                        enabled = state.transcript.isNotEmpty() || state.translatedText.isNotEmpty() || isListening,
                        modifier = Modifier.size(48.dp).testTag("live_voice_clear_button")
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Xóa phiên")
                    }
                }

                Text(
                    text = state.statusDetail,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.status == LiveVoiceStatus.ERROR) c.error else c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Error banner if present
        state.errorMessage?.let { err ->
            Surface(
                color = c.error.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, c.error.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = c.error, modifier = Modifier.size(18.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.error,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Transcript & Translation panels
        val shownOriginal = state.partialTranscript.ifBlank { state.transcript }
        Surface(
            color = c.bg,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "VĂN BẢN GỐC (${state.sourceLang.labelVi})",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = c.textMuted
                )
                Text(
                    text = shownOriginal.ifBlank { "Lời nói của bạn sẽ hiện ở đây..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (shownOriginal.isBlank()) c.textMuted else c.textPrimary
                )
            }
        }

        Surface(
            color = c.primaryContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "BẢN DỊCH (${state.targetLang.labelVi})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = c.primary
                    )
                    if (state.translatedText.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = { translator.speakTranslation() },
                                modifier = Modifier.size(48.dp).testTag("live_voice_speak_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Đọc bản dịch",
                                    tint = c.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("AI Translation", state.translatedText))
                                    copiedBanner = true
                                },
                                modifier = Modifier.size(48.dp).testTag("live_voice_copy_button")
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép bản dịch",
                                    tint = c.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Text(
                    text = state.translatedText.ifBlank { "Bản dịch Gemini sẽ hiển thị ngay tại đây..." },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (state.translatedText.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (state.translatedText.isBlank()) c.textMuted else c.textPrimary
                )
                if (copiedBanner) {
                    LaunchedEffect(copiedBanner) {
                        kotlinx.coroutines.delay(1500)
                        copiedBanner = false
                    }
                    Text(
                        text = "Đã sao chép bản dịch",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.success
                    )
                }
            }
        }

        // Recent translation history (compact)
        if (state.history.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Lịch sử gần đây (${state.history.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textSecondary
                    )
                    TextButton(
                        onClick = { translator.clearHistory() },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Xóa lịch sử", style = MaterialTheme.typography.labelSmall)
                    }
                }
                state.history.take(4).forEach { entry ->
                    Surface(
                        color = c.surfaceElevated,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = entry.sourceText,
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = entry.translatedText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
