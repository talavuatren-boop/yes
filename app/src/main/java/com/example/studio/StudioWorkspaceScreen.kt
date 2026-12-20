package com.example.studio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.audio.PianoAudioEngine
import com.example.music.model.ScoreDocument
import com.example.ui.components.*
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

private enum class StudioSubTab(val label: String) {
    HOME("Projects"),
    ARRANGE("Arrange"),
    PIANO_ROLL("Piano Roll"),
    MIXER("Mixer"),
    INSTRUMENTS("Instruments"),
    EXPORT("Export")
}

/**
 * Full-featured FL Studio / GarageBand-inspired multi-track Studio Workspace.
 * Shares one transport clock across all tracks, integrates directly with Score / Play / Hands / 3D,
 * saves projects locally + optional private Firestore sync, and exports real MIDI / MusicXML / WAV / JSON.
 */
@Composable
fun StudioWorkspaceScreen(
    pianoAudioEngine: PianoAudioEngine,
    activeScoreDocument: ScoreDocument?,
    focusMode: Boolean,
    onToggleFocusMode: (Boolean) -> Unit,
    onSendScoreToDestination: (ScoreDocument, String) -> Unit, // "score", "play", "hands", "3d"
    onImportMidiIntoStudio: () -> Unit,
    onNotify: (String) -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projectMgr = remember(context) { StudioProjectManager(context) }
    val clock = remember(pianoAudioEngine) { StudioPlaybackClock(pianoAudioEngine, scope) }

    DisposableEffect(clock) {
        onDispose { clock.release() }
    }

    var localProjects by remember { mutableStateOf(projectMgr.listLocalProjects()) }
    var project by remember {
        mutableStateOf(
            localProjects.firstOrNull() ?: buildStudioTemplate(StudioTemplate.MODERN_POP).also {
                projectMgr.saveLocal(it)
            }
        )
    }
    var undoStack by remember { mutableStateOf<List<StudioProject>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<StudioProject>>(emptyList()) }
    var subTab by remember { mutableStateOf(StudioSubTab.ARRANGE) }
    var selectedTrackId by remember(project.id) { mutableStateOf(project.tracks.firstOrNull()?.id) }
    var selectedClipId by remember(project.id) { mutableStateOf(project.tracks.firstOrNull()?.clips?.firstOrNull()?.id) }
    var saveStatusText by remember { mutableStateOf("Saved locally") }
    var isExporting by remember { mutableStateOf(false) }

    val isPlaying by clock.isPlaying.collectAsState()
    val isRecAudio by clock.isRecordingAudio.collectAsState()
    val metronomeOn by clock.metronomeEnabled.collectAsState()
    val currentBeat by clock.currentBeat.collectAsState()
    val trackPeaks by clock.trackPeaks.collectAsState()
    val masterPeak by clock.masterPeak.collectAsState()

    fun commitProject(next: StudioProject, pushUndo: Boolean = true) {
        if (pushUndo) {
            undoStack = (undoStack + project).takeLast(25)
            redoStack = emptyList()
        }
        project = next
        clock.syncProjectParameters(next)
        saveStatusText = "Unsaved..."
    }

    // Autosave debounce
    LaunchedEffect(project) {
        clock.syncProjectParameters(project)
        delay(1200)
        val saved = projectMgr.saveLocal(project)
        localProjects = projectMgr.listLocalProjects()
        saveStatusText = "Autosaved"
        if (saved.updatedAtMs != project.updatedAtMs) {
            // keep quiet, metadata saved
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val res = clock.startAudioRecording(projectMgr.audioClipsDir)
            res.onSuccess {
                if (!isPlaying) clock.play(project)
                onNotify("Recording microphone audio...")
            }.onFailure { err ->
                onNotify(err.message ?: "Microphone recording failed.")
            }
        } else {
            onNotify("Microphone permission denied — audio recording disabled.")
        }
    }

    val exportMidiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/midi")) { uri ->
        if (uri != null) scope.launch {
            isExporting = true
            StudioExportManager.exportMidi(context, project, uri)
                .onSuccess { onNotify("Exported MIDI (.mid)") }
                .onFailure { onNotify("MIDI export failed: ${it.message}") }
            isExporting = false
        }
    }
    val exportXmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.recordare.musicxml+xml")) { uri ->
        if (uri != null) scope.launch {
            isExporting = true
            StudioExportManager.exportMusicXml(context, project, uri)
                .onSuccess { onNotify("Exported MusicXML") }
                .onFailure { onNotify("MusicXML export failed: ${it.message}") }
            isExporting = false
        }
    }
    val exportWavLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        if (uri != null) scope.launch {
            isExporting = true
            onNotify("Rendering stereo WAV...")
            StudioExportManager.exportWav(context, project, uri)
                .onSuccess { bytes -> onNotify("Exported WAV (${bytes / 1024} KB)") }
                .onFailure { onNotify("WAV export failed: ${it.message}") }
            isExporting = false
        }
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            StudioExportManager.exportProjectJson(context, project, uri)
                .onSuccess { onNotify("Exported Studio project file") }
                .onFailure { onNotify("Project export failed: ${it.message}") }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Studio Header (hidden in Focus Mode)
            AnimatedVisibility(visible = !focusMode) {
                Column(modifier = Modifier.fillMaxWidth().background(c.surface)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = project.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${project.bpm} BPM · ${project.timeSigNumerator}/${project.timeSigDenominator} · $saveStatusText",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                val saved = projectMgr.saveLocal(project)
                                project = saved
                                localProjects = projectMgr.listLocalProjects()
                                scope.launch {
                                    projectMgr.syncProjectToCloud(saved)
                                        .onSuccess { saveStatusText = "Synced to cloud"; onNotify("Project saved & synced to cloud.") }
                                        .onFailure { saveStatusText = "Saved locally"; onNotify("Saved locally.") }
                                }
                            },
                            modifier = Modifier.testTag("studio_save_button")
                        ) {
                            Icon(Icons.Outlined.Save, contentDescription = "Save Project", tint = c.secondary)
                        }
                        IconButton(
                            onClick = { onToggleFocusMode(true) },
                            modifier = Modifier.testTag("studio_focus_button")
                        ) {
                            Icon(Icons.Outlined.Fullscreen, contentDescription = "Focus Mode", tint = c.textSecondary)
                        }
                    }

                    // Scrollable Sub-Tabs
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StudioSubTab.entries.forEach { tab ->
                            val selected = subTab == tab
                            FilterChip(
                                selected = selected,
                                onClick = { subTab = tab },
                                shape = StudioTokens.ControlShape,
                                label = {
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.secondaryContainer,
                                    selectedLabelColor = c.secondary
                                ),
                                modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                    HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
                }
            }

            // Main Active Sub-Workspace
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (subTab) {
                    StudioSubTab.HOME -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                StudioCard(goldAccent = true) {
                                    StudioSectionHeader(
                                        label = "Studio Home",
                                        subtitle = "Create multi-track MIDI & audio sessions, import scores, or send work to Score/Play/3D."
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        StudioPrimaryButton(
                                            text = "New Project",
                                            icon = Icons.Outlined.Add,
                                            onClick = {
                                                val p = buildStudioTemplate(StudioTemplate.PIANO_SKETCH)
                                                projectMgr.saveLocal(p)
                                                localProjects = projectMgr.listLocalProjects()
                                                project = p
                                                subTab = StudioSubTab.ARRANGE
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        StudioSecondaryButton(
                                            text = "Import MIDI",
                                            icon = Icons.Outlined.UploadFile,
                                            onClick = onImportMidiIntoStudio,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (activeScoreDocument != null) {
                                        StudioSecondaryButton(
                                            text = "Load Active Score: ${activeScoreDocument.title}",
                                            icon = Icons.Outlined.MusicNote,
                                            onClick = {
                                                val imported = StudioProjectManager.fromScoreDocument(activeScoreDocument)
                                                projectMgr.saveLocal(imported)
                                                localProjects = projectMgr.listLocalProjects()
                                                project = imported
                                                subTab = StudioSubTab.ARRANGE
                                                onNotify("Imported \"${activeScoreDocument.title}\" into Studio.")
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                            item { StudioSectionHeader(label = "Project Templates") }
                            items(StudioTemplate.entries) { tmpl ->
                                StudioCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(tmpl.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                            Text("${tmpl.subtitle} · ${tmpl.bpm} BPM", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                        }
                                        StudioSecondaryButton(text = "Use", onClick = {
                                            val p = buildStudioTemplate(tmpl)
                                            projectMgr.saveLocal(p)
                                            localProjects = projectMgr.listLocalProjects()
                                            project = p
                                            subTab = StudioSubTab.ARRANGE
                                        })
                                    }
                                }
                            }
                            item { StudioSectionHeader(label = "Recent Projects (${localProjects.size})") }
                            items(localProjects, key = { it.id }) { lp ->
                                StudioCard(goldAccent = lp.id == project.id) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(lp.title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${lp.tracks.size} tracks · ${lp.bpm} BPM", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = { project = lp; subTab = StudioSubTab.ARRANGE }) { Text("Open", color = c.secondary) }
                                            IconButton(onClick = {
                                                projectMgr.duplicate(lp)
                                                localProjects = projectMgr.listLocalProjects()
                                            }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Duplicate", tint = c.textSecondary) }
                                            if (localProjects.size > 1) {
                                                IconButton(onClick = {
                                                    projectMgr.deleteLocal(lp.id)
                                                    localProjects = projectMgr.listLocalProjects()
                                                }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = c.error) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudioSubTab.ARRANGE -> {
                        ArrangementTimeline(
                            project = project,
                            selectedTrackId = selectedTrackId,
                            selectedClipId = selectedClipId,
                            currentPlayheadBeat = currentBeat,
                            onSelectTrack = { tid -> selectedTrackId = tid },
                            onSelectClip = { tid, cid -> selectedTrackId = tid; selectedClipId = cid },
                            onOpenClipInPianoRoll = { tid, cid ->
                                selectedTrackId = tid; selectedClipId = cid; subTab = StudioSubTab.PIANO_ROLL
                            },
                            onAddTrack = { inst ->
                                val col = StudioTrackColors.palette[project.tracks.size % StudioTrackColors.palette.size]
                                val t = StudioTrack(name = inst.shortName, instrument = inst, colorArgb = col)
                                commitProject(project.copy(tracks = project.tracks + t))
                                selectedTrackId = t.id
                            },
                            onUpdateTrack = { tid, updater ->
                                commitProject(project.copy(tracks = project.tracks.map { if (it.id == tid) updater(it) else it }))
                            },
                            onDeleteTrack = { tid ->
                                if (project.tracks.size > 1) {
                                    commitProject(project.copy(tracks = project.tracks.filterNot { it.id == tid }))
                                }
                            },
                            onSeek = clock::seek
                        )
                    }

                    StudioSubTab.PIANO_ROLL -> {
                        val track = project.tracks.firstOrNull { it.id == selectedTrackId } ?: project.tracks.firstOrNull()
                        val clip = track?.clips?.firstOrNull { it.id == selectedClipId } ?: track?.clips?.firstOrNull()
                        if (track == null) {
                            StudioEmptyState(Icons.Outlined.Piano, "No Track Selected", "Add a track in Arrange to edit notes.")
                        } else if (clip == null) {
                            Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                                StudioEmptyState(
                                    icon = Icons.Outlined.Piano,
                                    title = "No MIDI Clip Yet",
                                    description = "Create a 4-bar MIDI clip on ${track.name} to open the Piano Roll.",
                                    actions = {
                                        StudioPrimaryButton(text = "Create Clip", onClick = {
                                            val nc = StudioClip(name = "${track.name} Clip", startBeat = 0.0, lengthBeats = 8.0)
                                            commitProject(project.copy(tracks = project.tracks.map { if (it.id == track.id) it.copy(clips = it.clips + nc) else it }))
                                            selectedClipId = nc.id
                                        })
                                    }
                                )
                            }
                        } else {
                            PianoRollEditor(
                                clip = clip,
                                trackColorArgb = track.colorArgb,
                                currentPlayheadBeat = currentBeat,
                                timeSigNumerator = project.timeSigNumerator,
                                onNotesChanged = { newNotes ->
                                    commitProject(project.copy(tracks = project.tracks.map { t ->
                                        if (t.id == track.id) t.copy(clips = t.clips.map { cl -> if (cl.id == clip.id) cl.copy(notes = newNotes) else cl }) else t
                                    }))
                                },
                                onAuditionMidi = { midi, vel -> clock.auditionNote(track.instrument, track.id, midi, vel) },
                                onUndo = {
                                    undoStack.lastOrNull()?.let { prev ->
                                        redoStack = redoStack + project
                                        undoStack = undoStack.dropLast(1)
                                        project = prev
                                    }
                                },
                                onRedo = {
                                    redoStack.lastOrNull()?.let { nxt ->
                                        undoStack = undoStack + project
                                        redoStack = redoStack.dropLast(1)
                                        project = nxt
                                    }
                                },
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty()
                            )
                        }
                    }

                    StudioSubTab.MIXER -> {
                        StudioMixerPanel(
                            project = project,
                            trackPeaks = trackPeaks,
                            masterPeak = masterPeak,
                            onUpdateTrack = { tid, fn ->
                                commitProject(project.copy(tracks = project.tracks.map { if (it.id == tid) fn(it) else it }), pushUndo = false)
                            },
                            onUpdateMasterVolume = { v -> commitProject(project.copy(masterVolume = v), pushUndo = false) },
                            onUpdateMasterFx = { fx -> commitProject(project.copy(masterFx = fx), pushUndo = false) }
                        )
                    }

                    StudioSubTab.INSTRUMENTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                StudioSectionHeader(
                                    label = "Virtual Instrument Library",
                                    subtitle = "All 11 instruments play real audio via Salamander samples or built-in DSP synthesis."
                                )
                            }
                            items(StudioInstrumentType.entries) { inst ->
                                StudioCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(inst.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                            Text("${inst.category} · ${inst.engineLabel}", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StudioSecondaryButton(text = "Test", onClick = {
                                                clock.auditionNote(inst, "preview", if (inst.isDrumKit) 36 else 60, 100)
                                            })
                                            StudioPrimaryButton(text = "+ Track", onClick = {
                                                val col = StudioTrackColors.palette[project.tracks.size % StudioTrackColors.palette.size]
                                                val t = StudioTrack(name = inst.shortName, instrument = inst, colorArgb = col)
                                                commitProject(project.copy(tracks = project.tracks + t))
                                                selectedTrackId = t.id
                                                onNotify("Added ${inst.displayName} track")
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudioSubTab.EXPORT -> {
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StudioCard(goldAccent = true) {
                                StudioSectionHeader(label = "Send to Piano Studio Modes", subtitle = "Open your composition in any performance or notation mode")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    StudioSecondaryButton("Score", modifier = Modifier.weight(1f), onClick = {
                                        onSendScoreToDestination(StudioProjectManager.toScoreDocument(project), "score")
                                    })
                                    StudioPrimaryButton("Play", modifier = Modifier.weight(1f), onClick = {
                                        onSendScoreToDestination(StudioProjectManager.toScoreDocument(project), "play")
                                    })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    StudioSecondaryButton("Hands", modifier = Modifier.weight(1f), onClick = {
                                        onSendScoreToDestination(StudioProjectManager.toScoreDocument(project), "hands")
                                    })
                                    StudioSecondaryButton("3D Stage", modifier = Modifier.weight(1f), onClick = {
                                        onSendScoreToDestination(StudioProjectManager.toScoreDocument(project), "3d")
                                    })
                                }
                            }
                            StudioCard {
                                StudioSectionHeader(label = "Export Files", subtitle = "Lossless real file exports preserving tempo, pitch, duration & tracks")
                                if (isExporting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = c.secondary)
                                StudioPrimaryButton(
                                    text = "Export Stereo WAV (.wav)",
                                    icon = Icons.Outlined.GraphicEq,
                                    onClick = { exportWavLauncher.launch("${project.title.replace(" ", "_")}.wav") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                StudioSecondaryButton(
                                    text = "Export Standard MIDI (.mid)",
                                    icon = Icons.Outlined.Piano,
                                    onClick = { exportMidiLauncher.launch("${project.title.replace(" ", "_")}.mid") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                StudioSecondaryButton(
                                    text = "Export MusicXML (.musicxml)",
                                    icon = Icons.Outlined.MusicNote,
                                    onClick = { exportXmlLauncher.launch("${project.title.replace(" ", "_")}.musicxml") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                StudioSecondaryButton(
                                    text = "Export Project File (.json)",
                                    icon = Icons.Outlined.Save,
                                    onClick = { exportJsonLauncher.launch("${project.title.replace(" ", "_")}.pianostudio.json") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StudioStatusBadge("Not bundled", StudioBadgeTone.NOT_CONFIGURED)
                                    Text(
                                        "MP3 encoding requires an external LAME/FFmpeg encoder; lossless WAV is exported directly on-device.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Shared Bottom Transport Bar (always retained even in Focus Mode!)
            HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = { clock.stop() }, modifier = Modifier.testTag("studio_stop")) {
                    Icon(Icons.Outlined.Stop, contentDescription = "Stop", tint = c.textPrimary)
                }
                FilledIconButton(
                    onClick = { if (isPlaying) clock.pause() else clock.play(project) },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.secondary, contentColor = c.onSecondary),
                    modifier = Modifier.size(48.dp).testTag("studio_play_pause")
                ) {
                    Icon(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = if (isPlaying) "Pause" else "Play")
                }
                IconButton(
                    onClick = {
                        if (isRecAudio) {
                            val result = clock.stopAudioRecording()
                            if (result != null) {
                                val (file, startBeat) = result
                                val recTrack = StudioTrack(
                                    name = "Mic Recording",
                                    instrument = StudioInstrumentType.ACOUSTIC_GRAND,
                                    colorArgb = 0xFFEF6C6CL,
                                    clips = listOf(
                                        StudioClip(
                                            name = "Audio Take",
                                            kind = StudioClipKind.AUDIO,
                                            startBeat = startBeat,
                                            lengthBeats = 8.0,
                                            audioFileName = file.name
                                        )
                                    )
                                )
                                commitProject(project.copy(tracks = project.tracks + recTrack))
                                onNotify("Audio clip added to timeline: ${file.name}")
                            }
                        } else {
                            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                clock.startAudioRecording(projectMgr.audioClipsDir).onSuccess {
                                    if (!isPlaying) clock.play(project)
                                    onNotify("Recording microphone...")
                                }.onFailure { onNotify(it.message ?: "Mic unavailable") }
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    modifier = Modifier.testTag("studio_record_button")
                ) {
                    Icon(
                        Icons.Outlined.FiberManualRecord,
                        contentDescription = "Record Audio",
                        tint = if (isRecAudio) c.error else c.textSecondary
                    )
                }
                FilterChip(
                    selected = project.loopEnabled,
                    onClick = { commitProject(project.copy(loopEnabled = !project.loopEnabled), pushUndo = false) },
                    label = { Text("Loop", style = MaterialTheme.typography.labelSmall) },
                    shape = StudioTokens.ControlShape
                )
                FilterChip(
                    selected = metronomeOn,
                    onClick = { clock.setMetronome(!metronomeOn) },
                    label = { Text("Click", style = MaterialTheme.typography.labelSmall) },
                    shape = StudioTokens.ControlShape
                )
                val bar = (currentBeat / project.timeSigNumerator).toInt() + 1
                val beat = (currentBeat % project.timeSigNumerator).toInt() + 1
                Surface(color = c.bg, shape = StudioTokens.ControlShape, border = BorderStroke(0.6.dp, c.border)) {
                    Text(
                        text = "Bar $bar.$beat",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
                TextButton(onClick = { commitProject(project.copy(bpm = (project.bpm - 4).coerceAtLeast(30))) }) { Text("−", color = c.textPrimary) }
                Text("${project.bpm} BPM", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                TextButton(onClick = { commitProject(project.copy(bpm = (project.bpm + 4).coerceAtMost(240))) }) { Text("+", color = c.textPrimary) }
            }
        }

        if (focusMode) {
            FocusModeRestorePill(
                label = "Show UI",
                onRestore = { onToggleFocusMode(false) },
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
            )
        }
    }
}
