package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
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
import com.example.ui.components.FocusModeRestorePill
import com.example.ui.components.GuiAndHandAppearanceSection
import com.example.ui.components.StageAppearanceSettings
import com.example.ui.components.StageBackgroundPreset
import com.example.ui.piano.KeyRect
import com.example.ui.piano.KeyboardRangePreset
import com.example.ui.piano.PianoKeyboardGeometry
import com.example.ui.theme.*
import kotlinx.coroutines.isActive
import kotlin.math.abs

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PianoPlayerScreen(
    activeContent: LoadedScoreContent?,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    stageAppearanceSettings: StageAppearanceSettings = StageAppearanceSettings(),
    onGuiModeChange: (AppGuiMode) -> Unit = {},
    onStageAppearanceChange: (StageAppearanceSettings) -> Unit = {},
    onPickCustomBackground: () -> Unit = {},
    sampleLoadState: SampleLoadState = SampleLoadState.Idle,
    connectedMidiDevices: List<String> = emptyList(),
    sheetConversionState: SheetConversionUiState = SheetConversionUiState.Idle,
    onRetrySamples: () -> Unit = {},
    onOpenLoopDialog: () -> Unit,
    onBack: () -> Unit = {},
    onConvertActiveReference: () -> Unit = {},
    onNavigateToScore: () -> Unit,
    onOpenGuide: () -> Unit = {},
    focusMode: Boolean = false,
    onToggleFocusMode: (Boolean) -> Unit = {}
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findHostActivity() }
    val score = (activeContent as? LoadedScoreContent.Notation)?.score
    var rangePreset by remember { mutableStateOf(KeyboardRangePreset.CENTER_61) }
    var showKeyLabels by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    // Honor Waterfall Landscape Requirement when enabled in settings
    DisposableEffect(hostActivity, stageAppearanceSettings.waterfallRequireLandscape) {
        if (stageAppearanceSettings.waterfallRequireLandscape) {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            hostActivity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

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
    val hasStageBackdrop = stageAppearanceSettings.backgroundPreset != StageBackgroundPreset.NONE ||
        stageAppearanceSettings.particlesEnabled

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasStageBackdrop) Color.Transparent else c.bg)
    ) {
        val isCompactHeight = maxHeight < 480.dp
        Column(modifier = Modifier.fillMaxSize()) {
            // Synthesia Pro Stage Header
            if (!focusMode) {
            Surface(
                color = c.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(c.heroTop.copy(alpha = 0.78f), c.surface)
                                )
                            )
                            .padding(horizontal = 8.dp, vertical = if (isCompactHeight) 2.dp else 6.dp),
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
                                tint = c.textPrimary
                            )
                        }
                        val dotColor = when (sampleLoadState) {
                            is SampleLoadState.Ready -> c.success
                            is SampleLoadState.Error -> c.secondary
                            is SampleLoadState.Loading -> c.secondary
                            SampleLoadState.Idle -> c.textMuted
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
                                color = c.textPrimary,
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
                                color = if (sampleLoadState is SampleLoadState.Error) c.secondary else c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isLand = stageAppearanceSettings.waterfallRequireLandscape
                        Surface(
                            color = if (isLand) c.secondaryContainer else c.surfaceElevated,
                            border = BorderStroke(0.8.dp, if (isLand) c.secondary else c.border),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    onStageAppearanceChange(
                                        stageAppearanceSettings.copy(waterfallRequireLandscape = !isLand)
                                    )
                                }
                                .minimumInteractiveComponentSize()
                                .testTag("player_landscape_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.ScreenRotation,
                                    contentDescription = "Landscape lock",
                                    tint = if (isLand) c.secondary else c.textSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    "Wide",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isLand) c.onSecondaryContainer else c.textPrimary
                                )
                            }
                        }

                        Surface(
                            color = c.surfaceElevated,
                            border = BorderStroke(0.8.dp, c.border.copy(alpha = 0.8f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onNavigateToScore)
                                .minimumInteractiveComponentSize()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Article,
                                    contentDescription = "Open sheet score",
                                    tint = c.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text("Score", style = MaterialTheme.typography.labelMedium, color = c.textPrimary)
                            }
                        }

                        Surface(
                            color = if (showSettingsSheet) c.primaryContainer else c.surfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (showSettingsSheet) c.secondary else c.hairlineAccent.copy(alpha = 0.65f)
                            ),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showSettingsSheet = true }
                                .minimumInteractiveComponentSize()
                                .testTag("audio_settings_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "Player settings",
                                    tint = c.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Audio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textPrimary
                                )
                            }
                        }

                        IconButton(
                            onClick = onOpenGuide,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_guide_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.HelpOutline,
                                contentDescription = "Hướng dẫn Waterfall",
                                tint = c.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = { onToggleFocusMode(true) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_focus_mode_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Fullscreen,
                                contentDescription = "Hide UI",
                                tint = c.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (sampleLoadState is SampleLoadState.Loading && sampleLoadState.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { (sampleLoadState.loadedCount.toFloat() / sampleLoadState.totalCount).coerceIn(0f, 1f) },
                        color = c.secondary,
                        trackColor = c.bg,
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
                HorizontalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.75f))
            }
        }
            }

        // Reference PDF/Image notice if user switches to Waterfall before AI conversion finishes
        if (score == null && (activeContent is LoadedScoreContent.PdfReference || activeContent is LoadedScoreContent.ImageReference)) {
            val isConverting = sheetConversionState is SheetConversionUiState.Converting
            Surface(
                color = c.secondaryContainer.copy(alpha = 0.9f),
                border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.6f)),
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
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.secondary)
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = c.secondary, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = if (isConverting) {
                            "AI đang chuyển PDF/ảnh sang nốt nhạc Waterfall..."
                        } else {
                            "Bản PDF/Ảnh chưa có dữ liệu nốt nhạc Waterfall."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isConverting) {
                        TextButton(onClick = onConvertActiveReference, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Chuyển AI", style = MaterialTheme.typography.labelMedium, color = c.secondary, fontWeight = FontWeight.Bold)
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
                    guiMode = guiMode,
                    beatProvider = beatProvider,
                    pausedBeatSnapshot = if (playbackState.isPlaying) 0.0 else playbackState.currentBeat,
                    translucentBackdrop = hasStageBackdrop,
                    modifier = Modifier
                        .weight(if (isCompactHeight) 0.58f else 0.65f)
                        .fillMaxWidth()
                        .testTag("waterfall_canvas")
                )

                // Concert Grand Felt / Crisp Divider Line
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (guiMode == AppGuiMode.FALLING_NOTE) 3.dp else 5.dp)
                        .background(
                            Brush.verticalGradient(
                                if (guiMode == AppGuiMode.FALLING_NOTE) {
                                    listOf(Color(0xFF1F222A), Color(0xFF343A46))
                                } else {
                                    listOf(c.feltTop, c.feltMid, c.feltBot)
                                }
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
                                    c.secondary.copy(alpha = 0.92f)
                                } else {
                                    c.hairlineAccent.copy(alpha = 0.45f)
                                }
                            )
                    )
                }

                InteractivePianoKeyboard(
                    keys = keys,
                    activeMidiHands = playbackState.activeMidiHands,
                    manualMidiKeys = playbackState.manualMidiKeys,
                    showLabels = showKeyLabels,
                    guiMode = guiMode,
                    onKeyDown = { midi -> playbackEngine.triggerManualKeyDown(midi) },
                    onKeyUp = { midi -> playbackEngine.triggerManualKeyUp(midi) },
                    modifier = Modifier
                        .weight(if (isCompactHeight) 0.42f else 0.35f)
                        .fillMaxWidth()
                        .testTag("piano_keyboard_canvas")
                )
            }

            // Clean Compact Transport Footer
            if (!focusMode) {
                WaterfallTransportFooter(
                    playbackState = playbackState,
                    playbackEngine = playbackEngine,
                    compact = isCompactHeight,
                    onOpenLoopDialog = onOpenLoopDialog
                )
            }
        }
        if (focusMode) {
            FocusModeRestorePill(
                onRestore = { onToggleFocusMode(false) },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
            )
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
        ) {
            PlayerSettingsSheetContent(
                playbackState = playbackState,
                playbackEngine = playbackEngine,
                guiMode = guiMode,
                onGuiModeChange = onGuiModeChange,
                stageSettings = stageAppearanceSettings,
                onStageSettingsChange = onStageAppearanceChange,
                onPickCustomBackground = onPickCustomBackground,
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
    guiMode: AppGuiMode,
    onGuiModeChange: (AppGuiMode) -> Unit,
    stageSettings: StageAppearanceSettings,
    onStageSettingsChange: (StageAppearanceSettings) -> Unit,
    onPickCustomBackground: () -> Unit,
    rangePreset: KeyboardRangePreset,
    onRangePresetChange: (KeyboardRangePreset) -> Unit,
    showKeyLabels: Boolean,
    onToggleKeyLabels: () -> Unit,
    onOpenLoopDialog: () -> Unit
) {
    val c = StudioTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Synthesia Player & Piano Rig",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary
        )

        GuiAndHandAppearanceSection(
            guiMode = guiMode,
            onGuiModeChange = onGuiModeChange,
            stageSettings = stageSettings,
            onStageSettingsChange = onStageSettingsChange,
            onPickCustomBackground = onPickCustomBackground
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
            Text("Keyboard Range", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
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

            Text("Hand Mode", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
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

            Text("Playback Speed", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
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
                Text("Touch:", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                listOf(0.6f to "Soft", 1.0f to "Normal", 1.4f to "Concert").forEach { (sens, label) ->
                    FilterChip(
                        selected = abs(playbackState.velocitySensitivity - sens) < 0.15f,
                        onClick = { playbackEngine.setVelocitySensitivity(sens) },
                        shape = RoundedCornerShape(50),
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                Text("Voices:", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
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
    val c = StudioTheme.colors
    Surface(
        color = c.surfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (c.isLight) 1.dp else 0.8.dp, c.border.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = {
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = c.secondary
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
    val c = StudioTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = c.textSecondary,
            modifier = Modifier.width(92.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = c.secondary,
                activeTrackColor = c.secondary,
                inactiveTrackColor = c.surfaceHighest
            ),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Text(
            text = valueLabel,
            style = MaterialTheme.typography.labelSmall,
            color = c.secondary,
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
    val c = StudioTheme.colors
    Surface(
        color = c.surface,
        shape = RoundedCornerShape(50),
        border = BorderStroke(0.8.dp, c.border.copy(alpha = 0.7f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            IconButton(onClick = onMinus, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(13.dp), tint = c.textPrimary)
            }
            Text(value, style = MaterialTheme.typography.labelMedium, color = c.secondary)
            IconButton(onClick = onPlus, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Increase $label", modifier = Modifier.size(13.dp), tint = c.textPrimary)
            }
        }
    }
}

@Composable
fun WaterfallCanvas(
    score: ScoreDocument?,
    keys: List<KeyRect>,
    playbackState: PlaybackState,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    beatProvider: () -> Double = { playbackState.currentBeat },
    modifier: Modifier = Modifier,
    pausedBeatSnapshot: Double = playbackState.currentBeat,
    translucentBackdrop: Boolean = false
) {
    val c = StudioTheme.colors
    val isFallingNoteGui = guiMode == AppGuiMode.FALLING_NOTE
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
    val centerLabelPaint = remember(monoBold) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = monoBold
            textAlign = Paint.Align.CENTER
        }
    }
    val noteNames = remember { Array(128) { midiNoteName(it) } }
    val pitchLetters = remember {
        val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        Array(128) { midi -> names[midi % 12] }
    }

    // Pre-allocate integer ARGB colors & Compose Brushes outside DrawScope
    val middleCLabelArgb = remember(c.secondary) { c.secondary.copy(alpha = 0.78f).toArgb() }
    val octaveCLabelArgb = remember(c.textMuted, isFallingNoteGui) {
        (if (isFallingNoteGui) Color(0xFF4F5666) else Color.White.copy(alpha = 0.28f)).toArgb()
    }
    val measureLabelArgb = remember(c.textMuted, isFallingNoteGui) {
        (if (isFallingNoteGui) Color(0xFF5A6273) else Color.White.copy(alpha = 0.42f)).toArgb()
    }
    val noteLabelArgb = remember { Color(0xFF0A0D14).toArgb() }
    val festiveGreenArgb = remember { Color(0xFF1A8246).toArgb() }
    val festiveRedArgb = remember { Color(0xFFC22B3C).toArgb() }

    val bgBrush = remember(c.stageBgTop, c.stageBgMid, c.stageBgBot, translucentBackdrop) {
        val a = if (translucentBackdrop) 0.56f else 1f
        Brush.verticalGradient(listOf(c.stageBgTop.copy(alpha = a), c.stageBgMid.copy(alpha = a), c.stageBgBot.copy(alpha = a)))
    }
    val goldShimmerColors = remember(c.secondary) { listOf(Color.Transparent, c.secondary.copy(alpha = 0.25f)) }
    val silverShimmerColors = remember(c.leftHand) { listOf(Color.Transparent, c.leftHand.copy(alpha = 0.25f)) }
    val blackLaneColor = remember(isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFFEAEEF5).copy(alpha = 0.45f) else Color(0xFF030508).copy(alpha = 0.52f)
    }
    val middleCLineColor = remember(c.secondary, isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFF232732).copy(alpha = 0.30f) else c.secondary.copy(alpha = 0.26f)
    }
    val octaveCLineColor = remember(isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFF8C94A6).copy(alpha = 0.30f) else Color.White.copy(alpha = 0.10f)
    }
    val whiteLaneLineColor = remember(isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFFCBD2DF).copy(alpha = 0.50f) else Color.White.copy(alpha = 0.03f)
    }
    val subBeatLineColor = remember(isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFFCDD4E0).copy(alpha = 0.40f) else Color.White.copy(alpha = 0.035f)
    }
    val barLineColor = remember(c.secondary, isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFF8F98AA).copy(alpha = 0.45f) else c.secondary.copy(alpha = 0.18f)
    }
    val strokeNormal = remember { Stroke(width = 0.9f) }
    val strokeStriking = remember { Stroke(width = 1.6f) }
    val inkOutlineColor = remember { Color(0xFF1F222A) }
    val inkOutlineStroke = remember { Stroke(width = 1.9f) }
    val inkThinStroke = remember { Stroke(width = 1.35f) }
    val whitePillColor = remember { Color(0xFFFFFFFF) }
    val pillLipColor = remember { Color(0xFFE7ECF4) }
    val festiveGreen = remember { Color(0xFF229453) }
    val festiveRed = remember { Color(0xFFCC3344) }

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

        // 1. Piano Lanes + Octave Labels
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

        // 3. Falling Notes (GUI 1: Luxury Obsidian/Champagne Beams, GUI 2: Stacked White Inked Pitch Capsules + Confetti)
        if (events.isNotEmpty()) {
            val minEvStart = nowBeat - maxEventDuration - 0.05
            var evIdx = findFirstWaterfallEventIndex(events, minEvStart)
            val labelTextSize = 8f * densityPx
            val sliceTargetH = (13.5f * densityPx).coerceIn(13f, 20f)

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
                val barHeight = (barBottomY - barTopY).coerceAtLeast(if (isFallingNoteGui) 13f else 9f)

                val pad = if (keyRect.isBlack) 0.9f else 1.6f
                val x = keyRect.xFraction * w + pad
                val barW = (keyRect.widthFraction * w - pad * 2f).coerceAtLeast(5f)
                val isStriking = ev.startBeatGlobal <= nowBeat && evEnd > nowBeat
                val isRight = ev.hand == Hand.RIGHT

                if (isFallingNoteGui) {
                    // GUI 2: Stacked White Ink-Outlined Marshmallow Capsules with Pitch Letters (matching reference image)
                    val cx = x + barW * 0.5f
                    val pillW = (barW * 1.08f).coerceAtLeast(12f).coerceAtMost(w - x.coerceAtLeast(0f))
                    val pillX = (cx - pillW * 0.5f).coerceIn(1f, (w - pillW - 1f).coerceAtLeast(1f))
                    val stepH = (sliceTargetH * 0.84f).coerceAtLeast(10f)
                    val sliceCount = (barHeight / stepH).toInt().coerceIn(1, 24)
                    val sliceH = (barHeight / sliceCount.toFloat()).coerceIn(11f, sliceTargetH * 1.18f)
                    val pillR = CornerRadius(sliceH * 0.42f, sliceH * 0.42f)
                    val accentColor = if (isRight) festiveRed else festiveGreen
                    val letterArgb = if (isRight) festiveRedArgb else festiveGreenArgb
                    val pitchLabel = pitchLetters[shiftedMidi]
                    val letterSize = (pillW * 0.56f).coerceIn(7.5f * densityPx, 11.5f * densityPx)

                    if (isStriking) {
                        val hitY = (h - 3f).coerceAtLeast(3f)
                        drawRoundRect(
                            color = accentColor.copy(alpha = 0.22f),
                            topLeft = Offset(pillX - 2f, hitY - 4f),
                            size = Size(pillW + 4f, 6f),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                    }

                    for (s in 0 until sliceCount) {
                        val sy = if (sliceCount == 1) barTopY else barTopY + s * ((barHeight - sliceH) / (sliceCount - 1).coerceAtLeast(1))
                        val isTopSlice = s == 0
                        // Shadow base
                        drawRoundRect(
                            color = inkOutlineColor.copy(alpha = 0.16f),
                            topLeft = Offset(pillX + 1.2f, sy + 1.8f),
                            size = Size(pillW, sliceH),
                            cornerRadius = pillR
                        )
                        // White capsule fill
                        drawRoundRect(
                            color = whitePillColor,
                            topLeft = Offset(pillX, sy),
                            size = Size(pillW, sliceH),
                            cornerRadius = pillR
                        )
                        // Subtle bottom shading inside pill
                        drawRoundRect(
                            color = pillLipColor,
                            topLeft = Offset(pillX + 1f, sy + sliceH * 0.62f),
                            size = Size((pillW - 2f).coerceAtLeast(2f), sliceH * 0.34f),
                            cornerRadius = pillR
                        )
                        // Top green/crimson cap highlight on topmost capsule
                        if (isTopSlice) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.86f),
                                topLeft = Offset(pillX + pillW * 0.22f, sy + 1.2f),
                                size = Size((pillW * 0.56f).coerceAtLeast(3f), 2.8f),
                                cornerRadius = CornerRadius(2f, 2f)
                            )
                        }
                        // Crisp ink outline
                        drawRoundRect(
                            color = inkOutlineColor,
                            topLeft = Offset(pillX, sy),
                            size = Size(pillW, sliceH),
                            cornerRadius = pillR,
                            style = if (pillW >= 14f) inkOutlineStroke else inkThinStroke
                        )
                        // Centered pitch letter inside slice
                        if (pillW >= 11f && sliceH >= 10.5f) {
                            drawIntoCanvas { canvas ->
                                centerLabelPaint.color = letterArgb
                                centerLabelPaint.textSize = letterSize
                                val baselineY = sy + sliceH * 0.5f + letterSize * 0.36f
                                canvas.nativeCanvas.drawText(pitchLabel, cx, baselineY, centerLabelPaint)
                            }
                        }
                    }
                } else {
                    // GUI 1: Clean Concert Luxury Champagne & Indigo Falling Notes (crisp beveled satin, zero trail/smear)
                    val baseColor = if (isRight) c.rightHand else c.leftHand
                    val highlightColor = if (isRight) c.rightHandHighlight else c.leftHandHighlight
                    val deepShade = if (isRight) c.rightHandDeep else c.leftHandDeep
                    val radius = (barW * 0.30f).coerceIn(3.5f, 8.5f)
                    val barRadius = CornerRadius(radius, radius)

                    // Subtle keybed contact glow right along the felt line while note strikes
                    if (isStriking) {
                        val hitY = (h - 4f).coerceAtLeast(3f)
                        drawRoundRect(
                            color = highlightColor.copy(alpha = 0.34f),
                            topLeft = Offset(x - 1.5f, hitY - 4f),
                            size = Size(barW + 3f, 8f),
                            cornerRadius = CornerRadius(5f, 5f)
                        )
                    }

                    // Drop shadow for crisp separation over dark lanes
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.36f),
                        topLeft = Offset(x + 1f, barTopY + 1.5f),
                        size = Size(barW, barHeight),
                        cornerRadius = barRadius
                    )

                    // Main sculpted bar body
                    drawRoundRect(
                        color = if (isStriking) highlightColor else baseColor,
                        topLeft = Offset(x, barTopY),
                        size = Size(barW, barHeight),
                        cornerRadius = barRadius
                    )

                    // Lower depth tint + crisp left-edge specular sheen
                    if (barHeight > 8f) {
                        drawRoundRect(
                            color = deepShade.copy(alpha = if (isStriking) 0.16f else 0.32f),
                            topLeft = Offset(x, barTopY + barHeight * 0.56f),
                            size = Size(barW, barHeight * 0.44f),
                            cornerRadius = barRadius
                        )
                    }
                    if (barW >= 7f && barHeight >= 10f) {
                        val sheenW = (barW * 0.14f).coerceIn(1.2f, 2.5f)
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isStriking) 0.42f else 0.24f),
                            topLeft = Offset(x + 1.6f, barTopY + 2f),
                            size = Size(sheenW, (barHeight - 4f).coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(sheenW * 0.5f, sheenW * 0.5f)
                        )
                    }

                    // Crisp metallic rim
                    drawRoundRect(
                        color = highlightColor.copy(alpha = if (isStriking) 0.96f else 0.56f),
                        topLeft = Offset(x, barTopY),
                        size = Size(barW, barHeight),
                        cornerRadius = barRadius,
                        style = if (isStriking) strokeStriking else strokeNormal
                    )

                    // Leading strike lip at bottom edge
                    drawRoundRect(
                        color = (if (isStriking) Color.White else highlightColor).copy(alpha = if (isStriking) 0.90f else 0.62f),
                        topLeft = Offset(x + 2f, (barTopY + barHeight - 3.2f).coerceAtLeast(barTopY)),
                        size = Size((barW - 4f).coerceAtLeast(2f), 3.2f.coerceAtMost(barHeight)),
                        cornerRadius = CornerRadius(2.5f, 2.5f)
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
        }

        // 4. Sustain / Pedal Glow Wave at Strike Horizon
        if (pedalShimmerAny) {
            val shimmerH = (h * 0.085f).coerceIn(10f, 24f)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (pedalShimmerGold) goldShimmerColors else silverShimmerColors,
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
 * Multi-Touch Piano Keybed supporting both Luxury Noir Satin Keybed & Falling Note Inked Keybed.
 */
@Composable
fun InteractivePianoKeyboard(
    keys: List<KeyRect>,
    activeMidiHands: Map<Int, Hand>,
    manualMidiKeys: Set<Int>,
    showLabels: Boolean,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val isFallingNoteGui = guiMode == AppGuiMode.FALLING_NOTE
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
    val ivoryBrush = remember(isFallingNoteGui) {
        if (isFallingNoteGui) {
            Brush.verticalGradient(listOf(Color(0xFFEDF0F6), Color(0xFFFFFFFF), Color(0xFFF6F8FB)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFDAD5C8), Color(0xFFFAF8F3), Color(0xFFFDFCF9), Color(0xFFF1ECE0)))
        }
    }
    val rhKeyBrush = remember(c.rightHand, c.rightHandHighlight) {
        Brush.verticalGradient(listOf(Color(0xFFE0B86D), c.rightHandHighlight, Color(0xFFFFF6DE)))
    }
    val lhKeyBrush = remember(c.leftHand, c.leftHandHighlight) {
        Brush.verticalGradient(listOf(c.leftHandDeep, c.leftHandHighlight, c.leftHand))
    }
    val blackSkirtBrush = remember(isFallingNoteGui) {
        if (isFallingNoteGui) {
            Brush.verticalGradient(listOf(Color(0xFF14171F), Color(0xFF0A0C10)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF151822), Color(0xFF07090D)))
        }
    }
    val blackTopFaceBrush = remember(isFallingNoteGui) {
        if (isFallingNoteGui) {
            Brush.verticalGradient(listOf(Color(0xFF2B303D), Color(0xFF1B1E27), Color(0xFF232834)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFF2C3242), Color(0xFF181C26), Color(0xFF212634)))
        }
    }
    val blackRhBrush = remember(c.rightHand, c.rightHandHighlight, c.rightHandDeep) {
        Brush.verticalGradient(listOf(c.rightHandDeep, c.rightHand, c.rightHandHighlight))
    }
    val blackLhBrush = remember(c.leftHand, c.leftHandHighlight, c.leftHandDeep) {
        Brush.verticalGradient(listOf(c.leftHandDeep, c.leftHand, c.leftHandHighlight))
    }
    val keyBedVoidColor = remember(isFallingNoteGui) {
        if (isFallingNoteGui) Color(0xFF181B22) else Color(0xFF080A0F)
    }
    val litLabelArgb = remember { Color(0xFF0A0D14).toArgb() }
    val middleCLabelArgb = remember(c.secondary) { c.secondary.toArgb() }
    val cLabelArgb = remember { Color(0xFF5A6070).toArgb() }
    val topFallboardShadowBrush = remember(isFallingNoteGui) {
        Brush.verticalGradient(
            listOf(
                Color.Black.copy(alpha = if (isFallingNoteGui) 0.22f else 0.38f),
                Color.Black.copy(alpha = if (isFallingNoteGui) 0.06f else 0.12f),
                Color.Transparent
            )
        )
    }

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
            .background(keyBedVoidColor)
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
        val keyGap = (1.15f * densityPx).coerceIn(1.0f, 2.2f)
        val fallboardH = (h * 0.11f).coerceIn(4f, 14f)

        // 1. Concert Grand White Keys (Flush square top edge under felt rail, sculpted 3D front lip)
        for (i in whiteKeys.indices) {
            val key = whiteKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val hand = activeMidiHands[key.midi]
            val isManual = key.midi in manualMidiKeys
            val isLit = hand != null || isManual
            val pressDip = if (isLit) (2.6f * densityPx).coerceIn(2.5f, 5.5f) else 0f
            val lipHeight = if (isLit) (h * 0.048f).coerceIn(3f, 7f) else (h * 0.082f).coerceIn(4.5f, 11f)
            val keyX = x + keyGap * 0.5f
            val keyW = (kw - keyGap).coerceAtLeast(2f)
            val keyH = (h - 1.5f * densityPx - pressDip).coerceAtLeast(4f)
            val topY = pressDip

            val faceBrush = when {
                hand == Hand.RIGHT || isManual -> rhKeyBrush
                hand == Hand.LEFT -> lhKeyBrush
                else -> ivoryBrush
            }

            // Main key body flush at top
            drawRect(
                brush = faceBrush,
                topLeft = Offset(keyX, topY),
                size = Size(keyW, (keyH - lipHeight).coerceAtLeast(2f))
            )

            // Recessed front vertical ivory skirt bevel
            val lipColor = when {
                hand == Hand.RIGHT || isManual -> c.rightHandDeep
                hand == Hand.LEFT -> c.leftHandDeep
                isFallingNoteGui -> Color(0xFFD5DBE6)
                else -> Color(0xFFC8C2B4)
            }
            val lipY = (topY + keyH - lipHeight).coerceAtLeast(topY)
            drawRect(
                color = lipColor,
                topLeft = Offset(keyX, lipY),
                size = Size(keyW, lipHeight)
            )
            // Subtle crisp highlight crease separating key face from front bevel
            drawLine(
                color = if (isLit) Color.White.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.85f),
                start = Offset(keyX, lipY),
                end = Offset(keyX + keyW, lipY),
                strokeWidth = 1f
            )

            // Soft recessed drop-shadow from fallboard rail at top of key
            drawRect(
                brush = topFallboardShadowBrush,
                topLeft = Offset(keyX, 0f),
                size = Size(keyW, fallboardH)
            )

            // Subtle inner side shadow when key is pressed down below neighbors
            if (isLit) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.16f),
                    topLeft = Offset(keyX, topY),
                    size = Size((1.8f * densityPx).coerceAtMost(keyW * 0.25f), keyH)
                )
            }

            if (isFallingNoteGui) {
                drawLine(
                    color = Color(0xFF1E222B),
                    start = Offset(keyX + keyW, topY),
                    end = Offset(keyX + keyW, topY + keyH),
                    strokeWidth = 1.15f
                )
            }

            if (showLabels && h >= 36f && w >= 28f && (key.midi % 12 == 0 || isLit) && kw >= 12f) {
                val labelPx = (if (kw >= 22f) 8.2f else 6.8f) * densityPx
                val kx = (keyX + 2.5f * densityPx).coerceIn(0f, (w - 20f).coerceAtLeast(0f))
                val ky = (lipY - 4f * densityPx).coerceIn(labelPx + 2f, (h - 4f).coerceAtLeast(labelPx + 2f))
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

        // 2. Sculpted 3D Chamfered Ebony Black Keys (NO milky translucent white block overlay)
        val blackH = h * 0.60f
        val baseCorner = CornerRadius(2.5f * densityPx, 2.5f * densityPx)
        val faceCorner = CornerRadius(1.5f * densityPx, 1.5f * densityPx)
        for (i in blackKeys.indices) {
            val key = blackKeys[i]
            val x = key.xFraction * w
            val kw = key.widthFraction * w
            val hand = activeMidiHands[key.midi]
            val isManual = key.midi in manualMidiKeys
            val isLit = hand != null || isManual
            val dip = if (isLit) (2.0f * densityPx).coerceIn(1.5f, 4f) else 0f
            val bodyH = (blackH - dip * 0.45f).coerceAtLeast(4f)

            // Soft directional cast shadow onto adjacent white keys
            drawRoundRect(
                color = Color.Black.copy(alpha = if (isLit) 0.22f else 0.42f),
                topLeft = Offset(x + 1.4f * densityPx, 1.5f * densityPx),
                size = Size(kw.coerceAtLeast(2f), (bodyH + 3f * densityPx).coerceAtMost(h)),
                cornerRadius = baseCorner
            )

            // Dark beveled lower key skirt (flush at top under fallboard)
            drawRect(
                brush = blackSkirtBrush,
                topLeft = Offset(x, 0f),
                size = Size(kw.coerceAtLeast(2f), (bodyH - 2f).coerceAtLeast(3f))
            )
            drawRoundRect(
                brush = blackSkirtBrush,
                topLeft = Offset(x, 0f),
                size = Size(kw.coerceAtLeast(2f), bodyH),
                cornerRadius = baseCorner
            )

            // Raised narrow upper playing surface with subtle front chamfer slope
            val sideInset = (kw * 0.16f).coerceIn(1.2f, 4.2f)
            val topFaceW = (kw - sideInset * 2f).coerceAtLeast(2f)
            val frontSlopeH = (blackH * 0.085f).coerceIn(3f, 9f)
            val topFaceH = (bodyH - frontSlopeH - 1.5f).coerceAtLeast(3f)
            val topFaceBrush = when {
                hand == Hand.RIGHT || isManual -> blackRhBrush
                hand == Hand.LEFT -> blackLhBrush
                else -> blackTopFaceBrush
            }

            drawRoundRect(
                brush = topFaceBrush,
                topLeft = Offset(x + sideInset, dip * 0.35f),
                size = Size(topFaceW, topFaceH),
                cornerRadius = faceCorner
            )

            // Angled front bevel highlight (where finger meets black key nose)
            if (topFaceW >= 3f && bodyH >= 14f) {
                drawRoundRect(
                    color = when {
                        hand == Hand.RIGHT || isManual -> c.rightHandHighlight.copy(alpha = 0.72f)
                        hand == Hand.LEFT -> c.leftHandHighlight.copy(alpha = 0.72f)
                        else -> Color(0xFF394054)
                    },
                    topLeft = Offset(x + sideInset, dip * 0.35f + topFaceH - 1.5f),
                    size = Size(topFaceW, (frontSlopeH * 0.55f).coerceIn(2f, 5f)),
                    cornerRadius = faceCorner
                )
            }

            // Razor-thin left chamfer edge glint for subtle 3D depth
            if (kw >= 6f && topFaceH >= 12f) {
                drawLine(
                    color = Color.White.copy(alpha = if (isLit) 0.38f else 0.13f),
                    start = Offset(x + sideInset + 0.5f, dip * 0.35f + 2f),
                    end = Offset(x + sideInset + 0.5f, dip * 0.35f + topFaceH - 2f),
                    strokeWidth = 0.9f
                )
            }
        }
    }
}

@Composable
private fun WaterfallTransportFooter(
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    compact: Boolean = false,
    onOpenLoopDialog: () -> Unit
) {
    val c = StudioTheme.colors
    val sustainOn = playbackState.sustainPedal || playbackState.fullPedalPiece
    val sustainBg by animateColorAsState(
        targetValue = if (sustainOn) c.secondaryContainer else c.surfaceElevated,
        animationSpec = tween(180),
        label = "sustainQuickBg"
    )
    Surface(
        color = c.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.7f))
            if (compact) {
                // Single sleek horizontal row for Landscape mode so Waterfall & Keyboard own the screen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "M.${playbackState.currentMeasureIndex + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.secondary
                    )
                    Surface(
                        color = sustainBg,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(
                            0.8.dp,
                            if (sustainOn) c.secondary else c.border.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { playbackEngine.setSustainPedal(!playbackState.sustainPedal) }
                            .minimumInteractiveComponentSize()
                    ) {
                        Text(
                            text = if (playbackState.fullPedalPiece) "Full" else "Ped",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sustainOn) c.onSecondaryContainer else c.textSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Slider(
                        value = playbackState.currentBeat.toFloat().coerceIn(0f, playbackState.totalBeats.toFloat().coerceAtLeast(1f)),
                        onValueChange = { playbackEngine.seekToBeat(it.toDouble()) },
                        valueRange = 0f..playbackState.totalBeats.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = c.secondary,
                            activeTrackColor = c.secondary,
                            inactiveTrackColor = c.surfaceHighest
                        ),
                        modifier = Modifier.weight(1f).height(24.dp)
                    )
                    Text(
                        text = "${playbackState.effectiveBpm}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary
                    )
                    FilledTonalIconButton(
                        onClick = { playbackEngine.rewind() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = c.surfaceElevated,
                            contentColor = c.textPrimary
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.FastRewind, "Rewind", modifier = Modifier.size(18.dp))
                    }
                    FilledIconButton(
                        onClick = { playbackEngine.togglePlayPause() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = c.secondary,
                            contentColor = c.onSecondary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("waterfall_play_pause_button")
                    ) {
                        Icon(
                            if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "Play or Pause",
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { playbackEngine.stop() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = c.surfaceElevated,
                            contentColor = c.textPrimary
                        ),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.Stop, "Stop", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { playbackEngine.setMetronomeEnabled(!playbackState.metronomeEnabled) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.Outlined.Timer,
                            contentDescription = "Metronome",
                            tint = if (playbackState.metronomeEnabled) c.secondary else c.textMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenLoopDialog,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.Outlined.Repeat,
                            contentDescription = "Loop",
                            tint = if (playbackState.loopEnabled) c.secondary else c.textMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            } else {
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
                            color = c.secondary
                        )
                        Slider(
                            value = playbackState.currentBeat.toFloat().coerceIn(0f, playbackState.totalBeats.toFloat().coerceAtLeast(1f)),
                            onValueChange = { playbackEngine.seekToBeat(it.toDouble()) },
                            valueRange = 0f..playbackState.totalBeats.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = c.secondary,
                                activeTrackColor = c.secondary,
                                inactiveTrackColor = c.surfaceHighest
                            ),
                            modifier = Modifier.weight(1f).height(22.dp)
                        )
                        Text(
                            text = "${playbackState.effectiveBpm} BPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            color = sustainBg,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(
                                0.8.dp,
                                if (sustainOn) c.secondary else c.border.copy(alpha = 0.7f)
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
                                color = if (sustainOn) c.onSecondaryContainer else c.textSecondary,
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
                                    containerColor = c.surfaceElevated,
                                    contentColor = c.textPrimary
                                ),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Filled.FastRewind, "Rewind", modifier = Modifier.size(18.dp))
                            }

                            FilledIconButton(
                                onClick = { playbackEngine.togglePlayPause() },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = c.secondary,
                                    contentColor = c.onSecondary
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
                                    containerColor = c.surfaceElevated,
                                    contentColor = c.textPrimary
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
                                    tint = if (playbackState.metronomeEnabled) c.secondary else c.textMuted,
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
                                    tint = if (playbackState.loopEnabled) c.secondary else c.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
