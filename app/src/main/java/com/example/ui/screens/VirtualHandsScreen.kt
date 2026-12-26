package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.SheetConversionUiState
import com.example.audio.HandPlaybackMode
import com.example.audio.PlaybackEngine
import com.example.audio.PlaybackState
import com.example.data.repository.LoadedScoreContent
import com.example.music.fingering.FingeringAnalyzer
import com.example.music.model.Hand
import com.example.music.model.PlaybackNoteEvent
import com.example.music.model.midiNoteName
import com.example.ui.performance3d.allocateChordFingers
import com.example.ui.components.ConcertPedalConsole
import com.example.ui.components.FocusModeRestorePill
import com.example.ui.components.GuiAndHandAppearanceSection
import com.example.ui.components.StageAppearanceSettings
import com.example.ui.hands.GlHandsRenderState
import com.example.ui.hands.Hand3DKinematics
import com.example.ui.hands.HandSkinPreset
import com.example.ui.hands.HandViewMode
import com.example.ui.hands.OpenGl3DPianoHandsView
import com.example.ui.hands.Piano3DStageController
import com.example.ui.hands.SmoothedHandPose
import com.example.ui.hands.updateSmoothedHandPose
import com.example.ui.piano.KeyboardRangePreset
import com.example.ui.piano.PianoKeyboardGeometry
import com.example.ui.theme.AppGuiMode
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.isActive
import kotlin.math.abs

private tailrec fun Context.findHandsHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHandsHostActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VirtualHandsScreen(
    activeContent: LoadedScoreContent?,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    handSkinPreset: HandSkinPreset = HandSkinPreset.STUDIO_3D,
    stageSettings: StageAppearanceSettings = StageAppearanceSettings(),
    onGuiModeChange: (AppGuiMode) -> Unit = {},
    onHandSkinChange: (HandSkinPreset) -> Unit = {},
    onStageSettingsChange: (StageAppearanceSettings) -> Unit = {},
    onPickCustomBackground: () -> Unit = {},
    sheetConversionState: SheetConversionUiState = SheetConversionUiState.Idle,
    onBack: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    onConvertActiveReference: () -> Unit = {},
    focusMode: Boolean = false,
    onToggleFocusMode: (Boolean) -> Unit = {}
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findHandsHostActivity() }
    val score = (activeContent as? LoadedScoreContent.Notation)?.score

    var viewMode by remember { mutableStateOf(HandViewMode.MODE_3D) }
    var cameraPitchDeg by remember { mutableFloatStateOf(54f) }
    var cameraYawDeg by remember { mutableFloatStateOf(0f) }
    var cameraZoom by remember { mutableFloatStateOf(1.0f) }
    var rangePreset by remember { mutableStateOf(KeyboardRangePreset.COMPACT_49) }
    var showFingerNumbers by remember { mutableStateOf(true) }
    var showWaterfall by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    DisposableEffect(hostActivity, stageSettings.waterfallRequireLandscape) {
        if (stageSettings.waterfallRequireLandscape) {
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
        rangePreset = when {
            minM >= KeyboardRangePreset.PRACTICE_37.minMidi && maxM <= KeyboardRangePreset.PRACTICE_37.maxMidi ->
                KeyboardRangePreset.PRACTICE_37
            minM >= KeyboardRangePreset.COMPACT_49.minMidi && maxM <= KeyboardRangePreset.COMPACT_49.maxMidi ->
                KeyboardRangePreset.COMPACT_49
            minM >= KeyboardRangePreset.CENTER_61.minMidi && maxM <= KeyboardRangePreset.CENTER_61.maxMidi ->
                KeyboardRangePreset.CENTER_61
            else -> KeyboardRangePreset.FULL_88
        }
    }

    val keys = remember(rangePreset) {
        PianoKeyboardGeometry.buildKeys(rangePreset.minMidi, rangePreset.maxMidi)
    }
    val keyMap = remember(keys) { keys.associateBy { it.midi } }

    val events = remember(score) { score?.playbackEvents ?: emptyList() }
    val localFingers = remember(events) {
        if (events.isNotEmpty()) FingeringAnalyzer.assignFingers(events) else emptyMap()
    }
    val maxEventDurationBeats = remember(events) {
        events.maxOfOrNull { it.durationBeats }?.coerceAtLeast(0.5) ?: 4.0
    }
    val eventById = remember(events) { events.associateBy { it.noteId } }

    val transposeOffset = playbackState.transposeSemitones + playbackState.octaveShift * 12

    val activeChipEvents = remember(playbackState.activeNoteIds, eventById) {
        playbackState.activeNoteIds.mapNotNull { eventById[it] }.sortedBy { it.midiNumber }
    }

    val leftPose = remember(rangePreset) { SmoothedHandPose(48f) }
    val rightPose = remember(rangePreset) { SmoothedHandPose(67f) }
    val stageController = remember { Piano3DStageController() }
    var liveFingerHudText by remember { mutableStateOf("") }

    val latestState by rememberUpdatedState(playbackState)
    val latestEvents by rememberUpdatedState(events)
    val latestLocalFingers by rememberUpdatedState(localFingers)
    val latestMaxDur by rememberUpdatedState(maxEventDurationBeats)
    val latestTranspose by rememberUpdatedState(transposeOffset)
    val latestRange by rememberUpdatedState(rangePreset)
    val latestSkin by rememberUpdatedState(handSkinPreset)
    val latestGuiMode by rememberUpdatedState(guiMode)
    val latestViewMode by rememberUpdatedState(viewMode)
    val latestPitch by rememberUpdatedState(cameraPitchDeg)
    val latestYaw by rememberUpdatedState(cameraYawDeg)
    val latestZoom by rememberUpdatedState(cameraZoom)
    val latestShowWaterfall by rememberUpdatedState(showWaterfall)
    val latestShowFingerHud by rememberUpdatedState(showFingerNumbers)
    val beatProvider: () -> Double = remember(playbackEngine) {
        { playbackEngine.interpolatedBeat() }
    }

    // Smooth VSync kinematics & 3-joint Finger IK solver pushing frames directly to OpenGL
    // without triggering 60fps Compose tree recompositions (eliminating trails & frame desync).
    LaunchedEffect(keyMap, rangePreset, score?.id) {
        var lastFrameNs = System.nanoTime()
        while (isActive) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                lastFrameNs = nowNs

                val st = latestState
                val nowBeat = if (st.isPlaying) beatProvider() else st.currentBeat

                val evList = latestEvents
                val fingerMap = latestLocalFingers
                val tOff = latestTranspose
                val rp = latestRange

                val activeLeftEvents = ArrayList<Pair<PlaybackNoteEvent?, Int>>(5)
                val activeRightEvents = ArrayList<Pair<PlaybackNoteEvent?, Int>>(5)
                val soundingMidis = HashSet<Int>(8)
                val nextLeftEvents = ArrayList<Pair<PlaybackNoteEvent, Int>>(4)
                val nextRightEvents = ArrayList<Pair<PlaybackNoteEvent, Int>>(4)

                if (evList.isNotEmpty()) {
                    val activeStartIdx = firstEventIndexAfterBeat(evList, nowBeat - latestMaxDur)
                    var i = activeStartIdx
                    var firstNextBeat = Double.NaN
                    while (i < evList.size) {
                        val ev = evList[i]
                        if (ev.startBeatGlobal > nowBeat + 0.02) {
                            if (firstNextBeat.isNaN()) {
                                firstNextBeat = ev.startBeatGlobal
                            }
                            if (abs(ev.startBeatGlobal - firstNextBeat) < 0.02) {
                                val m = (ev.midiNumber + tOff).coerceIn(rp.minMidi, rp.maxMidi)
                                if (ev.hand == Hand.LEFT) nextLeftEvents.add(ev to m) else nextRightEvents.add(ev to m)
                            } else {
                                break
                            }
                        } else if (ev.startBeatGlobal <= nowBeat && ev.startBeatGlobal + ev.durationBeats > nowBeat) {
                            val clamped = (ev.midiNumber + tOff).coerceIn(rp.minMidi, rp.maxMidi)
                            soundingMidis.add(clamped)
                            if (ev.hand == Hand.LEFT) {
                                activeLeftEvents.add(ev to clamped)
                            } else {
                                activeRightEvents.add(ev to clamped)
                            }
                        }
                        i++
                    }
                }

                // Route live touch / USB MIDI keys into the animated hands too
                for (m in st.manualMidiKeys) {
                    val cm = m.coerceIn(rp.minMidi, rp.maxMidi)
                    if (!soundingMidis.contains(cm)) {
                        val hand = st.activeMidiHands[cm] ?: if (cm < 60) Hand.LEFT else Hand.RIGHT
                        if (hand == Hand.LEFT) {
                            activeLeftEvents.add(null to cm)
                        } else {
                            activeRightEvents.add(null to cm)
                        }
                    }
                }

                val lFingers = HashMap<Int, Int>(5)
                val rFingers = HashMap<Int, Int>(5)
                val lAlloc = allocateChordFingers(
                    notes = activeLeftEvents,
                    fingerHints = { ev -> ev?.let { fingerMap[it.noteId] ?: st.activeFingers[it.noteId] } },
                    hand = Hand.LEFT
                )
                for ((f, pair) in lAlloc) lFingers[f] = pair.second
                val rAlloc = allocateChordFingers(
                    notes = activeRightEvents,
                    fingerHints = { ev -> ev?.let { fingerMap[it.noteId] ?: st.activeFingers[it.noteId] } },
                    hand = Hand.RIGHT
                )
                for ((f, pair) in rAlloc) rFingers[f] = pair.second

                val lCenterRaw = when {
                    lFingers.isNotEmpty() -> lFingers.values.average().toInt().also { leftPose.fallbackCenterMidi = it.toFloat() }
                    nextLeftEvents.isNotEmpty() -> nextLeftEvents.map { it.second }.average().toInt().also { leftPose.fallbackCenterMidi = it.toFloat() }
                    else -> leftPose.fallbackCenterMidi.toInt()
                }
                val rCenterRaw = when {
                    rFingers.isNotEmpty() -> rFingers.values.average().toInt().also { rightPose.fallbackCenterMidi = it.toFloat() }
                    nextRightEvents.isNotEmpty() -> nextRightEvents.map { it.second }.average().toInt().also { rightPose.fallbackCenterMidi = it.toFloat() }
                    else -> rightPose.fallbackCenterMidi.toInt()
                }
                val lUpcomingFinger = if (lFingers.isEmpty() && nextLeftEvents.size == 1) {
                    val ev = nextLeftEvents[0].first
                    (fingerMap[ev.noteId] ?: st.activeFingers[ev.noteId])?.coerceIn(1, 5)
                } else null
                val rUpcomingFinger = if (rFingers.isEmpty() && nextRightEvents.size == 1) {
                    val ev = nextRightEvents[0].first
                    (fingerMap[ev.noteId] ?: st.activeFingers[ev.noteId])?.coerceIn(1, 5)
                } else null

                val leftMinBound = (rp.minMidi + 2).coerceAtMost(rp.maxMidi)
                val leftMaxBound = (rp.maxMidi - 4).coerceAtLeast(leftMinBound)
                val rightMinBound = (rp.minMidi + 4).coerceAtMost(rp.maxMidi)
                val rightMaxBound = (rp.maxMidi - 2).coerceAtLeast(rightMinBound)

                updateSmoothedHandPose(
                    pose = leftPose,
                    hand = Hand.LEFT,
                    targetCenterMidi = lCenterRaw.coerceIn(leftMinBound, leftMaxBound),
                    pressedFingerToMidi = lFingers,
                    keyMap = keyMap,
                    minMidi = rp.minMidi,
                    maxMidi = rp.maxMidi,
                    dtSec = dt,
                    upcomingFingerHint = lUpcomingFinger
                )
                updateSmoothedHandPose(
                    pose = rightPose,
                    hand = Hand.RIGHT,
                    targetCenterMidi = rCenterRaw.coerceIn(rightMinBound, rightMaxBound),
                    pressedFingerToMidi = rFingers,
                    keyMap = keyMap,
                    minMidi = rp.minMidi,
                    maxMidi = rp.maxMidi,
                    dtSec = dt,
                    upcomingFingerHint = rUpcomingFinger
                )

                val leftSk = Hand3DKinematics.solveHandSkeleton(
                    hand = Hand.LEFT,
                    pose = leftPose,
                    pressedFingerToMidi = lFingers,
                    keys = keys,
                    keyMap = keyMap
                )
                val rightSk = Hand3DKinematics.solveHandSkeleton(
                    hand = Hand.RIGHT,
                    pose = rightPose,
                    pressedFingerToMidi = rFingers,
                    keys = keys,
                    keyMap = keyMap
                )

                stageController.pushFrame(
                    GlHandsRenderState(
                        keys = keys,
                        activeMidiHands = st.activeMidiHands,
                        manualMidiKeys = st.manualMidiKeys,
                        leftSkeleton = leftSk,
                        rightSkeleton = rightSk,
                        handSkinPreset = latestSkin,
                        guiMode = latestGuiMode,
                        viewMode = latestViewMode,
                        cameraPitchDeg = latestPitch,
                        cameraYawDeg = latestYaw,
                        cameraZoom = latestZoom,
                        showWaterfall = latestShowWaterfall,
                        waterfallEvents = evList,
                        currentBeat = nowBeat,
                        waterfallSpeed = st.waterfallSpeed,
                        handMode = st.handMode,
                        transposeOffset = tOff,
                        sustainPedalDown = st.sustainPedal || st.fullPedalPiece
                    )
                )

                if (latestShowFingerHud) {
                    val lhStr = if (lFingers.isEmpty()) "" else lFingers.entries.sortedBy { it.key }
                        .joinToString(" ") { "F${it.key}:${midiNoteName(it.value)}" }
                    val rhStr = if (rFingers.isEmpty()) "" else rFingers.entries.sortedBy { it.key }
                        .joinToString(" ") { "F${it.key}:${midiNoteName(it.value)}" }
                    val hud = listOfNotNull(
                        lhStr.takeIf { it.isNotEmpty() }?.let { "LH [$it]" },
                        rhStr.takeIf { it.isNotEmpty() }?.let { "RH [$it]" }
                    ).joinToString("  ·  ")
                    if (hud != liveFingerHudText) {
                        liveFingerHudText = hud
                    }
                } else if (liveFingerHudText.isNotEmpty()) {
                    liveFingerHudText = ""
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        val isCompactHeight = maxHeight < 480.dp
        val isLand = stageSettings.waterfallRequireLandscape
        Column(modifier = Modifier.fillMaxSize()) {
        // Commercial Workstation Header: Live LH / RH Pitch Readout + Hand Skin & Camera Settings
        if (!focusMode) {
        Surface(
            color = c.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = if (isCompactHeight) 2.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hands_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay về",
                            tint = c.textPrimary
                        )
                    }
                    HandLiveNotePill(
                        label = "LH",
                        notes = activeChipEvents.filter { it.hand == Hand.LEFT }.joinToString(" ") {
                            midiNoteName(it.midiNumber)
                        }.ifEmpty { "—" },
                        accent = c.leftHand,
                        modifier = Modifier.weight(1f)
                    )
                    HandLiveNotePill(
                        label = "RH",
                        notes = activeChipEvents.filter { it.hand == Hand.RIGHT }.joinToString(" ") {
                            midiNoteName(it.midiNumber)
                        }.ifEmpty { "—" },
                        accent = c.rightHand,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (isLand) c.secondaryContainer else c.surfaceElevated,
                        border = BorderStroke(0.8.dp, if (isLand) c.secondary else c.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                onStageSettingsChange(
                                    stageSettings.copy(waterfallRequireLandscape = !isLand)
                                )
                            }
                            .minimumInteractiveComponentSize()
                            .testTag("hands_landscape_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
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
                        color = if (showSettingsSheet) c.primaryContainer else c.surfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (showSettingsSheet) c.secondary else c.border
                        ),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showSettingsSheet = true }
                            .minimumInteractiveComponentSize()
                            .testTag("hands_settings_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = "Hands settings",
                                tint = c.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                "3D Rig",
                                style = MaterialTheme.typography.labelMedium,
                                color = c.textPrimary
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hands_guide_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HelpOutline,
                            contentDescription = "Hướng dẫn Bàn tay 3D",
                            tint = c.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { onToggleFocusMode(true) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hands_focus_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Fullscreen,
                            contentDescription = "Hide UI",
                            tint = c.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.75f))
            }
        }
        }

        if (score == null && (activeContent is LoadedScoreContent.PdfReference || activeContent is LoadedScoreContent.ImageReference)) {
            val isConverting = sheetConversionState is SheetConversionUiState.Converting
            Surface(
                color = c.secondaryContainer.copy(alpha = 0.92f),
                border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.6f)),
                shape = RoundedCornerShape(6.dp),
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
                            "AI đang chuyển PDF/ảnh sang ngón tay 3D..."
                        } else {
                            "Bản PDF/Ảnh chưa có dữ liệu nốt cho Bàn tay 3D."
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

        // Genuine OpenGL ES 3.0 3D Articulated Hands + 3D Keybed + Waterfall Stage
        val initialRenderState = remember(
            keys, handSkinPreset, guiMode, viewMode, cameraPitchDeg, cameraYawDeg, cameraZoom, showWaterfall
        ) {
            GlHandsRenderState(
                keys = keys,
                activeMidiHands = playbackState.activeMidiHands,
                manualMidiKeys = playbackState.manualMidiKeys,
                handSkinPreset = handSkinPreset,
                guiMode = guiMode,
                viewMode = viewMode,
                cameraPitchDeg = cameraPitchDeg,
                cameraYawDeg = cameraYawDeg,
                cameraZoom = cameraZoom,
                showWaterfall = showWaterfall,
                waterfallEvents = events,
                currentBeat = playbackState.currentBeat,
                waterfallSpeed = playbackState.waterfallSpeed,
                handMode = playbackState.handMode,
                transposeOffset = transposeOffset,
                sustainPedalDown = playbackState.sustainPedal || playbackState.fullPedalPiece
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            OpenGl3DPianoHandsView(
                renderState = initialRenderState,
                controller = stageController,
                onManualKeyDown = { midi -> playbackEngine.triggerManualKeyDown(midi) },
                onManualKeyUp = { midi -> playbackEngine.triggerManualKeyUp(midi) },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("virtual_hands_stage_canvas")
            )

            // Crisp live finger HUD overlay when enabled
            if (showFingerNumbers && liveFingerHudText.isNotEmpty()) {
                Surface(
                    color = c.surface.copy(alpha = 0.86f),
                    border = BorderStroke(0.8.dp, c.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = liveFingerHudText,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Compact quick key-range & zoom controls right on the stage so users can enlarge keys in 1 tap
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = c.surface.copy(alpha = 0.86f),
                    border = BorderStroke(0.8.dp, c.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .minimumInteractiveComponentSize()
                        .clickable {
                            val entries = KeyboardRangePreset.entries
                            val nextIdx = (entries.indexOf(rangePreset) + 1) % entries.size
                            rangePreset = entries[nextIdx]
                        }
                        .testTag("hands_quick_range_chip")
                ) {
                    val shortLabel = when (rangePreset) {
                        KeyboardRangePreset.PRACTICE_37 -> "37K"
                        KeyboardRangePreset.COMPACT_49 -> "49K"
                        KeyboardRangePreset.CENTER_61 -> "61K"
                        KeyboardRangePreset.FULL_88 -> "88K"
                    }
                    Text(
                        text = shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                if (viewMode == HandViewMode.MODE_3D) {
                    Surface(
                        color = c.surface.copy(alpha = 0.86f),
                        border = BorderStroke(0.8.dp, c.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .minimumInteractiveComponentSize()
                            .clickable {
                                cameraZoom = when {
                                    cameraZoom < 1.15f -> 1.25f
                                    cameraZoom < 1.45f -> 1.55f
                                    cameraZoom < 1.85f -> 1.90f
                                    else -> 1.0f
                                }
                            }
                            .testTag("hands_quick_zoom_chip")
                    ) {
                        Text(
                            text = "${"%.1f".format(cameraZoom)}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.secondary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Commercial Console Transport Bar
        Surface(
            color = c.glassTint,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.75f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = if (isCompactHeight) 3.dp else 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            val cur = playbackEngine.interpolatedBeat()
                            val prev = events.lastOrNull { it.startBeatGlobal < cur - 0.05 }
                            playbackEngine.seekToBeat(prev?.startBeatGlobal ?: 0.0)
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = c.surfaceElevated,
                            contentColor = c.textPrimary
                        ),
                        border = BorderStroke(0.8.dp, c.border),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("hands_prev_note")
                    ) {
                        Icon(Icons.Default.SkipPrevious, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Prev", style = MaterialTheme.typography.labelMedium)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(
                            onClick = { playbackEngine.rewind() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surfaceElevated,
                                contentColor = c.textPrimary
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Replay, "Rewind", modifier = Modifier.size(18.dp))
                        }
                        FilledIconButton(
                            onClick = { playbackEngine.togglePlayPause() },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = c.primary,
                                contentColor = c.onPrimary
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("hands_play_pause")
                        ) {
                            Icon(
                                if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                "Play or Pause",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            val cur = playbackEngine.interpolatedBeat()
                            val next = events.firstOrNull { it.startBeatGlobal > cur + 0.05 }
                            if (next != null) playbackEngine.seekToBeat(next.startBeatGlobal)
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = c.surfaceElevated,
                            contentColor = c.textPrimary
                        ),
                        border = BorderStroke(0.8.dp, c.border),
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("hands_next_note")
                    ) {
                        Text("Next", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.SkipNext, null, modifier = Modifier.size(17.dp))
                    }
                }
            }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "3D Virtual Hands & Stage Rig",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )

                GuiAndHandAppearanceSection(
                    guiMode = guiMode,
                    onGuiModeChange = onGuiModeChange,
                    handSkinPreset = handSkinPreset,
                    onHandSkinChange = onHandSkinChange,
                    stageSettings = stageSettings,
                    onStageSettingsChange = onStageSettingsChange,
                    onPickCustomBackground = onPickCustomBackground
                )

                SettingsSectionCard(title = "3D Camera & Stage") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("3D Waterfall Guides", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Switch(
                            checked = showWaterfall,
                            onCheckedChange = { showWaterfall = it },
                            modifier = Modifier.testTag("hands_waterfall_toggle")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Finger HUD (1–5)", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Switch(
                            checked = showFingerNumbers,
                            onCheckedChange = { showFingerNumbers = it }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HandViewMode.entries.forEach { mode ->
                            FilterChip(
                                selected = viewMode == mode,
                                onClick = { viewMode = mode },
                                shape = RoundedCornerShape(6.dp),
                                label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("hands_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    if (viewMode == HandViewMode.MODE_3D) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Pitch ${cameraPitchDeg.toInt()}°",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                modifier = Modifier.width(68.dp)
                            )
                            Slider(
                                value = cameraPitchDeg,
                                onValueChange = { cameraPitchDeg = it },
                                valueRange = 28f..78f,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .testTag("hands_camera_angle_slider"),
                                colors = SliderDefaults.colors(
                                    thumbColor = c.secondary,
                                    activeTrackColor = c.secondary
                                )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Orbit ${cameraYawDeg.toInt()}°",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                modifier = Modifier.width(68.dp)
                            )
                            Slider(
                                value = cameraYawDeg,
                                onValueChange = { cameraYawDeg = it },
                                valueRange = -32f..32f,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .testTag("hands_camera_yaw_slider"),
                                colors = SliderDefaults.colors(
                                    thumbColor = c.secondary,
                                    activeTrackColor = c.secondary
                                )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Zoom ${"%.1f".format(cameraZoom)}x",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary,
                                modifier = Modifier.width(68.dp)
                            )
                            Slider(
                                value = cameraZoom,
                                onValueChange = { cameraZoom = it },
                                valueRange = 0.80f..2.20f,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .testTag("hands_camera_zoom_slider"),
                                colors = SliderDefaults.colors(
                                    thumbColor = c.secondary,
                                    activeTrackColor = c.secondary
                                )
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Keyboard & Playback") {
                    Text("Keyboard Range", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KeyboardRangePreset.entries.forEach { rp ->
                            FilterChip(
                                selected = rangePreset == rp,
                                onClick = { rangePreset = rp },
                                shape = RoundedCornerShape(6.dp),
                                label = { Text(rp.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("Hand Mode & Speed", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HandPlaybackMode.entries.forEach { mode ->
                            FilterChip(
                                selected = playbackState.handMode == mode,
                                onClick = { playbackEngine.setHandMode(mode) },
                                shape = RoundedCornerShape(6.dp),
                                label = {
                                    Text(
                                        when (mode) {
                                            HandPlaybackMode.BOTH -> "Both"
                                            HandPlaybackMode.RIGHT_ONLY -> "RH Only"
                                            HandPlaybackMode.LEFT_ONLY -> "LH Only"
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                        listOf(0.5f, 0.75f, 1.0f).forEach { spd ->
                            FilterChip(
                                selected = abs(playbackState.speedMultiplier - spd) < 0.02f,
                                onClick = { playbackEngine.setSpeed(spd) },
                                shape = RoundedCornerShape(6.dp),
                                label = { Text("${(spd * 100).toInt()}%", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Pedal Lyre") {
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
            }
        }
    }
}

@Composable
private fun HandLiveNotePill(
    label: String,
    notes: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Surface(
        modifier = modifier,
        color = c.surfaceElevated,
        border = BorderStroke(0.9.dp, accent.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accent)
            Text(
                text = notes,
                style = MaterialTheme.typography.labelMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun firstEventIndexAfterBeat(
    events: List<com.example.music.model.PlaybackNoteEvent>,
    targetBeat: Double
): Int {
    var low = 0
    var high = events.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (events[mid].startBeatGlobal < targetBeat) {
            low = mid + 1
        } else {
            high = mid
        }
    }
    return low
}
