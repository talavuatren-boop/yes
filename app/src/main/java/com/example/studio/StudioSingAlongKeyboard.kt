package com.example.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.piano.PianoKeyboardGeometry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Compact, luminous, scientific multi-layer keyboard workstation inside Studio (`Keys`).
 * Organizes all 5 production roles (`Đệm`, `Melody`, `Bass`, `Vocal`, `Bè phụ`) into
 * one clean segmented bar + one collapsible dropdown deck + a bright Pearl Ivory keyboard.
 */
@Composable
internal fun StudioSingAlongKeyboard(
    project: StudioProject,
    clock: StudioPlaybackClock,
    isPlaying: Boolean,
    currentBeat: Double,
    isRecAudio: Boolean,
    focusMode: Boolean,
    onToggleFocusMode: (Boolean) -> Unit,
    onStartPlayback: () -> Unit,
    onPausePlayback: () -> Unit,
    onToggleMicRecord: () -> Unit,
    onToggleMuteTrack: (String) -> Unit,
    onUpsertRoleClip: (
        role: KeyboardRole,
        instrument: StudioInstrumentType,
        clipName: String,
        notes: List<StudioMidiNote>,
        replaceExisting: Boolean
    ) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var lightStyle by remember { mutableStateOf(true) } // Default bright Pearl Ivory studio look
    var activeRole by remember { mutableStateOf(KeyboardRole.CHORDS) }
    var activeInstrument by remember { mutableStateOf(KeyboardRole.CHORDS.defaultInstrument) }
    var selectedKey by remember { mutableStateOf(SingAlongTheory.keyDefs.first()) }
    var playStyle by remember { mutableStateOf(AccompPlayStyle.BALLAD) }
    var bassGroove by remember { mutableStateOf(BassGrooveStyle.ROOT_FIFTH) }
    var harmonyMode by remember { mutableStateOf(VocalHarmonyMode.THIRD_UP) }
    var sustainEnabled by remember { mutableStateOf(true) }
    var showScaleGuide by remember { mutableStateOf(true) }
    var showTopControls by remember { mutableStateOf(true) }
    var quantizeOn by remember { mutableStateOf(true) }

    // Compact dropdown state
    var instMenuOpen by remember { mutableStateOf(false) }
    var keyMenuOpen by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }
    var layersMenuOpen by remember { mutableStateOf(false) }

    var octaveShift by remember { mutableIntStateOf(0) }
    var spanIdx by remember { mutableIntStateOf(1) }
    val spans = remember { listOf("2 Q.8" to 24, "2.5 Q.8" to 29, "3 Q.8" to 36) }

    fun switchRole(role: KeyboardRole) {
        activeRole = role
        activeInstrument = role.defaultInstrument
        octaveShift = role.defaultOctaveShift
    }

    val minMidi = (48 + octaveShift * 12).coerceIn(24, 72)
    val maxMidi = (minMidi + spans[spanIdx].second).coerceAtMost(96)
    val keys = remember(minMidi, maxMidi) { PianoKeyboardGeometry.buildKeys(minMidi, maxMidi) }

    // Bright, cheerful Daylight Pearl palette vs Refined Warm Studio Slate
    val deckBg = if (lightStyle) Color(0xFFF6F4EE) else Color(0xFF1A1E29)
    val cardBg = if (lightStyle) Color(0xFFFFFFFF) else Color(0xFF232836)
    val chipBg = if (lightStyle) Color(0xFFEFECE4) else Color(0xFF2D3344)
    val borderCol = if (lightStyle) Color(0xFFDED9CE) else Color(0xFF394054)
    val inkPrimary = if (lightStyle) Color(0xFF1F2430) else Color(0xFFF2F4F8)
    val inkSecondary = if (lightStyle) Color(0xFF5D6475) else Color(0xFFAEB6C8)
    val roleAccent = remember(activeRole, lightStyle) { roleDisplayAccent(activeRole, lightStyle) }

    // Live MIDI overdub recording state
    var isRecordingKeys by remember { mutableStateOf(false) }
    var liveRecordedNotes by remember { mutableStateOf<List<StudioMidiNote>>(emptyList()) }
    var activeRecStarts by remember { mutableStateOf<Map<Int, List<Pair<Int, Double>>>>(emptyMap()) }

    var pressedMidis by remember { mutableStateOf(emptySet<Int>()) }
    var litPadMidis by remember { mutableStateOf(emptySet<Int>()) }
    var sustainedVoices by remember { mutableStateOf<Map<Int, List<Pair<String, StudioInstrumentType>>>>(emptyMap()) }

    var recordedChords by remember { mutableStateOf<List<DiatonicChord>>(emptyList()) }
    var recordedBassBars by remember { mutableStateOf<List<DiatonicChord>>(emptyList()) }

    val chords = remember(selectedKey) { SingAlongTheory.buildDiatonicChords(selectedKey) }
    val scalePcs = remember(selectedKey) { SingAlongTheory.scalePitchClasses(selectedKey) }
    val roleTracks = remember(project.tracks) {
        KeyboardRole.entries.associateWith { role -> project.tracks.firstOrNull { it.name == role.trackName } }
    }
    val createdLayers = remember(roleTracks) {
        KeyboardRole.entries.mapNotNull { role -> roleTracks[role]?.let { role to it } }
    }

    fun releaseAllSustained() {
        sustainedVoices.values.flatten().forEach { (vid, inst) -> clock.noteOffHold(vid, inst) }
        sustainedVoices = emptyMap()
        pressedMidis = emptySet()
    }

    fun finalizeRecordedNotes(saveLabel: String? = null) {
        val nowBeat = currentBeat
        val pending = activeRecStarts.values.flatten().map { (midi, st) ->
            val qStart = if (quantizeOn) SingAlongTheory.quantizeBeat(st, 0.25) else st
            val rawDur = (nowBeat - st).coerceAtLeast(0.25)
            StudioMidiNote(midi = midi, startBeat = qStart, durationBeats = rawDur, velocity = 92)
        }
        val all = (liveRecordedNotes + pending).sortedBy { it.startBeat }
        activeRecStarts = emptyMap()
        liveRecordedNotes = emptyList()
        isRecordingKeys = false
        if (all.isNotEmpty()) {
            val clipLabel = saveLabel ?: "${activeRole.trackName} Take"
            onUpsertRoleClip(activeRole, activeInstrument, clipLabel, all, false)
            onNotify("Đã ghi ${all.size} nốt vào track ${activeRole.trackName}!")
        } else {
            onNotify("Chưa có nốt nào được ghi.")
        }
    }

    DisposableEffect(Unit) {
        onDispose { releaseAllSustained() }
    }

    fun soundMidisForKey(midi: Int): List<Int> =
        if (activeRole == KeyboardRole.BACKING_VOCAL && harmonyMode != VocalHarmonyMode.OFF) {
            listOf(midi) + harmonyMode.diatonicOffsets.map { SingAlongTheory.transposeDiatonic(midi, selectedKey, it) }
        } else {
            listOf(midi)
        }

    fun triggerChordPad(chord: DiatonicChord) {
        recordedChords = (recordedChords + chord).takeLast(16)
        litPadMidis = chord.midis.toSet()
        val tid = roleTracks[KeyboardRole.CHORDS]?.id ?: "accomp_${activeInstrument.name}"
        val beatMs = (60_000f / project.bpm.coerceIn(50, 180)).toLong()
        scope.launch {
            when (playStyle) {
                AccompPlayStyle.BLOCK -> chord.midis.forEachIndexed { idx, midi ->
                    clock.auditionNote(activeInstrument, tid, midi, if (idx == 0) 92 else 78, durationMs = (beatMs * 2.2f).toLong())
                }
                AccompPlayStyle.ARPEGGIO -> {
                    val step = (beatMs * 0.45f).toLong().coerceIn(90L, 320L)
                    chord.midis.forEachIndexed { idx, midi ->
                        clock.auditionNote(activeInstrument, tid, midi, if (idx == 0) 96 else 78, durationMs = (beatMs * 1.8f).toLong())
                        delay(step)
                    }
                }
                AccompPlayStyle.BALLAD -> {
                    val r = chord.midis[0]
                    val p5 = chord.midis.getOrElse(2) { r + 7 }
                    val p3 = chord.midis.getOrElse(1) { r + 4 }
                    val oct = chord.midis.getOrElse(3) { r + 12 }
                    val step = (beatMs * 0.5f).toLong().coerceIn(110L, 320L)
                    listOf(r, p5, oct, p3).forEachIndexed { idx, midi ->
                        clock.auditionNote(activeInstrument, tid, midi, if (idx == 0) 98 else 76, durationMs = (beatMs * 1.6f).toLong())
                        delay(step)
                    }
                }
                AccompPlayStyle.STRUM -> {
                    chord.midis.forEachIndexed { idx, midi ->
                        clock.auditionNote(activeInstrument, tid, midi, 86 + idx * 4, durationMs = (beatMs * 2.0f).toLong())
                        delay(28L)
                    }
                    delay((beatMs * 0.85f).toLong().coerceAtLeast(180L))
                    chord.midis.reversed().take(3).forEach { midi ->
                        clock.auditionNote(activeInstrument, tid, midi, 66, durationMs = (beatMs * 0.9f).toLong())
                        delay(22L)
                    }
                }
            }
            delay(260L)
            litPadMidis = emptySet()
        }
    }

    fun triggerBassPad(chord: DiatonicChord) {
        recordedBassBars = (recordedBassBars + chord).takeLast(16)
        val pat = SingAlongTheory.buildBassPatternMidis(chord, selectedKey, bassGroove)
        litPadMidis = pat.map { it.second }.toSet()
        val tid = roleTracks[KeyboardRole.BASS]?.id ?: "bass_${activeInstrument.name}"
        val beatMs = (60_000f / project.bpm.coerceIn(50, 180)).toLong()
        scope.launch {
            var prev = 0.0
            for ((offset, midi) in pat) {
                val waitMs = ((offset - prev) * beatMs).toLong().coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
                prev = offset
                clock.auditionNote(activeInstrument, tid, midi, 102, durationMs = (beatMs * 0.9f).toLong())
            }
            delay(220L)
            litPadMidis = emptySet()
        }
    }

    fun commitChordsToTrack() {
        if (recordedChords.isEmpty()) return
        val notes = ArrayList<StudioMidiNote>()
        recordedChords.forEachIndexed { barIdx, ch ->
            val barStart = barIdx * 4.0
            when (playStyle) {
                AccompPlayStyle.BLOCK, AccompPlayStyle.STRUM -> {
                    val stagger = if (playStyle == AccompPlayStyle.STRUM) 0.06 else 0.0
                    ch.midis.forEachIndexed { idx, midi ->
                        notes.add(StudioMidiNote(midi = midi, startBeat = barStart + idx * stagger, durationBeats = 3.8, velocity = 84))
                    }
                }
                AccompPlayStyle.ARPEGGIO, AccompPlayStyle.BALLAD -> {
                    val seq = if (playStyle == AccompPlayStyle.BALLAD) {
                        listOf(ch.midis[0], ch.midis[2], ch.midis[3], ch.midis[1], ch.midis[0], ch.midis[2], ch.midis[3], ch.midis[1])
                    } else {
                        ch.midis + ch.midis.reversed()
                    }
                    seq.forEachIndexed { i, midi ->
                        notes.add(StudioMidiNote(midi = midi, startBeat = barStart + i * 0.5, durationBeats = 0.48, velocity = if (i % 4 == 0) 92 else 74))
                    }
                }
            }
        }
        val label = recordedChords.joinToString("-") { it.name }.take(24)
        onUpsertRoleClip(KeyboardRole.CHORDS, activeInstrument, "Đệm: $label", notes, true)
        recordedChords = emptyList()
        onNotify("Đã ghi track Đệm hợp âm ($label)!")
    }

    fun commitBassToTrack() {
        if (recordedBassBars.isEmpty()) return
        val notes = ArrayList<StudioMidiNote>()
        recordedBassBars.forEachIndexed { barIdx, ch ->
            val barStart = barIdx * 4.0
            val pat = SingAlongTheory.buildBassPatternMidis(ch, selectedKey, bassGroove)
            val dur = when (bassGroove) {
                BassGrooveStyle.ROOT -> 3.8
                BassGrooveStyle.POP_EIGHTH -> 0.46
                else -> 0.94
            }
            pat.forEach { (off, midi) ->
                notes.add(StudioMidiNote(midi = midi, startBeat = barStart + off, durationBeats = dur, velocity = 102))
            }
        }
        val label = recordedBassBars.joinToString("-") { it.name }.take(24)
        onUpsertRoleClip(KeyboardRole.BASS, activeInstrument, "Bass: $label", notes, true)
        recordedBassBars = emptyList()
        onNotify("Đã ghi track Bass (${bassGroove.label})!")
    }

    fun generateAutoHarmonyFromExisting() {
        val sourceTrack = project.tracks.firstOrNull { it.name == KeyboardRole.LEAD_VOCAL.trackName && it.clips.any { cl -> cl.notes.isNotEmpty() } }
            ?: project.tracks.firstOrNull { it.name == KeyboardRole.MELODY.trackName && it.clips.any { cl -> cl.notes.isNotEmpty() } }
            ?: project.tracks.firstOrNull { it.name != KeyboardRole.CHORDS.trackName && it.name != KeyboardRole.BASS.trackName && it.clips.any { cl -> cl.notes.isNotEmpty() } }
        if (sourceTrack == null) {
            onNotify("Hãy ghi Melody hoặc Vocal chính trước để tạo Bè phụ tự động!")
            return
        }
        val srcNotes = sourceTrack.clips.flatMap { cl ->
            cl.notes.map { it.copy(startBeat = cl.startBeat + it.startBeat) }
        }
        val harmNotes = SingAlongTheory.buildBackingVocalNotes(srcNotes, selectedKey, harmonyMode)
        onUpsertRoleClip(
            KeyboardRole.BACKING_VOCAL,
            activeInstrument,
            "Bè ${harmonyMode.label} (${sourceTrack.name})",
            harmNotes,
            true
        )
        onNotify("Đã tạo Vocal phụ (${harmonyMode.label}) từ ${sourceTrack.name}!")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (lightStyle) listOf(Color(0xFFFAF8F3), Color(0xFFF0EDE5))
                    else listOf(deckBg, Color(0xFF141822))
                )
            )
    ) {
        // 1. Clean Balanced 5-Role Segmented Bar (all 5 fit without horizontal scroll!)
        Surface(
            color = cardBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(0.8.dp, borderCol),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KeyboardRole.entries.forEach { role ->
                    val active = activeRole == role
                    val accent = roleDisplayAccent(role, lightStyle)
                    val hasNotes = roleTracks[role]?.clips?.any { it.notes.isNotEmpty() } == true
                    val shortLabel = when (role) {
                        KeyboardRole.CHORDS -> "Đệm"
                        KeyboardRole.MELODY -> "Melody"
                        KeyboardRole.BASS -> "Bass"
                        KeyboardRole.LEAD_VOCAL -> "Vocal"
                        KeyboardRole.BACKING_VOCAL -> "Bè phụ"
                    }
                    Surface(
                        onClick = { switchRole(role) },
                        color = if (active) accent.copy(alpha = if (lightStyle) 0.16f else 0.28f) else Color.Transparent,
                        shape = RoundedCornerShape(9.dp),
                        border = if (active) BorderStroke(1.2.dp, accent) else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .testTag("studio_role_${role.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (active || hasNotes) accent else inkSecondary.copy(alpha = 0.35f))
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = shortLabel,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) (if (lightStyle) inkPrimary else Color.White) else inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (hasNotes) {
                                Spacer(Modifier.width(2.dp))
                                Icon(Icons.Outlined.Check, contentDescription = "Đã có track", tint = accent, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                }
            }
        }

        // 2. Compact Collapsible Smart Deck (Dropdowns + Chord/Bass Pads only when needed)
        AnimatedVisibility(visible = showTopControls) {
            Surface(
                color = cardBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.8.dp, borderCol),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(bottom = 5.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Single clean parameter row with Dropdowns (no chaotic sprawling chip rows!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Instrument Dropdown
                        val currentInstLabel = activeRole.instrumentChoices.firstOrNull { it.first == activeInstrument }?.second
                            ?: activeInstrument.shortName
                        Box {
                            CompactDropdownChip(
                                label = currentInstLabel,
                                accent = roleAccent,
                                bg = chipBg,
                                border = borderCol,
                                textColor = inkPrimary,
                                leadingIcon = Icons.Outlined.MusicNote,
                                onClick = { instMenuOpen = true },
                                tag = "studio_keys_inst_dropdown"
                            )
                            DropdownMenu(expanded = instMenuOpen, onDismissRequest = { instMenuOpen = false }) {
                                activeRole.instrumentChoices.forEach { (inst, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label, fontWeight = if (inst == activeInstrument) FontWeight.Bold else FontWeight.Normal) },
                                        leadingIcon = {
                                            if (inst == activeInstrument) Icon(Icons.Outlined.Check, contentDescription = null, tint = roleAccent)
                                        },
                                        onClick = {
                                            releaseAllSustained()
                                            activeInstrument = inst
                                            instMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        // Tone / Key Dropdown
                        Box {
                            CompactDropdownChip(
                                label = "Tone ${selectedKey.label}",
                                accent = roleAccent,
                                bg = chipBg,
                                border = borderCol,
                                textColor = inkPrimary,
                                leadingIcon = Icons.Outlined.Tune,
                                onClick = { keyMenuOpen = true },
                                tag = "studio_keys_tone_dropdown"
                            )
                            DropdownMenu(expanded = keyMenuOpen, onDismissRequest = { keyMenuOpen = false }) {
                                SingAlongTheory.keyDefs.forEach { kd ->
                                    DropdownMenuItem(
                                        text = { Text("Tone ${kd.label}", fontWeight = if (kd == selectedKey) FontWeight.Bold else FontWeight.Normal) },
                                        leadingIcon = {
                                            if (kd == selectedKey) Icon(Icons.Outlined.Check, contentDescription = null, tint = roleAccent)
                                        },
                                        onClick = {
                                            selectedKey = kd
                                            keyMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        // Role-specific single compact control
                        when (activeRole) {
                            KeyboardRole.CHORDS -> {
                                Box {
                                    CompactDropdownChip(
                                        label = playStyle.label,
                                        accent = roleAccent,
                                        bg = roleAccent.copy(alpha = 0.14f),
                                        border = roleAccent.copy(alpha = 0.5f),
                                        textColor = inkPrimary,
                                        onClick = { modeMenuOpen = true }
                                    )
                                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                                        AccompPlayStyle.entries.forEach { st ->
                                            DropdownMenuItem(
                                                text = { Text(st.label) },
                                                onClick = { playStyle = st; modeMenuOpen = false }
                                            )
                                        }
                                    }
                                }
                            }

                            KeyboardRole.BASS -> {
                                Box {
                                    CompactDropdownChip(
                                        label = bassGroove.label,
                                        accent = roleAccent,
                                        bg = roleAccent.copy(alpha = 0.14f),
                                        border = roleAccent.copy(alpha = 0.5f),
                                        textColor = inkPrimary,
                                        onClick = { modeMenuOpen = true }
                                    )
                                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                                        BassGrooveStyle.entries.forEach { g ->
                                            DropdownMenuItem(
                                                text = { Text(g.label) },
                                                onClick = { bassGroove = g; modeMenuOpen = false }
                                            )
                                        }
                                    }
                                }
                            }

                            KeyboardRole.MELODY -> {
                                Surface(
                                    onClick = { showScaleGuide = !showScaleGuide },
                                    color = if (showScaleGuide) roleAccent.copy(alpha = 0.16f) else chipBg,
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(0.8.dp, if (showScaleGuide) roleAccent else borderCol),
                                    modifier = Modifier.heightIn(min = 38.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = roleAccent, modifier = Modifier.size(14.dp))
                                        Text("Chấm gợi ý nốt", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = inkPrimary)
                                    }
                                }
                            }

                            KeyboardRole.LEAD_VOCAL -> {
                                Button(
                                    onClick = onToggleMicRecord,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isRecAudio) Color(0xFFD93F4C) else roleAccent,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(9.dp),
                                    modifier = Modifier.heightIn(min = 38.dp).testTag("studio_vocal_mic_btn")
                                ) {
                                    Icon(Icons.Outlined.Mic, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isRecAudio) "Dừng Mic" else "Thu Mic thật", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            KeyboardRole.BACKING_VOCAL -> {
                                Box {
                                    CompactDropdownChip(
                                        label = harmonyMode.label,
                                        accent = roleAccent,
                                        bg = roleAccent.copy(alpha = 0.14f),
                                        border = roleAccent.copy(alpha = 0.5f),
                                        textColor = inkPrimary,
                                        onClick = { modeMenuOpen = true },
                                        tag = "studio_harmony_dropdown"
                                    )
                                    DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                                        VocalHarmonyMode.entries.forEach { hm ->
                                            DropdownMenuItem(
                                                text = { Text(hm.label) },
                                                onClick = { harmonyMode = hm; modeMenuOpen = false }
                                            )
                                        }
                                    }
                                }
                                Button(
                                    onClick = ::generateAutoHarmonyFromExisting,
                                    colors = ButtonDefaults.buttonColors(containerColor = roleAccent, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(9.dp),
                                    modifier = Modifier.heightIn(min = 38.dp).testTag("studio_auto_harmony_btn")
                                ) {
                                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Tạo Bè tự động", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Compact Layers Mute Popover button (shows only when tracks exist!)
                        if (createdLayers.isNotEmpty()) {
                            Box {
                                CompactDropdownChip(
                                    label = "Track (${createdLayers.size})",
                                    accent = inkPrimary,
                                    bg = chipBg,
                                    border = borderCol,
                                    textColor = inkPrimary,
                                    leadingIcon = Icons.Outlined.Layers,
                                    onClick = { layersMenuOpen = true }
                                )
                                DropdownMenu(expanded = layersMenuOpen, onDismissRequest = { layersMenuOpen = false }) {
                                    createdLayers.forEach { (role, track) ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (track.muted) "${role.trackName} (Đang tắt)" else "${role.trackName} (Đang bật)",
                                                    fontWeight = if (!track.muted) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    if (track.muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                                                    contentDescription = null,
                                                    tint = if (track.muted) Color.Gray else roleDisplayAccent(role, true)
                                                )
                                            },
                                            onClick = { onToggleMuteTrack(track.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Clean sunlit 7-pad row for Chords & Bass
                    if (activeRole == KeyboardRole.CHORDS || activeRole == KeyboardRole.BASS) {
                        val isBass = activeRole == KeyboardRole.BASS
                        val queue = if (isBass) recordedBassBars else recordedChords
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            chords.forEach { ch ->
                                val lit = !isBass && litPadMidis.isNotEmpty() && ch.midis.all { it in litPadMidis }
                                val mainLabel = if (isBass) ch.name.removeSuffix("m").removeSuffix("7").removeSuffix("dim") else ch.name
                                Surface(
                                    onClick = { if (isBass) triggerBassPad(ch) else triggerChordPad(ch) },
                                    color = if (lit) roleAccent else chipBg,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        width = if (lit) 1.4.dp else 0.9.dp,
                                        color = if (lit) roleAccent else roleAccent.copy(alpha = if (lightStyle) 0.40f else 0.35f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag(if (isBass) "studio_bass_pad_${ch.roman}" else "studio_chord_pad_${ch.roman}")
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            ch.roman,
                                            fontSize = 9.sp,
                                            color = if (lit) Color.White.copy(alpha = 0.85f) else inkSecondary
                                        )
                                        Text(
                                            mainLabel,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (lit) Color.White else inkPrimary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                        if (queue.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = queue.joinToString(" · ") { it.name },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = roleAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { if (isBass) recordedBassBars = emptyList() else recordedChords = emptyList() },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("Xoá", fontSize = 11.sp, color = inkSecondary)
                                }
                                Button(
                                    onClick = { if (isBass) commitBassToTrack() else commitChordsToTrack() },
                                    colors = ButtonDefaults.buttonColors(containerColor = roleAccent, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .heightIn(min = 34.dp)
                                        .testTag(if (isBass) "studio_keys_commit_bass_btn" else "studio_keys_commit_chords_btn")
                                ) {
                                    Text(if (isBass) "Lưu Bass" else "Lưu Đệm", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Slim Aluminum/Pearl Keybed Control Strip (REC + Octave + Span + Sustain + Theme + Fullscreen)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (lightStyle) Color(0xFFECE8DF) else Color(0xFF202532))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            // Live overdub MIDI record button
            Button(
                onClick = {
                    if (!isRecordingKeys) {
                        liveRecordedNotes = emptyList()
                        activeRecStarts = emptyMap()
                        isRecordingKeys = true
                        if (!isPlaying) onStartPlayback()
                        onNotify("Đang ghi ${activeRole.label}... Bấm phím theo nhịp!")
                    } else {
                        finalizeRecordedNotes()
                        onPausePlayback()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecordingKeys) Color(0xFFD93F4C) else roleAccent,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier.heightIn(min = 38.dp).testTag("studio_keys_rec_midi_btn")
            ) {
                Icon(
                    if (isRecordingKeys) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (isRecordingKeys) "Lưu (${liveRecordedNotes.size})" else "REC Phím",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Compact Octave Stepper Pill
            Surface(
                color = cardBg,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(0.7.dp, borderCol)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { octaveShift = (octaveShift - 1).coerceAtLeast(-2) },
                        enabled = octaveShift > -2,
                        modifier = Modifier.testTag("studio_keys_oct_down")
                    ) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "Giảm quãng tám", tint = inkPrimary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        "C${(minMidi / 12) - 1}–C${(maxMidi / 12) - 1}",
                        fontSize = 11.sp,
                        color = inkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { octaveShift = (octaveShift + 1).coerceAtMost(2) },
                        enabled = octaveShift < 2,
                        modifier = Modifier.testTag("studio_keys_oct_up")
                    ) {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = "Tăng quãng tám", tint = inkPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }

            CompactTogglePill(
                label = spans[spanIdx].first,
                active = false,
                accent = roleAccent,
                cardBg = cardBg,
                borderCol = borderCol,
                inkPrimary = inkPrimary,
                inkSecondary = inkSecondary,
                onClick = { spanIdx = (spanIdx + 1) % spans.size }
            )
            CompactTogglePill(
                label = "Ngân",
                active = sustainEnabled,
                accent = roleAccent,
                cardBg = cardBg,
                borderCol = borderCol,
                inkPrimary = inkPrimary,
                inkSecondary = inkSecondary,
                onClick = {
                    sustainEnabled = !sustainEnabled
                    if (!sustainEnabled) releaseAllSustained()
                },
                tag = "studio_keys_sustain_toggle"
            )
            CompactTogglePill(
                label = "Snap",
                active = quantizeOn,
                accent = roleAccent,
                cardBg = cardBg,
                borderCol = borderCol,
                inkPrimary = inkPrimary,
                inkSecondary = inkSecondary,
                onClick = { quantizeOn = !quantizeOn }
            )
            IconButton(
                onClick = { lightStyle = !lightStyle },
                modifier = Modifier.testTag("studio_keys_theme_toggle")
            ) {
                Icon(
                    if (lightStyle) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = "Đổi màu phím Sáng / Tối",
                    tint = if (lightStyle) Color(0xFFD18A1C) else Color(0xFFB5C3F0),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = { showTopControls = !showTopControls },
                modifier = Modifier.testTag("studio_keys_toggle_chords")
            ) {
                Icon(
                    if (showTopControls) Icons.Outlined.ExpandLess else Icons.Outlined.Tune,
                    contentDescription = "Ẩn/hiện bảng điều khiển",
                    tint = inkPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = { onToggleFocusMode(!focusMode) },
                modifier = Modifier.testTag("studio_keys_focus_toggle")
            ) {
                Icon(
                    if (focusMode) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    contentDescription = "Phóng to bàn phím",
                    tint = inkPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 4. Luminous Full-Width Pearl Ivory Multi-Touch Keyboard
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            StudioLuminousKeyboard(
                keys = keys,
                pressedMidis = pressedMidis,
                litPadMidis = litPadMidis,
                scalePitchClasses = scalePcs,
                rootPitchClass = selectedKey.rootPc,
                roleAccent = roleAccent,
                lightStyle = lightStyle,
                showScaleGuide = showScaleGuide && activeRole != KeyboardRole.CHORDS,
                showLabels = true,
                onKeyDown = { midi ->
                    val tid = roleTracks[activeRole]?.id ?: "live_${activeRole.name}"
                    val playMidis = soundMidisForKey(midi)
                    pressedMidis = pressedMidis + playMidis
                    if (isRecordingKeys) {
                        val beat = currentBeat
                        activeRecStarts = activeRecStarts + (midi to playMidis.map { it to beat })
                    }
                    if (sustainEnabled) {
                        playMidis.forEachIndexed { i, pm ->
                            val vel = if (i == 0) 98 else 78
                            clock.auditionNote(
                                activeInstrument,
                                tid,
                                pm,
                                vel,
                                durationMs = if (activeRole == KeyboardRole.BASS) 900L else 1450L
                            )
                        }
                    } else {
                        val voices = playMidis.mapIndexed { i, pm ->
                            val vid = "live_${midi}_${pm}_${System.nanoTime()}"
                            clock.noteOnHold(vid, activeInstrument, tid, pm, if (i == 0) 98 else 78)
                            vid to activeInstrument
                        }
                        sustainedVoices = sustainedVoices + (midi to voices)
                    }
                },
                onKeyUp = { midi ->
                    val playMidis = soundMidisForKey(midi)
                    pressedMidis = pressedMidis - playMidis.toSet()
                    if (isRecordingKeys) {
                        val started = activeRecStarts[midi]
                        if (started != null) {
                            val nowBeat = currentBeat
                            val added = started.mapIndexed { i, (pm, st) ->
                                val qStart = if (quantizeOn) SingAlongTheory.quantizeBeat(st, 0.25) else st
                                val dur = (nowBeat - st).coerceAtLeast(0.25)
                                StudioMidiNote(
                                    midi = pm,
                                    startBeat = qStart,
                                    durationBeats = dur,
                                    velocity = if (i == 0) 96 else 78
                                )
                            }
                            liveRecordedNotes = liveRecordedNotes + added
                            activeRecStarts = activeRecStarts - midi
                        }
                    }
                    sustainedVoices[midi]?.forEach { (vid, inst) ->
                        clock.noteOffHold(vid, inst)
                    }
                    sustainedVoices = sustainedVoices - midi
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun roleDisplayAccent(role: KeyboardRole, lightStyle: Boolean): Color = when (role) {
    KeyboardRole.CHORDS -> if (lightStyle) Color(0xFFC98A2B) else Color(0xFFE8C16E)
    KeyboardRole.MELODY -> if (lightStyle) Color(0xFF2E7DE9) else Color(0xFF6BA8FF)
    KeyboardRole.BASS -> if (lightStyle) Color(0xFF1F9D6B) else Color(0xFF4CD99B)
    KeyboardRole.LEAD_VOCAL -> if (lightStyle) Color(0xFFD94A58) else Color(0xFFFF7A85)
    KeyboardRole.BACKING_VOCAL -> if (lightStyle) Color(0xFF7B57D1) else Color(0xFFA78BFF)
}

@Composable
private fun CompactDropdownChip(
    label: String,
    accent: Color,
    bg: Color,
    border: Color,
    textColor: Color,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    tag: String? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = bg,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(0.8.dp, border),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .let { if (tag != null) it.testTag(tag) else it }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
            }
            Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = textColor, maxLines = 1)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, tint = textColor.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun CompactTogglePill(
    label: String,
    active: Boolean,
    accent: Color,
    cardBg: Color,
    borderCol: Color,
    inkPrimary: Color,
    inkSecondary: Color,
    tag: String? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (active) accent.copy(alpha = 0.16f) else cardBg,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(0.8.dp, if (active) accent else borderCol),
        modifier = Modifier
            .heightIn(min = 38.dp)
            .let { if (tag != null) it.testTag(tag) else it }
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) inkPrimary else inkSecondary,
                maxLines = 1
            )
        }
    }
}
