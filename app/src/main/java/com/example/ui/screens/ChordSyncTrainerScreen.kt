package com.example.ui.screens

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.music.harmony.AccompanimentStyleEngine
import com.example.music.harmony.ArrangedMeasure
import com.example.music.harmony.ArrangementTier
import com.example.music.harmony.ChordSpan
import com.example.music.harmony.RhythmStyleProfile
import com.example.music.harmony.SongArrangementPlan
import com.example.music.model.Hand
import com.example.music.model.Pitch
import com.example.music.model.ScoreDocument
import com.example.ui.components.HarmonyRhythmPanel
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

enum class SyncAudioMix(val labelVi: String) {
    BOTH("Cả 2"),
    ORIGINAL("Gốc"),
    PIANO("Piano")
}

/**
 * Standalone Chord & Accompaniment Trainer separated from AI Music Lab.
 * Supports real MP4/MP3 second-by-second comparison with top Grand Staff chord sheet,
 * bottom glowing keyboard with floating note bubbles + finger numbers,
 * floating PiP video window for MP4, and instant Basic / Advanced (Ballad / Rock / Groove) switching.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChordSyncTrainerScreen(
    plan: SongArrangementPlan?,
    isAnalyzing: Boolean,
    analyzeStage: String,
    analyzeProgressPct: Int,
    errorMessage: String?,
    activeScore: ScoreDocument?,
    playingStyleId: String?,
    onBack: () -> Unit,
    onPickMedia: () -> Unit,
    onUseActiveScore: () -> Unit,
    onChangeTier: (ArrangementTier) -> Unit,
    onTranspose: (Int) -> Unit,
    onSendToScore: () -> Unit,
    onManualKeyDown: (Int) -> Unit,
    onManualKeyUp: (Int) -> Unit,
    onAuditionMidis: (List<Int>) -> Unit,
    onPlayStylePreview: (RhythmStyleProfile, Int, Boolean) -> Unit,
    onStopStylePreview: () -> Unit,
    onClearError: () -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showStyleLibrarySheet by remember { mutableStateOf(false) }
    var isPlaying by remember(plan?.id) { mutableStateOf(false) }
    var positionMs by remember(plan?.id) { mutableLongStateOf(0L) }
    var audioMix by remember { mutableStateOf(SyncAudioMix.BOTH) }
    var speedMultiplier by remember { mutableFloatStateOf(1.0f) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var videoMediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var audioOnlyPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val mediaUri = remember(plan?.mediaUriString) { plan?.mediaUriString?.let { Uri.parse(it) } }
    val hasRealVideo = plan?.isVideo == true && mediaUri != null
    val hasRealAudioOnly = plan?.isVideo == false && mediaUri != null

    // Manage MediaPlayer for MP3/audio-only files
    DisposableEffect(mediaUri, hasRealAudioOnly) {
        var mp: MediaPlayer? = null
        if (hasRealAudioOnly && mediaUri != null) {
            mp = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(context, mediaUri)
                    prepare()
                }
            }.getOrNull()
            audioOnlyPlayer = mp
        } else {
            audioOnlyPlayer = null
        }
        onDispose {
            runCatching { mp?.stop() }
            runCatching { mp?.release() }
            if (audioOnlyPlayer === mp) audioOnlyPlayer = null
        }
    }

    // Apply original audio volume for BOTH / ORIGINAL / PIANO mix
    LaunchedEffect(audioMix, videoMediaPlayer, audioOnlyPlayer) {
        val vol = if (audioMix == SyncAudioMix.PIANO) 0f else 1f
        runCatching { videoMediaPlayer?.setVolume(vol, vol) }
        runCatching { audioOnlyPlayer?.setVolume(vol, vol) }
    }

    // Sync play/pause & speed into MP4 VideoView / MP3 MediaPlayer
    LaunchedEffect(isPlaying, videoViewRef, audioOnlyPlayer, speedMultiplier) {
        val vv = videoViewRef
        val ap = audioOnlyPlayer
        if (hasRealVideo && vv != null) {
            if (isPlaying) {
                runCatching {
                    if (kotlin.math.abs(vv.currentPosition - positionMs) > 320) {
                        vv.seekTo(positionMs.toInt())
                    }
                    vv.start()
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        videoMediaPlayer?.let { mp ->
                            mp.playbackParams = mp.playbackParams.setSpeed(speedMultiplier)
                        }
                    }
                }
            } else {
                runCatching { if (vv.isPlaying) vv.pause() }
            }
        } else if (hasRealAudioOnly && ap != null) {
            if (isPlaying) {
                runCatching {
                    if (kotlin.math.abs(ap.currentPosition - positionMs) > 320) {
                        ap.seekTo(positionMs.toInt())
                    }
                    ap.start()
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        ap.playbackParams = ap.playbackParams.setSpeed(speedMultiplier)
                    }
                }
            } else {
                runCatching { if (ap.isPlaying) ap.pause() }
            }
        }
    }

    // Master clock ticking positionMs + triggering real piano accompaniment playback when enabled
    LaunchedEffect(isPlaying, plan?.id, plan?.tier, plan?.transposeSemitones, audioMix, speedMultiplier) {
        val currentPlan = plan ?: return@LaunchedEffect
        if (!isPlaying) return@LaunchedEffect

        var lastWall = System.currentTimeMillis()
        var lastTriggeredEventKey: String? = null
        val heldNotes = mutableSetOf<Int>()
        try {
            while (isActive) {
                val nowWall = System.currentTimeMillis()
                val dtMs = ((nowWall - lastWall) * speedMultiplier).toLong().coerceIn(0L, 120L)
                lastWall = nowWall

                val newPos = when {
                    hasRealVideo && videoViewRef?.isPlaying == true -> videoViewRef!!.currentPosition.toLong()
                    hasRealAudioOnly && audioOnlyPlayer?.isPlaying == true -> audioOnlyPlayer!!.currentPosition.toLong()
                    else -> (positionMs + dtMs)
                }
                if (newPos >= currentPlan.totalDurationMs) {
                    positionMs = 0L
                    lastTriggeredEventKey = null
                    runCatching { videoViewRef?.seekTo(0) }
                    runCatching { audioOnlyPlayer?.seekTo(0) }
                    isPlaying = false
                    break
                }
                positionMs = newPos

                // Play synthesized piano accompaniment notes synced to exact measure/beat!
                if (audioMix == SyncAudioMix.PIANO || audioMix == SyncAudioMix.BOTH) {
                    val activeM = currentPlan.measureAtMs(newPos)
                    if (activeM != null) {
                        val msPerQuarter = 60_000.0 / currentPlan.tempoBpm.coerceAtLeast(48)
                        val relBeat = (newPos - activeM.startMs).coerceAtLeast(0L) / msPerQuarter
                        val beatBucket = (relBeat * 4.0).toInt() // 16th-note resolution
                        val bucketKey = "${activeM.measureIndex}_$beatBucket"
                        if (bucketKey != lastTriggeredEventKey) {
                            lastTriggeredEventKey = bucketKey
                            val toPlay = activeM.notes.filter { n ->
                                kotlin.math.abs(n.startBeatInMeasure - (beatBucket / 4.0)) < 0.13
                            }
                            if (toPlay.isNotEmpty()) {
                                toPlay.forEach { n ->
                                    onManualKeyDown(n.midi)
                                    heldNotes.add(n.midi)
                                    val durMs = (n.durationBeats * msPerQuarter / speedMultiplier).toLong().coerceIn(110L, 1800L)
                                    scope.launch {
                                        delay(durMs)
                                        onManualKeyUp(n.midi)
                                        heldNotes.remove(n.midi)
                                    }
                                }
                            }
                        }
                    }
                }
                delay(24L)
            }
        } finally {
            heldNotes.toList().forEach { onManualKeyUp(it) }
        }
    }

    val activeMeasure = plan?.measureAtMs(positionMs)
    val activeSecondChord = plan?.secondChordAtMs(positionMs)

    // Determine currently sounding notes for glowing keyboard bubbles
    val activeRhMidis: Set<Int>
    val activeLhMidis: Set<Int>
    if (activeMeasure != null) {
        val msPerQuarter = 60_000.0 / (plan.tempoBpm.coerceAtLeast(48))
        val relBeat = ((positionMs - activeMeasure.startMs).coerceAtLeast(0L)) / msPerQuarter
        val liveNotes = activeMeasure.notes.filter { n ->
            relBeat >= n.startBeatInMeasure - 0.05 && relBeat <= n.startBeatInMeasure + n.durationBeats + 0.05
        }
        val rh = liveNotes.filter { it.hand == Hand.RIGHT }.map { it.midi }.toSet()
        val lh = liveNotes.filter { it.hand == Hand.LEFT }.map { it.midi }.toSet()
        // If resting right at the boundary, fall back to measure chord voicing so keys remain readable
        activeRhMidis = if (rh.isNotEmpty()) rh else activeMeasure.rhChordMidis.toSet()
        activeLhMidis = if (lh.isNotEmpty()) lh else activeMeasure.lhBassMidis.toSet()
    } else {
        activeRhMidis = emptySet()
        activeLhMidis = emptySet()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF6F5FA))
    ) {
        val isCompactPortrait = maxWidth < 600.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Clean Top Header Bar
            Surface(
                color = Color.White,
                shadowElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = c.textPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = plan?.title ?: "Hợp âm & Đệm MP4/MP3",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (plan != null) {
                                    "Tone: ${plan.estimatedKeyLabel} · ${plan.tempoBpm} BPM · ${plan.timeSignature.displayName}"
                                } else {
                                    "Tách hợp âm từng giây · Sheet trên · Phím sáng dưới"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF6D28D9),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (plan != null) {
                            // Transpose pills
                            Surface(
                                color = Color(0xFFF3E8FF),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onTranspose((plan.transposeSemitones - 1).coerceAtLeast(-12)) },
                                        modifier = Modifier.size(40.dp).minimumInteractiveComponentSize()
                                    ) {
                                        Text("−", fontWeight = FontWeight.Bold, color = Color(0xFF5B21B6))
                                    }
                                    Text(
                                        text = if (plan.transposeSemitones >= 0) "+${plan.transposeSemitones}" else "${plan.transposeSemitones}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF4C1D95)
                                    )
                                    IconButton(
                                        onClick = { onTranspose((plan.transposeSemitones + 1).coerceAtMost(12)) },
                                        modifier = Modifier.size(40.dp).minimumInteractiveComponentSize()
                                    ) {
                                        Text("+", fontWeight = FontWeight.Bold, color = Color(0xFF5B21B6))
                                    }
                                }
                            }
                            if (!isCompactPortrait) {
                                FilledTonalButton(
                                    onClick = onSendToScore,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Mở Sheet")
                                }
                            }
                        }

                        IconButton(
                            onClick = { showStyleLibrarySheet = true },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.GraphicEq, contentDescription = "Kho điệu 2/4 3/4 4/4", tint = Color(0xFF6D28D9))
                        }
                    }

                    // Tier Switcher (Cơ bản | Ballad hay | Rock / Dồn dập | Pop / Groove)
                    if (plan != null) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            items(ArrangementTier.entries) { tier ->
                                val selected = plan.tier == tier
                                val isSuggested = plan.detectedVibe == tier
                                FilterChip(
                                    selected = selected,
                                    onClick = { onChangeTier(tier) },
                                    label = {
                                        Text(
                                            text = if (isSuggested) "${tier.labelVi} ★" else tier.labelVi,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = when (tier) {
                                            ArrangementTier.ADVANCED_ROCK -> Color(0xFFFEE2E2)
                                            ArrangementTier.ADVANCED_BALLAD -> Color(0xFFEDE9FE)
                                            ArrangementTier.ADVANCED_GROOVE -> Color(0xFFDCFCE7)
                                            ArrangementTier.BASIC -> Color(0xFFE0E7FF)
                                        },
                                        selectedLabelColor = when (tier) {
                                            ArrangementTier.ADVANCED_ROCK -> Color(0xFF991B1B)
                                            ArrangementTier.ADVANCED_BALLAD -> Color(0xFF5B21B6)
                                            ArrangementTier.ADVANCED_GROOVE -> Color(0xFF166534)
                                            ArrangementTier.BASIC -> Color(0xFF3730A3)
                                        }
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("chord_sync_tier_${tier.name}")
                                )
                            }
                            if (isCompactPortrait) {
                                item {
                                    AssistChip(
                                        onClick = onSendToScore,
                                        label = { Text("Xuất Sheet") },
                                        leadingIcon = { Icon(Icons.Outlined.EditNote, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Analysis progress or error banner
            if (isAnalyzing) {
                Surface(
                    color = Color(0xFFEDE9FE),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "$analyzeStage ($analyzeProgressPct%)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF5B21B6)
                        )
                        LinearProgressIndicator(
                            progress = { (analyzeProgressPct / 100f).coerceIn(0.05f, 1f) },
                            color = Color(0xFF7C3AED),
                            trackColor = Color.White,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
            if (errorMessage != null) {
                Surface(
                    color = c.errorSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(errorMessage, color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearError) { Text("Đóng") }
                    }
                }
            }

            // 2. Main Split Stage
            if (plan == null) {
                ChordSyncEmptyState(
                    hasActiveScore = activeScore != null,
                    isAnalyzing = isAnalyzing,
                    onPickMedia = onPickMedia,
                    onUseActiveScore = onUseActiveScore,
                    onOpenStyles = { showStyleLibrarySheet = true },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            } else {
                // === TOP: Crisp Ivory Grand Staff Chord Sheet ===
                Box(
                    modifier = Modifier
                        .weight(if (isCompactPortrait) 0.44f else 0.50f)
                        .fillMaxWidth()
                        .background(Color.White)
                ) {
                    SimpiaStyleChordSheetCanvas(
                        plan = plan,
                        positionMs = positionMs,
                        activeMeasureIndex = activeMeasure?.measureIndex ?: 0,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top-left live timestamp + raw 1-second chord pill (like 02:01 in reference video!)
                    Surface(
                        color = Color(0xFF1F2937).copy(alpha = 0.88f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 10.dp, bottom = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatMmSs(positionMs),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            activeSecondChord?.let { sc ->
                                Text(
                                    text = "${sc.symbol} (${sc.romanNumeral})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFC4B5FD)
                                )
                            }
                        }
                    }

                    // Active tier quick description pill (top-right)
                    Surface(
                        color = Color(0xFFF3E8FF).copy(alpha = 0.94f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "${plan.tier.labelVi} · ${plan.tier.badgeVi}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF5B21B6),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                // Thin lavender separator + scrollable 1-second chord comparison strip
                SecondChordTimelineStrip(
                    seconds = plan.secondBySecondChords,
                    currentSecond = (positionMs / 1000L).toInt(),
                    onSeekToMs = { targetMs ->
                        positionMs = targetMs
                        runCatching { videoViewRef?.seekTo(targetMs.toInt()) }
                        runCatching { audioOnlyPlayer?.seekTo(targetMs.toInt()) }
                    }
                )

                // === BOTTOM: High-Contrast Piano Keyboard + Bubbles + Floating MP4 PiP ===
                Box(
                    modifier = Modifier
                        .weight(if (isCompactPortrait) 0.36f else 0.40f)
                        .fillMaxWidth()
                        .background(Color(0xFF18181B))
                ) {
                    ChordTrainerKeyboardCanvas(
                        startMidi = if (isCompactPortrait) 48 else 36, // C3..C6 on phone, C2..C6 on landscape/tablet
                        endMidi = 84,
                        activeRhMidis = activeRhMidis,
                        activeLhMidis = activeLhMidis,
                        rhFingerMap = activeMeasure?.rhFingerByMidi ?: emptyMap(),
                        lhFingerMap = activeMeasure?.lhFingerByMidi ?: emptyMap(),
                        onKeyTap = { midi ->
                            scope.launch {
                                onManualKeyDown(midi)
                                delay(420L)
                                onManualKeyUp(midi)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Floating PiP Mini MP4 Video Window (mirrors the reference video bottom-right!)
                    if (hasRealVideo && mediaUri != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(2.dp, Color(0xFF8B5CF6)),
                            shadowElevation = 8.dp,
                            color = Color.Black,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(width = if (isCompactPortrait) 132.dp else 188.dp, height = if (isCompactPortrait) 78.dp else 108.dp)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setVideoURI(mediaUri)
                                        setOnPreparedListener { mp ->
                                            videoMediaPlayer = mp
                                            val vol = if (audioMix == SyncAudioMix.PIANO) 0f else 1f
                                            mp.setVolume(vol, vol)
                                            seekTo(positionMs.toInt())
                                            if (isPlaying) start()
                                        }
                                        videoViewRef = this
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // 3. Bottom Transport & A/B Audio Sync Bar
                Surface(
                    color = Color.White,
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Scrubber bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(formatMmSs(positionMs), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                            Slider(
                                value = positionMs.toFloat().coerceIn(0f, plan.totalDurationMs.coerceAtLeast(1000L).toFloat()),
                                onValueChange = { next ->
                                    val ms = next.toLong()
                                    positionMs = ms
                                    runCatching { videoViewRef?.seekTo(ms.toInt()) }
                                    runCatching { audioOnlyPlayer?.seekTo(ms.toInt()) }
                                },
                                valueRange = 0f..plan.totalDurationMs.coerceAtLeast(1000L).toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                            Text(formatMmSs(plan.totalDurationMs), style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledIconButton(
                                onClick = { isPlaying = !isPlaying },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = Color(0xFF7C3AED),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.size(48.dp).testTag("chord_sync_play_button")
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Tạm dừng" else "Phát"
                                )
                            }

                            // A/B Audio mix selector (Cả 2 / Gốc / Piano)
                            if (hasRealVideo || hasRealAudioOnly) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SyncAudioMix.entries.forEach { mix ->
                                        val sel = audioMix == mix
                                        Surface(
                                            color = if (sel) Color(0xFFEDE9FE) else Color(0xFFF3F4F6),
                                            border = if (sel) BorderStroke(1.dp, Color(0xFF7C3AED)) else null,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clickable { audioMix = mix }
                                        ) {
                                            Text(
                                                text = mix.labelVi,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                                color = if (sel) Color(0xFF5B21B6) else c.textSecondary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            TextButton(
                                onClick = {
                                    speedMultiplier = when {
                                        speedMultiplier < 0.85f -> 1.0f
                                        speedMultiplier > 1.05f -> 0.75f
                                        else -> 1.15f
                                    }
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("${String.format("%.2f", speedMultiplier)}x", fontWeight = FontWeight.Bold, color = Color(0xFF5B21B6))
                            }

                            FilledTonalButton(
                                onClick = onPickMedia,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("chord_sync_pick_media_button")
                            ) {
                                Icon(Icons.Filled.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Đổi file", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    // Optional Modal Bottom Sheet for the Rhythm Style Explorer (2/4, 3/4, 4/4, 6/8)
    if (showStyleLibrarySheet) {
        ModalBottomSheet(onDismissRequest = { showStyleLibrarySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 24.dp)
            ) {
                HarmonyRhythmPanel(
                    activeScore = activeScore,
                    playingStyleId = playingStyleId,
                    onAuditionMidis = onAuditionMidis,
                    onPlayStylePreview = onPlayStylePreview,
                    onStopStylePreview = onStopStylePreview
                )
            }
        }
    }
}

@Composable
private fun ChordSyncEmptyState(
    hasActiveScore: Boolean,
    isAnalyzing: Boolean,
    onPickMedia: () -> Unit,
    onUseActiveScore: () -> Unit,
    onOpenStyles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Box(
        modifier = modifier.padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
            shape = RoundedCornerShape(20.dp),
            shadowElevation = 3.dp,
            modifier = Modifier.widthIn(max = 540.dp).fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = Color(0xFFEDE9FE),
                    shape = CircleShape,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = Color(0xFF7C3AED),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Text(
                    text = "Phân tích hợp âm & Đệm piano theo MP4 / MP3",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
                Text(
                    text = "Chọn video MP4 hoặc file MP3 bất kỳ — ứng dụng tách hợp âm từng giây, hiện sheet nhạc phía trên, phím bấm sáng kèm số ngón phía dưới, và cho phép đổi tức thì giữa Cơ bản · Ballad hay · Rock / Dồn dập.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TierInfoBadge("Cơ bản", "Nguyên khối dễ tập", Color(0xFFE0E7FF), Color(0xFF3730A3), Modifier.weight(1f))
                    TierInfoBadge("Ballad hay", "Màu add9 · Rải mượt", Color(0xFFEDE9FE), Color(0xFF5B21B6), Modifier.weight(1f))
                    TierInfoBadge("Rock dồn dập", "Bass 8 · Ít trống", Color(0xFFFEE2E2), Color(0xFF991B1B), Modifier.weight(1f))
                }

                Button(
                    onClick = onPickMedia,
                    enabled = !isAnalyzing,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED), contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("chord_sync_empty_pick_media")
                ) {
                    Icon(Icons.Filled.VideoFile, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Chọn video MP4 / file MP3", fontWeight = FontWeight.Bold)
                }

                if (hasActiveScore) {
                    OutlinedButton(
                        onClick = onUseActiveScore,
                        enabled = !isAnalyzing,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.LibraryMusic, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Dùng bản nhạc đang mở trong app")
                    }
                }

                TextButton(
                    onClick = onOpenStyles,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Nghe mẫu kho điệu 2/4 · 3/4 · 4/4 · 6/8", color = Color(0xFF6D28D9), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun TierInfoBadge(title: String, sub: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SecondChordTimelineStrip(
    seconds: List<ChordSpan>,
    currentSecond: Int,
    onSeekToMs: (Long) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentSecond) {
        if (seconds.isNotEmpty()) {
            val target = (currentSecond - 2).coerceIn(0, seconds.lastIndex)
            listState.animateScrollToItem(target)
        }
    }
    Surface(
        color = Color(0xFFF3E8FF).copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(seconds, key = { it.index }) { sc ->
                val isNow = sc.index == currentSecond
                Surface(
                    color = if (isNow) Color(0xFF7C3AED) else Color.White,
                    border = BorderStroke(0.8.dp, if (isNow) Color(0xFF5B21B6) else Color(0xFFD8B4FE)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .clickable { onSeekToMs(sc.startMs) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatMmSs(sc.startMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isNow) Color(0xFFE9D5FF) else Color(0xFF6B7280)
                        )
                        Text(
                            text = sc.symbol,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isNow) Color.White else Color(0xFF4C1D95)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Renders 5 crisp Grand Staff measures side-by-side with chord symbols above each measure,
 * actual Basic or Advanced arranged notes (treble + bass), and a live vertical lavender playhead.
 */
@Composable
private fun SimpiaStyleChordSheetCanvas(
    plan: SongArrangementPlan,
    positionMs: Long,
    activeMeasureIndex: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val leftPad = 62f
        val rightPad = 14f
        val staffSpacing = (h * 0.055f).coerceIn(7f, 12f)
        val trebleTopY = h * 0.25f
        val bassTopY = h * 0.62f

        val visibleCount = 5
        val windowStart = (activeMeasureIndex - (if (activeMeasureIndex > 0) 1 else 0))
            .coerceIn(0, max(0, plan.measures.size - visibleCount))
        val visibleMeasures = plan.measures.drop(windowStart).take(visibleCount)
        if (visibleMeasures.isEmpty()) return@Canvas

        val measureW = (w - leftPad - rightPad) / visibleCount.toFloat()

        // Left brace line
        drawLine(
            color = Color(0xFF374151),
            start = Offset(leftPad - 10f, trebleTopY),
            end = Offset(leftPad - 10f, bassTopY + staffSpacing * 4f),
            strokeWidth = 3f
        )

        // Draw 5 treble + 5 bass lines
        for (i in 0..4) {
            val ty = trebleTopY + i * staffSpacing
            drawLine(Color(0xFF9CA3AF).copy(alpha = 0.72f), Offset(leftPad - 10f, ty), Offset(w - rightPad, ty), 1.3f)
            val by = bassTopY + i * staffSpacing
            drawLine(Color(0xFF9CA3AF).copy(alpha = 0.72f), Offset(leftPad - 10f, by), Offset(w - rightPad, by), 1.3f)
        }

        // Clefs & Time signature
        val nc = drawContext.canvas.nativeCanvas
        val clefPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(31, 41, 55)
            textSize = staffSpacing * 4.4f
        }
        nc.drawText("𝄞", leftPad - 54f, trebleTopY + staffSpacing * 3.85f, clefPaint)
        clefPaint.textSize = staffSpacing * 3.3f
        nc.drawText("𝄢", leftPad - 52f, bassTopY + staffSpacing * 2.95f, clefPaint)

        val tsPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(31, 41, 55)
            textSize = staffSpacing * 2.35f
            isFakeBoldText = true
            textAlign = android.graphics.Paint.Align.CENTER
        }
        nc.drawText("${plan.timeSignature.beats}", leftPad - 20f, trebleTopY + staffSpacing * 1.9f, tsPaint)
        nc.drawText("${plan.timeSignature.beatType}", leftPad - 20f, trebleTopY + staffSpacing * 3.9f, tsPaint)

        val chordPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (staffSpacing * 2.1f).coerceIn(24f, 36f)
            isFakeBoldText = true
            textAlign = android.graphics.Paint.Align.LEFT
        }

        fun midiToY(midi: Int, hand: Hand): Float {
            val diatonic = Pitch.fromMidi(midi).diatonicIndex
            return if (hand == Hand.RIGHT) {
                (trebleTopY + staffSpacing * 4f) - (diatonic - 30) * (staffSpacing / 2f)
            } else {
                bassTopY - (diatonic - 26) * (staffSpacing / 2f)
            }
        }

        val barBeats = plan.timeSignature.measureQuarterBeats.coerceAtLeast(1.5)

        visibleMeasures.forEachIndexed { localIdx, m ->
            val mx = leftPad + localIdx * measureW
            val isActive = m.measureIndex == activeMeasureIndex

            // Highlight active measure column softly in lavender
            if (isActive) {
                drawRect(
                    color = Color(0xFF8B5CF6).copy(alpha = 0.08f),
                    topLeft = Offset(mx, trebleTopY - staffSpacing * 3.6f),
                    size = Size(measureW, (bassTopY + staffSpacing * 4.5f) - (trebleTopY - staffSpacing * 3.6f))
                )
            }

            // Chord label above measure
            chordPaint.color = if (isActive) android.graphics.Color.rgb(109, 40, 217) else android.graphics.Color.rgb(55, 65, 81)
            nc.drawText(m.chord.symbol, mx + 10f, trebleTopY - staffSpacing * 1.7f, chordPaint)

            // Draw measure barline
            drawLine(
                color = Color(0xFF6B7280).copy(alpha = 0.6f),
                start = Offset(mx + measureW, trebleTopY),
                end = Offset(mx + measureW, bassTopY + staffSpacing * 4f),
                strokeWidth = 1.4f
            )

            // Render arranged notes!
            val noteXPad = 20f
            val innerW = max(12f, measureW - noteXPad * 2f)
            val isBasic = plan.tier == ArrangementTier.BASIC
            val headColor = if (isActive) Color(0xFF7C3AED) else Color(0xFF1F2937)
            val bassColor = if (isActive) Color(0xFF059669) else Color(0xFF374151)

            m.notes.forEach { n ->
                val xFrac = (n.startBeatInMeasure / barBeats).toFloat().coerceIn(0f, 0.92f)
                val nx = mx + noteXPad + xFrac * innerW
                val ny = midiToY(n.midi, n.hand).coerceIn(trebleTopY - 22f, bassTopY + staffSpacing * 5.2f)
                val col = if (n.hand == Hand.LEFT) bassColor else headColor

                // Ledger line for C4
                if (n.midi in 59..61) {
                    val ly = midiToY(60, n.hand)
                    drawLine(Color(0xFF6B7280), Offset(nx - 9f, ly), Offset(nx + 9f, ly), 1.4f)
                }

                if (isBasic || n.durationBeats >= 1.9) {
                    // Open whole/half notehead for clean beginner readability
                    drawOval(
                        color = col,
                        topLeft = Offset(nx - 6.5f, ny - 4.6f),
                        size = Size(13f, 9.2f),
                        style = Stroke(width = 2.4f)
                    )
                } else {
                    // Filled notehead + crisp stem for Advanced Ballad / Rock / Groove
                    drawOval(
                        color = col,
                        topLeft = Offset(nx - 5.4f, ny - 4f),
                        size = Size(10.8f, 8f)
                    )
                    val stemUp = n.hand == Hand.RIGHT && n.midi < 71
                    val sx = if (stemUp) nx + 5f else nx - 5f
                    drawLine(col.copy(alpha = 0.85f), Offset(sx, ny), Offset(sx, if (stemUp) ny - staffSpacing * 2.5f else ny + staffSpacing * 2.5f), 1.5f)
                }
            }

            // Live vertical playhead inside the active measure!
            if (isActive) {
                val dur = (m.endMs - m.startMs).coerceAtLeast(1L)
                val frac = ((positionMs - m.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                val px = mx + noteXPad + frac * innerW
                drawLine(
                    color = Color(0xFF8B5CF6),
                    start = Offset(px, trebleTopY - staffSpacing * 1.4f),
                    end = Offset(px, bassTopY + staffSpacing * 4.6f),
                    strokeWidth = 3.2f
                )
            }
        }
    }
}

/**
 * Interactive keyboard with glowing violet RH keys, emerald LH keys,
 * floating note bubbles ("B", "D", "F#") and finger numbers ("1", "2", "3", "4", "5")
 * matching the user's reference screenshot.
 */
@Composable
private fun ChordTrainerKeyboardCanvas(
    startMidi: Int,
    endMidi: Int,
    activeRhMidis: Set<Int>,
    activeLhMidis: Set<Int>,
    rhFingerMap: Map<Int, Int>,
    lhFingerMap: Map<Int, Int>,
    onKeyTap: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val whiteNotes = listOf(0, 2, 4, 5, 7, 9, 11)
    val whiteMidis = remember(startMidi, endMidi) {
        (startMidi..endMidi).filter { (it % 12) in whiteNotes }
    }
    val bubbleAreaTop = 36.dp

    Column(modifier = modifier.background(Color(0xFFFAF9FE))) {
        // Floating note bubble strip directly aligned above piano keys!
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(bubbleAreaTop)
        ) {
            if (whiteMidis.isEmpty()) return@Canvas
            val w = size.width
            val h = size.height
            val whiteW = w / whiteMidis.size.toFloat()
            val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = (h * 0.42f).coerceIn(22f, 34f)
                isFakeBoldText = true
            }

            fun xForMidi(midi: Int): Float? {
                val wIdx = whiteMidis.indexOf(midi)
                if (wIdx >= 0) return wIdx * whiteW + whiteW / 2f
                val leftIdx = whiteMidis.indexOf(midi - 1)
                return if (leftIdx >= 0) (leftIdx + 1) * whiteW else null
            }

            val allActive = (activeLhMidis.map { it to false } + activeRhMidis.map { it to true }).distinctBy { it.first }
            allActive.forEach { (midi, isRh) ->
                val cx = xForMidi(midi) ?: return@forEach
                val col = if (isRh) Color(0xFF8B5CF6) else Color(0xFF10B981)
                val radius = (h * 0.36f).coerceIn(18f, 28f)
                val cy = h * 0.50f
                drawCircle(color = col.copy(alpha = 0.25f), radius = radius + 4f, center = Offset(cx, cy))
                drawCircle(color = col, radius = radius, center = Offset(cx, cy))
                val label = Pitch.fromMidi(midi).label.filter { !it.isDigit() }
                drawContext.canvas.nativeCanvas.drawText(label, cx, cy + radius * 0.36f, textPaint)
            }
        }

        // Piano keys with glowing highlights, finger numbers & direct tap-to-play
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(whiteMidis, endMidi) {
                        detectTapGestures { tap ->
                            if (whiteMidis.isEmpty()) return@detectTapGestures
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            val whiteW = w / whiteMidis.size.toFloat()
                            val blackW = whiteW * 0.62f
                            val blackH = h * 0.60f
                            // Check black keys first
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
                val blackW = whiteW * 0.62f
                val blackH = h * 0.60f

                val fingerPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = android.graphics.Paint.Align.CENTER
                    textSize = (whiteW * 0.52f).coerceIn(22f, 34f)
                    isFakeBoldText = true
                }
                val cLabelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textAlign = android.graphics.Paint.Align.CENTER
                    textSize = (whiteW * 0.34f).coerceIn(15f, 24f)
                    color = android.graphics.Color.rgb(107, 114, 128)
                }

                // White keys
                whiteMidis.forEachIndexed { idx, midi ->
                    val x = idx * whiteW
                    val isRh = midi in activeRhMidis
                    val isLh = midi in activeLhMidis
                    val brush = when {
                        isRh -> Brush.verticalGradient(listOf(Color(0xFFDDD6FE), Color(0xFF8B5CF6)))
                        isLh -> Brush.verticalGradient(listOf(Color(0xFFA7F3D0), Color(0xFF10B981)))
                        else -> Brush.verticalGradient(listOf(Color.White, Color(0xFFF3F4F6)))
                    }
                    drawRoundRect(brush = brush, topLeft = Offset(x, 0f), size = Size(whiteW - 1f, h), cornerRadius = CornerRadius(4f, 4f))
                    drawRoundRect(
                        color = when {
                            isRh -> Color(0xFF6D28D9)
                            isLh -> Color(0xFF047857)
                            else -> Color(0xFFD1D5DB)
                        },
                        topLeft = Offset(x, 0f),
                        size = Size(whiteW - 1f, h),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = if (isRh || isLh) 2.2f else 1f)
                    )
                    val finger = if (isRh) rhFingerMap[midi] else if (isLh) lhFingerMap[midi] else null
                    if (finger != null) {
                        fingerPaint.color = android.graphics.Color.WHITE
                        drawContext.canvas.nativeCanvas.drawText("$finger", x + whiteW / 2f, h - 18f, fingerPaint)
                    } else if (midi % 12 == 0) {
                        val oct = (midi / 12) - 1
                        drawContext.canvas.nativeCanvas.drawText("C$oct", x + whiteW / 2f, h - 14f, cLabelPaint)
                    }
                }

                // Black keys
                whiteMidis.forEachIndexed { idx, midi ->
                    val nextMidi = midi + 1
                    if (nextMidi <= endMidi && (nextMidi % 12) !in whiteNotes) {
                        val bx = (idx + 1) * whiteW - blackW / 2f
                        val isRh = nextMidi in activeRhMidis
                        val isLh = nextMidi in activeLhMidis
                        val brush = when {
                            isRh -> Brush.verticalGradient(listOf(Color(0xFFA78BFA), Color(0xFF6D28D9)))
                            isLh -> Brush.verticalGradient(listOf(Color(0xFF6EE7B7), Color(0xFF059669)))
                            else -> Brush.verticalGradient(listOf(Color(0xFF374151), Color(0xFF111827)))
                        }
                        drawRoundRect(brush = brush, topLeft = Offset(bx, 0f), size = Size(blackW, blackH), cornerRadius = CornerRadius(5f, 5f))
                        val finger = if (isRh) rhFingerMap[nextMidi] else if (isLh) lhFingerMap[nextMidi] else null
                        if (finger != null) {
                            fingerPaint.color = android.graphics.Color.WHITE
                            drawContext.canvas.nativeCanvas.drawText("$finger", bx + blackW / 2f, blackH - 12f, fingerPaint)
                        }
                    }
                }
            }
        }
    }
}

private fun formatMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}
