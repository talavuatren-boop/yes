package com.example.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTokens
import com.example.ui.theme.StudioTheme
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Timeline-based Multi-Track Arrangement Editor supporting:
 * - Add / Rename / Recolor / Mute / Solo / Delete tracks
 * - Add MIDI / Move / Resize / Duplicate / Split / Delete clips
 * - Loop region indicator & playhead scrub
 */
@Composable
fun ArrangementTimeline(
    project: StudioProject,
    selectedTrackId: String?,
    selectedClipId: String?,
    currentPlayheadBeat: Double,
    onSelectTrack: (String) -> Unit,
    onSelectClip: (String, String) -> Unit,
    onOpenClipInPianoRoll: (String, String) -> Unit,
    onAddTrack: (StudioInstrumentType) -> Unit,
    onUpdateTrack: (String, (StudioTrack) -> StudioTrack) -> Unit,
    onDeleteTrack: (String) -> Unit,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val density = LocalDensity.current
    val beatWidthDp = 34.dp
    val beatWidthPx = with(density) { beatWidthDp.toPx() }
    val totalBeats = (project.totalBars * project.timeSigNumerator).coerceAtLeast(16)
    val hScroll = rememberScrollState()

    var showAddTrackDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<StudioTrack?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        // Compact Clip & Track toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            StudioPrimaryButton(
                text = "+ Track",
                onClick = { showAddTrackDialog = true },
                modifier = Modifier.testTag("studio_add_track_button")
            )
            val selTrack = project.tracks.firstOrNull { it.id == selectedTrackId }
            val selClip = selTrack?.clips?.firstOrNull { it.id == selectedClipId }
            OutlinedButton(
                onClick = {
                    val t = selTrack ?: return@OutlinedButton
                    val startBeat = ((currentPlayheadBeat / 4.0).toInt() * 4.0)
                    val newClip = StudioClip(
                        name = "${t.instrument.shortName} Clip",
                        startBeat = startBeat,
                        lengthBeats = 4.0
                    )
                    onUpdateTrack(t.id) { it.copy(clips = it.clips + newClip) }
                    onSelectClip(t.id, newClip.id)
                },
                enabled = selTrack != null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                shape = StudioTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("+ Clip", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = {
                    val t = selTrack ?: return@OutlinedButton
                    val cl = selClip ?: return@OutlinedButton
                    onOpenClipInPianoRoll(t.id, cl.id)
                },
                enabled = selClip != null && selClip.kind == StudioClipKind.MIDI,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                shape = StudioTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("studio_open_clip_pianoroll")
            ) {
                Text("Sửa nốt", style = MaterialTheme.typography.labelMedium, color = c.secondary)
            }
            IconButton(
                onClick = {
                    val t = selTrack ?: return@IconButton
                    val cl = selClip ?: return@IconButton
                    val copy = cl.copy(id = UUID.randomUUID().toString(), name = "${cl.name} (2)", startBeat = cl.startBeat + cl.lengthBeats)
                    onUpdateTrack(t.id) { it.copy(clips = it.clips + copy) }
                    onSelectClip(t.id, copy.id)
                },
                enabled = selClip != null
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Nhân đôi clip", tint = if (selClip != null) c.textPrimary else c.textMuted, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = {
                    val t = selTrack ?: return@IconButton
                    val cl = selClip ?: return@IconButton
                    val mid = cl.lengthBeats / 2.0
                    if (mid >= 1.0) {
                        val first = cl.copy(lengthBeats = mid, notes = cl.notes.filter { it.startBeat < mid })
                        val second = cl.copy(
                            id = UUID.randomUUID().toString(),
                            name = "${cl.name} B",
                            startBeat = cl.startBeat + mid,
                            lengthBeats = mid,
                            notes = cl.notes.filter { it.startBeat >= mid }.map { it.copy(id = UUID.randomUUID().toString(), startBeat = it.startBeat - mid) }
                        )
                        onUpdateTrack(t.id) { it.copy(clips = it.clips.flatMap { x -> if (x.id == cl.id) listOf(first, second) else listOf(x) }) }
                    }
                },
                enabled = selClip != null && selClip.lengthBeats >= 2.0
            ) {
                Icon(Icons.Outlined.ContentCut, contentDescription = "Cắt đôi clip", tint = if (selClip != null && selClip.lengthBeats >= 2.0) c.textPrimary else c.textMuted, modifier = Modifier.size(18.dp))
            }
            IconButton(
                onClick = {
                    val t = selTrack ?: return@IconButton
                    val cl = selClip ?: return@IconButton
                    onUpdateTrack(t.id) { it.copy(clips = it.clips.filterNot { x -> x.id == cl.id }) }
                },
                enabled = selClip != null
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Xoá clip", tint = if (selClip != null) c.error else c.textMuted, modifier = Modifier.size(18.dp))
            }
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)

        // Bar ruler header
        Row(modifier = Modifier.fillMaxWidth().height(30.dp).background(c.surfaceElevated)) {
            Box(
                modifier = Modifier.width(126.dp).fillMaxHeight().background(c.surface).padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text("${project.tracks.size} TRACKS", style = MaterialTheme.typography.labelSmall, color = c.secondary)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(hScroll)
                    .clickable { /* scrub handled per bar */ }
            ) {
                for (bar in 0 until project.totalBars) {
                    val barStartBeat = bar * project.timeSigNumerator.toDouble()
                    val inLoop = project.loopEnabled && barStartBeat >= project.loopStartBeat && barStartBeat < project.loopEndBeat
                    Box(
                        modifier = Modifier
                            .width(beatWidthDp * project.timeSigNumerator)
                            .fillMaxHeight()
                            .background(if (inLoop) c.secondaryContainer.copy(alpha = 0.45f) else Color.Transparent)
                            .clickable { onSeek(barStartBeat) }
                            .padding(start = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("${bar + 1}", style = MaterialTheme.typography.labelSmall, color = if (inLoop) c.secondary else c.textMuted)
                    }
                }
            }
        }

        // Scrollable Track Rows
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            if (project.tracks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "No Tracks Yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                        Text(
                            text = "Tap + Track to add guitar, piano, violin, bass, vocals, or drums.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary
                        )
                        StudioPrimaryButton(
                            text = "+ Add First Track",
                            onClick = { showAddTrackDialog = true },
                            modifier = Modifier.testTag("studio_empty_add_track")
                        )
                    }
                }
            }
            project.tracks.forEach { track ->
                val isSelectedTrack = track.id == selectedTrackId
                val trackCol = Color(track.colorArgb)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .background(if (isSelectedTrack) c.surfaceElevated.copy(alpha = 0.7f) else c.bg)
                        .clickable { onSelectTrack(track.id) }
                ) {
                    // Left Track Header Column
                    Surface(
                        color = if (isSelectedTrack) c.surfaceElevated else c.surface,
                        border = BorderStroke(0.6.dp, if (isSelectedTrack) trackCol else c.border),
                        modifier = Modifier.width(126.dp).fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.fillMaxWidth().clickable { renameTarget = track }
                            ) {
                                Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(trackCol))
                                Text(
                                    text = track.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (track.muted) c.errorSurface else c.bg,
                                    shape = StudioTokens.BadgeShape,
                                    onClick = { onUpdateTrack(track.id) { it.copy(muted = !it.muted) } }
                                ) {
                                    Text(
                                        "M",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (track.muted) c.error else c.textMuted,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                                Surface(
                                    color = if (track.solo) c.secondaryContainer else c.bg,
                                    shape = StudioTokens.BadgeShape,
                                    onClick = { onUpdateTrack(track.id) { it.copy(solo = !it.solo) } }
                                ) {
                                    Text(
                                        "S",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (track.solo) c.secondary else c.textMuted,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                                Text(
                                    track.instrument.shortName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Right Scrollable Clip Lane
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(hScroll)
                            .width(beatWidthDp * totalBeats)
                    ) {
                        track.clips.forEach { clip ->
                            val isSelClip = clip.id == selectedClipId
                            val startX = beatWidthDp * clip.startBeat.toFloat()
                            val clipW = (beatWidthDp * clip.lengthBeats.toFloat()).coerceAtLeast(36.dp)
                            Surface(
                                color = trackCol.copy(alpha = if (isSelClip) 0.42f else 0.24f),
                                border = BorderStroke(if (isSelClip) 1.5.dp else 0.9.dp, if (isSelClip) Color.White else trackCol),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .offset(x = startX, y = 6.dp)
                                    .width(clipW)
                                    .height(62.dp)
                                    .clickable {
                                        onSelectClip(track.id, clip.id)
                                    }
                                    .pointerInput(clip.id) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val deltaBeats = dragAmount.x / beatWidthPx
                                            val snapped = ((clip.startBeat + deltaBeats).coerceAtLeast(0.0) * 2.0).roundToInt() / 2.0
                                            onUpdateTrack(track.id) { t ->
                                                t.copy(clips = t.clips.map { if (it.id == clip.id) it.copy(startBeat = snapped) else it })
                                            }
                                        }
                                    }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = clip.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (clip.kind == StudioClipKind.MIDI) "${clip.notes.size} notes · ${clip.lengthBeats}b" else "Audio · ${clip.audioFileName ?: "clip"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Playhead bar
                        val px = beatWidthDp * currentPlayheadBeat.toFloat()
                        Box(
                            modifier = Modifier
                                .offset(x = px)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(c.secondary)
                        )
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = c.border.copy(alpha = 0.5f))
            }
        }
    }

    if (showAddTrackDialog) {
        AlertDialog(
            onDismissRequest = { showAddTrackDialog = false },
            containerColor = c.surface,
            title = { Text("Add Virtual Instrument Track") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StudioInstrumentType.entries.forEach { inst ->
                        Surface(
                            color = c.surfaceElevated,
                            border = BorderStroke(0.7.dp, c.border),
                            shape = StudioTokens.ControlShape,
                            onClick = {
                                onAddTrack(inst)
                                showAddTrackDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(inst.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                Text("${inst.category} · ${inst.engineLabel}", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAddTrackDialog = false }) { Text("Close") } }
        )
    }

    renameTarget?.let { target ->
        var nameDraft by remember(target.id) { mutableStateOf(target.name) }
        var colorIdx by remember(target.id) { mutableIntStateOf(StudioTrackColors.palette.indexOf(target.colorArgb).coerceAtLeast(0)) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = c.surface,
            title = { Text("Track Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Track Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioTrackColors.palette.forEachIndexed { idx, argb ->
                            Surface(
                                color = Color(argb),
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(if (idx == colorIdx) 2.dp else 0.dp, Color.White),
                                onClick = { colorIdx = idx },
                                modifier = Modifier.size(32.dp)
                            ) {}
                        }
                    }
                    TextButton(onClick = { onDeleteTrack(target.id); renameTarget = null }) {
                        Text("Delete Track", color = c.error)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateTrack(target.id) {
                        it.copy(name = nameDraft.ifBlank { it.name }, colorArgb = StudioTrackColors.palette[colorIdx])
                    }
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }
}
