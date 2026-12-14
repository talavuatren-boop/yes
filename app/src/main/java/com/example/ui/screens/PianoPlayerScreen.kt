package com.example.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.ai.SheetConversionUiState
import com.example.audio.HandPlaybackMode
import com.example.audio.PlaybackEngine
import com.example.audio.PlaybackState
import com.example.audio.SampleLoadState
import com.example.data.repository.LoadedScoreContent
import com.example.music.model.*
import com.example.ui.components.ConcertPedalConsole
import com.example.ui.piano.KeyRect
import com.example.ui.piano.KeyboardRangePreset
import com.example.ui.piano.PianoKeyboardGeometry
import com.example.ui.theme.*
import kotlinx.coroutines.isActive
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PianoPlayerScreen(
    activeContent: LoadedScoreContent?,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    sampleLoadState: SampleLoadState = SampleLoadState.Idle,
    connectedMidiDevices: List<String> = emptyList(),
    sheetConversionState: SheetConversionUiState = SheetConversionUiState.Idle,
    onRetrySamples: () -> Unit = {},
    onOpenLoopDialog: () -> Unit,
    onBack: () -> Unit = {},
    onConvertActiveReference: () -> Unit = {},
    onNavigateToScore: () -> Unit
) {
    val score = (activeContent as? LoadedScoreContent.Notation)?.score
    var rangePreset by remember { mutableStateOf(KeyboardRangePreset.CENTER_61) }
    var showKeyLabels by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(score?.id) {
        val evs = score?.playbackEvents ?: return@LaunchedEffect
        val minM = evs.minOfOrNull { it.midiNumber } ?: 48
        val maxM = evs.maxOfOrNull { it.midiNumber } ?: 84
        rangePreset = if (minM < KeyboardRangePreset.CENTER_61.minMidi || maxM > KeyboardRangePreset.CENTER_61.maxMidi) {
            KeyboardRangePreset.FULL_88
        } else {
            KeyboardRangePreset.CENTER_61
        }
    }

    val keys = remember(rangePreset) {
        PianoKeyboardGeometry.buildKeys(rangePreset.minMidi, rangePreset.maxMidi)
    }
    val beatProvider: () -> Double = remember(playbackEngine) {
        { playbackEngine.interpolatedBeat() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBg)
    ) {
        // Luxury Concert Grand Stage Header
        Surface(
            color = StudioSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(StudioHeroTop.copy(alpha = 0.72f), StudioSurface)
                            )
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay về",
                                tint = StudioTextPrimary
                            )
                        }
                        val dotColor = when (sampleLoadState) {
                            is SampleLoadState.Ready -> StudioSuccess
                            is SampleLoadState.Error -> ChampagneGold
                            is SampleLoadState.Loading -> ChampagneGoldBright
                            SampleLoadState.Idle -> StudioTextMuted
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .let {
                                    if (sampleLoadState is SampleLoadState.Error) it.clickable { onRetrySamples() } else it
                                }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = score?.title ?: "Concert Grand Free Play",
                                style = MaterialTheme.typography.titleSmall,
                                color = StudioTextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = when {
                                sampleLoadState is SampleLoadState.Loading ->
                                    "Syncing Grand ${sampleLoadState.loadedCount}/${sampleLoadState.totalCount}"
                                sampleLoadState is SampleLoadState.Error ->
                                    "Acoustic Grand · Tap dot to sync"
                                connectedMidiDevices.isNotEmpty() ->
                                    "MIDI: ${connectedMidiDevices.first()} · ${playbackState.effectiveBpm} BPM"
                                score != null ->
                                    "Bar ${playbackState.currentMeasureIndex + 1}/${playbackState.measureCount} · ${playbackState.effectiveBpm} BPM · ${(playbackState.speedMultiplier * 100).toInt()}%"
                                else -> "88-key Concert Grand · Ready"
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (sampleLoadState is SampleLoadState.Error) ChampagneGoldBright else StudioTextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = StudioSurfaceElevated,
                            border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onNavigateToScore)
                                .minimumInteractiveComponentSize()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Article,
                                    contentDescription = "Open sheet score",
                                    tint = StudioTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text("Score", style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
                            }
                        }

                        Surface(
                            color = if (showSettingsSheet) MuseBlue.copy(alpha = 0.22f) else StudioSurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (showSettingsSheet) MuseBlue.copy(alpha = 0.65f) else StudioHairlineGold.copy(alpha = 0.7f)
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { showSettingsSheet = true }
                                .minimumInteractiveComponentSize()
                                .testTag("audio_settings_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "Player settings",
                                    tint = if (showSettingsSheet) MuseBlueBright else ChampagneGoldBright,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Settings",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (showSettingsSheet) MuseBlueBright else StudioTextPrimary
                                )
                            }
                        }
                    }
                }

                if (sampleLoadState is SampleLoadState.Loading && sampleLoadState.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { (sampleLoadState.loadedCount.toFloat() / sampleLoadState.totalCount).coerceIn(0f, 1f) },
                        color = ChampagneGoldBright,
                        trackColor = StudioBg,
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
                HorizontalDivider(thickness = 0.6.dp, color = StudioBorder.copy(alpha = 0.65f))
            }
        }

        // Reference PDF/Image notice if user switches to Waterfall before AI conversion finishes
        if (score == null && (activeContent is LoadedScoreContent.PdfReference || activeContent is LoadedScoreContent.ImageReference)) {
            val isConverting = sheetConversionState is SheetConversionUiState.Converting
            Surface(
                color = ChampagneGoldContainer.copy(alpha = 0.85f),
                border = BorderStroke(0.8.dp, ChampagneGold.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isConverting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ChampagneGoldBright)
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = ChampagneGoldBright, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = if (isConverting) {
                            "AI đang chuyển PDF/ảnh sang nốt nhạc Waterfall..."
                        } else {
                            "Bản PDF/Ảnh chưa có dữ liệu nốt nhạc Waterfall."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isConverting) {
                        TextButton(onClick = onConvertActiveReference, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Chuyển AI", style = MaterialTheme.typography.labelMedium, color = ChampagneGoldBright, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Full-Stage Zero-Jank Waterfall + Crimson Velvet Felt + Sleek 3D Keybed
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            WaterfallCanvas(
                score = score,
                keys = keys,
                playbackState = playbackState,
                beatProvider = beatProvider,
                pausedBeatSnapshot = if (playbackState.isPlaying) 0.0 else playbackState.currentBeat,
                modifier = Modifier
                    .weight(0.65f)
                    .fillMaxWidth()
                    .testTag("waterfall_canvas")
            )

            // Concert Grand Crimson Velvet Felt + Luminous Brass Hairline
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                VelvetCrimsonTop,
                                VelvetCrimsonMid,
                                VelvetCrimsonBottom
                            )
                        )
                    )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            if (playbackState.sustainPedal || playbackState.fullPedalPiece) {
                                ChampagneGoldBright.copy(alpha = 0.90f)
                            } else {
                                ChampagneGold.copy(alpha = 0.45f)
                            }
                        )
                )
            }

            InteractivePianoKeyboard(
                keys = keys,
                activeMidiHands = playbackState.activeMidiHands,
                manualMidiKeys = playbackState.manualMidiKeys,
                showLabels = showKeyLabels,
                onKeyDown = { midi -> playbackEngine.triggerManualKeyDown(midi) },
                onKeyUp = { midi -> playbackEngine.triggerManualKeyUp(midi) },
                modifier = Modifier
                    .weight(0.35f)
                    .fillMaxWidth()
                    .testTag("piano_keyboard_canvas")
            )
        }

        // Clean Compact Transport Footer
        WaterfallTransportFooter(
            playbackState = playbackState,
            playbackEngine = playbackEngine,
            onOpenLoopDialog = onOpenLoopDialog
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = StudioSurface,
            contentColor = StudioTextPrimary,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = StudioBorder) }
        ) {
            PlayerSettingsSheetContent(
                playbackState = playbackState,
                playbackEngine = playbackEngine,
                rangePreset = rangePreset,
                onRangePresetChange = { rangePreset = it },
                showKeyLabels = showKeyLabels,
                onToggleKeyLabels = { showKeyLabels = !showKeyLabels },
                onOpenLoopDialog = {
                    showSettingsSheet = false
                    onOpenLoopDialog()
                }
            )
        }
    }
}

@Composable
private fun PlayerSettingsSheetContent(
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    rangePreset: KeyboardRangePreset,
    onRangePresetChange: (KeyboardRangePreset) -> Unit,
    showKeyLabels: Boolean,
    onToggleKeyLabels: () -> Unit,
    onOpenLoopDialog: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Player & Piano Settings",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = StudioTextPrimary
        )

        SettingsSectionCard(title = "Pedal Lyre & Sustain") {
            ConcertPedalConsole(
                softDown = playbackState.softPedal,
                sostenutoDown = playbackState.sostenutoPedal,
                sustainDown = playbackState.sustainPedal,
                fullPedalPiece = playbackState.fullPedalPiece,
                onToggleSoft = { playbackEngine.setSoftPedal(!playbackState.softPedal) },
                onToggleSostenuto = { playbackEngine.setSostenutoPedal(!playbackState.sostenutoPedal) },
                onToggleSustain = { playbackEngine.setSustainPedal(!playbackState.sustainPedal) },
                onToggleFullPedalPiece = { playbackEngine.setFullPedalPiece(!playbackState.fullPedalPiece) },
                compact = false
            )
        }

        SettingsSectionCard(title = "Keyboard & Practice") {
            Text("Keyboard Range", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KeyboardRangePreset.entries.forEach { preset ->
                    FilterChip(
                        selected = rangePreset == preset,
                        onClick = { onRangePresetChange(preset) },
                        shape = RoundedCornerShape(50),
                        label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Text("Hand Mode", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HandPlaybackMode.entries.forEach { mode ->
                    FilterChip(
                        selected = playbackState.handMode == mode,
                        onClick = { playbackEngine.setHandMode(mode) },
                        shape = RoundedCornerShape(50),
                        label = {
                            Text(
                                when (mode) {
                                    HandPlaybackMode.BOTH -> "Both Hands"
                                    HandPlaybackMode.RIGHT_ONLY -> "Right Hand"
                                    HandPlaybackMode.LEFT_ONLY -> "Left Hand"
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }

            Text("Playback Speed", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0.50f, 0.75f, 1.0f, 1.25f).forEach { spd ->
                    FilterChip(
                        selected = abs(playbackState.speedMultiplier - spd) < 0.02f,
                        onClick = { playbackEngine.setSpeed(spd) },
                        shape = RoundedCornerShape(50),
                        label = { Text("${(spd * 100).toInt()}%", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StepperPill(
                    label = "BPM",
                    value = "${playbackState.bpmOverride ?: playbackState.baseBpm}",
                    onMinus = {
                        val cur = playbackState.bpmOverride ?: playbackState.baseBpm
                        playbackEngine.setBpmOverride(cur - 5)
                    },
                    onPlus = {
                        val cur = playbackState.bpmOverride ?: playbackState.baseBpm
                        playbackEngine.setBpmOverride(cur + 5)
                    }
                )
                StepperPill(
                    label = "Fall",
                    value = "${"%.1f".format(playbackState.waterfallSpeed)}x",
                    onMinus = { playbackEngine.setWaterfallSpeed(playbackState.waterfallSpeed - 0.25f) },
                    onPlus = { playbackEngine.setWaterfallSpeed(playbackState.waterfallSpeed + 0.25f) }
                )
                StepperPill(
                    label = "Trans",
                    value = "${if (playbackState.transposeSemitones > 0) "+" else ""}${playbackState.transposeSemitones}",
                    onMinus = { playbackEngine.setTranspose(playbackState.transposeSemitones - 1) },
                    onPlus = { playbackEngine.setTranspose(playbackState.transposeSemitones + 1) }
                )
                StepperPill(
                    label = "Oct",
                    value = "${if (playbackState.octaveShift > 0) "+" else ""}${playbackState.octaveShift}",
                    onMinus = { playbackEngine.setOctaveShift(playbackState.octaveShift - 1) },
                    onPlus = { playbackEngine.setOctaveShift(playbackState.octaveShift + 1) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = showKeyLabels,
                    onClick = onToggleKeyLabels,
                    shape = RoundedCornerShape(50),
                    label = { Text("Key Labels", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = playbackState.metronomeEnabled,
                    onClick = { playbackEngine.setMetronomeEnabled(!playbackState.metronomeEnabled) },
                    shape = RoundedCornerShape(50),
                    label = { Text("Metronome", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = playbackState.loopEnabled,
                    onClick = onOpenLoopDialog,
                    shape = RoundedCornerShape(50),
                    label = {
                        Text(
                            if (playbackState.loopEnabled) "Loop ${playbackState.loopStartMeasure + 1}-${playbackState.loopEndMeasure + 1}" else "Loop Range",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
        }

        SettingsSectionCard(title = "Concert Grand Audio & Acoustics") {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = abs(playbackState.pianoTone + 0.10f) < 0.08f,
                    onClick = {
                        playbackEngine.setPianoTone(-0.10f)
                        playbackEngine.setReverbAmount(0.18f)
                        playbackEngine.setStereoWidth(0.08f)
                    },
                    shape = RoundedCornerShape(50),
                    label = { Text("Concert Grand", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = playbackState.pianoTone < -0.25f,
                    onClick = {
                        playbackEngine.setPianoTone(-0.40f)
                        playbackEngine.setReverbAmount(0.12f)
                        playbackEngine.setStereoWidth(0.04f)
                    },
                    shape = RoundedCornerShape(50),
                    label = { Text("Warm Felt", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = playbackState.pianoTone > 0.08f,
                    onClick = {
                        playbackEngine.setPianoTone(0.15f)
                        playbackEngine.setReverbAmount(0.26f)
                        playbackEngine.setStereoWidth(0.20f)
                    },
                    shape = RoundedCornerShape(50),
                    label = { Text("Recital Hall", style = MaterialTheme.typography.labelSmall) }
                )
            }

            AudioSliderRow(
                label = "Master Volume",
                valueLabel = "${(playbackState.volume * 100).toInt()}%",
                value = playbackState.volume,
                valueRange = 0f..1f,
                onValueChange = { playbackEngine.setVolume(it) }
            )
            val toneLabel = when {
                playbackState.pianoTone < -0.15f -> "Warm ${(-playbackState.pianoTone * 100).toInt()}%"
                playbackState.pianoTone > 0.15f -> "Bright +${(playbackState.pianoTone * 100).toInt()}%"
                else -> "Balanced"
            }
            AudioSliderRow(
                label = "Piano Tone",
                valueLabel = toneLabel,
                value = playbackState.pianoTone,
                valueRange = -1f..1f,
                onValueChange = { playbackEngine.setPianoTone(it) }
            )
            AudioSliderRow(
                label = "Concert Reverb",
                valueLabel = "${(playbackState.reverbAmount * 100).toInt()}%",
                value = playbackState.reverbAmount,
                valueRange = 0f..1f,
                onValueChange = { playbackEngine.setReverbAmount(it) }
            )
            AudioSliderRow(
                label = "Stereo Width",
                valueLabel = if (playbackState.stereoWidth <= 0.02f) "0% Mono" else "${(playbackState.stereoWidth * 100).toInt()}%",
                value = playbackState.stereoWidth,
                valueRange = 0f..1f,
                onValueChange = { playbackEngine.setStereoWidth(it) }
            )

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Touch:", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                listOf(0.6f to "Soft", 1.0f to "Normal", 1.4f to "Concert").forEach { (sens, label) ->
                    FilterChip(
                        selected = abs(playbackState.velocitySensitivity - sens) < 0.15f,
                        onClick = { playbackEngine.setVelocitySensitivity(sens) },
                        shape = RoundedCornerShape(50),
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                Text("Voices:", style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                listOf(32, 64, 128).forEach { count ->
                    FilterChip(
                        selected = playbackState.maxPolyphony == count,
                        onClick = { playbackEngine.setMaxPolyphony(count) },
                        shape = RoundedCornerShape(50),
                        label = { Text("$count", style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsSectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = StudioSurfaceElevated,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = {
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = ChampagneGoldBright
                )
                content()
            }
        )
    }
}

@Composable
private fun AudioSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = StudioTextSecondary,
            modifier = Modifier.width(92.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(thumbColor = MuseBlueBright, activeTrackColor = MuseBlue),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelSmall,
            color = ChampagneGoldBright,
            modifier = Modifier.width(64.dp)
        )
    }
}

@Composable
private fun StepperPill(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    Surface(
        color = StudioSurface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.6f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = StudioTextMuted)
            IconButton(onClick = onMinus, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(13.dp))
            }
            Text(value, style = MaterialTheme.typography.labelMedium, color = ChampagneGoldBright)
            IconButton(onClick = onPlus, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Increase $label", modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
fun WaterfallCanvas(
    score: ScoreDocument?,
    keys: List<KeyRect>,
    playbackState: PlaybackState,
    beatProvider: () -> Double = { playbackState.currentBeat },
    modifier: Modifier = Modifier,
    pausedBeatSnapshot: Double = playbackState.currentBeat
) {
    val context = LocalContext.current
    val monoTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
    }
    val monoBold = remember(monoTypeface) { Typeface.create(monoTypeface, Typeface.BOLD) }
    val labelPaint = remember(monoBold) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoBold
            textAlign = Paint.Align.LEFT
        }
    }
    val noteNames = remember { Array(128) { midiNoteName(it) } }

    // Pre-allocate integer ARGB colors & Compose Brushes outside DrawScope
    val middleCLabelArgb = remember { ChampagneGold.copy(alpha = 0.65f).toArgb() }
    val octaveCLabelArgb = remember { Color.White.copy(alpha = 0.25f).toArgb() }
    val measureLabelArgb = remember { Color.White.copy(alpha = 0.40f).toArgb() }
    val noteLabelArgb = remember { Color(0xFF0A0D14).toArgb() }
    val bgBrush = remember {
        Brush.verticalGradient(
            listOf(Color(0xFF04070E), Color(0xFF09101E), Color(0xFF0E172B))
        )
    }
    val goldShimmerColors = remember { listOf(Color.Transparent, ChampagneGold.copy(alpha = 0.28f)) }
    val blueShimmerColors = remember { listOf(Color.Transparent, MuseBlueBright.copy(alpha = 0.28f)) }
    val blackLaneColor = remember { Color(0xFF03050A).copy(alpha = 0.45f) }
    val middleCLineColor = remember { ChampagneGold.copy(alpha = 0.24f) }
    val octaveCLineColor = remember { Color.White.copy(alpha = 0.10f) }
    val whiteLaneLineColor = remember { Color.White.copy(alpha = 0.025f) }
    val subBeatLineColor = remember { Color.White.copy(alpha = 0.035f) }
    val barLineColor = remember { MuseBlueBright.copy(alpha = 0.16f) }
    val rhDeepShade = remember { Color(0xFFA66E18) }
    val lhDeepShade = remember { Color(0xFF1752AF) }
    val strokeNormal = remember { Stroke(width = 0.9f) }
    val strokeStriking = remember { Stroke(width = 1.6f) }

    // Fast O(1) array lookup for MIDI keys 21..108
    val keyByMidi = remember(keys) {
        arrayOfNulls<KeyRect>(128).apply {
            keys.forEach { if (it.midi in 0..127) this[it.midi] = it }
        }
    }
    val events = remember(score) { score?.playbackEvents ?: emptyList() }
    val maxEventDuration = remember(events) {
        (events.maxOfOrNull { it.durationBeats } ?: 4.0).coerceAtLeast(1.0)
    }
    val measureTimelines = remember(score) { score?.playbackMeasureTimelines ?: emptyList() }
    val measureLabels = remember(measureTimelines) {
        Array(measureTimelines.size) { idx -> "M.${measureTimelines[idx].measureNumber}" }
    }
    val maxMeasureDuration = remember(measureTimelines) {
        (measureTimelines.maxOfOrNull { it.durationBeats } ?: 4.0).coerceAtLeast(1.0)
    }

    val isPlaying = playbackState.isPlaying
    val waterfallSpeed = playbackState.waterfallSpeed
    val handMode = playbackState.handMode
    val pitchOffset = playbackState.transposeSemitones + playbackState.octaveShift * 12
    val pedalShimmerGold = playbackState.sustainPedal || playbackState.fullPedalPiece
    val pedalShimmerAny = pedalShimmerGold || playbackState.sostenutoPedal
    val scoreId = playbackState.scoreId

    val liveBeatState = remember(scoreId) { mutableDoubleStateOf(pausedBeatSnapshot) }
    LaunchedEffect(pausedBeatSnapshot, isPlaying) {
        if (!isPlaying) {
            liveBeatState.doubleValue = pausedBeatSnapshot
        }
    }
    LaunchedEffect(scoreId, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            withFrameNanos {
                liveBeatState.doubleValue = beatProvider()
            }
        }
    }

    Canvas(modifier = modifier.background(bgBrush)) {
        val w = size.width
        val h = size.height
        if (w <= 24f || h <= 24f) return@Canvas

        val lookaheadBeats = (7.2 / waterfallSpeed.coerceIn(0.5f, 2.0f))
        val nowBeat = liveBeatState.doubleValue
        val horizonEndBeat = nowBeat + lookaheadBeats

        // 1. Sleek Ambient Piano Lanes + Octave Labels (zero TextMeasurer allocations)
        val densityPx = density
        val labelFontPx = 8.5f * densityPx
        for (i in keys.indices) {
            val key = keys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            if (key.isBlack) {
                drawRect(
                    color = blackLaneColor,
                    topLeft = Offset(x, 0f),
                    size = Size(kw, h)
                )
            } else {
                val isMiddleC = key.midi == 60
                val isOctaveC = key.midi % 12 == 0
                drawLine(
                    color = when {
                        isMiddleC -> middleCLineColor
                        isOctaveC -> octaveCLineColor
                        else -> whiteLaneLineColor
                    },
                    start = Offset(x, 0f),
                    end = Offset(x, h),
                    strokeWidth = when {
                        isMiddleC -> 1.4f
                        isOctaveC -> 1.0f
                        else -> 0.55f
                    }
                )
                if (isOctaveC && kw >= 11f) {
                    val ox = (x + 3f).coerceIn(0f, (w - 24f).coerceAtLeast(0f))
                    drawIntoCanvas { canvas ->
                        labelPaint.color = if (isMiddleC) middleCLabelArgb else octaveCLabelArgb
                        labelPaint.textSize = labelFontPx
                        canvas.nativeCanvas.drawText(noteNames[key.midi.coerceIn(0, 127)], ox, 6f + labelFontPx, labelPaint)
                    }
                }
            }
        }

        // 2. Binary-searched Measure & Beat Grid
        if (measureTimelines.isNotEmpty()) {
            val minMeasureStart = nowBeat - maxMeasureDuration - 0.5
            var mIdx = findFirstMeasureIndex(measureTimelines, minMeasureStart)
            while (mIdx < measureTimelines.size) {
                val tl = measureTimelines[mIdx]
                if (tl.startBeatGlobal > horizonEndBeat + 0.5) break
                val mEnd = tl.startBeatGlobal + tl.durationBeats
                if (mEnd >= nowBeat - 0.5) {
                    val beatStep = tl.timeSignature.metronomeStepQuarterBeats.coerceAtLeast(0.5)
                    var b = tl.startBeatGlobal + beatStep
                    while (b < mEnd - 0.05) {
                        val subY = h * (1f - ((b - nowBeat) / lookaheadBeats).toFloat())
                        if (subY in 0f..h) {
                            drawLine(
                                color = subBeatLineColor,
                                start = Offset(0f, subY),
                                end = Offset(w, subY),
                                strokeWidth = 0.65f
                            )
                        }
                        b += beatStep
                    }

                    val startY = h * (1f - ((tl.startBeatGlobal - nowBeat) / lookaheadBeats).toFloat())
                    if (startY in 2f..(h - 2f)) {
                        drawLine(
                            color = barLineColor,
                            start = Offset(0f, startY),
                            end = Offset(w, startY),
                            strokeWidth = 1.0f
                        )
                        val labelY = (startY - 4f).coerceAtLeast(labelFontPx + 2f)
                        if (labelY <= h - 6f && w > 48f) {
                            drawIntoCanvas { canvas ->
                                labelPaint.color = measureLabelArgb
                                labelPaint.textSize = labelFontPx
                                canvas.nativeCanvas.drawText(measureLabels[mIdx], 8f, labelY, labelPaint)
                            }
                        }
                    }
                }
                mIdx++
            }
        }

        // 3. Zero-Allocation Luminous Glass Capsule Notes (Binary-searched beat window)
        if (events.isNotEmpty()) {
            val minEvStart = nowBeat - maxEventDuration - 0.05
            var evIdx = findFirstWaterfallEventIndex(events, minEvStart)
            val labelTextSize = 8f * densityPx

            while (evIdx < events.size) {
                val ev = events[evIdx]
                if (ev.startBeatGlobal > horizonEndBeat) break
                evIdx++

                val allowed = when (handMode) {
                    HandPlaybackMode.BOTH -> true
                    HandPlaybackMode.RIGHT_ONLY -> ev.hand == Hand.RIGHT
                    HandPlaybackMode.LEFT_ONLY -> ev.hand == Hand.LEFT
                }
                if (!allowed) continue

                val evEnd = ev.startBeatGlobal + ev.durationBeats
                if (evEnd < nowBeat) continue

                val shiftedMidi = (ev.midiNumber + pitchOffset).coerceIn(21, 108)
                val keyRect = keyByMidi[shiftedMidi] ?: continue

                val bottomFrac = ((ev.startBeatGlobal - nowBeat) / lookaheadBeats).toFloat()
                val topFrac = ((evEnd - nowBeat) / lookaheadBeats).toFloat()

                val barBottomY = (h * (1f - bottomFrac)).coerceAtMost(h)
                val barTopY = (h * (1f - topFrac)).coerceAtLeast(0f)
                val barHeight = (barBottomY - barTopY).coerceAtLeast(9f)

                val pad = if (keyRect.isBlack) 1.0f else 1.8f
                val x = keyRect.xFraction * w + pad
                val barW = (keyRect.widthFraction * w - pad * 2f).coerceAtLeast(4f)
                val isStriking = ev.startBeatGlobal <= nowBeat && evEnd > nowBeat

                val isRight = ev.hand == Hand.RIGHT
                val baseColor = if (isRight) RightHandGold else LeftHandBlue
                val highlightColor = if (isRight) RightHandGoldHighlight else LeftHandBlueHighlight
                val deepShade = if (isRight) rhDeepShade else lhDeepShade
                val radius = (barW * 0.44f).coerceIn(5f, 13f)
                val barRadius = CornerRadius(radius, radius)

                if (isStriking) {
                    val shaftTop = (barTopY - h * 0.12f).coerceAtLeast(0f)
                    drawRect(
                        color = highlightColor.copy(alpha = 0.14f),
                        topLeft = Offset(x - 1f, shaftTop),
                        size = Size(barW + 2f, h - shaftTop)
                    )
                    val cx = x + barW * 0.5f
                    val cy = (barBottomY - 2f).coerceIn(2f, h - 2f)
                    val bloomR = (barW * 1.8f).coerceAtLeast(18f)
                    drawCircle(
                        color = highlightColor.copy(alpha = 0.22f),
                        radius = bloomR,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.34f),
                        radius = bloomR * 0.52f,
                        center = Offset(cx, cy)
                    )
                }

                // Soft Outer Halo
                drawRoundRect(
                    color = baseColor.copy(alpha = if (isStriking) 0.28f else 0.10f),
                    topLeft = Offset(x - 1.5f, (barTopY - 1.5f).coerceAtLeast(0f)),
                    size = Size(barW + 3f, barHeight + 2f),
                    cornerRadius = CornerRadius(radius + 2f, radius + 2f)
                )

                // Capsule Body (solid fill + lower bright blend layer — zero Brush shader allocation)
                drawRoundRect(
                    color = if (isStriking) highlightColor else baseColor,
                    topLeft = Offset(x, barTopY),
                    size = Size(barW, barHeight),
                    cornerRadius = barRadius
                )
                if (barHeight > 6f) {
                    drawRoundRect(
                        color = if (isStriking) Color.White.copy(alpha = 0.30f) else deepShade.copy(alpha = 0.42f),
                        topLeft = Offset(x, barTopY),
                        size = Size(barW, barHeight * 0.42f),
                        cornerRadius = barRadius
                    )
                }

                // Inner Specular Edge Sheen
                if (barW >= 6f && barHeight >= 10f) {
                    val sheenW = (barW * 0.22f).coerceIn(1.5f, 4f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (isStriking) 0.50f else 0.26f),
                        topLeft = Offset(x + 1.8f, barTopY + 2f),
                        size = Size(sheenW, (barHeight - 4f).coerceAtLeast(2f)),
                        cornerRadius = CornerRadius(sheenW * 0.5f, sheenW * 0.5f)
                    )
                }

                // Crisp Glass Rim
                drawRoundRect(
                    color = highlightColor.copy(alpha = if (isStriking) 0.96f else 0.55f),
                    topLeft = Offset(x, barTopY),
                    size = Size(barW, barHeight),
                    cornerRadius = barRadius,
                    style = if (isStriking) strokeStriking else strokeNormal
                )

                // Bright Leading Strike Tip
                drawRoundRect(
                    color = (if (isStriking) Color.White else highlightColor).copy(alpha = if (isStriking) 0.95f else 0.72f),
                    topLeft = Offset(x + 2f, (barTopY + barHeight - 4f).coerceAtLeast(barTopY)),
                    size = Size((barW - 4f).coerceAtLeast(2f), 4f.coerceAtMost(barHeight)),
                    cornerRadius = CornerRadius(4f, 4f)
                )

                if (barW >= 18f && barHeight >= 18f && w > 28f && h > 24f) {
                    val noteLabelX = (x + 3.5f).coerceIn(0f, (w - 22f).coerceAtLeast(0f))
                    val noteLabelY = (barTopY + barHeight - 6f).coerceIn(labelTextSize + 2f, (h - 4f).coerceAtLeast(labelTextSize + 2f))
                    drawIntoCanvas { canvas ->
                        labelPaint.color = noteLabelArgb
                        labelPaint.textSize = labelTextSize
                        canvas.nativeCanvas.drawText(noteNames[shiftedMidi], noteLabelX, noteLabelY, labelPaint)
                    }
                }
            }
        }

        // 4. Sustain / Pedal Glow Wave at Strike Horizon
        if (pedalShimmerAny) {
            val shimmerH = (h * 0.085f).coerceIn(10f, 24f)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (pedalShimmerGold) goldShimmerColors else blueShimmerColors,
                    startY = h - shimmerH,
                    endY = h
                ),
                topLeft = Offset(0f, h - shimmerH),
                size = Size(w, shimmerH)
            )
        }
    }
}

private fun findFirstMeasureIndex(timelines: List<MeasureTimeline>, minStartBeat: Double): Int {
    if (timelines.isEmpty() || minStartBeat <= timelines[0].startBeatGlobal) return 0
    var lo = 0
    var hi = timelines.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (timelines[mid].startBeatGlobal < minStartBeat) {
            lo = mid + 1
        } else {
            hi = mid
        }
    }
    return lo.coerceAtMost(timelines.lastIndex)
}

private fun findFirstWaterfallEventIndex(events: List<PlaybackNoteEvent>, minStartBeat: Double): Int {
    if (events.isEmpty() || minStartBeat <= events[0].startBeatGlobal) return 0
    var lo = 0
    var hi = events.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (events[mid].startBeatGlobal < minStartBeat) {
            lo = mid + 1
        } else {
            hi = mid
        }
    }
    return lo
}

/**
 * Sleek Concert Grand Multi-Touch Piano Keybed with pre-cached brushes, key lists, and zero-allocation text labels.
 */
@Composable
fun InteractivePianoKeyboard(
    keys: List<KeyRect>,
    activeMidiHands: Map<Int, Hand>,
    manualMidiKeys: Set<Int>,
    showLabels: Boolean,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val monoTypeface = remember(context) {
        runCatching { ResourcesCompat.getFont(context, R.font.jetbrains_mono) }.getOrNull() ?: Typeface.MONOSPACE
    }
    val monoBold = remember(monoTypeface) { Typeface.create(monoTypeface, Typeface.BOLD) }
    val keyLabelPaint = remember(monoBold) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoBold
            textAlign = Paint.Align.LEFT
        }
    }
    val noteNames = remember { Array(128) { midiNoteName(it) } }
    val whiteKeys = remember(keys) { keys.filter { !it.isBlack } }
    val blackKeys = remember(keys) { keys.filter { it.isBlack } }

    // Pre-cached Brushes and Colors so 88 keys never allocate new Shaders on redraw
    val ivoryBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFFEBE8E0), Color(0xFFFCFBF8), Color(0xFFF3F0E8)))
    }
    val goldKeyBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFFFFF1CE), RightHandGoldHighlight, RightHandGold))
    }
    val blueKeyBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFFE0F0FF), LeftHandBlueHighlight, LeftHandBlue))
    }
    val blackKeyBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFF2B3142), Color(0xFF141822), Color(0xFF090B10)))
    }
    val blackGoldBrush = remember {
        Brush.verticalGradient(listOf(RightHandGoldHighlight, RightHandGold, Color(0xFF9C7224)))
    }
    val blackBlueBrush = remember {
        Brush.verticalGradient(listOf(LeftHandBlueHighlight, LeftHandBlue, Color(0xFF1B57A8)))
    }
    val keyEdgeStroke = remember { Stroke(width = 0.85f) }
    val litLabelArgb = remember { Color(0xFF0A0D14).toArgb() }
    val middleCLabelArgb = remember { MuseBlue.toArgb() }
    val cLabelArgb = remember { Color(0xFF5A6070).toArgb() }
    val topFallboardShadowColor = remember { Color.Black.copy(alpha = 0.20f) }

    val pointerToMidi = remember { mutableMapOf<PointerId, Int>() }

    LaunchedEffect(keys) {
        if (pointerToMidi.isNotEmpty()) {
            val held = pointerToMidi.values.distinct()
            pointerToMidi.clear()
            held.forEach { onKeyUp(it) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val remaining = pointerToMidi.values.distinct()
            pointerToMidi.clear()
            remaining.forEach { onKeyUp(it) }
        }
    }

    Canvas(
        modifier = modifier
            .background(StudioKeybedBg)
            .pointerInput(keys) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                            val pid = change.id
                            val oldMidi = pointerToMidi[pid]
                            if (change.pressed) {
                                val hit = PianoKeyboardGeometry.findKeyAtPosition(
                                    keys, change.position.x, change.position.y,
                                    size.width.toFloat(), size.height.toFloat()
                                )
                                if (hit != oldMidi) {
                                    if (oldMidi != null) {
                                        pointerToMidi.remove(pid)
                                        if (oldMidi !in pointerToMidi.values) {
                                            onKeyUp(oldMidi)
                                        }
                                    }
                                    if (hit != null) {
                                        val alreadyHeld = hit in pointerToMidi.values
                                        pointerToMidi[pid] = hit
                                        if (!alreadyHeld) {
                                            onKeyDown(hit)
                                        }
                                    }
                                }
                            } else if (oldMidi != null) {
                                pointerToMidi.remove(pid)
                                if (oldMidi !in pointerToMidi.values) {
                                    onKeyUp(oldMidi)
                                }
                            }
                        }
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 24f || h <= 24f) return@Canvas

        val densityPx = density
        val whiteCorner = CornerRadius(6f, 6f)
        val lipCorner = CornerRadius(5f, 5f)
        val fallboardH = (h * 0.11f).coerceAtLeast(4f)

        // 1. Sleek Satin Ivory White Keys
        for (i in whiteKeys.indices) {
            val key = whiteKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val hand = activeMidiHands[key.midi]
            val isManual = key.midi in manualMidiKeys
            val isLit = hand != null || isManual
            val pressDip = if (isLit) 3.2f else 0f
            val lipHeight = if (isLit) (h * 0.052f).coerceAtLeast(3f) else (h * 0.088f).coerceAtLeast(4.5f)
            val keyW = (kw - 1.4f).coerceAtLeast(2f)
            val keyH = (h - 2.5f - pressDip).coerceAtLeast(4f)

            val faceBrush = when {
                hand == Hand.RIGHT || isManual -> goldKeyBrush
                hand == Hand.LEFT -> blueKeyBrush
                else -> ivoryBrush
            }

            drawRoundRect(
                brush = faceBrush,
                topLeft = Offset(x + 0.7f, pressDip),
                size = Size(keyW, keyH),
                cornerRadius = whiteCorner
            )

            // Front 3D ivory key lip bevel
            val lipColor = when {
                hand == Hand.RIGHT || isManual -> Color(0xFF9F7122)
                hand == Hand.LEFT -> Color(0xFF1D59AA)
                else -> Color(0xFFCEC9BC)
            }
            drawRoundRect(
                color = lipColor,
                topLeft = Offset(x + 0.7f, (pressDip + keyH - lipHeight).coerceAtLeast(pressDip)),
                size = Size(keyW, lipHeight),
                cornerRadius = lipCorner
            )

            // Soft fallboard shadow near top of key
            drawRect(
                color = topFallboardShadowColor,
                topLeft = Offset(x + 0.7f, 0f),
                size = Size(keyW, fallboardH)
            )

            // Subtle crisp key edge
            drawRoundRect(
                color = if (isLit) Color.White.copy(alpha = 0.55f) else Color(0xFF212633).copy(alpha = 0.75f),
                topLeft = Offset(x + 0.7f, pressDip),
                size = Size(keyW, keyH),
                cornerRadius = whiteCorner,
                style = keyEdgeStroke
            )

            if (showLabels && h >= 36f && w >= 28f && (key.midi % 12 == 0 || isLit) && kw >= 12f) {
                val labelPx = (if (kw >= 22f) 8.5f else 7.0f) * densityPx
                val kx = (x + 2.8f).coerceIn(0f, (w - 20f).coerceAtLeast(0f))
                val ky = (h - lipHeight - 5f).coerceIn(labelPx + 2f, (h - 4f).coerceAtLeast(labelPx + 2f))
                drawIntoCanvas { canvas ->
                    keyLabelPaint.textSize = labelPx
                    keyLabelPaint.color = when {
                        isLit -> litLabelArgb
                        key.midi == 60 -> middleCLabelArgb
                        else -> cLabelArgb
                    }
                    canvas.nativeCanvas.drawText(noteNames[key.midi.coerceIn(0, 127)], kx, ky, keyLabelPaint)
                }
            }
        }

        // 2. Sculpted Recessed Ebony Black Keys
        val blackH = h * 0.61f
        val blackCorner = CornerRadius(5f, 5f)
        val sheenCorner = CornerRadius(3.5f, 3.5f)
        for (i in blackKeys.indices) {
            val key = blackKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val hand = activeMidiHands[key.midi]
            val isManual = key.midi in manualMidiKeys
            val isLit = hand != null || isManual
            val dip = if (isLit) 2.2f else 0f

            // Contact shadow onto white keys
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.45f),
                topLeft = Offset(x + 1.4f, 1.5f),
                size = Size(kw.coerceAtLeast(2f), (blackH + 4f).coerceAtMost(h)),
                cornerRadius = blackCorner
            )

            val bodyBrush = when {
                hand == Hand.RIGHT || isManual -> blackGoldBrush
                hand == Hand.LEFT -> blackBlueBrush
                else -> blackKeyBrush
            }

            drawRoundRect(
                brush = bodyBrush,
                topLeft = Offset(x, dip),
                size = Size(kw.coerceAtLeast(2f), (blackH - dip).coerceAtLeast(4f)),
                cornerRadius = blackCorner
            )

            if (kw >= 5f && blackH >= 16f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = if (isLit) 0.34f else 0.14f),
                    topLeft = Offset(x + 2f, dip + 2f),
                    size = Size((kw - 4f).coerceAtLeast(1f), (blackH * 0.76f).coerceAtLeast(2f)),
                    cornerRadius = sheenCorner
                )
            }
        }
    }
}

@Composable
private fun WaterfallTransportFooter(
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    onOpenLoopDialog: () -> Unit
) {
    Surface(
        color = StudioSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.6.dp, color = StudioBorder.copy(alpha = 0.6f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "M.${playbackState.currentMeasureIndex + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MuseBlueBright
                    )
                    Slider(
                        value = playbackState.currentBeat.toFloat().coerceIn(0f, playbackState.totalBeats.toFloat().coerceAtLeast(1f)),
                        onValueChange = { playbackEngine.seekToBeat(it.toDouble()) },
                        valueRange = 0f..playbackState.totalBeats.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = ChampagneGoldBright,
                            activeTrackColor = ChampagneGold,
                            inactiveTrackColor = StudioSurfaceHighest
                        ),
                        modifier = Modifier.weight(1f).height(22.dp)
                    )
                    Text(
                        text = "${playbackState.effectiveBpm} BPM",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val sustainOn = playbackState.sustainPedal || playbackState.fullPedalPiece
                    val sustainBg by animateColorAsState(
                        targetValue = if (sustainOn) ChampagneGoldContainer else StudioSurfaceElevated,
                        animationSpec = tween(180),
                        label = "sustainQuickBg"
                    )
                    Surface(
                        color = sustainBg,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            0.8.dp,
                            if (sustainOn) ChampagneGold.copy(alpha = 0.75f) else StudioBorder.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { playbackEngine.setSustainPedal(!playbackState.sustainPedal) }
                            .minimumInteractiveComponentSize()
                    ) {
                        Text(
                            text = if (playbackState.fullPedalPiece) "Full Ped." else "Ped.",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sustainOn) ChampagneGoldBright else StudioTextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { playbackEngine.rewind() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = StudioSurfaceElevated,
                                contentColor = StudioTextPrimary
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.FastRewind, "Rewind", modifier = Modifier.size(18.dp))
                        }

                        FilledIconButton(
                            onClick = { playbackEngine.togglePlayPause() },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = ChampagneGold,
                                contentColor = StudioBg
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("waterfall_play_pause_button")
                        ) {
                            Icon(
                                if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                "Play or Pause",
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { playbackEngine.stop() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = StudioSurfaceElevated,
                                contentColor = StudioTextPrimary
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.Stop, "Stop", modifier = Modifier.size(18.dp))
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = { playbackEngine.setMetronomeEnabled(!playbackState.metronomeEnabled) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                Icons.Outlined.Timer,
                                contentDescription = "Metronome",
                                tint = if (playbackState.metronomeEnabled) ChampagneGoldBright else StudioTextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenLoopDialog,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                Icons.Outlined.Repeat,
                                contentDescription = "Loop",
                                tint = if (playbackState.loopEnabled) MuseBlueBright else StudioTextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
