package com.example.studio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.Context
import com.example.audio.GlobalMidiEventListener
import com.example.audio.MidiInputController
import com.example.audio.PianoAudioEngine
import com.example.music.model.ScoreDocument
import com.example.ui.components.*
import com.example.ui.theme.StudioTheme
import com.example.ui.tutorials.TutorialModuleContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

private enum class StudioSubTab(val label: String) {
    HOME("Dự án"),
    ARRANGE("Track"),
    PLAY_KEYS("Keys"),
    PIANO_ROLL("Roll"),
    MIXER("Mix"),
    BEAT_MAKER("Beat"),
    BEAT_LIBRARY("Free Beat"),
    INSTRUMENTS("Nhạc cụ"),
    VOICE_SATB("SATB"),
    EXPORT("Xuất file")
}

private val PRIMARY_STUDIO_TABS = listOf(
    StudioSubTab.PLAY_KEYS,
    StudioSubTab.ARRANGE,
    StudioSubTab.PIANO_ROLL,
    StudioSubTab.MIXER
)

private val EXTRA_STUDIO_TABS = listOf(
    StudioSubTab.BEAT_MAKER,
    StudioSubTab.BEAT_LIBRARY,
    StudioSubTab.INSTRUMENTS,
    StudioSubTab.VOICE_SATB,
    StudioSubTab.HOME,
    StudioSubTab.EXPORT
)

private val PC_PIANO_KEY_MAP: Map<Key, Int> = mapOf(
    Key.A to 60, // C4
    Key.W to 61, // C#4
    Key.S to 62, // D4
    Key.E to 63, // D#4
    Key.D to 64, // E4
    Key.F to 65, // F4
    Key.T to 66, // F#4
    Key.G to 67, // G4
    Key.Y to 68, // G#4
    Key.H to 69, // A4
    Key.U to 70, // A#4
    Key.J to 71, // B4
    Key.K to 72  // C5
)

private val QUICK_RACK_INSTRUMENTS: List<StudioInstrumentType> = listOf(
    StudioInstrumentType.ACOUSTIC_GRAND,
    StudioInstrumentType.ACOUSTIC_GUITAR,
    StudioInstrumentType.ELECTRIC_GUITAR_CLEAN,
    StudioInstrumentType.ELECTRIC_GUITAR_DRIVE,
    StudioInstrumentType.VIOLIN,
    StudioInstrumentType.BASS,
    StudioInstrumentType.VOCAL_TENOR,
    StudioInstrumentType.VOCAL_BASS,
    StudioInstrumentType.TENOR_SAX,
    StudioInstrumentType.DRUM_KIT
)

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
    onSendScoreToDestination: (ScoreDocument, String) -> Unit, // "score", "play", "hands", "3d", "learn"
    onImportMidiIntoStudio: () -> Unit,
    onOpenGuide: () -> Unit = {},
    onOpenContextGuide: ((TutorialModuleContext) -> Unit)? = null,
    midiInputController: MidiInputController? = null,
    connectedMidiCount: Int = 0,
    onOpenMidiSheet: () -> Unit = {},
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
            localProjects.firstOrNull() ?: createBlankStudioProject().also {
                projectMgr.saveLocal(it)
            }
        )
    }
    var undoStack by remember { mutableStateOf<List<StudioProject>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<StudioProject>>(emptyList()) }
    var subTab by remember { mutableStateOf(StudioSubTab.ARRANGE) }
    var selectedTrackId by remember(project.id) { mutableStateOf(project.tracks.firstOrNull()?.id) }
    var selectedClipId by remember(project.id) { mutableStateOf(project.tracks.firstOrNull()?.clips?.firstOrNull()?.id) }
    var saveStatusText by remember { mutableStateOf("Đã lưu máy") }
    var isExporting by remember { mutableStateOf(false) }
    var instrumentCategory by remember { mutableStateOf("All") }
    var instrumentSearchQuery by remember { mutableStateOf("") }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    val favPrefs = remember(context) { context.getSharedPreferences("piano_studio_inst_prefs", Context.MODE_PRIVATE) }
    var favoriteInstruments by remember(favPrefs) {
        mutableStateOf(favPrefs.getStringSet("favorite_instruments", emptySet())?.toSet() ?: emptySet())
    }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    var moreTabsMenuOpen by remember { mutableStateOf(false) }
    var headerOverflowOpen by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val isPlaying by clock.isPlaying.collectAsState()
    val isRecAudio by clock.isRecordingAudio.collectAsState()
    val isRecMidi by clock.isRecordingMidi.collectAsState()
    val metronomeOn by clock.metronomeEnabled.collectAsState()
    val currentBeat by clock.currentBeat.collectAsState()
    val trackPeaks by clock.trackPeaks.collectAsState()
    val masterPeak by clock.masterPeak.collectAsState()

    val latestProject by rememberUpdatedState(project)
    val latestTrackId by rememberUpdatedState(selectedTrackId)
    val latestClipId by rememberUpdatedState(selectedClipId)
    val latestPlaying by rememberUpdatedState(isPlaying)
    val latestRecMidi by rememberUpdatedState(isRecMidi)
    val latestBeat by rememberUpdatedState(currentBeat)
    val midiPendingStarts = remember { mutableStateMapOf<Int, Pair<Double, Int>>() }

    fun toggleFavoriteInstrument(name: String) {
        val next = if (name in favoriteInstruments) favoriteInstruments - name else favoriteInstruments + name
        favoriteInstruments = next
        favPrefs.edit().putStringSet("favorite_instruments", next).apply()
    }

    fun commitProject(next: StudioProject, pushUndo: Boolean = true) {
        if (pushUndo) {
            undoStack = (undoStack + project).takeLast(25)
            redoStack = emptyList()
        }
        project = next
        clock.syncProjectParameters(next)
        saveStatusText = "Chưa lưu..."
    }

    // Real Global Hardware MIDI playback & multi-track recording listener
    DisposableEffect(midiInputController) {
        val controller = midiInputController ?: return@DisposableEffect onDispose {}
        val listener = object : GlobalMidiEventListener {
            override fun onMidiNoteOn(midi: Int, velocity: Int, channel: Int) {
                val p = latestProject
                val activeTrack = p.tracks.firstOrNull { it.id == latestTrackId } ?: p.tracks.firstOrNull()
                val inst = activeTrack?.instrument ?: StudioInstrumentType.ACOUSTIC_GRAND
                val tid = activeTrack?.id ?: "midi_live"
                clock.noteOnHold("hw_$midi", inst, tid, midi, velocity)
                if (latestRecMidi && activeTrack != null) {
                    scope.launch {
                        midiPendingStarts[midi] = latestBeat to velocity
                    }
                }
            }

            override fun onMidiNoteOff(midi: Int, channel: Int) {
                val p = latestProject
                val activeTrack = p.tracks.firstOrNull { it.id == latestTrackId } ?: p.tracks.firstOrNull()
                val inst = activeTrack?.instrument ?: StudioInstrumentType.ACOUSTIC_GRAND
                clock.noteOffHold("hw_$midi", inst)
                scope.launch {
                    val started = midiPendingStarts.remove(midi)
                    if (started != null && activeTrack != null && latestRecMidi) {
                        val (startBeat, vel) = started
                        val endBeat = latestBeat.coerceAtLeast(startBeat + 0.125)
                        val dur = (endBeat - startBeat).coerceAtLeast(0.125)
                        val curClip = activeTrack.clips.firstOrNull { it.id == latestClipId }
                            ?: activeTrack.clips.firstOrNull()
                        if (curClip != null) {
                            val relStart = (startBeat - curClip.startBeat).coerceAtLeast(0.0)
                            val newNote = StudioMidiNote(midi = midi, startBeat = relStart, durationBeats = dur, velocity = vel)
                            val nextLen = maxOf(curClip.lengthBeats, relStart + dur + 0.5)
                            val nextBars = maxOf(p.totalBars, kotlin.math.ceil((curClip.startBeat + nextLen) / p.timeSigNumerator.coerceAtLeast(1)).toInt())
                            commitProject(
                                p.copy(
                                    totalBars = nextBars,
                                    tracks = p.tracks.map { t ->
                                        if (t.id == activeTrack.id) t.copy(
                                            clips = t.clips.map { cl ->
                                                if (cl.id == curClip.id) cl.copy(notes = cl.notes + newNote, lengthBeats = nextLen) else cl
                                            }
                                        ) else t
                                    }
                                ),
                                pushUndo = false
                            )
                        } else {
                            val nc = StudioClip(
                                name = "MIDI Rec",
                                kind = StudioClipKind.MIDI,
                                startBeat = 0.0,
                                lengthBeats = maxOf(8.0, startBeat + dur + 1.0),
                                notes = listOf(StudioMidiNote(midi = midi, startBeat = startBeat, durationBeats = dur, velocity = vel))
                            )
                            commitProject(
                                p.copy(tracks = p.tracks.map { t -> if (t.id == activeTrack.id) t.copy(clips = t.clips + nc) else t }),
                                pushUndo = false
                            )
                            selectedClipId = nc.id
                        }
                    }
                }
            }

            override fun onSustainPedal(isDown: Boolean) {
                pianoAudioEngine.setSustainPedal(isDown)
            }
        }
        controller.addEventListener(listener)
        onDispose { controller.removeEventListener(listener) }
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

    fun performUndo() {
        undoStack.lastOrNull()?.let { prev ->
            redoStack = redoStack + project
            undoStack = undoStack.dropLast(1)
            project = prev
            clock.syncProjectParameters(prev)
            onNotify("Undo")
        }
    }

    fun performRedo() {
        redoStack.lastOrNull()?.let { nxt ->
            undoStack = undoStack + project
            redoStack = redoStack.dropLast(1)
            project = nxt
            clock.syncProjectParameters(nxt)
            onNotify("Redo")
        }
    }

    fun toggleRecordAudio() {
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
    }

    fun addTrackForInstrument(inst: StudioInstrumentType) {
        val col = StudioTrackColors.palette[project.tracks.size % StudioTrackColors.palette.size]
        val t = StudioTrack(name = inst.shortName, instrument = inst, colorArgb = col)
        commitProject(project.copy(tracks = project.tracks + t))
        selectedTrackId = t.id
        onNotify("Added ${inst.displayName} track")
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val noMod = !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
                when {
                    event.key == Key.Spacebar && noMod -> {
                        if (isPlaying) clock.pause() else clock.play(project)
                        true
                    }
                    (event.key == Key.Enter || event.key == Key.MoveHome) && noMod -> {
                        clock.stop()
                        true
                    }
                    event.key == Key.R && noMod -> {
                        toggleRecordAudio()
                        true
                    }
                    event.key == Key.L && noMod -> {
                        commitProject(project.copy(loopEnabled = !project.loopEnabled), pushUndo = false)
                        true
                    }
                    event.key == Key.M && noMod -> {
                        clock.setMetronome(!metronomeOn)
                        true
                    }
                    event.key == Key.Z && event.isCtrlPressed && !event.isShiftPressed -> {
                        performUndo()
                        true
                    }
                    ((event.key == Key.Z && event.isShiftPressed) || event.key == Key.Y) && event.isCtrlPressed -> {
                        performRedo()
                        true
                    }
                    event.key == Key.F11 || (event.key == Key.F && event.isCtrlPressed && event.isShiftPressed) -> {
                        onToggleFocusMode(!focusMode)
                        true
                    }
                    event.key == Key.One && noMod -> { subTab = StudioSubTab.HOME; true }
                    event.key == Key.Two && noMod -> { subTab = StudioSubTab.ARRANGE; true }
                    event.key == Key.Three && noMod -> { subTab = StudioSubTab.PLAY_KEYS; true }
                    event.key == Key.Four && noMod -> { subTab = StudioSubTab.PIANO_ROLL; true }
                    event.key == Key.Five && noMod -> { subTab = StudioSubTab.MIXER; true }
                    event.key == Key.Six && noMod -> { subTab = StudioSubTab.INSTRUMENTS; true }
                    event.key == Key.Seven && noMod -> { subTab = StudioSubTab.VOICE_SATB; true }
                    event.key == Key.Eight && noMod -> { subTab = StudioSubTab.EXPORT; true }
                    noMod && PC_PIANO_KEY_MAP.containsKey(event.key) -> {
                        val midi = PC_PIANO_KEY_MAP[event.key]!!
                        val activeTrack = project.tracks.firstOrNull { it.id == selectedTrackId } ?: project.tracks.firstOrNull()
                        val inst = activeTrack?.instrument ?: StudioInstrumentType.ACOUSTIC_GRAND
                        clock.auditionNote(inst, activeTrack?.id ?: "pc_key", midi, 98)
                        true
                    }
                    else -> false
                }
            }
    ) {
        val isWideDesktop = maxWidth >= 900.dp
        val isCompactPhone = maxWidth < 600.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // BandLab / FL Studio Mobile-inspired Top Console Header + Workspace Dock
            AnimatedVisibility(visible = !focusMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                ) {
                    val saveProjectAction: () -> Unit = {
                        val saved = projectMgr.saveLocal(project)
                        project = saved
                        localProjects = projectMgr.listLocalProjects()
                        scope.launch {
                            projectMgr.syncProjectToCloud(saved)
                                .onSuccess { saveStatusText = "Đã đồng bộ"; onNotify("Đã lưu & đồng bộ dự án.") }
                                .onFailure { saveStatusText = "Đã lưu máy"; onNotify("Đã lưu trên máy.") }
                        }
                    }
                    val openGuideAction: () -> Unit = {
                        val ctx = when (subTab) {
                            StudioSubTab.HOME -> TutorialModuleContext.STUDIO_HOME
                            StudioSubTab.PLAY_KEYS -> TutorialModuleContext.STUDIO_KEYS
                            StudioSubTab.ARRANGE -> TutorialModuleContext.STUDIO_ARRANGE
                            StudioSubTab.BEAT_MAKER -> TutorialModuleContext.STUDIO_ARRANGE
                            StudioSubTab.BEAT_LIBRARY -> TutorialModuleContext.STUDIO_ARRANGE
                            StudioSubTab.PIANO_ROLL -> TutorialModuleContext.STUDIO_PIANO_ROLL
                            StudioSubTab.MIXER -> TutorialModuleContext.STUDIO_MIXER
                            StudioSubTab.INSTRUMENTS -> TutorialModuleContext.STUDIO_INSTRUMENTS
                            StudioSubTab.VOICE_SATB -> TutorialModuleContext.STUDIO_VOICE_SATB
                            StudioSubTab.EXPORT -> TutorialModuleContext.STUDIO_EXPORT
                        }
                        if (onOpenContextGuide != null) onOpenContextGuide(ctx) else onOpenGuide()
                    }

                    if (isCompactPhone) {
                        // Clean 2-row BandLab-style mobile header (zero text wrapping!)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        renameDraft = project.title
                                        showRenameDialog = true
                                    }
                                    .padding(vertical = 8.dp)
                                    .testTag("studio_rename_trigger"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = project.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    Icons.Outlined.Edit,
                                    contentDescription = "Đổi tên dự án",
                                    tint = c.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            IconButton(
                                onClick = { performUndo() },
                                enabled = undoStack.isNotEmpty(),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_undo_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Undo,
                                    contentDescription = "Hoàn tác",
                                    tint = if (undoStack.isNotEmpty()) c.textPrimary else c.textMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { performRedo() },
                                enabled = redoStack.isNotEmpty(),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_redo_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Redo,
                                    contentDescription = "Làm lại",
                                    tint = if (redoStack.isNotEmpty()) c.textPrimary else c.textMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { headerOverflowOpen = true },
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_header_more")
                                ) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "Tùy chọn Studio", tint = c.textPrimary, modifier = Modifier.size(20.dp))
                                }
                                DropdownMenu(
                                    expanded = headerOverflowOpen,
                                    onDismissRequest = { headerOverflowOpen = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Lưu & đồng bộ dự án") },
                                        leadingIcon = { Icon(Icons.Outlined.Save, contentDescription = null, tint = c.secondary) },
                                        onClick = { headerOverflowOpen = false; saveProjectAction() },
                                        modifier = Modifier.testTag("studio_save_button")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Toàn màn hình") },
                                        leadingIcon = { Icon(Icons.Outlined.Fullscreen, contentDescription = null, tint = c.textPrimary) },
                                        onClick = { headerOverflowOpen = false; onToggleFocusMode(true) },
                                        modifier = Modifier.testTag("studio_focus_button")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Hướng dẫn tab này") },
                                        leadingIcon = { Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = c.primary) },
                                        onClick = { headerOverflowOpen = false; openGuideAction() },
                                        modifier = Modifier.testTag("studio_guide_button")
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 10.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = c.primaryContainer.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${project.bpm} BPM · ${project.timeSigNumerator}/${project.timeSigDenominator}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "${project.tracks.size} track · $saveStatusText",
                                fontSize = 11.sp,
                                color = c.textMuted,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                onClick = onOpenMidiSheet,
                                shape = RoundedCornerShape(50),
                                color = if (connectedMidiCount > 0) c.successContainer else c.surfaceElevated,
                                border = BorderStroke(0.9.dp, if (connectedMidiCount > 0) c.success.copy(alpha = 0.55f) else c.border),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_midi_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Cable,
                                        contentDescription = "Kết nối MIDI",
                                        tint = if (connectedMidiCount > 0) c.success else c.textSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (connectedMidiCount > 0) "MIDI $connectedMidiCount" else "MIDI",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (connectedMidiCount > 0) c.success else c.textSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    } else {
                        // Wide / Landscape single-row DAW header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        renameDraft = project.title
                                        showRenameDialog = true
                                    }
                                    .testTag("studio_rename_trigger")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = project.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = "Đổi tên dự án",
                                        tint = c.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = c.primaryContainer.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "${project.bpm} BPM · ${project.timeSigNumerator}/${project.timeSigDenominator}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.primary,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = "${project.tracks.size} track · $saveStatusText",
                                        fontSize = 10.5.sp,
                                        color = c.textMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { performUndo() },
                                enabled = undoStack.isNotEmpty(),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_undo_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Undo,
                                    contentDescription = "Hoàn tác",
                                    tint = if (undoStack.isNotEmpty()) c.textPrimary else c.textMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            IconButton(
                                onClick = { performRedo() },
                                enabled = redoStack.isNotEmpty(),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_redo_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Redo,
                                    contentDescription = "Làm lại",
                                    tint = if (redoStack.isNotEmpty()) c.textPrimary else c.textMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Surface(
                                onClick = onOpenMidiSheet,
                                shape = RoundedCornerShape(50),
                                color = if (connectedMidiCount > 0) c.successContainer else c.surfaceElevated,
                                border = BorderStroke(1.dp, if (connectedMidiCount > 0) c.success.copy(alpha = 0.55f) else c.border),
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_midi_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Cable,
                                        contentDescription = "Kết nối MIDI",
                                        tint = if (connectedMidiCount > 0) c.success else c.textSecondary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (connectedMidiCount > 0) "MIDI $connectedMidiCount" else "MIDI",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (connectedMidiCount > 0) c.success else c.textSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            IconButton(
                                onClick = openGuideAction,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_guide_button")
                            ) {
                                Icon(Icons.Outlined.HelpOutline, contentDescription = "Hướng dẫn tab Studio hiện tại", tint = c.primary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = saveProjectAction,
                                modifier = Modifier.testTag("studio_save_button")
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = "Lưu dự án", tint = c.secondary, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = { onToggleFocusMode(true) },
                                modifier = Modifier.testTag("studio_focus_button")
                            ) {
                                Icon(Icons.Outlined.Fullscreen, contentDescription = "Toàn màn hình", tint = c.textSecondary, modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    // Symmetric 5-Slot Studio Workflow Bar (no chaotic scrolling!)
                    Surface(
                        color = c.surfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.7.dp, c.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PRIMARY_STUDIO_TABS.forEach { tab ->
                                val selected = subTab == tab
                                val icon = when (tab) {
                                    StudioSubTab.PLAY_KEYS -> Icons.Outlined.Piano
                                    StudioSubTab.ARRANGE -> Icons.Outlined.Layers
                                    StudioSubTab.PIANO_ROLL -> Icons.Outlined.GridOn
                                    StudioSubTab.MIXER -> Icons.Outlined.Tune
                                    else -> Icons.Outlined.MoreHoriz
                                }
                                Surface(
                                    onClick = { subTab = tab },
                                    color = if (selected) c.secondaryContainer else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                    border = if (selected) BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.7f)) else null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .testTag("studio_tab_${tab.name.lowercase()}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            icon,
                                            contentDescription = null,
                                            tint = if (selected) c.secondary else c.textMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = tab.label,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) c.secondary else c.textSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // 5th Slot: Clean "Thêm ▾" menu housing secondary Studio tools
                            val inExtra = subTab in EXTRA_STUDIO_TABS
                            Box(modifier = Modifier.weight(1f)) {
                                Surface(
                                    onClick = { moreTabsMenuOpen = true },
                                    color = if (inExtra) c.secondaryContainer else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp),
                                    border = if (inExtra) BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.7f)) else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 42.dp)
                                        .testTag("studio_tab_more")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = if (inExtra) subTab.label else "Thêm",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (inExtra) FontWeight.Bold else FontWeight.Medium,
                                            color = if (inExtra) c.secondary else c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Icon(
                                            Icons.Outlined.ArrowDropDown,
                                            contentDescription = "Công cụ khác",
                                            tint = if (inExtra) c.secondary else c.textMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = moreTabsMenuOpen,
                                    onDismissRequest = { moreTabsMenuOpen = false }
                                ) {
                                    EXTRA_STUDIO_TABS.forEach { tab ->
                                        val icon = when (tab) {
                                            StudioSubTab.BEAT_MAKER -> Icons.Outlined.GridView
                                            StudioSubTab.BEAT_LIBRARY -> Icons.Outlined.LibraryMusic
                                            StudioSubTab.INSTRUMENTS -> Icons.Outlined.MusicNote
                                            StudioSubTab.VOICE_SATB -> Icons.Outlined.RecordVoiceOver
                                            StudioSubTab.HOME -> Icons.Outlined.FolderOpen
                                            StudioSubTab.EXPORT -> Icons.Outlined.FileDownload
                                            else -> Icons.Outlined.MoreHoriz
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (tab) {
                                                        StudioSubTab.BEAT_MAKER -> "Beat Maker & Drum Machine"
                                                        StudioSubTab.BEAT_LIBRARY -> "Thư viện Beat Free (${FreeBeatCatalog.assets.size})"
                                                        StudioSubTab.INSTRUMENTS -> "Kho Nhạc cụ (${StudioInstrumentType.entries.size})"
                                                        StudioSubTab.VOICE_SATB -> "Vocal & SATB"
                                                        StudioSubTab.HOME -> "Dự án của tôi"
                                                        StudioSubTab.EXPORT -> "Xuất file / Gửi mode"
                                                        else -> tab.label
                                                    },
                                                    fontWeight = if (subTab == tab) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    icon,
                                                    contentDescription = null,
                                                    tint = if (subTab == tab) c.secondary else c.textSecondary
                                                )
                                            },
                                            onClick = {
                                                subTab = tab
                                                moreTabsMenuOpen = false
                                            },
                                            modifier = Modifier.testTag("studio_tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
                }
            }

            // Main Active Sub-Workspace (with fixed BandLab Quick Rack on wide PC screens)
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (isWideDesktop && !focusMode) {
                    StudioPcQuickRack(
                        project = project,
                        selectedTrackId = selectedTrackId,
                        onSelectTrack = { tid -> selectedTrackId = tid },
                        onToggleMute = { tid ->
                            commitProject(project.copy(tracks = project.tracks.map { if (it.id == tid) it.copy(muted = !it.muted) else it }), pushUndo = false)
                        },
                        onToggleSolo = { tid ->
                            commitProject(project.copy(tracks = project.tracks.map { if (it.id == tid) it.copy(solo = !it.solo) else it }), pushUndo = false)
                        },
                        onQuickAddInstrument = { inst -> addTrackForInstrument(inst) },
                        modifier = Modifier
                            .width(228.dp)
                            .fillMaxHeight()
                            .background(c.surface)
                            .testTag("studio_pc_quick_rack")
                    )
                    VerticalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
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
                                                val p = createBlankStudioProject()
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
                                            IconButton(onClick = {
                                                projectMgr.deleteLocal(lp.id)
                                                val remaining = projectMgr.listLocalProjects()
                                                if (remaining.isEmpty()) {
                                                    val blank = createBlankStudioProject()
                                                    projectMgr.saveLocal(blank)
                                                    localProjects = projectMgr.listLocalProjects()
                                                    project = blank
                                                } else {
                                                    localProjects = remaining
                                                    if (lp.id == project.id) project = remaining.first()
                                                }
                                            }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = c.error) }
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
                                val remaining = project.tracks.filterNot { it.id == tid }
                                commitProject(project.copy(tracks = remaining))
                                if (selectedTrackId == tid) {
                                    selectedTrackId = remaining.firstOrNull()?.id
                                    selectedClipId = remaining.firstOrNull()?.clips?.firstOrNull()?.id
                                }
                            },
                            onSeek = clock::seek
                        )
                    }

                    StudioSubTab.PLAY_KEYS -> {
                        StudioSingAlongKeyboard(
                            project = project,
                            clock = clock,
                            isPlaying = isPlaying,
                            currentBeat = currentBeat,
                            isRecAudio = isRecAudio,
                            focusMode = focusMode,
                            onToggleFocusMode = onToggleFocusMode,
                            onStartPlayback = { if (!isPlaying) clock.play(project) },
                            onPausePlayback = { if (isPlaying) clock.pause() },
                            onToggleMicRecord = ::toggleRecordAudio,
                            onToggleMuteTrack = { tid ->
                                commitProject(
                                    project.copy(
                                        tracks = project.tracks.map { if (it.id == tid) it.copy(muted = !it.muted) else it }
                                    ),
                                    pushUndo = false
                                )
                            },
                            onUpsertRoleClip = { role, inst, clipName, notes, replaceExisting ->
                                val endBeat = (notes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0).coerceAtLeast(4.0)
                                val newClip = StudioClip(
                                    name = clipName,
                                    kind = StudioClipKind.MIDI,
                                    startBeat = 0.0,
                                    lengthBeats = endBeat,
                                    notes = notes
                                )
                                val existing = project.tracks.firstOrNull { it.name == role.trackName }
                                val nextBars = maxOf(project.totalBars, kotlin.math.ceil(endBeat / project.timeSigNumerator.coerceAtLeast(1)).toInt() + 1)
                                if (existing != null) {
                                    commitProject(
                                        project.copy(
                                            totalBars = nextBars,
                                            loopEndBeat = maxOf(project.loopEndBeat, (nextBars * project.timeSigNumerator).toDouble()),
                                            tracks = project.tracks.map { t ->
                                                if (t.id == existing.id) {
                                                    val clips = if (replaceExisting) listOf(newClip) else t.clips + newClip
                                                    t.copy(instrument = inst, clips = clips)
                                                } else t
                                            }
                                        )
                                    )
                                    selectedTrackId = existing.id
                                    selectedClipId = newClip.id
                                } else {
                                    val newTrack = StudioTrack(
                                        name = role.trackName,
                                        instrument = inst,
                                        colorArgb = role.colorArgb,
                                        clips = listOf(newClip)
                                    )
                                    commitProject(
                                        project.copy(
                                            totalBars = nextBars,
                                            loopEndBeat = maxOf(project.loopEndBeat, (nextBars * project.timeSigNumerator).toDouble()),
                                            tracks = project.tracks + newTrack
                                        )
                                    )
                                    selectedTrackId = newTrack.id
                                    selectedClipId = newClip.id
                                }
                            },
                            onNotify = onNotify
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

                    StudioSubTab.BEAT_MAKER -> {
                        BeatMakerPanel(
                            project = project,
                            synthEngine = clock.synthEngine,
                            onBpmChange = { newBpm ->
                                commitProject(project.copy(bpm = newBpm.coerceIn(40, 240)), pushUndo = false)
                            },
                            onInsertPatternIntoTracks = { drumKit, drumNotes, bassNotes, genreLabel ->
                                val newTracks = ArrayList<StudioTrack>()
                                val existingDrum = project.tracks.firstOrNull { it.instrument.isDrumKit }
                                var updatedTracks = project.tracks
                                val drumLen = maxOf(4.0, kotlin.math.ceil(drumNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0))
                                val drumClip = StudioClip(
                                    name = "$genreLabel Drums",
                                    kind = StudioClipKind.MIDI,
                                    startBeat = 0.0,
                                    lengthBeats = drumLen,
                                    notes = drumNotes
                                )
                                if (existingDrum != null) {
                                    updatedTracks = updatedTracks.map { t ->
                                        if (t.id == existingDrum.id) t.copy(instrument = drumKit, clips = t.clips + drumClip) else t
                                    }
                                } else {
                                    newTracks += StudioTrack(
                                        name = "$genreLabel Kit",
                                        instrument = drumKit,
                                        colorArgb = StudioTrackColors.palette[updatedTracks.size % StudioTrackColors.palette.size],
                                        clips = listOf(drumClip)
                                    )
                                }
                                if (bassNotes.isNotEmpty()) {
                                    val bassLen = maxOf(4.0, kotlin.math.ceil(bassNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 4.0))
                                    val bassClip = StudioClip(
                                        name = "$genreLabel Bass",
                                        kind = StudioClipKind.MIDI,
                                        startBeat = 0.0,
                                        lengthBeats = bassLen,
                                        notes = bassNotes
                                    )
                                    newTracks += StudioTrack(
                                        name = "$genreLabel Bass",
                                        instrument = StudioInstrumentType.SUB_BASS,
                                        colorArgb = StudioTrackColors.palette[(updatedTracks.size + newTracks.size) % StudioTrackColors.palette.size],
                                        clips = listOf(bassClip)
                                    )
                                }
                                val finalTracks = updatedTracks + newTracks
                                val requiredBars = maxOf(project.totalBars, kotlin.math.ceil(drumLen / project.timeSigNumerator.coerceAtLeast(1)).toInt() + 1)
                                commitProject(project.copy(totalBars = requiredBars, tracks = finalTracks))
                                selectedTrackId = newTracks.firstOrNull()?.id ?: existingDrum?.id
                                selectedClipId = drumClip.id
                                subTab = StudioSubTab.ARRANGE
                                onNotify("Đã chèn pattern $genreLabel vào Timeline!")
                            }
                        )
                    }

                    StudioSubTab.BEAT_LIBRARY -> {
                        FreeBeatLibraryPanel(
                            project = project,
                            synthEngine = clock.synthEngine,
                            onInsertAsset = { payload ->
                                val col = StudioTrackColors.palette[project.tracks.size % StudioTrackColors.palette.size]
                                val newTrack = StudioTrack(
                                    name = payload.trackLabel,
                                    instrument = payload.instrument,
                                    colorArgb = col,
                                    clips = listOf(payload.clip)
                                )
                                val nextBpm = payload.suggestedBpm ?: project.bpm
                                val nextBars = maxOf(
                                    project.totalBars,
                                    kotlin.math.ceil((payload.clip.startBeat + payload.clip.lengthBeats) / project.timeSigNumerator.coerceAtLeast(1)).toInt() + 1
                                )
                                commitProject(
                                    project.copy(
                                        bpm = nextBpm,
                                        totalBars = nextBars,
                                        loopEndBeat = maxOf(project.loopEndBeat, (nextBars * project.timeSigNumerator).toDouble()),
                                        tracks = project.tracks + newTrack
                                    )
                                )
                                selectedTrackId = newTrack.id
                                selectedClipId = payload.clip.id
                                subTab = StudioSubTab.ARRANGE
                                onNotify("Đã chèn \"${payload.clip.name}\" (${payload.instrument.shortName}) vào Timeline!")
                            }
                        )
                    }

                    StudioSubTab.INSTRUMENTS -> {
                        val categories = remember { listOf("All") + StudioInstrumentType.entries.map { it.category }.distinct() }
                        val filteredInstruments = remember(instrumentCategory, instrumentSearchQuery, showFavoritesOnly, favoriteInstruments) {
                            val q = instrumentSearchQuery.trim().lowercase()
                            StudioInstrumentType.entries.filter { inst ->
                                val matchCat = instrumentCategory == "All" || inst.category == instrumentCategory
                                val matchFav = !showFavoritesOnly || inst.name in favoriteInstruments
                                val matchQuery = q.isEmpty() ||
                                    inst.displayName.lowercase().contains(q) ||
                                    inst.category.lowercase().contains(q) ||
                                    inst.engineLabel.lowercase().contains(q)
                                matchCat && matchFav && matchQuery
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                StudioSectionHeader(
                                    label = "Kho Nhạc cụ (${StudioInstrumentType.entries.size} loại)",
                                    subtitle = "Piano mộc dùng Salamander Sample Bank. Các nhạc cụ còn lại dùng DSP tổng hợp thời gian thực & đánh dấu trung thực các slot sẵn sàng mở rộng SF2."
                                )
                            }
                            item {
                                OutlinedTextField(
                                    value = instrumentSearchQuery,
                                    onValueChange = { instrumentSearchQuery = it },
                                    singleLine = true,
                                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = c.textMuted) },
                                    trailingIcon = {
                                        if (instrumentSearchQuery.isNotEmpty()) {
                                            IconButton(onClick = { instrumentSearchQuery = "" }) {
                                                Icon(Icons.Outlined.Close, contentDescription = "Xoá tìm kiếm", tint = c.textMuted)
                                            }
                                        }
                                    },
                                    placeholder = { Text("Tìm Piano, Đàn tranh, Sáo trúc, 808, Guitar...") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("studio_inst_search")
                                )
                            }
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = showFavoritesOnly,
                                        onClick = { showFavoritesOnly = !showFavoritesOnly },
                                        leadingIcon = {
                                            Icon(
                                                if (showFavoritesOnly) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        shape = StudioTokens.ControlShape,
                                        label = {
                                            Text(
                                                text = "Yêu thích (${favoriteInstruments.size})",
                                                maxLines = 1,
                                                softWrap = false,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = c.primaryContainer,
                                            selectedLabelColor = c.onPrimaryContainer
                                        ),
                                        modifier = Modifier.testTag("studio_inst_fav_filter")
                                    )
                                    categories.forEach { cat ->
                                        val selected = instrumentCategory == cat
                                        FilterChip(
                                            selected = selected,
                                            onClick = { instrumentCategory = cat },
                                            shape = StudioTokens.ControlShape,
                                            label = {
                                                Text(
                                                    text = cat,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = c.secondaryContainer,
                                                selectedLabelColor = c.secondary
                                            ),
                                            modifier = Modifier.testTag("studio_inst_cat_${cat.lowercase()}")
                                        )
                                    }
                                }
                            }
                            if (filteredInstruments.isEmpty()) {
                                item {
                                    StudioEmptyState(
                                        icon = Icons.Outlined.SearchOff,
                                        title = "Không tìm thấy nhạc cụ",
                                        description = "Thử xoá từ khoá hoặc tắt bộ lọc Yêu thích."
                                    )
                                }
                            }
                            items(filteredInstruments, key = { it.name }) { inst ->
                                val isFav = inst.name in favoriteInstruments
                                val badgeText = when {
                                    inst.isSampleBacked -> "Salamander"
                                    inst.engineLabel.contains("SF2", ignoreCase = true) -> "DSP · SF2 Ready"
                                    else -> "Built-in DSP"
                                }
                                StudioCard {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(
                                            onClick = { toggleFavoriteInstrument(inst.name) },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                if (isFav) Icons.Outlined.Star else Icons.Outlined.StarOutline,
                                                contentDescription = if (isFav) "Bỏ yêu thích" else "Thêm yêu thích",
                                                tint = if (isFav) c.secondary else c.textMuted,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(inst.displayName, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(inst.category, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                                Surface(
                                                    color = if (inst.isSampleBacked) c.successContainer else c.primaryContainer,
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = badgeText,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (inst.isSampleBacked) c.success else c.onPrimaryContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StudioSecondaryButton(text = "Nghe", onClick = {
                                                clock.auditionNote(inst, "preview", if (inst.isDrumKit) 36 else 60, 100)
                                            })
                                            StudioPrimaryButton(text = "+ Track", onClick = { addTrackForInstrument(inst) })
                                        }
                                    }
                                }
                            }
                        }
                    }

                    StudioSubTab.VOICE_SATB -> {
                        StudioVoiceSatbPanel(
                            audioClipsDir = projectMgr.audioClipsDir,
                            onAuditionNote = { inst, midi, vel ->
                                clock.auditionNote(inst, "satb_${inst.name}", midi, vel)
                            },
                            onAddAudioTrack = { trackName, audioFileName, lengthBeats ->
                                val col = StudioTrackColors.palette[project.tracks.size % StudioTrackColors.palette.size]
                                val t = StudioTrack(
                                    name = trackName,
                                    instrument = StudioInstrumentType.VOCAL_TENOR,
                                    colorArgb = col,
                                    clips = listOf(
                                        StudioClip(
                                            name = trackName,
                                            kind = StudioClipKind.AUDIO,
                                            startBeat = 0.0,
                                            lengthBeats = lengthBeats,
                                            audioFileName = audioFileName
                                        )
                                    )
                                )
                                commitProject(project.copy(tracks = project.tracks + t))
                                selectedTrackId = t.id
                                subTab = StudioSubTab.ARRANGE
                                onNotify("Added filtered audio track to timeline.")
                            },
                            onAddSatbTracks = { newTracks, progLabel ->
                                commitProject(project.copy(tracks = project.tracks + newTracks))
                                selectedTrackId = newTracks.firstOrNull()?.id
                                subTab = StudioSubTab.ARRANGE
                                onNotify("Added Grand Piano + SATB choir tracks ($progLabel).")
                            },
                            onNotify = onNotify
                        )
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
                                StudioPrimaryButton(
                                    text = "Send to Learn Mode (Học đàn)",
                                    icon = Icons.Outlined.School,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        onSendScoreToDestination(StudioProjectManager.toScoreDocument(project), "learn")
                                    }
                                )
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
            }

            // BandLab / FL Studio Mobile-style Bottom Transport Deck (retained in Focus Mode)
            HorizontalDivider(thickness = 1.dp, color = c.border)
            Surface(
                color = c.surface,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                val bar = (currentBeat / project.timeSigNumerator).toInt() + 1
                val beat = (currentBeat % project.timeSigNumerator).toInt() + 1
                val toggleMidiRecAction: () -> Unit = {
                    val next = !isRecMidi
                    clock.setMidiRecording(next)
                    if (next && !isPlaying) clock.play(project)
                    onNotify(
                        if (next) {
                            if (connectedMidiCount > 0) "Đang thu MIDI trực tiếp từ bàn phím..."
                            else "Đã bật thu MIDI — kết nối bàn phím MIDI để ghi nốt thật."
                        } else "Đã tắt thu MIDI."
                    )
                }

                if (isCompactPhone) {
                    // Clean 2-row mobile transport deck — 100% visible on 360dp phone, zero hidden controls!
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // LCD Bar.Beat
                            Surface(
                                color = c.bg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "%02d.%d".format(bar, beat),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = c.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            // Compact BPM Stepper
                            Surface(
                                color = c.bg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.8.dp, c.border)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clickable { commitProject(project.copy(bpm = (project.bpm - 4).coerceAtLeast(30))) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text("−", color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                                    Text("${project.bpm} BPM", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textPrimary, maxLines = 1, softWrap = false)
                                    Box(
                                        modifier = Modifier
                                            .clickable { commitProject(project.copy(bpm = (project.bpm + 4).coerceAtMost(240))) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) { Text("+", color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            // Loop & Click compact icon toggles
                            Surface(
                                onClick = { commitProject(project.copy(loopEnabled = !project.loopEnabled), pushUndo = false) },
                                color = if (project.loopEnabled) c.secondaryContainer else c.bg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.8.dp, if (project.loopEnabled) c.secondary else c.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(Icons.Outlined.Loop, contentDescription = "Lặp", tint = if (project.loopEnabled) c.secondary else c.textMuted, modifier = Modifier.size(14.dp))
                                    Text("Lặp", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (project.loopEnabled) c.secondary else c.textMuted, maxLines = 1)
                                }
                            }
                            Surface(
                                onClick = { clock.setMetronome(!metronomeOn) },
                                color = if (metronomeOn) c.secondaryContainer else c.bg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.8.dp, if (metronomeOn) c.secondary else c.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(Icons.Outlined.Timer, contentDescription = "Click", tint = if (metronomeOn) c.secondary else c.textMuted, modifier = Modifier.size(14.dp))
                                    Text("Click", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (metronomeOn) c.secondary else c.textMuted, maxLines = 1)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = { clock.stop() },
                                modifier = Modifier.size(46.dp).testTag("studio_stop")
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = "Dừng", tint = c.textPrimary)
                            }
                            FilledIconButton(
                                onClick = { if (isPlaying) clock.pause() else clock.play(project) },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = if (isPlaying) c.primary else c.secondary,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.size(46.dp).testTag("studio_play_pause")
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Surface(
                                onClick = toggleMidiRecAction,
                                color = if (isRecMidi) c.error.copy(alpha = 0.16f) else c.surfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (isRecMidi) c.error else c.border),
                                modifier = Modifier.heightIn(min = 44.dp).testTag("studio_record_midi_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Outlined.FiberManualRecord, contentDescription = "Thu MIDI từ đàn thật", tint = if (isRecMidi) c.error else c.textSecondary, modifier = Modifier.size(15.dp))
                                    Text("Thu MIDI", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isRecMidi) c.error else c.textSecondary, maxLines = 1, softWrap = false)
                                }
                            }
                            FilledTonalIconButton(
                                onClick = { toggleRecordAudio() },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = if (isRecAudio) c.error.copy(alpha = 0.18f) else c.surfaceElevated
                                ),
                                modifier = Modifier.size(46.dp).testTag("studio_record_button")
                            ) {
                                Icon(Icons.Outlined.Mic, contentDescription = "Thu Mic", tint = if (isRecAudio) c.error else c.textSecondary, modifier = Modifier.size(20.dp))
                            }
                            // Stereo OUT Meter fills remaining space cleanly
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("OUT", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(c.border.copy(alpha = 0.6f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(masterPeak.coerceIn(0f, 1f))
                                            .fillMaxHeight()
                                            .background(
                                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                    listOf(c.success, Color(0xFFF59E0B), c.error)
                                                )
                                            )
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Wide / Landscape single-row DAW transport deck
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { clock.stop() },
                            modifier = Modifier.size(48.dp).testTag("studio_stop")
                        ) {
                            Icon(Icons.Outlined.Stop, contentDescription = "Dừng", tint = c.textPrimary)
                        }
                        FilledIconButton(
                            onClick = { if (isPlaying) clock.pause() else clock.play(project) },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (isPlaying) c.primary else c.secondary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.size(48.dp).testTag("studio_play_pause")
                        ) {
                            Icon(
                                if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Surface(
                            onClick = toggleMidiRecAction,
                            color = if (isRecMidi) c.error.copy(alpha = 0.16f) else c.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isRecMidi) c.error else c.border),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("studio_record_midi_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Outlined.FiberManualRecord, contentDescription = "Thu MIDI từ đàn thật", tint = if (isRecMidi) c.error else c.textSecondary, modifier = Modifier.size(16.dp))
                                Text("MIDI", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isRecMidi) c.error else c.textSecondary, maxLines = 1)
                            }
                        }
                        FilledTonalIconButton(
                            onClick = { toggleRecordAudio() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (isRecAudio) c.error.copy(alpha = 0.18f) else c.surfaceElevated
                            ),
                            modifier = Modifier.size(48.dp).testTag("studio_record_button")
                        ) {
                            Icon(Icons.Outlined.Mic, contentDescription = "Thu Mic", tint = if (isRecAudio) c.error else c.textSecondary, modifier = Modifier.size(20.dp))
                        }
                        Surface(
                            color = c.bg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, c.primary.copy(alpha = 0.35f))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("NHỊP", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                                Text(text = "%02d.%d".format(bar, beat), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = c.primary)
                            }
                        }
                        Surface(
                            color = c.bg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.8.dp, c.border)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { commitProject(project.copy(bpm = (project.bpm - 4).coerceAtLeast(30))) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) { Text("−", color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("BPM", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                                    Text("${project.bpm}", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = c.textPrimary)
                                }
                                IconButton(
                                    onClick = { commitProject(project.copy(bpm = (project.bpm + 4).coerceAtMost(240))) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) { Text("+", color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                            }
                        }
                        FilterChip(
                            selected = project.loopEnabled,
                            onClick = { commitProject(project.copy(loopEnabled = !project.loopEnabled), pushUndo = false) },
                            label = { Text("Lặp", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.Outlined.Loop, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = metronomeOn,
                            onClick = { clock.setMetronome(!metronomeOn) },
                            label = { Text("Click", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.Outlined.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        Surface(
                            color = c.bg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.8.dp, c.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("OUT", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                                Box(
                                    modifier = Modifier.width(56.dp).height(7.dp).clip(RoundedCornerShape(4.dp)).background(c.border.copy(alpha = 0.6f))
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(masterPeak.coerceIn(0f, 1f)).fillMaxHeight().background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                listOf(c.success, Color(0xFFF59E0B), c.error)
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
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

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = c.surface,
            title = { Text("Đổi tên dự án", color = c.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Tên dự án") },
                    modifier = Modifier.fillMaxWidth().testTag("studio_rename_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = renameDraft.trim().ifBlank { "Untitled Session" }.take(80)
                        commitProject(project.copy(title = cleaned))
                        showRenameDialog = false
                        onNotify("Đã đổi tên dự án: $cleaned")
                    },
                    modifier = Modifier.testTag("studio_rename_confirm")
                ) {
                    Text("Lưu", color = c.primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Huỷ", color = c.textMuted)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioPcQuickRack(
    project: StudioProject,
    selectedTrackId: String?,
    onSelectTrack: (String) -> Unit,
    onToggleMute: (String) -> Unit,
    onToggleSolo: (String) -> Unit,
    onQuickAddInstrument: (StudioInstrumentType) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Tracks (${project.tracks.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = c.secondary
        )
        project.tracks.forEach { t ->
            val selected = t.id == selectedTrackId
            Surface(
                color = if (selected) c.secondaryContainer.copy(alpha = 0.4f) else c.bg,
                shape = StudioTokens.ControlShape,
                border = BorderStroke(if (selected) 1.dp else 0.6.dp, if (selected) c.secondary else c.border),
                onClick = { onSelectTrack(t.id) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(t.colorArgb))
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = t.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = t.instrument.shortName,
                            fontSize = 10.sp,
                            color = c.textMuted,
                            maxLines = 1
                        )
                    }
                    IconButton(
                        onClick = { onToggleMute(t.id) }
                    ) {
                        Text(
                            text = "M",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (t.muted) c.error else c.textMuted
                        )
                    }
                    IconButton(
                        onClick = { onToggleSolo(t.id) }
                    ) {
                        Text(
                            text = "S",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (t.solo) c.secondary else c.textMuted
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
        Text(
            text = "Quick Add Rack",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = c.textPrimary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QUICK_RACK_INSTRUMENTS.forEach { inst ->
                FilterChip(
                    selected = false,
                    onClick = { onQuickAddInstrument(inst) },
                    label = { Text("+ ${inst.shortName}", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                    shape = StudioTokens.ControlShape
                )
            }
        }

        HorizontalDivider(thickness = StudioTokens.BorderHairline, color = c.border)
        Surface(
            color = c.bg,
            shape = StudioTokens.ControlShape,
            border = BorderStroke(0.6.dp, c.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("PC Shortcuts", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = c.secondary)
                Text("Space: Play / Pause", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text("Enter / Home: Stop", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text("R: Record · L: Loop · M: Click", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text("Ctrl+Z / Y: Undo / Redo", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text("1–7: Switch Tabs · F11: Focus", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                Text("A–K: Play C4–C5 Keys", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
            }
        }
    }
}
