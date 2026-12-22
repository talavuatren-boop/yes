package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.PlaybackEngine
import com.example.audio.PlaybackState
import com.example.data.repository.LoadedScoreContent
import com.example.music.model.Hand
import com.example.music.model.midiNoteName
import com.example.ui.hands.Hand3DKinematics
import com.example.ui.hands.HandCalibrationDebugEntry
import com.example.ui.performance3d.*
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

private enum class Studio3dPanelTab(val label: String) {
    PIANO("Piano"),
    PIANIST("Pianist"),
    CAMERA("Camera"),
    STAGE("Stage"),
    HANDS("Hands")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerformanceStudioScreen(
    activeContent: LoadedScoreContent?,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    focusMode: Boolean,
    onToggleFocusMode: (Boolean) -> Unit,
    onOpenLoopDialog: () -> Unit,
    onImportMidiClick: () -> Unit,
    onOpenGuide: () -> Unit = {},
    onBack: () -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val score = (activeContent as? LoadedScoreContent.Notation)?.score

    var settings by remember { mutableStateOf(PerformanceSettings()) }
    var activeZoomDistance by remember { mutableFloatStateOf(PerformanceCameraPreset.FULL_PIANO.distance) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(Studio3dPanelTab.PIANO) }
    var manualOverrides by remember(score?.id) {
        mutableStateOf(
            score?.id?.let { ContextAwareHandAssignmentEngine.loadOverrides(context, it) } ?: emptyMap()
        )
    }

    val assignment = remember(score?.id, score?.playbackEvents?.size, manualOverrides) {
        score?.let { ContextAwareHandAssignmentEngine.assignForScore(it, manualOverrides) }
    }

    val animationEngine = remember { PerformanceAnimationEngine() }
    val glController = remember { PerformanceStageGlController() }
    var calibrationEntries by remember { mutableStateOf<List<HandCalibrationDebugEntry>>(emptyList()) }
    var leftSpanKeys by remember { mutableFloatStateOf(0f) }
    var rightSpanKeys by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(score?.id, assignment) {
        animationEngine.setResolvedPerformance(score?.id, assignment?.resolvedEvents.orEmpty())
    }

    // Zero-drift frame loop synchronized directly to PlaybackEngine.interpolatedBeat()
    LaunchedEffect(playbackEngine, settings) {
        var lastNs = withFrameNanos { it }
        var lastHudNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0.004f, 0.05f)
                lastNs = nowNs
                val st = playbackEngine.state.value
                val liveBeat = playbackEngine.interpolatedBeat(nowNs)
                val frame = animationEngine.stepFrame(st, liveBeat, dt, settings)
                glController.pushFrame(frame, settings, st.isPlaying)
                if (settings.showCalibrationDebug && nowNs - lastHudNs >= 75_000_000L) {
                    lastHudNs = nowNs
                    calibrationEntries = frame.calibrationEntries
                    leftSpanKeys = frame.leftSkeleton.activeSpanWhiteKeys
                    rightSpanKeys = frame.rightSkeleton.activeSpanWhiteKeys
                } else if (!settings.showCalibrationDebug && calibrationEntries.isNotEmpty()) {
                    calibrationEntries = emptyList()
                }
            }
        }
    }

    val totalBeats = playbackState.totalBeats.coerceAtLeast(1.0)
    val effBpm = playbackState.effectiveBpm.coerceAtLeast(20)
    val curSec = (playbackState.currentBeat * 60.0 / effBpm).coerceAtLeast(0.0)
    val totSec = (totalBeats * 60.0 / effBpm).coerceAtLeast(0.0)

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape && focusMode) {
                    onToggleFocusMode(false)
                    true
                } else {
                    false
                }
            }
    ) {
        // Primary Full-Viewport OpenGL ES 3.0 Stage
        PerformanceStudioGlView(
            controller = glController,
            onCameraUserDrag = {
                if (settings.autoCameraEnabled) {
                    settings = settings.copy(autoCameraEnabled = false)
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("performance_3d_viewport")
        )

        // Subtle top gradient vignette for readability
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                    )
                )
        )

        // Top Bar (hidden in Focus Mode)
        AnimatedVisibility(
            visible = !focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("perf3d_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = score?.title ?: "3D Performance Studio",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = settings.instrument.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = c.secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "· ${settings.environment.displayName} · ${if (settings.useGlbModels) "GLB" else "Procedural"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Quick Grand / Upright toggle (keeps MIDI & playback position intact!)
                    Surface(
                        color = Color.Black.copy(alpha = 0.48f),
                        border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                val next = if (settings.instrument == PianoInstrumentType.GRAND_PIANO) {
                                    PianoInstrumentType.UPRIGHT_PIANO
                                } else {
                                    PianoInstrumentType.GRAND_PIANO
                                }
                                settings = settings.copy(instrument = next)
                            }
                            .minimumInteractiveComponentSize()
                            .testTag("perf3d_switch_instrument_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Piano, contentDescription = "Switch Piano", tint = c.secondary, modifier = Modifier.size(16.dp))
                            Text(
                                text = settings.instrument.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = onImportMidiClick,
                        modifier = Modifier.testTag("perf3d_import_midi_button")
                    ) {
                        Icon(Icons.Outlined.FileOpen, contentDescription = "Import MIDI", tint = Color.White)
                    }
                    IconButton(
                        onClick = { onToggleFocusMode(true) },
                        modifier = Modifier.testTag("perf3d_focus_mode_button")
                    ) {
                        Icon(Icons.Outlined.VisibilityOff, contentDescription = "Hide UI Focus Mode", tint = Color.White)
                    }
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier.testTag("perf3d_guide_button")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, contentDescription = "Hướng dẫn Sân khấu 3D", tint = Color.White)
                    }
                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier.testTag("perf3d_settings_button")
                    ) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Studio Settings", tint = c.secondary)
                    }
                }
            }
        }

        // Quick 1-tap 3D Scene / GLB Environment Strip below top bar
        AnimatedVisibility(
            visible = !focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 56.dp, start = 10.dp, end = 10.dp)
        ) {
            val quickEnvs = listOf(
                PerformanceEnvironmentPreset.CONCERT_HALL to "Hall GLB",
                PerformanceEnvironmentPreset.THEATRE_STAGE to "Theatre GLB",
                PerformanceEnvironmentPreset.DARK_STUDIO to "Studio",
                PerformanceEnvironmentPreset.LUXURY_ROOM to "Room"
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                quickEnvs.forEach { (preset, label) ->
                    val selected = settings.environment == preset
                    Surface(
                        color = if (selected) c.secondary.copy(alpha = 0.90f) else Color.Black.copy(alpha = 0.46f),
                        border = BorderStroke(0.8.dp, if (selected) c.secondary else Color.White.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                settings = settings.copy(
                                    environment = preset,
                                    useGlbModels = true
                                )
                            }
                            .testTag("perf3d_env_chip_${preset.name.lowercase()}")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color(0xFF1A140B) else Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
                val cheering = settings.audienceCheerActive
                Surface(
                    color = if (cheering) Color(0xFFE6A23C).copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.46f),
                    border = BorderStroke(0.8.dp, if (cheering) Color(0xFFFFD67A) else Color.White.copy(alpha = 0.25f)),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            settings = settings.copy(
                                showAudience = true,
                                audienceCheerActive = !cheering
                            )
                        }
                        .testTag("perf3d_cheer_toggle_chip")
                ) {
                    Text(
                        text = if (cheering) "Clapping" else "Cheer",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (cheering) FontWeight.Bold else FontWeight.Medium,
                        color = if (cheering) Color(0xFF1A140B) else Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Toggleable 3D Hand Calibration & Telemetry HUD
        AnimatedVisibility(
            visible = settings.showCalibrationDebug && !focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 104.dp, start = 12.dp, end = 12.dp)
        ) {
            val maxSpan = Hand3DKinematics.MAX_SPAN_WHITE_KEYS_BASE * settings.handSizeScale
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .testTag("perf3d_calibration_hud")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "HAND CALIBRATION · Max ${"%.1f".format(maxSpan)}k · LH ${"%.1f".format(leftSpanKeys)}k · RH ${"%.1f".format(rightSpanKeys)}k",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = c.secondary
                    )
                    if (calibrationEntries.isEmpty()) {
                        Text(
                            text = "No active pressed MIDI notes · Beat ${"%.2f".format(playbackState.currentBeat)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    } else {
                        calibrationEntries.take(8).forEach { e ->
                            val handTag = if (e.hand == Hand.LEFT) "LH" else "RH"
                            val errColor = when {
                                e.errorWorldUnits < 0.015f -> Color(0xFF4ADE80)
                                e.errorWorldUnits < 0.045f -> Color(0xFFFBBF24)
                                else -> Color(0xFFF87171)
                            }
                            Text(
                                text = "$handTag F${e.finger} ${e.keyName}(${e.midi}) sp=${"%.1f".format(e.spanWhiteKeys)}k err=${"%.3f".format(e.errorWorldUnits)} ${(e.confidence * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = errColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "  tgt(${"%.2f".format(e.targetPos.x)},${"%.2f".format(e.targetPos.y)},${"%.2f".format(e.targetPos.z)}) tip(${"%.2f".format(e.actualTip.x)},${"%.2f".format(e.actualTip.y)},${"%.2f".format(e.actualTip.z)}) w(${"%.2f".format(e.wristPos.x)},${"%.2f".format(e.wristPos.z)}) b:${"%.1f".format(e.onsetBeat)}→${"%.1f".format(e.releaseBeat)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Focus Mode Minimal Floating Restore & Play Pill
        AnimatedVisibility(
            visible = focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.62f),
                border = BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag("perf3d_focus_restore_bar")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    IconButton(onClick = { playbackEngine.togglePlayPause() }) {
                        Icon(
                            if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play or Pause",
                            tint = c.secondary
                        )
                    }
                    TextButton(
                        onClick = { onToggleFocusMode(false) },
                        modifier = Modifier.testTag("perf3d_exit_focus_button")
                    ) {
                        Icon(Icons.Outlined.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Show UI", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // Quick Camera Preset Strip + Transport Controls (hidden in Focus Mode)
        AnimatedVisibility(
            visible = !focusMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.90f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Zoom levels row (Full Piano -> Wide -> Stage -> Close -> Hands + fine +/-)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val next = (glController.targetCamera.distance + 1.25f).coerceIn(2.0f, 16.5f)
                            activeZoomDistance = next
                            glController.setZoomDistance(next)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("perf3d_zoom_out_button")
                    ) {
                        Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    PerformanceZoomPreset.entries.forEach { z ->
                        val active = kotlin.math.abs(activeZoomDistance - z.distance) < 0.85f
                        Surface(
                            color = if (active) c.secondaryContainer else Color.Black.copy(alpha = 0.45f),
                            border = BorderStroke(
                                0.8.dp,
                                if (active) c.secondary else Color.White.copy(alpha = 0.22f)
                            ),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    settings = settings.copy(autoCameraEnabled = false)
                                    activeZoomDistance = z.distance
                                    glController.setZoomDistance(z.distance)
                                }
                                .heightIn(min = 36.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("perf3d_zoom_${z.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = z.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) c.secondary else Color.White.copy(alpha = 0.88f),
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            val next = (glController.targetCamera.distance - 1.25f).coerceIn(2.0f, 16.5f)
                            activeZoomDistance = next
                            glController.setZoomDistance(next)
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("perf3d_zoom_in_button")
                    ) {
                        Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }

                // Camera presets horizontal row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PerformanceCameraPreset.entries.forEach { preset ->
                        val selected = settings.cameraPreset == preset && !settings.autoCameraEnabled
                        FilterChip(
                            selected = selected,
                            onClick = {
                                settings = settings.copy(cameraPreset = preset, autoCameraEnabled = false)
                                activeZoomDistance = preset.distance
                                glController.applyCameraPreset(preset)
                            },
                            label = {
                                Text(preset.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.secondaryContainer,
                                selectedLabelColor = c.secondary,
                                containerColor = Color.Black.copy(alpha = 0.45f),
                                labelColor = Color.White.copy(alpha = 0.85f)
                            ),
                            modifier = Modifier.testTag("perf3d_cam_${preset.name.lowercase()}")
                        )
                    }
                    FilterChip(
                        selected = settings.showFallingNotes,
                        onClick = { settings = settings.copy(showFallingNotes = !settings.showFallingNotes) },
                        leadingIcon = {
                            Icon(Icons.Outlined.GraphicEq, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Falling Notes", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.secondaryContainer,
                            selectedLabelColor = c.secondary,
                            containerColor = Color.Black.copy(alpha = 0.45f),
                            labelColor = Color.White.copy(alpha = 0.85f)
                        ),
                        modifier = Modifier.testTag("perf3d_toggle_falling_notes")
                    )
                    FilterChip(
                        selected = settings.showKeyGlowRibbons,
                        onClick = { settings = settings.copy(showKeyGlowRibbons = !settings.showKeyGlowRibbons) },
                        leadingIcon = {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Key Glow", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.secondaryContainer,
                            selectedLabelColor = c.secondary,
                            containerColor = Color.Black.copy(alpha = 0.45f),
                            labelColor = Color.White.copy(alpha = 0.85f)
                        ),
                        modifier = Modifier.testTag("perf3d_toggle_key_glow")
                    )
                    FilterChip(
                        selected = settings.fallingNoteColorMode == FallingNoteColorMode.PITCH_RAINBOW,
                        onClick = {
                            val next = if (settings.fallingNoteColorMode == FallingNoteColorMode.HAND_SPLIT) {
                                FallingNoteColorMode.PITCH_RAINBOW
                            } else {
                                FallingNoteColorMode.HAND_SPLIT
                            }
                            settings = settings.copy(fallingNoteColorMode = next)
                        },
                        leadingIcon = {
                            Icon(Icons.Outlined.Palette, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = {
                            Text(
                                "Color: ${settings.fallingNoteColorMode.label}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.primaryContainer,
                            selectedLabelColor = c.primary,
                            containerColor = Color.Black.copy(alpha = 0.45f),
                            labelColor = Color.White.copy(alpha = 0.85f)
                        ),
                        modifier = Modifier.testTag("perf3d_toggle_note_colors")
                    )
                    FilterChip(
                        selected = settings.autoCameraEnabled,
                        onClick = { settings = settings.copy(autoCameraEnabled = !settings.autoCameraEnabled) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Auto Cam", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.primaryContainer,
                            selectedLabelColor = c.primary,
                            containerColor = Color.Black.copy(alpha = 0.45f),
                            labelColor = Color.White.copy(alpha = 0.85f)
                        ),
                        modifier = Modifier.testTag("perf3d_auto_cam_chip")
                    )
                    FilterChip(
                        selected = settings.showCalibrationDebug,
                        onClick = { settings = settings.copy(showCalibrationDebug = !settings.showCalibrationDebug) },
                        leadingIcon = {
                            Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                        label = { Text("Calibration", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = c.secondaryContainer,
                            selectedLabelColor = c.secondary,
                            containerColor = Color.Black.copy(alpha = 0.45f),
                            labelColor = Color.White.copy(alpha = 0.85f)
                        ),
                        modifier = Modifier.testTag("perf3d_toggle_calibration_debug")
                    )
                }

                // Interactive seek timeline
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = formatTimeSec(curSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Slider(
                        value = (playbackState.currentBeat / totalBeats).toFloat().coerceIn(0f, 1f),
                        onValueChange = { frac -> playbackEngine.seekToBeat(frac * totalBeats) },
                        colors = SliderDefaults.colors(
                            thumbColor = c.secondary,
                            activeTrackColor = c.secondary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("perf3d_timeline_slider")
                    )
                    Text(
                        text = formatTimeSec(totSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }

                // Transport buttons row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        IconButton(
                            onClick = { playbackEngine.rewind() },
                            modifier = Modifier.testTag("perf3d_restart_button")
                        ) {
                            Icon(Icons.Filled.Replay, contentDescription = "Restart", tint = Color.White)
                        }
                        IconButton(
                            onClick = { playbackEngine.seekToMeasure((playbackState.currentMeasureIndex - 1).coerceAtLeast(0)) },
                            modifier = Modifier.testTag("perf3d_prev_measure_button")
                        ) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous Measure", tint = Color.White)
                        }
                        Surface(
                            color = c.secondary,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { playbackEngine.togglePlayPause() }
                                .testTag("perf3d_play_pause_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                    tint = c.onSecondary,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                playbackEngine.seekToMeasure(
                                    (playbackState.currentMeasureIndex + 1).coerceAtMost((playbackState.measureCount - 1).coerceAtLeast(0))
                                )
                            },
                            modifier = Modifier.testTag("perf3d_next_measure_button")
                        ) {
                            Icon(Icons.Filled.SkipNext, contentDescription = "Next Measure", tint = Color.White)
                        }
                        IconButton(
                            onClick = { playbackEngine.stop() },
                            modifier = Modifier.testTag("perf3d_stop_button")
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White)
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Sustain Pedal live indicator
                        if (playbackState.sustainPedal) {
                            Surface(
                                color = c.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "PED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = c.secondary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        // Speed cycle pill
                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f)
                        Surface(
                            color = Color.Black.copy(alpha = 0.5f),
                            border = BorderStroke(0.7.dp, Color.White.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    val idx = speeds.indexOfFirst { kotlin.math.abs(it - playbackState.speedMultiplier) < 0.05f }
                                    playbackEngine.setSpeed(speeds[(idx + 1) % speeds.size])
                                }
                                .minimumInteractiveComponentSize()
                                .testTag("perf3d_speed_button")
                        ) {
                            Text(
                                text = "${(playbackState.speedMultiplier * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenLoopDialog,
                            modifier = Modifier.testTag("perf3d_loop_button")
                        ) {
                            Icon(
                                Icons.Filled.Repeat,
                                contentDescription = "Loop Measures",
                                tint = if (playbackState.loopEnabled) c.secondary else Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
    }

    // Customization & Manual Hand Correction Sheet
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "3D Performance Studio Controls",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                ScrollableTabRow(
                    selectedTabIndex = Studio3dPanelTab.entries.indexOf(activeTab),
                    containerColor = Color.Transparent,
                    contentColor = c.secondary,
                    edgePadding = 0.dp
                ) {
                    Studio3dPanelTab.entries.forEach { tab ->
                        Tab(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            text = { Text(tab.label) }
                        )
                    }
                }

                when (activeTab) {
                    Studio3dPanelTab.PIANO -> {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Instrument", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PianoInstrumentType.entries.forEach { inst ->
                                    FilterChip(
                                        selected = settings.instrument == inst,
                                        onClick = { settings = settings.copy(instrument = inst) },
                                        label = { Text(inst.displayName) }
                                    )
                                }
                            }
                            Text("Finish", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PianoFinish.entries.forEach { fin ->
                                    FilterChip(
                                        selected = settings.finish == fin,
                                        onClick = { settings = settings.copy(finish = fin) },
                                        label = { Text(fin.displayName) }
                                    )
                                }
                            }
                            if (settings.instrument == PianoInstrumentType.GRAND_PIANO) {
                                Text("Grand Lid Position", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GrandLidPosition.entries.forEach { lid ->
                                        FilterChip(
                                            selected = settings.lidPosition == lid,
                                            onClick = { settings = settings.copy(lidPosition = lid) },
                                            label = { Text(lid.displayName) }
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Use Imported GLB 3D Models", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.useGlbModels,
                                    onCheckedChange = { settings = settings.copy(useGlbModels = it) },
                                    modifier = Modifier.testTag("perf3d_use_glb_switch")
                                )
                            }
                            Text(
                                text = "${ProceduralRigAssetProvider.providerName}: ${ProceduralRigAssetProvider.description}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted
                            )
                            Text("Bundled GLB Assets Status", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            ProceduralRigAssetProvider.verifiedExternalSources.forEach { entry ->
                                Text(
                                    text = "• ${entry.category}: ${entry.source} (${entry.license}, ${entry.formatNote})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted
                                )
                            }
                        }
                    }

                    Studio3dPanelTab.PIANIST -> {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Pianist Character", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PianistCharacterPreset.entries.forEach { ch ->
                                    FilterChip(
                                        selected = settings.character == ch,
                                        onClick = { settings = settings.copy(character = ch) },
                                        label = { Text("${ch.displayName} · ${ch.outfitLabel}") }
                                    )
                                }
                            }
                            val maxSpanKeys = Hand3DKinematics.MAX_SPAN_WHITE_KEYS_BASE * settings.handSizeScale
                            Text(
                                "Hand Size / Max Span (${(settings.handSizeScale * 100).roundToInt()}% · ~${"%.1f".format(maxSpanKeys)} white keys)",
                                style = MaterialTheme.typography.labelSmall
                            )
                            Slider(
                                value = settings.handSizeScale,
                                onValueChange = { settings = settings.copy(handSizeScale = it) },
                                valueRange = 0.85f..1.32f,
                                modifier = Modifier.testTag("perf3d_hand_size_slider")
                            )
                            Text("Hand Animation Speed (${(settings.animationIntensity * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = settings.animationIntensity,
                                onValueChange = { settings = settings.copy(animationIntensity = it) },
                                valueRange = 0.5f..1.4f
                            )
                            Text("Body Sway & Tracking (${(settings.bodyMovementIntensity * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = settings.bodyMovementIntensity,
                                onValueChange = { settings = settings.copy(bodyMovementIntensity = it) },
                                valueRange = 0f..1.3f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Hand Calibration & Debug Overlay", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.showCalibrationDebug,
                                    onCheckedChange = { settings = settings.copy(showCalibrationDebug = it) },
                                    modifier = Modifier.testTag("perf3d_calibration_switch")
                                )
                            }
                        }
                    }

                    Studio3dPanelTab.CAMERA -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Automatic Camera Director", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.autoCameraEnabled,
                                    onCheckedChange = { settings = settings.copy(autoCameraEnabled = it) }
                                )
                            }
                            Text("Transition Smoothness", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = settings.cameraMovementIntensity,
                                onValueChange = { settings = settings.copy(cameraMovementIntensity = it) },
                                valueRange = 0.2f..1.4f
                            )
                            OutlinedButton(
                                onClick = {
                                    settings = settings.copy(
                                        cameraPreset = PerformanceCameraPreset.THREE_QUARTER,
                                        autoCameraEnabled = false
                                    )
                                    glController.applyCameraPreset(PerformanceCameraPreset.THREE_QUARTER)
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("Reset Camera to 3/4 View")
                            }
                        }
                    }

                    Studio3dPanelTab.STAGE -> {
                        Column(
                            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Environment Preset", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PerformanceEnvironmentPreset.entries.forEach { env ->
                                    FilterChip(
                                        selected = settings.environment == env,
                                        onClick = { settings = settings.copy(environment = env) },
                                        label = { Text(env.displayName) }
                                    )
                                }
                            }
                            Text("Lighting Intensity", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = settings.lightingIntensity,
                                onValueChange = { settings = settings.copy(lightingIntensity = it) },
                                valueRange = 0.5f..1.5f
                            )
                            Text("Background Brightness", style = MaterialTheme.typography.labelSmall)
                            Slider(
                                value = settings.backgroundBrightness,
                                onValueChange = { settings = settings.copy(backgroundBrightness = it) },
                                valueRange = 0.4f..1.4f
                            )
                            Text("Note Ribbons & Key Glow", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Falling MIDI Note Bars", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.showFallingNotes,
                                    onCheckedChange = { settings = settings.copy(showFallingNotes = it) }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Pressed Key Color Ribbons", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.showKeyGlowRibbons,
                                    onCheckedChange = { settings = settings.copy(showKeyGlowRibbons = it) }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FallingNoteColorMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = settings.fallingNoteColorMode == mode,
                                        onClick = { settings = settings.copy(fallingNoteColorMode = mode) },
                                        label = { Text("By ${mode.label}") }
                                    )
                                }
                            }
                            Text("Audience (Lightweight Seated)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Show Audience", style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = settings.showAudience,
                                    onCheckedChange = { settings = settings.copy(showAudience = it) }
                                )
                            }
                            if (settings.showAudience) {
                                Text("Audience Density (${(settings.audienceDensity * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
                                Slider(
                                    value = settings.audienceDensity,
                                    onValueChange = { settings = settings.copy(audienceDensity = it) },
                                    valueRange = 0f..1f
                                )
                                Text("Audience Visibility (${(settings.audienceVisibility * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
                                Slider(
                                    value = settings.audienceVisibility,
                                    onValueChange = { settings = settings.copy(audienceVisibility = it) },
                                    valueRange = 0.2f..1f
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Gentle Post-Performance Applause", style = MaterialTheme.typography.labelMedium)
                                    Switch(
                                        checked = settings.audienceApplauseEnabled,
                                        onCheckedChange = { settings = settings.copy(audienceApplauseEnabled = it) }
                                    )
                                }
                            }
                            Text("Rendering Quality", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RenderQualityTier.entries.forEach { tier ->
                                    FilterChip(
                                        selected = settings.qualityTier == tier,
                                        onClick = { settings = settings.copy(qualityTier = tier) },
                                        label = { Text(tier.displayName) }
                                    )
                                }
                            }
                        }
                    }

                    Studio3dPanelTab.HANDS -> {
                        val events = assignment?.resolvedEvents.orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Manual Hand Override (${manualOverrides.size} saved)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (manualOverrides.isNotEmpty() && score != null) {
                                    TextButton(onClick = {
                                        manualOverrides = emptyMap()
                                        ContextAwareHandAssignmentEngine.saveOverrides(context, score.id, emptyMap())
                                    }) {
                                        Text("Restore Auto")
                                    }
                                }
                            }
                            if (score == null || events.isEmpty()) {
                                Text(
                                    text = "Import a MIDI or MusicXML score to adjust note hand assignments.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(events.take(80), key = { it.noteId }) { ev ->
                                        val isManual = manualOverrides.containsKey(ev.noteId)
                                        Surface(
                                            color = c.surfaceElevated,
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "M.${ev.measureIndex + 1} · ${midiNoteName(ev.midiNumber)}${if (isManual) " *" else ""}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = c.textPrimary
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    FilterChip(
                                                        selected = ev.hand == Hand.LEFT,
                                                        onClick = {
                                                            val next = manualOverrides + (ev.noteId to Hand.LEFT)
                                                            manualOverrides = next
                                                            ContextAwareHandAssignmentEngine.saveOverrides(context, score.id, next)
                                                        },
                                                        label = { Text("LH") }
                                                    )
                                                    FilterChip(
                                                        selected = ev.hand == Hand.RIGHT,
                                                        onClick = {
                                                            val next = manualOverrides + (ev.noteId to Hand.RIGHT)
                                                            manualOverrides = next
                                                            ContextAwareHandAssignmentEngine.saveOverrides(context, score.id, next)
                                                        },
                                                        label = { Text("RH") }
                                                    )
                                                    if (isManual) {
                                                        IconButton(onClick = {
                                                            val next = manualOverrides - ev.noteId
                                                            manualOverrides = next
                                                            ContextAwareHandAssignmentEngine.saveOverrides(context, score.id, next)
                                                        }) {
                                                            Icon(Icons.Outlined.RestartAlt, contentDescription = "Reset note to auto", tint = c.textMuted)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimeSec(sec: Double): String {
    val total = sec.toInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}
