package com.example.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import java.util.UUID

data class BeatLaneSpec(
    val id: String,
    val label: String,
    val midi: Int,
    val colorArgb: Long,
    val isBass: Boolean = false
)

enum class BeatGenrePreset(
    val label: String,
    val defaultBpm: Int,
    val defaultSwing: Float,
    val kit: StudioInstrumentType,
    val rows: List<Pair<String, List<Int>>>
) {
    HIP_HOP(
        "Hip-hop", 92, 0.14f, StudioInstrumentType.ELECTRONIC_DRUMS,
        listOf(
            "kick" to listOf(0, 7, 10),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "clap" to listOf(4, 12),
            "bass" to listOf(0, 7, 10, 14)
        )
    ),
    TRAP(
        "Trap", 140, 0.0f, StudioInstrumentType.ELECTRONIC_DRUMS,
        listOf(
            "kick" to listOf(0, 6, 10),
            "snare" to listOf(8),
            "hat" to listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            "open" to listOf(4, 12),
            "clap" to listOf(8),
            "bass" to listOf(0, 6, 10, 13)
        )
    ),
    POP(
        "Pop", 118, 0.0f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 4, 8, 12),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "clap" to listOf(12),
            "bass" to listOf(0, 3, 8, 11, 14)
        )
    ),
    BALLAD(
        "Ballad", 74, 0.04f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 10),
            "rim" to listOf(4, 12),
            "hat" to listOf(0, 4, 8, 12),
            "bass" to listOf(0, 8)
        )
    ),
    ROCK(
        "Rock", 124, 0.0f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 6, 8, 10),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "open" to listOf(14),
            "bass" to listOf(0, 2, 4, 6, 8, 10, 12, 14)
        )
    ),
    EDM(
        "EDM", 128, 0.0f, StudioInstrumentType.ELECTRONIC_DRUMS,
        listOf(
            "kick" to listOf(0, 4, 8, 12),
            "clap" to listOf(4, 12),
            "hat" to listOf(2, 6, 10, 14),
            "open" to listOf(2, 6, 10, 14),
            "bass" to listOf(1, 2, 5, 6, 9, 10, 13, 14)
        )
    ),
    HOUSE(
        "House", 122, 0.08f, StudioInstrumentType.ELECTRONIC_DRUMS,
        listOf(
            "kick" to listOf(0, 4, 8, 12),
            "clap" to listOf(4, 12),
            "open" to listOf(2, 6, 10, 14),
            "hat" to listOf(0, 3, 6, 8, 11, 14),
            "bass" to listOf(0, 3, 6, 10, 14)
        )
    ),
    RNB(
        "R&B", 88, 0.16f, StudioInstrumentType.ELECTRONIC_DRUMS,
        listOf(
            "kick" to listOf(0, 7, 10),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "rim" to listOf(9, 15),
            "bass" to listOf(0, 7, 12)
        )
    ),
    JAZZ(
        "Jazz", 126, 0.30f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 8),
            "rim" to listOf(4, 12),
            "hat" to listOf(0, 3, 4, 7, 8, 11, 12, 15),
            "open" to listOf(4, 12),
            "bass" to listOf(0, 4, 8, 12)
        )
    ),
    LOFI(
        "Lo-fi", 78, 0.22f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 7, 10),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "rim" to listOf(14),
            "bass" to listOf(0, 10)
        )
    )
}

private val BEAT_LANES = listOf(
    BeatLaneSpec("kick", "Kick", 36, 0xFF6B58C2L),
    BeatLaneSpec("snare", "Snare", 38, 0xFFA6823AL),
    BeatLaneSpec("clap", "Clap", 39, 0xFFEF6C6CL),
    BeatLaneSpec("rim", "Rim / Perc", 37, 0xFF56D89BL),
    BeatLaneSpec("hat", "Closed HH", 42, 0xFF6BA6FFL),
    BeatLaneSpec("open", "Open HH", 46, 0xFF64D2D6L),
    BeatLaneSpec("bass", "Bass", 36, 0xFF8370D4L, isBass = true)
)

/**
 * Responsive 16-step / 32-step Beat Maker & Drum Machine with 10 genre presets,
 * per-step velocity levels (0 = off, 1 = ghost, 2 = normal, 3 = accent),
 * swing control, BPM stepper, duplicate 16->32, clear, live playback preview via [StudioSynthEngine],
 * and one-click editable MIDI clip insertion into the DAW timeline.
 */
@Composable
fun BeatMakerPanel(
    project: StudioProject,
    synthEngine: StudioSynthEngine,
    onBpmChange: (Int) -> Unit,
    onInsertPatternIntoTracks: (StudioInstrumentType, List<StudioMidiNote>, List<StudioMidiNote>, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var selectedGenre by remember { mutableStateOf(BeatGenrePreset.HIP_HOP) }
    var swing by remember { mutableFloatStateOf(selectedGenre.defaultSwing) }
    var stepCount by remember { mutableIntStateOf(16) }
    // IntArray of velocities: 0 = off, 60 = ghost, 94 = normal, 120 = accent
    var pattern by remember { mutableStateOf(buildGenreVelocityMap(BeatGenrePreset.HIP_HOP, 32)) }
    var accentEditMode by remember { mutableStateOf(false) }
    var isSequencerPlaying by remember { mutableStateOf(false) }
    var activeStep by remember { mutableIntStateOf(-1) }
    var bassRootMidi by remember { mutableIntStateOf(36) } // C2

    LaunchedEffect(isSequencerPlaying, project.bpm, swing, selectedGenre, bassRootMidi, stepCount) {
        if (!isSequencerPlaying) {
            activeStep = -1
            return@LaunchedEffect
        }
        synthEngine.start()
        var step = 0
        while (isSequencerPlaying) {
            val s = step % stepCount
            activeStep = s
            BEAT_LANES.forEach { lane ->
                val vel = pattern[lane.id]?.getOrNull(s) ?: 0
                if (vel > 0) {
                    val vid = "bm_${lane.id}_$s"
                    val midi = if (lane.isBass) bassRootMidi else lane.midi
                    val inst = if (lane.isBass) StudioInstrumentType.SUB_BASS else selectedGenre.kit
                    synthEngine.noteOn(vid, "beat_preview", inst, midi, vel)
                }
            }
            val baseStepMs = (60_000.0 / project.bpm.coerceIn(50, 220)) / 4.0
            val delayMs = if (s % 2 == 0) baseStepMs * (1.0 + swing * 0.45) else baseStepMs * (1.0 - swing * 0.45)
            delay(delayMs.toLong().coerceAtLeast(35L))
            BEAT_LANES.forEach { lane ->
                if (lane.isBass) synthEngine.noteOff("bm_${lane.id}_$s")
            }
            step = (step + 1) % stepCount
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Responsive Header + Transport Card (never wraps awkwardly on 360dp phones!)
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Beat Maker · $stepCount-Step Sequencer",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${selectedGenre.label} · ${project.bpm} BPM · Swing ${(swing * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Full-width action buttons row (zero narrow-phone clipping!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { isSequencerPlaying = !isSequencerPlaying },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isSequencerPlaying) c.errorSurface else c.primaryContainer,
                            contentColor = if (isSequencerPlaying) c.error else c.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("beat_maker_play_button")
                    ) {
                        Icon(
                            if (isSequencerPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSequencerPlaying) "Dừng" else "Nghe thử", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val drumNotes = ArrayList<StudioMidiNote>()
                            val bassNotes = ArrayList<StudioMidiNote>()
                            BEAT_LANES.forEach { lane ->
                                val arr = pattern[lane.id] ?: return@forEach
                                for (idx in 0 until stepCount) {
                                    val vel = arr.getOrNull(idx) ?: 0
                                    if (vel <= 0) continue
                                    val offsetBeat = idx * 0.25 + (if (idx % 2 == 1) swing * 0.08 else 0.0)
                                    val note = StudioMidiNote(
                                        id = UUID.randomUUID().toString(),
                                        midi = if (lane.isBass) bassRootMidi else lane.midi,
                                        startBeat = offsetBeat,
                                        durationBeats = if (lane.isBass) 0.35 else 0.20,
                                        velocity = vel
                                    )
                                    if (lane.isBass) bassNotes.add(note) else drumNotes.add(note)
                                }
                            }
                            onInsertPatternIntoTracks(selectedGenre.kit, drumNotes, bassNotes, "${selectedGenre.label} $stepCount-Step")
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("beat_maker_insert_button")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Chèn Track", maxLines = 1, softWrap = false)
                    }
                }

                // 10 Genre Presets (clean horizontal strip)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BeatGenrePreset.entries.forEach { preset ->
                        val selected = selectedGenre == preset
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedGenre = preset
                                swing = preset.defaultSwing
                                onBpmChange(preset.defaultBpm)
                                pattern = buildGenreVelocityMap(preset, 32)
                            },
                            label = { Text(preset.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.primaryContainer,
                                selectedLabelColor = c.onPrimaryContainer
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("beat_genre_${preset.name.lowercase()}")
                        )
                    }
                }

                // Controls strip: 16/32 toggle, Duplicate 16->32, Velocity mode, BPM -/+, Bass Root, Clear
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = stepCount == 16,
                        onClick = { stepCount = 16 },
                        label = { Text("16 bước", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("beat_steps_16")
                    )
                    FilterChip(
                        selected = stepCount == 32,
                        onClick = { stepCount = 32 },
                        label = { Text("32 bước", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("beat_steps_32")
                    )
                    OutlinedButton(
                        onClick = {
                            val next = pattern.toMutableMap()
                            BEAT_LANES.forEach { lane ->
                                val arr = (next[lane.id] ?: IntArray(32)).copyOf(32)
                                for (i in 0 until 16) arr[i + 16] = arr[i]
                                next[lane.id] = arr
                            }
                            pattern = next
                            stepCount = 32
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("beat_duplicate_16_32")
                    ) {
                        Text("Nhân đôi 16→32", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                    FilterChip(
                        selected = accentEditMode,
                        onClick = { accentEditMode = !accentEditMode },
                        label = { Text(if (accentEditMode) "Lực: Xoay vòng" else "Lực: Bật/Tắt", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    Surface(
                        color = c.surfaceElevated,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { onBpmChange((project.bpm - 4).coerceAtLeast(50)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("−", fontWeight = FontWeight.Bold, color = c.textPrimary)
                            }
                            Text("${project.bpm} BPM", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            IconButton(
                                onClick = { onBpmChange((project.bpm + 4).coerceAtMost(220)) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("+", fontWeight = FontWeight.Bold, color = c.textPrimary)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            bassRootMidi = when (bassRootMidi) {
                                36 -> 38 // D2
                                38 -> 41 // F2
                                41 -> 43 // G2
                                43 -> 33 // A1
                                else -> 36
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        val rootName = when (bassRootMidi) {
                            33 -> "Bass A1"
                            38 -> "Bass D2"
                            41 -> "Bass F2"
                            43 -> "Bass G2"
                            else -> "Bass C2"
                        }
                        Text(rootName, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = {
                            pattern = BEAT_LANES.associate { it.id to IntArray(32) }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("beat_clear_button")
                    ) {
                        Text("Xoá", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                }

                // Swing slider
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Swing ${(swing * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        modifier = Modifier.width(68.dp),
                        maxLines = 1
                    )
                    Slider(
                        value = swing,
                        onValueChange = { swing = it },
                        valueRange = 0f..0.45f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Scrollable 16 / 32-Step Matrix Grid (pinned lane labels + crisp wide step pads!)
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                // Pinned left lane labels column so narrow phones always see instrument names
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.width(78.dp).padding(end = 6.dp)
                ) {
                    Box(modifier = Modifier.height(18.dp), contentAlignment = Alignment.CenterStart) {
                        Text("TRỐNG", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = c.textMuted, maxLines = 1)
                    }
                    BEAT_LANES.forEach { lane ->
                        Box(
                            modifier = Modifier.height(44.dp).fillMaxWidth(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = lane.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Horizontally scrollable step grid
                Column(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (s in 0 until stepCount) {
                            val isBeatHead = s % 4 == 0
                            Box(
                                modifier = Modifier.width(42.dp).height(18.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${s + 1}",
                                    fontSize = 10.sp,
                                    fontWeight = if (isBeatHead || s == activeStep) FontWeight.Bold else FontWeight.Normal,
                                    color = if (s == activeStep) c.primary else if (isBeatHead) c.textPrimary else c.textMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    BEAT_LANES.forEach { lane ->
                        val accent = Color(lane.colorArgb)
                        val rowSteps = pattern[lane.id] ?: IntArray(32)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (s in 0 until stepCount) {
                                val vel = rowSteps.getOrElse(s) { 0 }
                                val active = vel > 0
                                val isCurrent = s == activeStep
                                val beatShade = if ((s / 4) % 2 == 0) c.surfaceElevated else c.surfaceHighest
                                val alpha = when {
                                    vel >= 115 -> 1.0f
                                    vel >= 85 -> 0.78f
                                    vel > 0 -> 0.45f
                                    else -> 1.0f
                                }
                                Surface(
                                    color = when {
                                        active && isCurrent -> accent
                                        active -> accent.copy(alpha = alpha)
                                        isCurrent -> c.primaryContainer
                                        else -> beatShade
                                    },
                                    border = BorderStroke(
                                        width = if (isCurrent) 1.8.dp else 0.8.dp,
                                        color = if (isCurrent) c.primary else if (active) accent else c.border
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(width = 42.dp, height = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            synthEngine.start()
                                            val copy = pattern.toMutableMap()
                                            val arr = (copy[lane.id] ?: IntArray(32)).copyOf(32)
                                            val nextVel = if (accentEditMode) {
                                                when {
                                                    arr[s] == 0 -> 62
                                                    arr[s] < 85 -> 96
                                                    arr[s] < 115 -> 122
                                                    else -> 0
                                                }
                                            } else {
                                                if (arr[s] > 0) 0 else if (s % 4 == 0) 118 else 94
                                            }
                                            arr[s] = nextVel
                                            copy[lane.id] = arr
                                            pattern = copy
                                            if (nextVel > 0) {
                                                val midi = if (lane.isBass) bassRootMidi else lane.midi
                                                val inst = if (lane.isBass) StudioInstrumentType.SUB_BASS else selectedGenre.kit
                                                synthEngine.noteOn("bm_tap_${lane.id}", "beat_preview", inst, midi, nextVel)
                                            }
                                        }
                                ) {
                                    if (active) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                                            val barFrac = (vel / 127f).coerceIn(0.25f, 1f)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .fillMaxHeight(barFrac * 0.22f)
                                                    .background(Color.White.copy(alpha = 0.55f))
                                            )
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

private fun buildGenreVelocityMap(preset: BeatGenrePreset, totalSteps: Int): Map<String, IntArray> {
    val map = BEAT_LANES.associate { it.id to IntArray(totalSteps) }
    preset.rows.forEach { (laneId, indices) ->
        val arr = map[laneId] ?: return@forEach
        indices.forEach { idx ->
            if (idx in 0 until 16) {
                val vel = if (idx % 4 == 0) 116 else 92
                arr[idx] = vel
                if (idx + 16 < totalSteps) arr[idx + 16] = vel
            }
        }
    }
    return map
}
