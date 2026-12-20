package com.example.studio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.music.model.isBlackMidiKey
import com.example.music.model.midiNoteName
import com.example.ui.components.StudioTokens
import com.example.ui.theme.StudioTheme
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Interactive MIDI Piano Roll Editor with vertical keyboard, horizontal grid timeline,
 * snap-to-grid divisions (1/1..1/32 + Triplets), note draw/move/pitch-drag/edge-resize,
 * multi-select, copy/paste/delete, quantize, velocity editing lane, zoom, H/V scroll, and Undo/Redo.
 */
@Composable
fun PianoRollEditor(
    clip: StudioClip,
    trackColorArgb: Long,
    currentPlayheadBeat: Double,
    timeSigNumerator: Int,
    onNotesChanged: (List<StudioMidiNote>) -> Unit,
    onAuditionMidi: (Int, Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val density = LocalDensity.current
    val trackColor = Color(trackColorArgb)

    var gridDiv by remember { mutableStateOf(GridDivision.EIGHTH) }
    var noteLenDiv by remember { mutableStateOf(GridDivision.QUARTER) }
    var snapEnabled by remember { mutableStateOf(true) }
    var zoomX by remember { mutableFloatStateOf(1.0f) }
    var showVelocityLane by remember { mutableStateOf(true) }
    var selectedIds by remember(clip.id) { mutableStateOf(emptySet<String>()) }
    var clipboard by remember { mutableStateOf<List<StudioMidiNote>>(emptyList()) }
    var multiSelectMode by remember { mutableStateOf(false) }

    val minMidi = 36 // C2
    val maxMidi = 84 // C6
    val rowCount = maxMidi - minMidi + 1
    val rowHeightDp = 22.dp
    val beatWidthDp = 64.dp * zoomX
    val keyWidthDp = 52.dp
    val totalBeats = max(clip.lengthBeats, 8.0)

    val rowHeightPx = with(density) { rowHeightDp.toPx() }
    val beatWidthPx = with(density) { beatWidthDp.toPx() }
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState(initial = ((maxMidi - 66) * rowHeightPx).toInt().coerceAtLeast(0))

    val notesRef by rememberUpdatedState(clip.notes)
    val selectedRef by rememberUpdatedState(selectedIds)
    val gridRef by rememberUpdatedState(gridDiv)
    val snapRef by rememberUpdatedState(snapEnabled)
    val lenRef by rememberUpdatedState(noteLenDiv)

    fun snapBeat(b: Double): Double {
        if (!snapRef) return b.coerceAtLeast(0.0)
        val step = gridRef.beats
        return (floor(b / step + 0.0001) * step).coerceAtLeast(0.0)
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Piano Roll Compact Toolbar (scrollable horizontally so 360dp phones never overflow!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.testTag("pr_undo")) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = if (canUndo) c.textPrimary else c.textMuted)
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.testTag("pr_redo")) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = if (canRedo) c.textPrimary else c.textMuted)
            }

            // Grid Division Menu
            var gridMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { gridMenu = true },
                    shape = StudioTokens.ControlShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Grid ${gridDiv.label}", style = MaterialTheme.typography.labelSmall, color = c.secondary)
                }
                DropdownMenu(expanded = gridMenu, onDismissRequest = { gridMenu = false }) {
                    GridDivision.entries.forEach { div ->
                        DropdownMenuItem(
                            text = { Text("${div.label}${if (div.isTriplet) " (Triplet)" else ""}") },
                            onClick = { gridDiv = div; gridMenu = false }
                        )
                    }
                }
            }

            // Note Length Menu
            var lenMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { lenMenu = true },
                    shape = StudioTokens.ControlShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Len ${noteLenDiv.label}", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                }
                DropdownMenu(expanded = lenMenu, onDismissRequest = { lenMenu = false }) {
                    GridDivision.entries.forEach { div ->
                        DropdownMenuItem(
                            text = { Text(div.label) },
                            onClick = { noteLenDiv = div; lenMenu = false }
                        )
                    }
                }
            }

            FilterChip(
                selected = snapEnabled,
                onClick = { snapEnabled = !snapEnabled },
                label = { Text("Snap", style = MaterialTheme.typography.labelSmall) },
                shape = StudioTokens.ControlShape
            )
            FilterChip(
                selected = multiSelectMode,
                onClick = { multiSelectMode = !multiSelectMode },
                label = { Text("Multi", style = MaterialTheme.typography.labelSmall) },
                shape = StudioTokens.ControlShape
            )
            OutlinedButton(
                onClick = {
                    val step = gridDiv.beats
                    val targets = if (selectedIds.isEmpty()) clip.notes.map { it.id }.toSet() else selectedIds
                    onNotesChanged(clip.notes.map { n ->
                        if (n.id in targets) n.copy(startBeat = ((n.startBeat / step).roundToInt() * step).coerceAtLeast(0.0)) else n
                    })
                },
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("pr_quantize")
            ) {
                Text("Quantize", style = MaterialTheme.typography.labelSmall, color = c.secondary)
            }
            OutlinedButton(
                onClick = {
                    if (selectedIds.isNotEmpty()) {
                        clipboard = clip.notes.filter { it.id in selectedIds }
                    }
                },
                enabled = selectedIds.isNotEmpty(),
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Copy", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = {
                    if (clipboard.isNotEmpty()) {
                        val minStart = clipboard.minOf { it.startBeat }
                        val pasteOffset = ((currentPlayheadBeat - clip.startBeat).coerceAtLeast(0.0) - minStart).coerceAtLeast(0.0)
                        val pasted = clipboard.map {
                            it.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                startBeat = it.startBeat + pasteOffset
                            )
                        }
                        onNotesChanged(clip.notes + pasted)
                        selectedIds = pasted.map { it.id }.toSet()
                    }
                },
                enabled = clipboard.isNotEmpty(),
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Paste", style = MaterialTheme.typography.labelSmall)
            }
            IconButton(
                onClick = {
                    if (selectedIds.isNotEmpty()) {
                        onNotesChanged(clip.notes.filterNot { it.id in selectedIds })
                        selectedIds = emptySet()
                    }
                },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier.testTag("pr_delete")
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete selected notes", tint = if (selectedIds.isNotEmpty()) c.error else c.textMuted)
            }
            IconButton(onClick = { zoomX = (zoomX * 0.8f).coerceAtLeast(0.45f) }) {
                Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", tint = c.textSecondary)
            }
            IconButton(onClick = { zoomX = (zoomX * 1.25f).coerceAtMost(2.8f) }) {
                Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", tint = c.textSecondary)
            }
            FilterChip(
                selected = showVelocityLane,
                onClick = { showVelocityLane = !showVelocityLane },
                label = { Text("Vel", style = MaterialTheme.typography.labelSmall) },
                shape = StudioTokens.ControlShape
            )
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)

        // Bar & Beat Ruler Row
        Row(modifier = Modifier.fillMaxWidth().height(26.dp).background(c.surfaceElevated)) {
            Box(
                modifier = Modifier.width(keyWidthDp).fillMaxHeight().background(c.surface),
                contentAlignment = Alignment.Center
            ) {
                Text("${clip.notes.size}n", style = MaterialTheme.typography.labelSmall, color = c.secondary)
            }
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(hScroll)
                    .width(beatWidthDp * totalBeats.toFloat())
            ) {
                val beats = totalBeats.toInt()
                for (b in 0..beats) {
                    val x = b * beatWidthPx
                    val isBar = b % timeSigNumerator == 0
                    drawLine(
                        color = if (isBar) c.secondary.copy(alpha = 0.7f) else c.border.copy(alpha = 0.5f),
                        start = Offset(x, if (isBar) 0f else size.height * 0.5f),
                        end = Offset(x, size.height),
                        strokeWidth = if (isBar) 1.5f else 1f
                    )
                }
            }
        }

        // Main Vertical Keyboard + Editable Grid
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(vScroll)
        ) {
            // Left Vertical Piano Keyboard (tap keys to audition sound!)
            Column(modifier = Modifier.width(keyWidthDp)) {
                for (midi in maxMidi downTo minMidi) {
                    val black = isBlackMidiKey(midi)
                    val isC = midi % 12 == 0
                    Surface(
                        color = if (black) Color(0xFF14151D) else Color(0xFFEBE8DF),
                        border = BorderStroke(0.5.dp, Color(0xFF2B2C38)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeightDp)
                            .pointerInput(midi) {
                                detectTapGestures { onAuditionMidi(midi, 96) }
                            }
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(end = 4.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            if (isC || !black) {
                                Text(
                                    text = if (isC) midiNoteName(midi) else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isC) FontWeight.Bold else FontWeight.Normal,
                                    color = if (black) Color.White else Color(0xFF1A1B22),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }
            }

            // Horizontal Scrollable Grid Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(hScroll)
            ) {
                var dragNoteId by remember { mutableStateOf<String?>(null) }
                var dragResizing by remember { mutableStateOf(false) }

                Canvas(
                    modifier = Modifier
                        .width(beatWidthDp * totalBeats.toFloat())
                        .height(rowHeightDp * rowCount)
                        .background(c.bg)
                        .pointerInput(clip.id, zoomX) {
                            detectTapGestures { pos ->
                                val beat = (pos.x / beatWidthPx).toDouble()
                                val row = (pos.y / rowHeightPx).toInt()
                                val midi = (maxMidi - row).coerceIn(minMidi, maxMidi)
                                val hit = notesRef.firstOrNull { n ->
                                    n.midi == midi && beat >= n.startBeat && beat <= (n.startBeat + n.durationBeats)
                                }
                                if (hit != null) {
                                    selectedIds = if (multiSelectMode) {
                                        if (hit.id in selectedRef) selectedRef - hit.id else selectedRef + hit.id
                                    } else {
                                        setOf(hit.id)
                                    }
                                    onAuditionMidi(hit.midi, hit.velocity)
                                } else {
                                    val snapped = snapBeat(beat)
                                    val newNote = StudioMidiNote(
                                        midi = midi,
                                        startBeat = snapped,
                                        durationBeats = lenRef.beats,
                                        velocity = 96
                                    )
                                    onNotesChanged(notesRef + newNote)
                                    selectedIds = setOf(newNote.id)
                                    onAuditionMidi(midi, 96)
                                }
                            }
                        }
                        .pointerInput(clip.id, zoomX) {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    val beat = (pos.x / beatWidthPx).toDouble()
                                    val row = (pos.y / rowHeightPx).toInt()
                                    val midi = (maxMidi - row).coerceIn(minMidi, maxMidi)
                                    val hit = notesRef.firstOrNull { n ->
                                        n.midi == midi && beat >= n.startBeat && beat <= (n.startBeat + n.durationBeats + 0.12)
                                    }
                                    if (hit != null) {
                                        dragNoteId = hit.id
                                        val noteRightPx = ((hit.startBeat + hit.durationBeats) * beatWidthPx).toFloat()
                                        dragResizing = abs(pos.x - noteRightPx) <= with(density) { 18.dp.toPx() }
                                        if (hit.id !in selectedRef) selectedIds = setOf(hit.id)
                                    } else {
                                        dragNoteId = null
                                    }
                                },
                                onDrag = { change, _ ->
                                    val id = dragNoteId ?: return@detectDragGestures
                                    change.consume()
                                    val target = notesRef.firstOrNull { it.id == id } ?: return@detectDragGestures
                                    val beatAtPos = (change.position.x / beatWidthPx).toDouble().coerceAtLeast(0.0)
                                    if (dragResizing) {
                                        val rawDur = (beatAtPos - target.startBeat).coerceAtLeast(gridRef.beats)
                                        val newDur = if (snapRef) {
                                            ((rawDur / gridRef.beats).roundToInt() * gridRef.beats).coerceAtLeast(gridRef.beats)
                                        } else rawDur
                                        onNotesChanged(notesRef.map { if (it.id == id) it.copy(durationBeats = newDur) else it })
                                    } else {
                                        val newMidi = (maxMidi - (change.position.y / rowHeightPx).toInt()).coerceIn(minMidi, maxMidi)
                                        val newStart = snapBeat(beatAtPos)
                                        onNotesChanged(notesRef.map {
                                            if (it.id == id) it.copy(midi = newMidi, startBeat = newStart) else it
                                        })
                                    }
                                },
                                onDragEnd = { dragNoteId = null; dragResizing = false },
                                onDragCancel = { dragNoteId = null; dragResizing = false }
                            )
                        }
                ) {
                    // Alternating row backgrounds
                    for (r in 0 until rowCount) {
                        val midi = maxMidi - r
                        val y = r * rowHeightPx
                        if (isBlackMidiKey(midi)) {
                            drawRect(color = c.surface.copy(alpha = 0.55f), topLeft = Offset(0f, y), size = Size(size.width, rowHeightPx))
                        }
                        drawLine(
                            color = if (midi % 12 == 0) c.border else c.border.copy(alpha = 0.25f),
                            start = Offset(0f, y + rowHeightPx),
                            end = Offset(size.width, y + rowHeightPx),
                            strokeWidth = if (midi % 12 == 0) 1.2f else 0.7f
                        )
                    }
                    // Vertical grid lines
                    val step = gridDiv.beats
                    var b = 0.0
                    while (b <= totalBeats + 0.001) {
                        val x = (b * beatWidthPx).toFloat()
                        val isBar = abs(b % timeSigNumerator) < 0.01
                        val isBeat = abs(b % 1.0) < 0.01
                        drawLine(
                            color = when {
                                isBar -> c.secondary.copy(alpha = 0.48f)
                                isBeat -> c.border.copy(alpha = 0.55f)
                                else -> c.border.copy(alpha = 0.20f)
                            },
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isBar) 1.6f else 0.8f
                        )
                        b += step
                    }
                    // MIDI Notes
                    for (n in clip.notes) {
                        if (n.midi !in minMidi..maxMidi) continue
                        val x = (n.startBeat * beatWidthPx).toFloat()
                        val w = (n.durationBeats * beatWidthPx).toFloat().coerceAtLeast(10f)
                        val y = (maxMidi - n.midi) * rowHeightPx + 1.5f
                        val h = rowHeightPx - 3f
                        val isSel = n.id in selectedIds
                        drawRoundRect(
                            color = if (isSel) c.onSecondaryContainer else trackColor.copy(alpha = 0.55f + (n.velocity / 127f) * 0.45f),
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        if (isSel) {
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(x, y),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(4f, 4f),
                                style = Stroke(width = 2f)
                            )
                        }
                        // Resize handle strip on right edge
                        drawRect(
                            color = Color.Black.copy(alpha = 0.28f),
                            topLeft = Offset(x + w - 5f, y),
                            size = Size(5f, h)
                        )
                    }
                    // Live Playhead line
                    val localPlay = currentPlayheadBeat - clip.startBeat
                    if (localPlay in 0.0..totalBeats) {
                        val px = (localPlay * beatWidthPx).toFloat()
                        drawLine(color = c.secondary, start = Offset(px, 0f), end = Offset(px, size.height), strokeWidth = 2.5f)
                    }
                }
            }
        }

        // Interactive Velocity Lane
        if (showVelocityLane) {
            HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(c.surfaceElevated)
            ) {
                Box(
                    modifier = Modifier.width(keyWidthDp).fillMaxHeight().background(c.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Text("VEL", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(hScroll)
                        .width(beatWidthDp * totalBeats.toFloat())
                        .pointerInput(clip.id, zoomX) {
                            detectTapGestures { pos ->
                                val beat = (pos.x / beatWidthPx).toDouble()
                                val hit = notesRef.minByOrNull { abs(it.startBeat - beat) } ?: return@detectTapGestures
                                if (abs(hit.startBeat - beat) < 0.35) {
                                    val newVel = ((1f - pos.y / size.height) * 127f).roundToInt().coerceIn(16, 127)
                                    onNotesChanged(notesRef.map { if (it.id == hit.id) it.copy(velocity = newVel) else it })
                                }
                            }
                        }
                ) {
                    for (n in clip.notes) {
                        val x = (n.startBeat * beatWidthPx).toFloat()
                        val frac = (n.velocity / 127f).coerceIn(0.1f, 1f)
                        val barH = size.height * frac
                        drawRoundRect(
                            color = if (n.id in selectedIds) c.secondary else trackColor.copy(alpha = 0.8f),
                            topLeft = Offset(x, size.height - barH),
                            size = Size(8f, barH),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                }
            }
        }
    }
}
