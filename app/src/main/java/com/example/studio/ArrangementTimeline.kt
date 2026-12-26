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

/**
 * Timeline-based Multi-Track Arrangement Editor supporting:
 * - Add (with search/category filter) / Rename / Recolor / Duplicate / Mute / Solo / Delete tracks
 * - Add MIDI / Move / Independent LEFT & RIGHT Edge Resize / Duplicate / Split / Delete clips
 * - Horizontal timeline zoom, loop region indicator & playhead scrub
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
    var timelineZoom by remember { mutableFloatStateOf(1.0f) }
    val beatWidthDp = 38.dp * timelineZoom
    val beatWidthPx = with(density) { beatWidthDp.toPx() }
    val totalBeats = (project.totalBars * project.timeSigNumerator).coerceAtLeast(16)
    val hScroll = rememberScrollState()

    var showAddTrackDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<StudioTrack?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        // Clean Context-Aware Clip & Track toolbar (no clipped disabled clutter!)
        val selTrack = project.tracks.firstOrNull { it.id == selectedTrackId }
        val selClip = selTrack?.clips?.firstOrNull { it.id == selectedClipId }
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
            if (selTrack != null) {
                OutlinedButton(
                    onClick = {
                        val startBeat = ((currentPlayheadBeat / 4.0).toInt() * 4.0)
                        val newClip = StudioClip(
                            name = "${selTrack.instrument.shortName} Clip",
                            startBeat = startBeat,
                            lengthBeats = 4.0
                        )
                        onUpdateTrack(selTrack.id) { it.copy(clips = it.clips + newClip) }
                        onSelectClip(selTrack.id, newClip.id)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    shape = StudioTokens.ControlShape,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("+ Clip", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                }
            }
            if (selTrack != null && selClip != null) {
                if (selClip.kind == StudioClipKind.MIDI) {
                    OutlinedButton(
                        onClick = { onOpenClipInPianoRoll(selTrack.id, selClip.id) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        shape = StudioTokens.ControlShape,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("studio_open_clip_pianoroll")
                    ) {
                        Text("Sửa nốt", style = MaterialTheme.typography.labelMedium, color = c.secondary, maxLines = 1, softWrap = false)
                    }
                }
                IconButton(
                    onClick = {
                        val copy = selClip.copy(id = UUID.randomUUID().toString(), name = "${selClip.name} (2)", startBeat = selClip.startBeat + selClip.lengthBeats)
                        onUpdateTrack(selTrack.id) { it.copy(clips = it.clips + copy) }
                        onSelectClip(selTrack.id, copy.id)
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Nhân đôi clip", tint = c.textPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        val mid = selClip.lengthBeats / 2.0
                        if (mid >= 1.0) {
                            val first = selClip.copy(lengthBeats = mid, notes = selClip.notes.filter { it.startBeat < mid })
                            val second = selClip.copy(
                                id = UUID.randomUUID().toString(),
                                name = "${selClip.name} B",
                                startBeat = selClip.startBeat + mid,
                                lengthBeats = mid,
                                notes = selClip.notes.filter { it.startBeat >= mid }.map { it.copy(id = UUID.randomUUID().toString(), startBeat = it.startBeat - mid) }
                            )
                            onUpdateTrack(selTrack.id) { it.copy(clips = it.clips.flatMap { x -> if (x.id == selClip.id) listOf(first, second) else listOf(x) }) }
                        }
                    },
                    enabled = selClip.lengthBeats >= 2.0,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.ContentCut, contentDescription = "Cắt đôi clip", tint = if (selClip.lengthBeats >= 2.0) c.textPrimary else c.textMuted, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        onUpdateTrack(selTrack.id) { it.copy(clips = it.clips.filterNot { x -> x.id == selClip.id }) }
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Xoá clip", tint = c.error, modifier = Modifier.size(18.dp))
                }
            }
            if (project.tracks.isNotEmpty()) {
                IconButton(
                    onClick = { timelineZoom = (timelineZoom * 0.8f).coerceAtLeast(0.55f) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("timeline_zoom_out")
                ) {
                    Icon(Icons.Outlined.ZoomOut, contentDescription = "Thu nhỏ Timeline", tint = c.textSecondary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = { timelineZoom = (timelineZoom * 1.25f).coerceAtMost(2.6f) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("timeline_zoom_in")
                ) {
                    Icon(Icons.Outlined.ZoomIn, contentDescription = "Phóng to Timeline", tint = c.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)

        // Bar ruler header (only shown when tracks exist)
        if (project.tracks.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().height(32.dp).background(c.surfaceElevated)) {
                Box(
                    modifier = Modifier.width(134.dp).fillMaxHeight().background(c.surface).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("${project.tracks.size} TRACKS", style = MaterialTheme.typography.labelSmall, color = c.secondary, maxLines = 1)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(hScroll)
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
                                .padding(start = 6.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text("${bar + 1}", style = MaterialTheme.typography.labelSmall, color = if (inLoop) c.secondary else c.textMuted, maxLines = 1)
                        }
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
                val quickStarters = listOf(
                    Triple(StudioInstrumentType.ACOUSTIC_GRAND, "Piano", Icons.Outlined.Piano),
                    Triple(StudioInstrumentType.ACOUSTIC_GUITAR, "Guitar", Icons.Outlined.MusicNote),
                    Triple(StudioInstrumentType.DRUM_KIT, "Trống", Icons.Outlined.GridView),
                    Triple(StudioInstrumentType.VOCAL_TENOR, "Vocal", Icons.Outlined.Mic),
                    Triple(StudioInstrumentType.VIOLIN, "Violin", Icons.Outlined.GraphicEq),
                    Triple(StudioInstrumentType.BASS, "Bass", Icons.Outlined.Equalizer)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LibraryMusic,
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "Bắt đầu nhanh với 1 chạm",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Chọn nhạc cụ bên dưới để tạo Track đầu tiên ngay:",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickStarters.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (inst, label, icon) ->
                                    Surface(
                                        onClick = { onAddTrack(inst) },
                                        shape = RoundedCornerShape(12.dp),
                                        color = c.surface,
                                        border = BorderStroke(1.dp, c.border),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 68.dp)
                                            .testTag("studio_quick_${inst.name.lowercase()}")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(icon, contentDescription = label, tint = c.primary, modifier = Modifier.size(22.dp))
                                            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    StudioPrimaryButton(
                        text = "+ Chọn trong kho nhạc cụ",
                        onClick = { showAddTrackDialog = true },
                        modifier = Modifier.testTag("studio_empty_add_track")
                    )
                }
            }
            project.tracks.forEach { track ->
                val isSelectedTrack = track.id == selectedTrackId
                val trackCol = Color(track.colorArgb)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(82.dp)
                        .background(if (isSelectedTrack) c.surfaceElevated.copy(alpha = 0.7f) else c.bg)
                        .clickable { onSelectTrack(track.id) }
                ) {
                    // Left Track Header Column
                    Surface(
                        color = if (isSelectedTrack) c.surfaceElevated else c.surface,
                        border = BorderStroke(0.8.dp, if (isSelectedTrack) trackCol else c.border),
                        modifier = Modifier.width(134.dp).fillMaxHeight()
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
                                Icon(Icons.Outlined.Settings, contentDescription = "Cài đặt track", tint = c.textMuted, modifier = Modifier.size(14.dp))
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (track.muted) c.errorSurface else c.bg,
                                    border = BorderStroke(0.6.dp, if (track.muted) c.error else c.border),
                                    shape = StudioTokens.BadgeShape,
                                    onClick = { onUpdateTrack(track.id) { it.copy(muted = !it.muted) } },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("M", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (track.muted) c.error else c.textMuted)
                                    }
                                }
                                Surface(
                                    color = if (track.solo) c.secondaryContainer else c.bg,
                                    border = BorderStroke(0.6.dp, if (track.solo) c.secondary else c.border),
                                    shape = StudioTokens.BadgeShape,
                                    onClick = { onUpdateTrack(track.id) { it.copy(solo = !it.solo) } },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("S", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (track.solo) c.secondary else c.textMuted)
                                    }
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

                    // Right Scrollable Clip Lane with independent Move + Left/Right Resize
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
                            val clipW = (beatWidthDp * clip.lengthBeats.toFloat()).coerceAtLeast(42.dp)
                            val latestClip by rememberUpdatedState(clip)
                            var dragOrigin by remember { mutableStateOf<StudioClip?>(null) }
                            var totalDragPx by remember { mutableFloatStateOf(0f) }

                            Box(
                                modifier = Modifier
                                    .offset(x = startX, y = 7.dp)
                                    .width(clipW)
                                    .height(68.dp)
                            ) {
                                Surface(
                                    color = trackCol.copy(alpha = if (isSelClip) 0.44f else 0.25f),
                                    border = BorderStroke(if (isSelClip) 1.8.dp else 1.dp, if (isSelClip) c.primary else trackCol),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable { onSelectClip(track.id, clip.id) }
                                        .pointerInput(clip.id, timelineZoom) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    dragOrigin = latestClip
                                                    totalDragPx = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    totalDragPx += dragAmount.x
                                                    val orig = dragOrigin ?: return@detectDragGestures
                                                    val deltaBeats = totalDragPx / beatWidthPx
                                                    val moved = StudioEditMath.moveClip(orig, orig.startBeat + deltaBeats, snapBeats = 0.5)
                                                    onUpdateTrack(track.id) { t ->
                                                        t.copy(clips = t.clips.map { if (it.id == clip.id) moved else it })
                                                    }
                                                },
                                                onDragEnd = { dragOrigin = null; totalDragPx = 0f },
                                                onDragCancel = { dragOrigin = null; totalDragPx = 0f }
                                            )
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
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
                                            text = if (clip.kind == StudioClipKind.MIDI) {
                                                "${clip.notes.size} nốt · ${"%.1f".format(clip.lengthBeats)}b"
                                            } else {
                                                "Audio · ${clip.audioFileName ?: "clip"}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Left Resize Handle (independent of note duration)
                                var leftOrigin by remember { mutableStateOf<StudioClip?>(null) }
                                var leftDragPx by remember { mutableFloatStateOf(0f) }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .width(14.dp)
                                        .fillMaxHeight()
                                        .pointerInput(clip.id, timelineZoom) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    leftOrigin = latestClip
                                                    leftDragPx = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    leftDragPx += dragAmount.x
                                                    val orig = leftOrigin ?: return@detectDragGestures
                                                    val deltaBeats = leftDragPx / beatWidthPx
                                                    val resized = StudioEditMath.resizeClipLeft(orig, orig.startBeat + deltaBeats, snapBeats = 0.5)
                                                    onUpdateTrack(track.id) { t ->
                                                        t.copy(clips = t.clips.map { if (it.id == clip.id) resized else it })
                                                    }
                                                },
                                                onDragEnd = { leftOrigin = null; leftDragPx = 0f },
                                                onDragCancel = { leftOrigin = null; leftDragPx = 0f }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (isSelClip) c.primary else trackCol.copy(alpha = 0.85f))
                                    )
                                }

                                // Right Resize Handle (independent of note duration)
                                var rightOrigin by remember { mutableStateOf<StudioClip?>(null) }
                                var rightDragPx by remember { mutableFloatStateOf(0f) }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .width(14.dp)
                                        .fillMaxHeight()
                                        .pointerInput(clip.id, timelineZoom) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    rightOrigin = latestClip
                                                    rightDragPx = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    rightDragPx += dragAmount.x
                                                    val orig = rightOrigin ?: return@detectDragGestures
                                                    val deltaBeats = rightDragPx / beatWidthPx
                                                    val resized = StudioEditMath.resizeClipRight(orig, orig.startBeat + orig.lengthBeats + deltaBeats, snapBeats = 0.5)
                                                    onUpdateTrack(track.id) { t ->
                                                        t.copy(clips = t.clips.map { if (it.id == clip.id) resized else it })
                                                    }
                                                },
                                                onDragEnd = { rightOrigin = null; rightDragPx = 0f },
                                                onDragCancel = { rightOrigin = null; rightDragPx = 0f }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (isSelClip) c.primary else trackCol.copy(alpha = 0.85f))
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
        var search by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("All") }
        val categories = remember { listOf("All") + StudioInstrumentType.entries.map { it.category }.distinct() }
        val filtered = remember(search, category) {
            val q = search.trim().lowercase()
            StudioInstrumentType.entries.filter { inst ->
                (category == "All" || inst.category == category) &&
                    (q.isEmpty() || inst.displayName.lowercase().contains(q) || inst.category.lowercase().contains(q))
            }
        }
        AlertDialog(
            onDismissRequest = { showAddTrackDialog = false },
            containerColor = c.surface,
            title = { Text("Thêm Track Nhạc cụ (${StudioInstrumentType.entries.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        placeholder = { Text("Tìm Piano, Đàn tranh, Sáo trúc...") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = category == cat,
                                onClick = { category = cat },
                                label = { Text(cat, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        filtered.forEach { inst ->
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
                                    Text("${inst.category} · ${if (inst.isSampleBacked) "Salamander Sample" else "Built-in DSP"}", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAddTrackDialog = false }) { Text("Đóng") } }
        )
    }

    renameTarget?.let { target ->
        var nameDraft by remember(target.id) { mutableStateOf(target.name) }
        var colorIdx by remember(target.id) { mutableIntStateOf(StudioTrackColors.palette.indexOf(target.colorArgb).coerceAtLeast(0)) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = c.surface,
            title = { Text("Cài đặt Track") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Tên Track") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioTrackColors.palette.forEachIndexed { idx, argb ->
                            Surface(
                                color = Color(argb),
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(if (idx == colorIdx) 2.dp else 0.dp, c.textPrimary),
                                onClick = { colorIdx = idx },
                                modifier = Modifier.minimumInteractiveComponentSize().size(32.dp)
                            ) {}
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onAddTrack(target.instrument)
                            renameTarget = null
                        }) {
                            Text("Nhân đôi")
                        }
                        TextButton(onClick = { onDeleteTrack(target.id); renameTarget = null }) {
                            Text("Xoá Track", color = c.error)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateTrack(target.id) {
                        it.copy(name = nameDraft.ifBlank { it.name }, colorArgb = StudioTrackColors.palette[colorIdx])
                    }
                    renameTarget = null
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Huỷ") } }
        )
    }
}
