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
        "Jazz", 136, 0.28f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 10),
            "rim" to listOf(6, 14),
            "hat" to listOf(0, 4, 6, 8, 12, 14),
            "bass" to listOf(0, 4, 8, 12)
        )
    ),
    LOFI(
        "Lo-fi", 78, 0.20f, StudioInstrumentType.DRUM_KIT,
        listOf(
            "kick" to listOf(0, 10),
            "snare" to listOf(4, 12),
            "hat" to listOf(0, 2, 4, 6, 8, 10, 12, 14),
            "bass" to listOf(0, 6, 12)
        )
    )
}

private val BEAT_LANES = listOf(
    BeatLaneSpec("kick", "Kick", 36, 0xFF6B58C2L),
    BeatLaneSpec("snare", "Snare", 38, 0xFFA6823AL),
    BeatLaneSpec("clap", "Clap", 39, 0xFFEF6C6CL),
    BeatLaneSpec("rim", "Rim", 37, 0xFF56D89BL),
    BeatLaneSpec("hat", "Hi-hat", 42, 0xFF6BA6FFL),
    BeatLaneSpec("open", "Open H", 46, 0xFF64D2D6L),
    BeatLaneSpec("bass", "Bass C2", 36, 0xFF8370D4L, isBass = true)
)

/**
 * Interactive 16-step Beat Maker & Drum Machine with 10 genre presets, swing control,
 * real-time audio synthesis via [StudioSynthEngine], and direct MIDI clip insertion into the DAW timeline.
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
    var pattern by remember {
        mutableStateOf(buildGenrePatternMap(BeatGenrePreset.HIP_HOP))
    }
    var isSequencerPlaying by remember { mutableStateOf(false) }
    var activeStep by remember { mutableIntStateOf(-1) }
    var bassRootMidi by remember { mutableIntStateOf(36) } // C2

    LaunchedEffect(isSequencerPlaying, project.bpm, swing, selectedGenre, bassRootMidi) {
        if (!isSequencerPlaying) {
            activeStep = -1
            return@LaunchedEffect
        }
        var step = 0
        while (isSequencerPlaying) {
            activeStep = step
            BEAT_LANES.forEach { lane ->
                val on = pattern[lane.id]?.getOrNull(step) == true
                if (on) {
                    val vid = "bm_${lane.id}_$step"
                    val midi = if (lane.isBass) bassRootMidi else lane.midi
                    val inst = if (lane.isBass) StudioInstrumentType.SUB_BASS else selectedGenre.kit
                    synthEngine.noteOn(vid, "beat_preview", inst, midi, if (step % 4 == 0) 112 else 92)
                }
            }
            val baseStepMs = (60_000.0 / project.bpm.coerceIn(50, 220)) / 4.0
            val delayMs = if (step % 2 == 0) baseStepMs * (1.0 + swing * 0.45) else baseStepMs * (1.0 - swing * 0.45)
            delay(delayMs.toLong().coerceAtLeast(35L))
            BEAT_LANES.forEach { lane ->
                if (lane.isBass) synthEngine.noteOff("bm_${lane.id}_$step")
            }
            step = (step + 1) % 16
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Transport
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Beat Maker · 16-Step Sequencer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        Text(
                            text = "${selectedGenre.label} · ${project.bpm} BPM · Swing ${(swing * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textSecondary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = { isSequencerPlaying = !isSequencerPlaying },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isSequencerPlaying) c.errorSurface else c.primaryContainer,
                                contentColor = if (isSequencerPlaying) c.error else c.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("beat_maker_play_button")
                        ) {
                            Icon(
                                if (isSequencerPlaying) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isSequencerPlaying) "Dừng" else "Nghe thử")
                        }
                        Button(
                            onClick = {
                                val drumNotes = ArrayList<StudioMidiNote>()
                                val bassNotes = ArrayList<StudioMidiNote>()
                                BEAT_LANES.forEach { lane ->
                                    val steps = pattern[lane.id] ?: return@forEach
                                    steps.forEachIndexed { idx, active ->
                                        if (!active) return@forEachIndexed
                                        val offsetBeat = idx * 0.25 + (if (idx % 2 == 1) swing * 0.08 else 0.0)
                                        val note = StudioMidiNote(
                                            id = UUID.randomUUID().toString(),
                                            midi = if (lane.isBass) bassRootMidi else lane.midi,
                                            startBeat = offsetBeat,
                                            durationBeats = if (lane.isBass) 0.35 else 0.20,
                                            velocity = if (idx % 4 == 0) 114 else 94
                                        )
                                        if (lane.isBass) bassNotes.add(note) else drumNotes.add(note)
                                    }
                                }
                                onInsertPatternIntoTracks(selectedGenre.kit, drumNotes, bassNotes, "${selectedGenre.label} Beat")
                            },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("beat_maker_insert_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Chèn Track")
                        }
                    }
                }

                // 10 Genre Presets
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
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
                                pattern = buildGenrePatternMap(preset)
                            },
                            label = { Text(preset.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.primaryContainer,
                                selectedLabelColor = c.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("beat_genre_${preset.name.lowercase()}")
                        )
                    }
                }

                // Swing + Clear + Bass Root
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Swing (${(swing * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                        Slider(
                            value = swing,
                            onValueChange = { swing = it },
                            valueRange = 0f..0.45f
                        )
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
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        val rootName = when (bassRootMidi) {
                            33 -> "Bass A1"
                            38 -> "Bass D2"
                            41 -> "Bass F2"
                            43 -> "Bass G2"
                            else -> "Bass C2"
                        }
                        Text(rootName, style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = {
                            pattern = BEAT_LANES.associate { it.id to BooleanArray(16) { false } }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Xoá", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // 16-Step Matrix Grid
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Step numbers header
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Spacer(Modifier.width(72.dp))
                    for (s in 0 until 16) {
                        val isBeatHead = s % 4 == 0
                        Box(
                            modifier = Modifier.width(34.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${s + 1}",
                                fontSize = 10.sp,
                                fontWeight = if (isBeatHead || s == activeStep) FontWeight.Bold else FontWeight.Normal,
                                color = if (s == activeStep) c.primary else if (isBeatHead) c.textPrimary else c.textMuted
                            )
                        }
                    }
                }

                BEAT_LANES.forEach { lane ->
                    val accent = Color(lane.colorArgb)
                    val rowSteps = pattern[lane.id] ?: BooleanArray(16)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = lane.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(72.dp)
                        )
                        for (s in 0 until 16) {
                            val active = rowSteps[s]
                            val isCurrent = s == activeStep
                            val beatShade = if ((s / 4) % 2 == 0) c.surfaceElevated else c.surfaceHighest
                            Surface(
                                color = when {
                                    active && isCurrent -> accent
                                    active -> accent.copy(alpha = 0.85f)
                                    isCurrent -> c.primaryContainer
                                    else -> beatShade
                                },
                                border = BorderStroke(
                                    width = if (isCurrent) 1.5.dp else 0.7.dp,
                                    color = if (isCurrent) c.primary else if (active) accent else c.border
                                ),
                                shape = RoundedCornerShape(7.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(width = 34.dp, height = 38.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .clickable {
                                        val copy = pattern.toMutableMap()
                                        val arr = (copy[lane.id] ?: BooleanArray(16)).copyOf()
                                        arr[s] = !arr[s]
                                        copy[lane.id] = arr
                                        pattern = copy
                                        if (arr[s]) {
                                            val midi = if (lane.isBass) bassRootMidi else lane.midi
                                            val inst = if (lane.isBass) StudioInstrumentType.SUB_BASS else selectedGenre.kit
                                            synthEngine.noteOn("bm_tap_${lane.id}", "beat_preview", inst, midi, 108)
                                        }
                                    }
                            ) {}
                        }
                    }
                }
            }
        }
    }
}

private fun buildGenrePatternMap(preset: BeatGenrePreset): Map<String, BooleanArray> {
    val map = BEAT_LANES.associate { it.id to BooleanArray(16) { false } }
    preset.rows.forEach { (laneId, indices) ->
        val arr = map[laneId] ?: return@forEach
        indices.forEach { idx ->
            if (idx in 0 until 16) arr[idx] = true
        }
    }
    return map
}
