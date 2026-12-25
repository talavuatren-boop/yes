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
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private enum class NoteDragMode {
    NONE,
    MOVE,
    RESIZE_LEFT,
    RESIZE_RIGHT
}

/**
 * Interactive MIDI Piano Roll Editor with vertical keyboard, horizontal grid timeline,
 * snap-to-grid divisions (1/1..1/32 + Triplets) & Snap Off,
 * note draw / move / pitch-drag / LEFT & RIGHT edge resize handles,
 * multi-select, copy/paste/duplicate/delete, quantize, draggable velocity lane,
 * horizontal + vertical zoom, H/V scroll, and Undo/Redo.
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
    var zoomX by remember { mutableFloatStateOf(1.15f) }
    var zoomY by remember { mutableFloatStateOf(1.15f) }
    var showVelocityLane by remember { mutableStateOf(true) }
    var selectedIds by remember(clip.id) { mutableStateOf(emptySet<String>()) }
    var clipboard by remember { mutableStateOf<List<StudioMidiNote>>(emptyList()) }
    var multiSelectMode by remember { mutableStateOf(false) }

    val minMidi = 36 // C2
    val maxMidi = 84 // C6
    val rowCount = maxMidi - minMidi + 1
    val rowHeightDp = 24.dp * zoomY
    val beatWidthDp = 72.dp * zoomX
    val keyWidthDp = 52.dp
    val totalBeats = max(clip.lengthBeats, 8.0)

    val rowHeightPx = with(density) { rowHeightDp.toPx() }
    val beatWidthPx = with(density) { beatWidthDp.toPx() }
    val edgeHandlePx = with(density) { 18.dp.toPx() }
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState(initial = ((maxMidi - 67) * rowHeightPx).toInt().coerceAtLeast(0))

    val notesRef by rememberUpdatedState(clip.notes)
    val selectedRef by rememberUpdatedState(selectedIds)
    val gridRef by rememberUpdatedState(gridDiv)
    val snapRef by rememberUpdatedState(snapEnabled)
    val lenRef by rememberUpdatedState(noteLenDiv)

    Column(modifier = modifier.fillMaxSize()) {
        // Piano Roll Compact Toolbar (horizontally scrollable so 360dp phones never clip!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_undo")
            ) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = if (canUndo) c.textPrimary else c.textMuted)
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_redo")
            ) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = if (canRedo) c.textPrimary else c.textMuted)
            }

            // Grid Division Menu
            var gridMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { gridMenu = true },
                    shape = StudioTokens.ControlShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pr_grid_button")
                ) {
                    Text(
                        if (snapEnabled) "Grid ${gridDiv.label}" else "Grid Free",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.secondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                DropdownMenu(expanded = gridMenu, onDismissRequest = { gridMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Snap Off (Free timing)") },
                        onClick = { snapEnabled = false; gridMenu = false }
                    )
                    HorizontalDivider()
                    GridDivision.entries.forEach { div ->
                        DropdownMenuItem(
                            text = { Text("${div.label}${if (div.isTriplet) " (Triplet)" else ""}") },
                            onClick = { gridDiv = div; snapEnabled = true; gridMenu = false }
                        )
                    }
                }
            }

            // Default New Note Length Menu
            var lenMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { lenMenu = true },
                    shape = StudioTokens.ControlShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pr_len_button")
                ) {
                    Text(
                        "Len ${noteLenDiv.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                DropdownMenu(expanded = lenMenu, onDismissRequest = { lenMenu = false }) {
                    GridDivision.entries.forEach { div ->
                        DropdownMenuItem(
                            text = { Text("${div.label}${if (div.isTriplet) " (Triplet)" else ""}") },
                            onClick = { noteLenDiv = div; lenMenu = false }
                        )
                    }
                }
            }

            FilterChip(
                selected = snapEnabled,
                onClick = { snapEnabled = !snapEnabled },
                label = { Text(if (snapEnabled) "Snap On" else "Snap Off", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                shape = StudioTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("pr_snap_toggle")
            )
            FilterChip(
                selected = multiSelectMode,
                onClick = { multiSelectMode = !multiSelectMode },
                label = { Text("Multi", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                shape = StudioTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("pr_multi_toggle")
            )
            OutlinedButton(
                onClick = {
                    val step = gridDiv.beats
                    val targets = if (selectedIds.isEmpty()) clip.notes.map { it.id }.toSet() else selectedIds
                    onNotesChanged(clip.notes.map { n ->
                        if (n.id in targets) n.copy(startBeat = StudioEditMath.snapBeatNearest(n.startBeat, step, true)) else n
                    })
                },
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("pr_quantize")
            ) {
                Text("Quantize", style = MaterialTheme.typography.labelSmall, color = c.secondary, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = {
                    if (selectedIds.isNotEmpty()) {
                        val sel = clip.notes.filter { it.id in selectedIds }
                        val dupes = sel.map { n ->
                            n.copy(id = UUID.randomUUID().toString(), startBeat = n.startBeat + max(n.durationBeats, gridDiv.beats))
                        }
                        onNotesChanged(clip.notes + dupes)
                        selectedIds = dupes.map { it.id }.toSet()
                    }
                },
                enabled = selectedIds.isNotEmpty(),
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("pr_duplicate")
            ) {
                Text("Dup", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = {
                    if (selectedIds.isNotEmpty()) clipboard = clip.notes.filter { it.id in selectedIds }
                },
                enabled = selectedIds.isNotEmpty(),
                shape = StudioTokens.ControlShape,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Copy", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
            OutlinedButton(
                onClick = {
                    if (clipboard.isNotEmpty()) {
                        val minStart = clipboard.minOf { it.startBeat }
                        val pasteOffset = ((currentPlayheadBeat - clip.startBeat).coerceAtLeast(0.0) - minStart).coerceAtLeast(0.0)
                        val pasted = clipboard.map {
                            it.copy(id = UUID.randomUUID().toString(), startBeat = it.startBeat + pasteOffset)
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
                Text("Paste", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
            }
            IconButton(
                onClick = {
                    if (selectedIds.isNotEmpty()) {
                        onNotesChanged(clip.notes.filterNot { it.id in selectedIds })
                        selectedIds = emptySet()
                    }
                },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_delete")
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete selected notes", tint = if (selectedIds.isNotEmpty()) c.error else c.textMuted)
            }
            // Horizontal timeline zoom
            IconButton(
                onClick = { zoomX = (zoomX * 0.8f).coerceAtLeast(0.55f) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_zoom_x_out")
            ) {
                Icon(Icons.Outlined.ZoomOut, contentDescription = "Thu nhỏ ngang", tint = c.textSecondary)
            }
            IconButton(
                onClick = { zoomX = (zoomX * 1.25f).coerceAtMost(3.2f) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_zoom_x_in")
            ) {
                Icon(Icons.Outlined.ZoomIn, contentDescription = "Phóng to ngang", tint = c.textSecondary)
            }
            // Vertical pitch zoom
            IconButton(
                onClick = { zoomY = (zoomY * 0.85f).coerceAtLeast(0.75f) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_zoom_y_out")
            ) {
                Icon(Icons.Outlined.UnfoldLess, contentDescription = "Thu gọn hàng nốt", tint = c.textSecondary)
            }
            IconButton(
                onClick = { zoomY = (zoomY * 1.2f).coerceAtMost(2.2f) },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("pr_zoom_y_in")
            ) {
                Icon(Icons.Outlined.UnfoldMore, contentDescription = "Mở rộng hàng nốt", tint = c.textSecondary)
            }
            FilterChip(
                selected = showVelocityLane,
                onClick = { showVelocityLane = !showVelocityLane },
                label = { Text("Vel", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                shape = StudioTokens.ControlShape,
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)

        // Bar & Beat Ruler Row
        Row(modifier = Modifier.fillMaxWidth().height(26.dp).background(c.surfaceElevated)) {
            Box(
                modifier = Modifier.width(keyWidthDp).fillMaxHeight().background(c.surface),
                contentAlignment = Alignment.Center
            ) {
                Text("${clip.notes.size}n", style = MaterialTheme.typography.labelSmall, color = c.secondary, maxLines = 1)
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
                        color = if (isBar) c.secondary.copy(alpha = 0.78f) else c.border.copy(alpha = 0.5f),
                        start = Offset(x, if (isBar) 0f else size.height * 0.5f),
                        end = Offset(x, size.height),
                        strokeWidth = if (isBar) 1.8f else 1f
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
                        color = if (black) Color(0xFF1E202C) else Color(0xFFFAF8F4),
                        border = BorderStroke(0.5.dp, c.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeightDp)
                            .pointerInput(midi) {
                                detectTapGestures { onAuditionMidi(midi, 96) }
                            }
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(end = 5.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            if (isC) {
                                Text(
                                    text = midiNoteName(midi),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (black) Color.White else c.primary,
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
                var dragMode by remember { mutableStateOf(NoteDragMode.NONE) }
                var dragGrabOffsetBeats by remember { mutableDoubleStateOf(0.0) }

                Canvas(
                    modifier = Modifier
                        .width(beatWidthDp * totalBeats.toFloat())
                        .height(rowHeightDp * rowCount)
                        .background(c.bg)
                        .testTag("pr_grid_canvas")
                        .pointerInput(clip.id, zoomX, zoomY) {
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
                                    val snapped = StudioEditMath.snapBeatFloor(beat, gridRef.beats, snapRef)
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
                        .pointerInput(clip.id, zoomX, zoomY) {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    val beat = (pos.x / beatWidthPx).toDouble()
                                    val row = (pos.y / rowHeightPx).toInt()
                                    val midi = (maxMidi - row).coerceIn(minMidi, maxMidi)
                                    val edgeBeats = edgeHandlePx / beatWidthPx
                                    val hit = notesRef.firstOrNull { n ->
                                        n.midi == midi && beat >= (n.startBeat - edgeBeats * 0.4) && beat <= (n.startBeat + n.durationBeats + edgeBeats * 0.4)
                                    }
                                    if (hit != null) {
                                        dragNoteId = hit.id
                                        val noteLeftPx = (hit.startBeat * beatWidthPx).toFloat()
                                        val noteRightPx = ((hit.startBeat + hit.durationBeats) * beatWidthPx).toFloat()
                                        val widthPx = (noteRightPx - noteLeftPx).coerceAtLeast(1f)
                                        val effectiveHandlePx = minOf(edgeHandlePx, widthPx * 0.32f)
                                        dragMode = when {
                                            abs(pos.x - noteLeftPx) <= effectiveHandlePx -> NoteDragMode.RESIZE_LEFT
                                            abs(pos.x - noteRightPx) <= effectiveHandlePx -> NoteDragMode.RESIZE_RIGHT
                                            else -> NoteDragMode.MOVE
                                        }
                                        dragGrabOffsetBeats = (beat - hit.startBeat).coerceAtLeast(0.0)
                                        if (hit.id !in selectedRef) selectedIds = setOf(hit.id)
                                    } else {
                                        dragNoteId = null
                                        dragMode = NoteDragMode.NONE
                                    }
                                },
                                onDrag = { change, _ ->
                                    val id = dragNoteId ?: return@detectDragGestures
                                    change.consume()
                                    val target = notesRef.firstOrNull { it.id == id } ?: return@detectDragGestures
                                    val beatAtPos = (change.position.x / beatWidthPx).toDouble().coerceAtLeast(0.0)
                                    val updated = when (dragMode) {
                                        NoteDragMode.RESIZE_RIGHT -> StudioEditMath.resizeNoteRight(
                                            note = target,
                                            targetEndBeat = beatAtPos,
                                            gridBeats = gridRef.beats,
                                            snapEnabled = snapRef
                                        )
                                        NoteDragMode.RESIZE_LEFT -> StudioEditMath.resizeNoteLeft(
                                            note = target,
                                            targetStartBeat = beatAtPos,
                                            gridBeats = gridRef.beats,
                                            snapEnabled = snapRef
                                        )
                                        NoteDragMode.MOVE -> {
                                            val newMidi = (maxMidi - (change.position.y / rowHeightPx).toInt())
                                            StudioEditMath.moveNote(
                                                note = target,
                                                targetStartBeat = beatAtPos - dragGrabOffsetBeats,
                                                targetMidi = newMidi,
                                                minMidi = minMidi,
                                                maxMidi = maxMidi,
                                                gridBeats = gridRef.beats,
                                                snapEnabled = snapRef
                                            )
                                        }
                                        NoteDragMode.NONE -> target
                                    }
                                    if (updated != target) {
                                        onNotesChanged(notesRef.map { if (it.id == id) updated else it })
                                    }
                                },
                                onDragEnd = { dragNoteId = null; dragMode = NoteDragMode.NONE },
                                onDragCancel = { dragNoteId = null; dragMode = NoteDragMode.NONE }
                            )
                        }
                ) {
                    // Alternating row backgrounds
                    for (r in 0 until rowCount) {
                        val midi = maxMidi - r
                        val y = r * rowHeightPx
                        if (isBlackMidiKey(midi)) {
                            drawRect(color = c.surfaceHighest.copy(alpha = 0.65f), topLeft = Offset(0f, y), size = Size(size.width, rowHeightPx))
                        }
                        drawLine(
                            color = if (midi % 12 == 0) c.primary.copy(alpha = 0.25f) else c.border.copy(alpha = 0.35f),
                            start = Offset(0f, y + rowHeightPx),
                            end = Offset(size.width, y + rowHeightPx),
                            strokeWidth = if (midi % 12 == 0) 1.4f else 0.7f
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
                                isBar -> c.secondary.copy(alpha = 0.58f)
                                isBeat -> c.border.copy(alpha = 0.7f)
                                else -> c.border.copy(alpha = 0.28f)
                            },
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isBar) 1.8f else 0.8f
                        )
                        b += step
                    }
                    // MIDI Notes with visible LEFT and RIGHT resize handles
                    for (n in clip.notes) {
                        if (n.midi !in minMidi..maxMidi) continue
                        val x = (n.startBeat * beatWidthPx).toFloat()
                        val w = (n.durationBeats * beatWidthPx).toFloat().coerceAtLeast(18f)
                        val y = (maxMidi - n.midi) * rowHeightPx + 2f
                        val h = (rowHeightPx - 4f).coerceAtLeast(12f)
                        val isSel = n.id in selectedIds
                        drawRoundRect(
                            color = if (isSel) c.primary else trackColor.copy(alpha = 0.6f + (n.velocity / 127f) * 0.4f),
                            topLeft = Offset(x, y),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        if (isSel) {
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(x, y),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(6f, 6f),
                                style = Stroke(width = 2.5f)
                            )
                        }
                        // Left resize handle bar
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isSel) 0.9f else 0.45f),
                            topLeft = Offset(x + 2f, y + h * 0.2f),
                            size = Size(3.5f, h * 0.6f),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                        // Right resize handle bar
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isSel) 0.9f else 0.45f),
                            topLeft = Offset(x + w - 5.5f, y + h * 0.2f),
                            size = Size(3.5f, h * 0.6f),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                    // Live Playhead line
                    val localPlay = currentPlayheadBeat - clip.startBeat
                    if (localPlay in 0.0..totalBeats) {
                        val px = (localPlay * beatWidthPx).toFloat()
                        drawLine(color = c.secondary, start = Offset(px, 0f), end = Offset(px, size.height), strokeWidth = 2.6f)
                    }
                }
            }
        }

        // Interactive Velocity Lane (supports both tap and drag!)
        if (showVelocityLane) {
            HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .background(c.surfaceElevated)
            ) {
                Box(
                    modifier = Modifier.width(keyWidthDp).fillMaxHeight().background(c.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Text("VEL", style = MaterialTheme.typography.labelSmall, color = c.textMuted, fontWeight = FontWeight.Bold)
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
                                if (abs(hit.startBeat - beat) < 0.4) {
                                    val newVel = ((1f - pos.y / size.height) * 127f).roundToInt().coerceIn(16, 127)
                                    onNotesChanged(notesRef.map { if (it.id == hit.id) it.copy(velocity = newVel) else it })
                                }
                            }
                        }
                        .pointerInput(clip.id, zoomX) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val beat = (change.position.x / beatWidthPx).toDouble()
                                val hit = notesRef.minByOrNull { abs(it.startBeat - beat) } ?: return@detectDragGestures
                                if (abs(hit.startBeat - beat) < 0.4) {
                                    val newVel = ((1f - change.position.y / size.height) * 127f).roundToInt().coerceIn(16, 127)
                                    onNotesChanged(notesRef.map { if (it.id == hit.id) it.copy(velocity = newVel) else it })
                                }
                            }
                        }
                ) {
                    for (n in clip.notes) {
                        val x = (n.startBeat * beatWidthPx).toFloat()
                        val frac = (n.velocity / 127f).coerceIn(0.1f, 1f)
                        val barH = size.height * frac
                        val isSel = n.id in selectedIds
                        drawRoundRect(
                            color = if (isSel) c.primary else trackColor.copy(alpha = 0.85f),
                            topLeft = Offset(x, size.height - barH),
                            size = Size(10f, barH),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                    }
                }
            }
        }
    }
}
