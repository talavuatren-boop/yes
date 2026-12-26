package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.music.audio.LiveDetectedNote
import com.example.music.audio.LiveMicSnapshot
import com.example.music.audio.LiveMicState
import com.example.music.audio.LiveScoreEngraver
import com.example.music.audio.QuantizeGrid
import com.example.music.model.Hand
import com.example.music.model.NoteType
import com.example.music.model.Pitch
import com.example.music.model.ScoreDocument
import com.example.music.model.TimeSignature
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

// Editorial Studio Porcelain Palette (completely distinct from old AI Lab UI)
private val StudioPorcelain = Color(0xFFF5F4F0)
private val CottonPaper = Color(0xFFFFFEFB)
private val Hairline = Color(0xFFE0DDD5)
private val Obsidian = Color(0xFF14161D)
private val MutedSlate = Color(0xFF646872)
private val IndigoInk = Color(0xFF3730A3)
private val IndigoSoft = Color(0xFFE0E7FF)
private val TealBass = Color(0xFF0F766E)
private val TealSoft = Color(0xFFCCFBF1)
private val RubyRec = Color(0xFFE11D48)
private val FeltCrimson = Color(0xFF7F1D1D)
private val BrassMarker = Color(0xFFB45309)

/**
 * Brand-new standalone Concert-Engraving Console for Live Piano Audio -> Sheet.
 * Completely replaces the old HarmonoLiveStageCard with an architectural porcelain/ivory layout,
 * real-time 24-band FFT spectrum analyzer, quantized Grand Staff engraving paper,
 * weighted-look keybed with hand-split lighting, and precision studio transport controls.
 */
@Composable
fun LivePianoSheetScreen(
    liveMicSnapshot: LiveMicSnapshot,
    connectedMidiCount: Int,
    onBack: () -> Unit,
    onStartLiveMic: () -> Unit,
    onPauseLiveMic: () -> Unit,
    onResumeLiveMic: () -> Unit,
    onStopLiveMic: () -> Unit,
    onUndoLastNote: () -> Unit,
    onClearLiveMic: () -> Unit,
    onExportScore: (tempoBpm: Int, timeSignature: TimeSignature, quantizeGrid: QuantizeGrid) -> Unit,
    onUploadAudio: () -> Unit,
    onOpenMidiSheet: () -> Unit,
    onOpenWaterfall: () -> Unit,
    onManualKeyDown: (Int) -> Unit,
    onManualKeyUp: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    var tempoBpm by remember { mutableIntStateOf(96) }
    var selectedTs by remember { mutableStateOf(TimeSignature(4, 4)) }
    var quantizeGrid by remember { mutableStateOf(QuantizeGrid.EIGHTH) }

    val tsOptions = remember {
        listOf(TimeSignature(4, 4), TimeSignature(3, 4), TimeSignature(2, 4), TimeSignature(6, 8))
    }

    val isListening = liveMicSnapshot.state == LiveMicState.LISTENING
    val isPaused = liveMicSnapshot.state == LiveMicState.PAUSED
    val hasCaptured = liveMicSnapshot.capturedNotes.isNotEmpty()
    val bassCount = liveMicSnapshot.capturedNotes.count { it.isBass }
    val melodyCount = liveMicSnapshot.capturedNotes.size - bassCount

    // Live engraved score document updating automatically with BPM / meter / snap settings
    val engravedDoc = remember(liveMicSnapshot.capturedNotes, tempoBpm, selectedTs, quantizeGrid) {
        if (liveMicSnapshot.capturedNotes.isEmpty()) null
        else LiveScoreEngraver.buildScoreDocument(
            rawNotes = liveMicSnapshot.capturedNotes,
            title = "Bản thu trực tiếp",
            tempoBpm = tempoBpm,
            timeSignature = selectedTs,
            quantizeGrid = quantizeGrid
        )
    }

    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.24f else 1f,
        animationSpec = infiniteRepeatable(tween(720), RepeatMode.Reverse),
        label = "rec_scale"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioPorcelain)
    ) {
        val isCompactPortrait = maxWidth < 600.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Editorial Studio Top Bar
            Surface(
                color = CottonPaper,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = Obsidian)
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Ghi Sheet Trực Tiếp",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Obsidian,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Khắc nốt trực tiếp · ${liveMicSnapshot.estimatedKeyLabel} · ${if (connectedMidiCount > 0) "MIDI ưu tiên" else "Micro FFT"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MutedSlate,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Live Timer / REC Badge
                        Surface(
                            color = if (isListening) RubyRec.copy(alpha = 0.12f) else Color(0xFFEEECE6),
                            border = BorderStroke(1.dp, if (isListening) RubyRec.copy(alpha = 0.45f) else Hairline),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .scale(if (isListening) pulseScale else 1f)
                                        .clip(CircleShape)
                                        .background(if (isListening) RubyRec else if (isPaused) BrassMarker else MutedSlate)
                                )
                                Text(
                                    text = formatTimer(liveMicSnapshot.elapsedMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isListening) RubyRec else Obsidian
                                )
                            }
                        }

                        // MIDI badge
                        Surface(
                            color = if (connectedMidiCount > 0) TealSoft else Color(0xFFEEECE6),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable(onClick = onOpenMidiSheet)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Cable,
                                    contentDescription = "MIDI",
                                    tint = if (connectedMidiCount > 0) TealBass else MutedSlate,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (connectedMidiCount > 0) "MIDI $connectedMidiCount" else "MIDI",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (connectedMidiCount > 0) TealBass else MutedSlate
                                )
                            }
                        }
                    }

                    // Engraving Parameter Rail (BPM · Meter · Quantize Grid)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // BPM Stepper Pill
                        item {
                            Surface(
                                color = StudioPorcelain,
                                border = BorderStroke(0.8.dp, Hairline),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clickable { tempoBpm = (tempoBpm - 4).coerceAtLeast(48) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("−", fontWeight = FontWeight.Bold, color = Obsidian)
                                    }
                                    Text(
                                        text = "$tempoBpm BPM",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Obsidian
                                    )
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clickable { tempoBpm = (tempoBpm + 4).coerceAtMost(180) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("+", fontWeight = FontWeight.Bold, color = Obsidian)
                                    }
                                }
                            }
                        }

                        // Time signature pills
                        items(tsOptions) { ts ->
                            val sel = ts == selectedTs
                            Surface(
                                color = if (sel) Obsidian else Color.Transparent,
                                border = BorderStroke(0.8.dp, if (sel) Obsidian else Hairline),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { selectedTs = ts }
                            ) {
                                Text(
                                    text = ts.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (sel) CottonPaper else MutedSlate,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        // Vertical hairline divider
                        item {
                            Box(modifier = Modifier.width(1.dp).height(20.dp).background(Hairline))
                        }

                        // Quantize grid pills (1/4 | 1/8 | 1/16)
                        items(QuantizeGrid.entries) { grid ->
                            val sel = grid == quantizeGrid
                            Surface(
                                color = if (sel) IndigoSoft else Color.Transparent,
                                border = BorderStroke(0.8.dp, if (sel) IndigoInk.copy(alpha = 0.5f) else Hairline),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { quantizeGrid = grid }
                            ) {
                                Text(
                                    text = "Lưới ${grid.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (sel) IndigoInk else MutedSlate,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = Hairline, thickness = 0.9.dp)
                }
            }

            liveMicSnapshot.errorMessage?.let { err ->
                Surface(color = RubyRec.copy(alpha = 0.1f), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = RubyRec,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            // 2. Hero Cotton-Paper Engraved Grand Staff Canvas
            Box(
                modifier = Modifier
                    .weight(if (isCompactPortrait) 0.52f else 0.55f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .shadow(elevation = 4.dp, shape = RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(CottonPaper)
            ) {
                ConcertEngravingCanvas(
                    engravedDoc = engravedDoc,
                    liveActiveMidis = liveMicSnapshot.activeMidis,
                    timeSignature = selectedTs,
                    isListening = isListening,
                    modifier = Modifier.fillMaxSize()
                )

                // Top-right subtle paper header readout (Key · Note count · Confidence)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaperMetaBadge(
                        text = "$melodyCount Tay phải",
                        bg = IndigoSoft.copy(alpha = 0.85f),
                        fg = IndigoInk
                    )
                    PaperMetaBadge(
                        text = "$bassCount Tay trái",
                        bg = TealSoft.copy(alpha = 0.85f),
                        fg = TealBass
                    )
                    if (hasCaptured) {
                        PaperMetaBadge(
                            text = "${(liveMicSnapshot.averageConfidence * 100).toInt()}%",
                            bg = Color(0xFFEEECE6),
                            fg = Obsidian
                        )
                    }
                }

                // Editorial empty prompt when idle with no captured notes
                if (!isListening && !isPaused && !hasCaptured) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = CottonPaper.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, Hairline),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Sẵn sàng khắc bản nhạc mới",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Obsidian
                                )
                                Text(
                                    text = "Bấm nút đỏ Ghi âm và chơi piano (hoặc nối đàn MIDI) để nốt nhạc xuất hiện ngay trên giấy",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MutedSlate
                                )
                            }
                        }
                    }
                }
            }

            // 3. Slim Live 24-Band FFT Spectrum & Active Chord Telemetry Rail
            Surface(
                color = Obsidian,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Real 24-band FFT spectrum visualizer
                    LiveSpectrumBarsCanvas(
                        bins = liveMicSnapshot.spectrumBins,
                        rmsFallback = liveMicSnapshot.rmsLevel,
                        isActive = isListening,
                        modifier = Modifier
                            .width(if (isCompactPortrait) 104.dp else 168.dp)
                            .height(24.dp)
                    )

                    Box(modifier = Modifier.width(1.dp).height(20.dp).background(Color.White.copy(alpha = 0.16f)))

                    // Live chord readout
                    Text(
                        text = if (liveMicSnapshot.activeChordLabel != "—") {
                            liveMicSnapshot.activeChordLabel
                        } else {
                            "Đang chờ âm thanh"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (liveMicSnapshot.activeChordLabel != "—") Color(0xFFA5B4FC) else Color(0xFF9CA3AF),
                        maxLines = 1
                    )

                    Spacer(Modifier.weight(1f))

                    // Live sounding note pills
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        liveMicSnapshot.activeMidis.take(4).forEach { midi ->
                            val isBass = midi < 60
                            Surface(
                                color = if (isBass) TealBass else IndigoInk,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = Pitch.fromMidi(midi).label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Steinway-Inspired Crimson Felt + Precision Weighted Keybed
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xFF450A0A), FeltCrimson)))
            )
            PrecisionConsoleKeybed(
                activeMidis = liveMicSnapshot.activeMidis.toSet(),
                startMidi = if (isCompactPortrait) 48 else 36, // C3..C6 phone, C2..C6 tablet/landscape
                endMidi = 84,
                onKeyTap = { midi ->
                    scope.launch {
                        onManualKeyDown(midi)
                        delay(420L)
                        onManualKeyUp(midi)
                    }
                },
                modifier = Modifier
                    .weight(if (isCompactPortrait) 0.28f else 0.30f)
                    .fillMaxWidth()
            )

            // 5. Architectural Bottom Studio Transport Deck
            Surface(
                color = CottonPaper,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Undo & Clear controls
                    IconButton(
                        onClick = onUndoLastNote,
                        enabled = hasCaptured,
                        modifier = Modifier.size(48.dp).testTag("live_sheet_undo_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Hoàn tác nốt cuối",
                            tint = if (hasCaptured) Obsidian else Hairline
                        )
                    }
                    IconButton(
                        onClick = onClearLiveMic,
                        enabled = hasCaptured || isListening || isPaused,
                        modifier = Modifier.size(48.dp).testTag("live_mic_clear_button")
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Xoá bản thu",
                            tint = if (hasCaptured) RubyRec else Hairline
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    // Central Record / Pause / Stop Console
                    if (!isListening && !isPaused) {
                        Button(
                            onClick = onStartLiveMic,
                            colors = ButtonDefaults.buttonColors(containerColor = RubyRec, contentColor = Color.White),
                            shape = RoundedCornerShape(26.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 50.dp).testTag("live_mic_start_button")
                        ) {
                            Icon(Icons.Filled.FiberManualRecord, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ghi âm", fontWeight = FontWeight.Bold)
                        }
                    } else if (isListening) {
                        FilledTonalButton(
                            onClick = onPauseLiveMic,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFEEECE6), contentColor = Obsidian),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_mic_pause_button")
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = "Tạm dừng")
                        }
                        Button(
                            onClick = onStopLiveMic,
                            colors = ButtonDefaults.buttonColors(containerColor = Obsidian, contentColor = Color.White),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_mic_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Dừng", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = onResumeLiveMic,
                            colors = ButtonDefaults.buttonColors(containerColor = RubyRec, contentColor = Color.White),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_mic_resume_button")
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Tiếp tục", fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = onStopLiveMic,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_mic_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Dừng")
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // Upload Audio or Export Engraved Sheet
                    if (!hasCaptured) {
                        FilledTonalButton(
                            onClick = onUploadAudio,
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = IndigoSoft, contentColor = IndigoInk),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_sheet_upload_audio")
                        ) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            if (!isCompactPortrait) {
                                Spacer(Modifier.width(4.dp))
                                Text("Tải Audio", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Button(
                            onClick = { onExportScore(tempoBpm, selectedTs, quantizeGrid) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoInk, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("live_mic_to_score_button")
                        ) {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Xuất Sheet", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaperMetaBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun LiveSpectrumBarsCanvas(
    bins: List<Float>,
    rmsFallback: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val barCount = 24
        val gap = 2.5f
        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val midY = size.height / 2f

        for (i in 0 until barCount) {
            val rawLevel = when {
                !isActive -> 0.08f
                bins.size == barCount -> bins[i].coerceIn(0.08f, 1f)
                else -> (rmsFallback * (0.4f + 0.6f * ((i * 7) % 10) / 10f)).coerceIn(0.08f, 1f)
            }
            val barH = (rawLevel * size.height * 0.92f).coerceAtLeast(3f)
            val x = i * (barW + gap)
            val barColor = when {
                !isActive -> Color(0xFF4B5563)
                i < 8 -> Color(0xFF2DD4BF) // Bass teal
                i < 16 -> Color(0xFF818CF8) // Mid indigo
                else -> Color(0xFFF472B6) // High treble shimmer
            }
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(2f, 2f)
            )
        }
    }
}

/**
 * Engraved Dorico-style cotton-paper Grand Staff showing real quantized measures,
 * bar numbers, key/time signature, stems, ledger lines, confidence halos, and active cursor.
 */
@Composable
private fun ConcertEngravingCanvas(
    engravedDoc: ScoreDocument?,
    liveActiveMidis: List<Int>,
    timeSignature: TimeSignature,
    isListening: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val leftPad = 66f
        val rightPad = 24f
        val staffSpacing = (h * 0.048f).coerceIn(7.5f, 11.5f)
        val trebleTopY = h * 0.23f
        val bassTopY = h * 0.62f

        val staffLineColor = Color(0xFF2D313A).copy(alpha = 0.58f)

        // Heavy outer system brace line
        drawLine(
            color = Obsidian,
            start = Offset(leftPad - 14f, trebleTopY),
            end = Offset(leftPad - 14f, bassTopY + staffSpacing * 4f),
            strokeWidth = 3.6f
        )

        // Draw 5 treble + 5 bass crisp engraving lines
        for (i in 0..4) {
            val ty = trebleTopY + i * staffSpacing
            drawLine(staffLineColor, Offset(leftPad - 14f, ty), Offset(w - rightPad, ty), 1.35f)
            val by = bassTopY + i * staffSpacing
            drawLine(staffLineColor, Offset(leftPad - 14f, by), Offset(w - rightPad, by), 1.35f)
        }

        val nc = drawContext.canvas.nativeCanvas
        val clefPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(20, 22, 29)
            textSize = staffSpacing * 4.5f
        }
        nc.drawText("𝄞", leftPad - 58f, trebleTopY + staffSpacing * 3.85f, clefPaint)
        clefPaint.textSize = staffSpacing * 3.35f
        nc.drawText("𝄢", leftPad - 56f, bassTopY + staffSpacing * 2.95f, clefPaint)

        // Time signature
        val tsPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(20, 22, 29)
            textSize = staffSpacing * 2.4f
            isFakeBoldText = true
            textAlign = android.graphics.Paint.Align.CENTER
        }
        nc.drawText("${timeSignature.beats}", leftPad - 24f, trebleTopY + staffSpacing * 1.9f, tsPaint)
        nc.drawText("${timeSignature.beatType}", leftPad - 24f, trebleTopY + staffSpacing * 3.9f, tsPaint)

        val barNumPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(120, 113, 108)
            textSize = (staffSpacing * 1.35f).coerceIn(18f, 26f)
        }

        val playableW = max(120f, w - leftPad - rightPad - 32f)
        val visibleBars = 4
        val measures = engravedDoc?.measures ?: emptyList()
        val windowMeasures = measures.takeLast(visibleBars)
        val barCountToDraw = max(visibleBars, windowMeasures.size)
        val barW = playableW / barCountToDraw.toFloat()
        val barBeats = timeSignature.measureQuarterBeats.coerceAtLeast(1.5)

        fun midiToY(midi: Int, hand: Hand): Float {
            val diatonic = Pitch.fromMidi(midi).diatonicIndex
            return if (hand == Hand.RIGHT) {
                (trebleTopY + staffSpacing * 4f) - (diatonic - 30) * (staffSpacing / 2f)
            } else {
                bassTopY - (diatonic - 26) * (staffSpacing / 2f)
            }
        }

        // Draw measure dividers & bar numbers
        for (i in 0 until visibleBars) {
            val bx = leftPad + i * barW
            val barNum = if (windowMeasures.isNotEmpty() && i < windowMeasures.size) {
                windowMeasures[i].number
            } else {
                (measures.size - windowMeasures.size + i + 1).coerceAtLeast(i + 1)
            }
            nc.drawText("$barNum", bx + 6f, trebleTopY - staffSpacing * 1.1f, barNumPaint)
            drawLine(
                color = staffLineColor.copy(alpha = 0.72f),
                start = Offset(bx + barW, trebleTopY),
                end = Offset(bx + barW, bassTopY + staffSpacing * 4f),
                strokeWidth = 1.4f
            )
        }

        // Render real quantized notes inside each visible bar!
        windowMeasures.forEachIndexed { localIdx, measure ->
            val mx = leftPad + localIdx * barW
            val innerPad = 14f
            val innerW = max(12f, barW - innerPad * 2f)

            measure.notes.forEach { n ->
                val pitch = n.pitch ?: return@forEach
                val xFrac = (n.startBeatInMeasure / barBeats).toFloat().coerceIn(0f, 0.90f)
                val nx = mx + innerPad + xFrac * innerW
                val ny = midiToY(pitch.midiNumber, n.hand).coerceIn(trebleTopY - 26f, bassTopY + staffSpacing * 5.2f)
                val inkColor = if (n.hand == Hand.LEFT) TealBass else IndigoInk

                // Subtle confidence ring for uncertain mic notes
                if (n.isUncertain) {
                    drawCircle(
                        color = BrassMarker.copy(alpha = 0.25f),
                        radius = 10.5f,
                        center = Offset(nx, ny)
                    )
                }

                // Ledger line for Middle C4
                if (pitch.midiNumber in 59..61) {
                    val ly = midiToY(60, n.hand)
                    drawLine(Obsidian.copy(alpha = 0.75f), Offset(nx - 9.5f, ly), Offset(nx + 9.5f, ly), 1.5f)
                }

                // Notehead (open for half/whole, filled for quarter/eighth/16th)
                val isOpen = n.noteType == NoteType.WHOLE || n.noteType == NoteType.HALF
                if (isOpen) {
                    drawOval(
                        color = inkColor,
                        topLeft = Offset(nx - 6.2f, ny - 4.4f),
                        size = Size(12.4f, 8.8f),
                        style = Stroke(width = 2.2f)
                    )
                } else {
                    drawOval(
                        color = inkColor,
                        topLeft = Offset(nx - 5.6f, ny - 4.1f),
                        size = Size(11.2f, 8.2f)
                    )
                }

                // Crisp stem
                if (n.noteType != NoteType.WHOLE) {
                    val stemUp = n.hand == Hand.RIGHT && pitch.midiNumber < 71
                    val sx = if (stemUp) nx + 5.2f else nx - 5.2f
                    val syEnd = if (stemUp) ny - staffSpacing * 2.7f else ny + staffSpacing * 2.7f
                    drawLine(inkColor, Offset(sx, ny), Offset(sx, syEnd), 1.55f)
                    // Eighth flag
                    if (n.noteType == NoteType.EIGHTH || n.noteType == NoteType.SIXTEENTH) {
                        drawLine(
                            color = inkColor,
                            start = Offset(sx, syEnd),
                            end = Offset(sx + (if (stemUp) 6f else -6f), syEnd + (if (stemUp) 7f else -7f)),
                            strokeWidth = 1.9f
                        )
                    }
                }
            }
        }

        // Live engraving cursor & glowing active notes on right margin
        val liveX = w - rightPad - 18f
        if (isListening) {
            drawLine(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, RubyRec.copy(alpha = 0.72f), Color.Transparent)
                ),
                start = Offset(liveX, 14f),
                end = Offset(liveX, h - 14f),
                strokeWidth = 2.6f
            )
        }
        liveActiveMidis.forEach { midi ->
            val hand = if (midi < 60) Hand.LEFT else Hand.RIGHT
            val ny = midiToY(midi, hand).coerceIn(18f, h - 18f)
            val glow = if (hand == Hand.LEFT) TealBass else IndigoInk
            drawCircle(color = glow.copy(alpha = 0.24f), radius = 14f, center = Offset(liveX, ny))
            drawOval(color = glow, topLeft = Offset(liveX - 6.5f, ny - 4.8f), size = Size(13f, 9.6f))
        }
    }
}

@Composable
private fun PrecisionConsoleKeybed(
    activeMidis: Set<Int>,
    startMidi: Int,
    endMidi: Int,
    onKeyTap: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val whiteNotes = listOf(0, 2, 4, 5, 7, 9, 11)
    val whiteMidis = remember(startMidi, endMidi) {
        (startMidi..endMidi).filter { (it % 12) in whiteNotes }
    }

    Canvas(
        modifier = modifier
            .background(Color(0xFF1A1C24))
            .pointerInput(whiteMidis, endMidi) {
                detectTapGestures { tap ->
                    if (whiteMidis.isEmpty()) return@detectTapGestures
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val whiteW = w / whiteMidis.size.toFloat()
                    val blackW = whiteW * 0.60f
                    val blackH = h * 0.58f
                    var hitMidi: Int? = null
                    if (tap.y <= blackH) {
                        for (idx in whiteMidis.indices) {
                            val nextMidi = whiteMidis[idx] + 1
                            if (nextMidi <= endMidi && (nextMidi % 12) !in whiteNotes) {
                                val bx = (idx + 1) * whiteW - blackW / 2f
                                if (tap.x in bx..(bx + blackW)) {
                                    hitMidi = nextMidi
                                    break
                                }
                            }
                        }
                    }
                    if (hitMidi == null) {
                        val wIdx = (tap.x / whiteW).toInt().coerceIn(0, whiteMidis.lastIndex)
                        hitMidi = whiteMidis[wIdx]
                    }
                    onKeyTap(hitMidi)
                }
            }
    ) {
        if (whiteMidis.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val whiteW = w / whiteMidis.size.toFloat()
        val blackW = whiteW * 0.60f
        val blackH = h * 0.58f

        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = (whiteW * 0.38f).coerceIn(15f, 22f)
            isFakeBoldText = true
        }

        // White keys
        whiteMidis.forEachIndexed { idx, midi ->
            val x = idx * whiteW
            val isActive = midi in activeMidis
            val isBass = midi < 60
            val isMiddleC = midi == 60
            val fill = when {
                isActive && isBass -> Brush.verticalGradient(listOf(Color(0xFF5EEAD4), TealBass))
                isActive -> Brush.verticalGradient(listOf(Color(0xFFA5B4FC), IndigoInk))
                else -> Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F2EC)))
            }
            drawRoundRect(
                brush = fill,
                topLeft = Offset(x + 0.5f, 0f),
                size = Size(whiteW - 1.2f, h - 2f),
                cornerRadius = CornerRadius(3f, 3f)
            )
            if (isMiddleC && !isActive) {
                drawCircle(color = BrassMarker, radius = 4.5f, center = Offset(x + whiteW / 2f, h - 30f))
            }
            if (midi % 12 == 0) {
                labelPaint.color = when {
                    isActive -> android.graphics.Color.WHITE
                    isMiddleC -> android.graphics.Color.rgb(180, 83, 9)
                    else -> android.graphics.Color.rgb(100, 104, 114)
                }
                val oct = (midi / 12) - 1
                drawContext.canvas.nativeCanvas.drawText("C$oct", x + whiteW / 2f, h - 10f, labelPaint)
            }
        }

        // Black keys with precision specular bevel
        whiteMidis.forEachIndexed { idx, midi ->
            val nextMidi = midi + 1
            if (nextMidi <= endMidi && (nextMidi % 12) !in whiteNotes) {
                val bx = (idx + 1) * whiteW - blackW / 2f
                val isActive = nextMidi in activeMidis
                val isBass = nextMidi < 60
                drawRoundRect(
                    brush = when {
                        isActive && isBass -> Brush.verticalGradient(listOf(Color(0xFF2DD4BF), TealBass))
                        isActive -> Brush.verticalGradient(listOf(Color(0xFF818CF8), IndigoInk))
                        else -> Brush.verticalGradient(listOf(Color(0xFF27272A), Color(0xFF09090B)))
                    },
                    topLeft = Offset(bx, 0f),
                    size = Size(blackW, blackH),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }
    }
}

private fun formatTimer(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%02d:%02d", sec / 60L, sec % 60L)
}
