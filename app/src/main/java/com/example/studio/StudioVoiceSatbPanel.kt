package com.example.studio

import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.*
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class SatbAuditionMode(val label: String) {
    PIANO("Grand Piano"),
    LAYER("Piano + Vox"),
    VOICE("Choir Voice")
}

/**
 * BandLab-style Voice / Vocal Filter (on-device Mid/Side + 24 dB/oct Biquad DSP)
 * paired with a playable C2–C6 SATB range-guide piano and 1-tap 4-part harmony generator.
 */
@Composable
fun StudioVoiceSatbPanel(
    audioClipsDir: File,
    onAuditionNote: (StudioInstrumentType, Int, Int) -> Unit,
    onAddAudioTrack: (trackName: String, audioFileName: String, lengthBeats: Double) -> Unit,
    onAddSatbTracks: (List<StudioTrack>, String) -> Unit,
    onNotify: (String) -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Vocal DSP Filter state
    var filterMode by remember { mutableStateOf(VocalFilterMode.ISOLATE_VOICE) }
    var filterStrength by remember { mutableStateOf(0.92f) }
    var sourceLabel by remember { mutableStateOf<String?>(null) }
    var sourceWav by remember { mutableStateOf<DecodedWav?>(null) }
    var processedFile by remember { mutableStateOf<File?>(null) }
    var processedDurationSec by remember { mutableStateOf(0.0) }
    var processedStats by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var isPreviewing by remember { mutableStateOf(false) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Playable SATB Piano state
    var highlightedPart by remember { mutableStateOf<VocalPartRange?>(null) }
    var auditionMode by remember { mutableStateOf(SatbAuditionMode.LAYER) }
    var selectedVoiceInst by remember { mutableStateOf(StudioInstrumentType.VOCAL_TENOR) }
    var lastPlayedMidi by remember { mutableStateOf<Int?>(null) }

    // 1-Tap SATB Generator state
    var selectedProgression by remember { mutableStateOf(SatbProgression.POP_C) }
    var selectedBars by remember { mutableStateOf(4) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { previewPlayer?.stop() }
            runCatching { previewPlayer?.release() }
            previewPlayer = null
        }
    }

    fun stopPreview() {
        runCatching { previewPlayer?.stop() }
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        isPreviewing = false
    }

    fun togglePreview(file: File) {
        if (isPreviewing) {
            stopPreview()
            return
        }
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    isPreviewing = false
                    runCatching { release() }
                    if (previewPlayer === this) previewPlayer = null
                }
                prepare()
                start()
            }
            previewPlayer = mp
            isPreviewing = true
        }.onFailure { err ->
            onNotify("Preview failed: ${err.message}")
            isPreviewing = false
        }
    }

    fun runFilterProcessing() {
        val wav = sourceWav ?: return
        stopPreview()
        isProcessing = true
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val filtered = StudioVocalFilter.applyVocalFilter(
                    stereoPcm = wav.stereoPcm,
                    sampleRate = wav.sampleRate,
                    mode = filterMode,
                    strength = filterStrength
                )
                val outBytes = StudioVocalFilter.encodeStereoPcmToWav(filtered, wav.sampleRate)
                val outFile = File(audioClipsDir, "vox_${filterMode.shortLabel.lowercase()}_${System.currentTimeMillis()}.wav")
                outFile.writeBytes(outBytes)
                val rmsIn = StudioVocalFilter.computeRms(wav.stereoPcm)
                val rmsOut = StudioVocalFilter.computeRms(filtered)
                val durSec = (filtered.size / 2.0) / wav.sampleRate.toDouble()
                Triple(outFile, durSec, "In RMS ${(rmsIn * 100).toInt()}% → Out RMS ${(rmsOut * 100).toInt()}% · ${String.format("%.1f", durSec)}s")
            }
            processedFile = result.first
            processedDurationSec = result.second
            processedStats = result.third
            isProcessing = false
            onNotify("Filtered with ${filterMode.displayName}")
        }
    }

    val importWavLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        stopPreview()
        isProcessing = true
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    StudioVocalFilter.decodeWavToStereoPcm(bytes)
                }.getOrNull()
            }
            isProcessing = false
            if (decoded == null) {
                onNotify("Unsupported file. Import a 16-bit PCM mono/stereo WAV file.")
            } else {
                sourceWav = decoded
                val dur = (decoded.stereoPcm.size / 2.0) / decoded.sampleRate.toDouble()
                sourceLabel = "Imported WAV · ${decoded.sampleRate} Hz · ${if (decoded.originalChannels == 1) "Mono" else "Stereo"} · ${String.format("%.1f", dur)}s"
                processedFile = null
                processedStats = null
                onNotify("Loaded WAV ready for filtering.")
            }
        }
    }

    val exportFilteredWavLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri: Uri? ->
        val file = processedFile ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        file.inputStream().use { it.copyTo(os) }
                    }
                }
            }.onSuccess {
                onNotify("Exported filtered WAV.")
            }.onFailure {
                onNotify("Export failed: ${it.message}")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // SECTION 1: On-Device Voice & SATB DSP Filter
        StudioCard(goldAccent = true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice & Stem DSP Filter",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Isolate lead vocals, remove vocals (karaoke), or filter Bass / Tenor / Alto / Soprano bands on-device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary
                    )
                }
                Spacer(Modifier.width(8.dp))
                StudioStatusBadge("On-Device DSP", StudioBadgeTone.INFO)
            }

            Text(
                text = "Uses deterministic Mid/Side matrixing + 24 dB/oct Butterworth biquad filters (not cloud AI neural stem separation).",
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted
            )

            // Filter Mode Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VocalFilterMode.entries.forEach { mode ->
                    val selected = filterMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { filterMode = mode },
                        shape = StudioTokens.ControlShape,
                        label = {
                            Text(
                                text = mode.shortLabel,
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
                        modifier = Modifier.testTag("vocal_filter_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Surface(
                color = c.bg,
                shape = StudioTokens.ControlShape,
                border = BorderStroke(0.6.dp, c.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(filterMode.displayName, style = MaterialTheme.typography.labelMedium, color = c.secondary, fontWeight = FontWeight.SemiBold)
                        Text(filterMode.freqSummary, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Mix ${(filterStrength * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                        Slider(
                            value = filterStrength,
                            onValueChange = { filterStrength = it },
                            valueRange = 0.2f..1.0f,
                            modifier = Modifier.weight(1f).testTag("vocal_filter_strength_slider")
                        )
                    }
                }
            }

            // Source buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioSecondaryButton(
                    text = "Import WAV",
                    icon = Icons.Outlined.UploadFile,
                    onClick = { importWavLauncher.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
                    modifier = Modifier.weight(1f).testTag("vocal_filter_import_wav")
                )
                StudioSecondaryButton(
                    text = "Latest Mic Take",
                    icon = Icons.Outlined.Mic,
                    onClick = {
                        val latest = audioClipsDir.listFiles { f -> f.extension.equals("wav", ignoreCase = true) && !f.name.startsWith("vox_") }
                            ?.maxByOrNull { it.lastModified() }
                        if (latest == null) {
                            onNotify("No mic recordings yet. Press Record in the transport bar first.")
                        } else {
                            scope.launch {
                                val decoded = withContext(Dispatchers.IO) {
                                    runCatching { StudioVocalFilter.decodeWavToStereoPcm(latest.readBytes()) }.getOrNull()
                                }
                                if (decoded == null) {
                                    onNotify("Could not read latest mic WAV.")
                                } else {
                                    sourceWav = decoded
                                    val dur = (decoded.stereoPcm.size / 2.0) / decoded.sampleRate.toDouble()
                                    sourceLabel = "${latest.name} · ${String.format("%.1f", dur)}s"
                                    processedFile = null
                                    processedStats = null
                                    onNotify("Loaded ${latest.name}")
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).testTag("vocal_filter_latest_mic")
                )
            }

            if (sourceLabel != null) {
                Text(
                    text = "Source: $sourceLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isProcessing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = c.secondary)
            }

            StudioPrimaryButton(
                text = "Apply ${filterMode.shortLabel} Filter",
                icon = Icons.Outlined.GraphicEq,
                enabled = sourceWav != null && !isProcessing,
                onClick = { runFilterProcessing() },
                modifier = Modifier.fillMaxWidth().testTag("vocal_filter_apply")
            )

            processedFile?.let { file ->
                Surface(
                    color = c.secondaryContainer.copy(alpha = 0.25f),
                    shape = StudioTokens.ControlShape,
                    border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Output Ready · ${processedStats.orEmpty()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StudioSecondaryButton(
                                text = if (isPreviewing) "Stop" else "Preview",
                                icon = if (isPreviewing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                onClick = { togglePreview(file) },
                                modifier = Modifier.weight(1f).testTag("vocal_filter_preview")
                            )
                            StudioSecondaryButton(
                                text = "Export WAV",
                                icon = Icons.Outlined.Save,
                                onClick = { exportFilteredWavLauncher.launch("${filterMode.shortLabel.lowercase()}_filtered.wav") },
                                modifier = Modifier.weight(1f).testTag("vocal_filter_export")
                            )
                        }
                        StudioPrimaryButton(
                            text = "Add Filtered Track to Timeline",
                            icon = Icons.Outlined.Add,
                            onClick = {
                                val beats = (processedDurationSec * 2.0).coerceAtLeast(4.0)
                                onAddAudioTrack("${filterMode.shortLabel} Filter", file.name, beats)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("vocal_filter_add_track")
                        )
                    }
                }
            }
        }

        // SECTION 2: Playable SATB Piano & Range Guide (C2 – C6)
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SATB Range Piano (C2 – C6)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary
                    )
                    Text(
                        text = "Play piano or choir formants to practice Bass, Tenor, Alto & Soprano vocal parts.",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary
                    )
                }
                lastPlayedMidi?.let { midi ->
                    val matchingParts = VocalPartRange.entries.filter { it.contains(midi) }.joinToString("/") { it.shortName }
                    Surface(
                        color = c.secondaryContainer,
                        shape = StudioTokens.ControlShape
                    ) {
                        Text(
                            text = "${StudioVocalFilter.midiNoteName(midi)} · ${matchingParts.ifBlank { "—" }}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = c.secondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Range Highlight Chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = highlightedPart == null,
                    onClick = { highlightedPart = null },
                    label = { Text("All Ranges", maxLines = 1, softWrap = false) },
                    shape = StudioTokens.ControlShape
                )
                VocalPartRange.entries.forEach { part ->
                    val sel = highlightedPart == part
                    val partColor = Color(part.colorArgb)
                    FilterChip(
                        selected = sel,
                        onClick = {
                            highlightedPart = part
                            selectedVoiceInst = part.instrument
                        },
                        label = { Text("${part.displayName} (${part.rangeText})", maxLines = 1, softWrap = false) },
                        shape = StudioTokens.ControlShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = partColor.copy(alpha = 0.24f),
                            selectedLabelColor = partColor
                        ),
                        modifier = Modifier.testTag("satb_range_${part.name.lowercase()}")
                    )
                }
            }

            // Audition Sound Mode
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sound:", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                SatbAuditionMode.entries.forEach { mode ->
                    FilterChip(
                        selected = auditionMode == mode,
                        onClick = { auditionMode = mode },
                        label = { Text(mode.label, maxLines = 1, softWrap = false) },
                        shape = StudioTokens.ControlShape
                    )
                }
            }

            // Scrollable C2–C6 Keyboard with color-coded SATB range bars
            SatbRangeKeyboard(
                highlightedPart = highlightedPart,
                lastPlayedMidi = lastPlayedMidi,
                onKeyPressed = { midi ->
                    lastPlayedMidi = midi
                    val autoVoice = highlightedPart?.instrument ?: selectedVoiceInst
                    when (auditionMode) {
                        SatbAuditionMode.PIANO -> onAuditionNote(StudioInstrumentType.ACOUSTIC_GRAND, midi, 96)
                        SatbAuditionMode.VOICE -> onAuditionNote(autoVoice, midi, 96)
                        SatbAuditionMode.LAYER -> {
                            onAuditionNote(StudioInstrumentType.ACOUSTIC_GRAND, midi, 90)
                            onAuditionNote(autoVoice, midi, 82)
                        }
                    }
                }
            )
        }

        // SECTION 3: 1-Tap SATB Harmony + Piano Track Generator
        StudioCard {
            StudioSectionHeader(
                label = "1-Tap Piano + SATB Generator",
                subtitle = "Creates 5 synchronized tracks: Grand Piano, Soprano, Alto, Tenor & Bass with voice-led chords."
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SatbProgression.entries.forEach { prog ->
                    FilterChip(
                        selected = selectedProgression == prog,
                        onClick = { selectedProgression = prog },
                        label = { Text(prog.label, maxLines = 1, softWrap = false) },
                        shape = StudioTokens.ControlShape,
                        modifier = Modifier.testTag("satb_prog_${prog.name.lowercase()}")
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Length:", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                listOf(4, 8).forEach { bars ->
                    FilterChip(
                        selected = selectedBars == bars,
                        onClick = { selectedBars = bars },
                        label = { Text("$bars Bars") },
                        shape = StudioTokens.ControlShape
                    )
                }
            }
            StudioPrimaryButton(
                text = "Add Piano + SATB Tracks (${selectedProgression.label})",
                icon = Icons.Outlined.QueueMusic,
                onClick = {
                    val tracks = buildSatbTracksForProgression(selectedProgression, bars = selectedBars)
                    onAddSatbTracks(tracks, selectedProgression.label)
                },
                modifier = Modifier.fillMaxWidth().testTag("satb_generate_tracks")
            )
        }
    }
}

@Composable
private fun SatbRangeKeyboard(
    highlightedPart: VocalPartRange?,
    lastPlayedMidi: Int?,
    onKeyPressed: (Int) -> Unit
) {
    val c = StudioTheme.colors
    // C2 (36) through C6 (84)
    val whiteNotes = remember {
        val whiteOffsets = setOf(0, 2, 4, 5, 7, 9, 11)
        (36..84).filter { (it % 12) in whiteOffsets }
    }
    val keyWidth = 42.dp
    val keyHeight = 148.dp
    val scrollState = rememberScrollState(initial = 420) // Start centered near Middle C

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF14161A))
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(modifier = Modifier.height(keyHeight).width(keyWidth * whiteNotes.size)) {
            // White keys row
            Row {
                whiteNotes.forEach { midi ->
                    val inHighlight = highlightedPart?.contains(midi) ?: false
                    val isSelected = lastPlayedMidi == midi
                    val bgColor = when {
                        isSelected -> c.secondary
                        inHighlight && highlightedPart != null -> Color(highlightedPart.colorArgb).copy(alpha = 0.28f)
                        else -> Color(0xFFF6F4EF)
                    }
                    Box(
                        modifier = Modifier
                            .width(keyWidth)
                            .height(keyHeight)
                            .border(0.6.dp, Color(0xFF2B2F36))
                            .background(bgColor)
                            .clickable { onKeyPressed(midi) }
                            .testTag("satb_key_$midi"),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            // Range indicator dots for all 4 voice parts
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                VocalPartRange.entries.forEach { part ->
                                    if (part.contains(midi)) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .background(Color(part.colorArgb), RoundedCornerShape(50))
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = StudioVocalFilter.midiNoteName(midi),
                                fontSize = 9.sp,
                                fontWeight = if (midi % 12 == 0) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.Black else Color(0xFF2B2F36)
                            )
                        }
                    }
                }
            }

            // Black keys overlay
            whiteNotes.forEachIndexed { idx, midi ->
                val blackMidi = midi + 1
                if (blackMidi <= 84 && (blackMidi % 12) in setOf(1, 3, 6, 8, 10)) {
                    val isSelected = lastPlayedMidi == blackMidi
                    val inHighlight = highlightedPart?.contains(blackMidi) ?: false
                    val bg = when {
                        isSelected -> c.secondary
                        inHighlight && highlightedPart != null -> Color(highlightedPart.colorArgb).copy(alpha = 0.72f)
                        else -> Color(0xFF1D2026)
                    }
                    Box(
                        modifier = Modifier
                            .offset(x = keyWidth * idx + keyWidth * 0.66f)
                            .width(keyWidth * 0.68f)
                            .height(keyHeight * 0.58f)
                            .clip(RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp))
                            .background(bg)
                            .border(0.6.dp, Color(0xFF0A0B0D), RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp))
                            .clickable { onKeyPressed(blackMidi) }
                            .testTag("satb_key_$blackMidi")
                    )
                }
            }
        }

        // Bottom color-coded SATB horizontal range strips
        VocalPartRange.entries.forEach { part ->
            val startIdx = whiteNotes.indexOfFirst { it >= part.minMidi }.coerceAtLeast(0)
            val endIdx = whiteNotes.indexOfLast { it <= part.maxMidi }.coerceAtLeast(startIdx)
            Box(modifier = Modifier.fillMaxWidth().height(12.dp)) {
                Box(
                    modifier = Modifier
                        .offset(x = keyWidth * startIdx)
                        .width(keyWidth * (endIdx - startIdx + 1))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            Color(part.colorArgb).copy(
                                alpha = if (highlightedPart == null || highlightedPart == part) 0.85f else 0.22f
                            )
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "${part.displayName} ${part.rangeText}",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF111317),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
