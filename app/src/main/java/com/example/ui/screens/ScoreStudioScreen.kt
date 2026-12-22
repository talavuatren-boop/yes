package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.SheetConversionUiState
import com.example.ai.TranscriptionEngineMode
import com.example.ai.VerificationIssue
import com.example.audio.HandPlaybackMode
import com.example.audio.PlaybackEngine
import com.example.audio.PlaybackState
import com.example.data.repository.LoadedScoreContent
import com.example.music.model.*
import com.example.ui.components.ConcertPedalConsole
import com.example.ui.components.GuiAndHandAppearanceSection
import com.example.ui.components.StageAppearanceSettings
import com.example.ui.components.StageBackgroundPreset
import com.example.ui.notation.NotationLayoutEngine
import com.example.ui.notation.PageEngravingCache
import com.example.ui.notation.ReferenceSheetViewer
import com.example.ui.notation.ScorePagePlan
import com.example.ui.notation.SheetMusicPageCanvas
import com.example.ui.notation.buildPageEngravingCache
import com.example.ui.theme.*
import com.example.ui.viewmodel.PianoStudioViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ScoreViewFitMode {
    FIT_WIDTH,
    FIT_PAGE,
    CUSTOM_ZOOM
}

@Composable
fun ScoreStudioScreen(
    activeContent: LoadedScoreContent?,
    isLoadingScore: Boolean,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    viewModel: PianoStudioViewModel,
    sheetConversionState: SheetConversionUiState = SheetConversionUiState.Idle,
    uncertainIssues: List<VerificationIssue> = emptyList(),
    onConfirmUncertainNote: (Int, String, Boolean) -> Unit = { _, _, _ -> },
    onExportMusicXmlClick: (String) -> Unit,
    onExportMidiClick: (String) -> Unit,
    onExportPdfClick: (String) -> Unit,
    onBack: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onNavigateToPlayer: () -> Unit,
    onNavigateToAiLab: () -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    guiMode: AppGuiMode = AppGuiMode.LUXURY_NOIR,
    stageAppearanceSettings: StageAppearanceSettings = StageAppearanceSettings(),
    onGuiModeChange: (AppGuiMode) -> Unit = {},
    onStageAppearanceChange: (StageAppearanceSettings) -> Unit = {},
    onPickCustomBackground: () -> Unit = {},
    onOpenGuide: () -> Unit = {}
) {
    val c = StudioTheme.colors
    val engineMode by viewModel.engineMode.collectAsStateWithLifecycle()
    if (fullscreen) {
        BackHandler { onToggleFullscreen(false) }
    }

    when (activeContent) {
        null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isLoadingScore) {
                    CircularProgressIndicator(color = c.onPrimaryContainer)
                } else {
                    Surface(
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.widthIn(max = 420.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MusicNote,
                                contentDescription = null,
                                tint = c.onPrimaryContainer,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No Score Selected",
                                style = MaterialTheme.typography.titleMedium,
                                color = c.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Create a new score, import a MusicXML / MIDI / PDF file, or add a ready-to-play sheet from Online Sheets.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onBack,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Back")
                                }
                                Button(
                                    onClick = onNavigateToLibrary,
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.primary,
                                        contentColor = c.onPrimary
                                    ),
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text("Go to Library")
                                }
                            }
                        }
                    }
                }
            }
        }
        is LoadedScoreContent.PdfReference -> {
            ReferenceSheetViewer(
                file = activeContent.file,
                title = activeContent.entity.title,
                isPdf = true,
                conversionState = sheetConversionState,
                engineMode = engineMode,
                onToggleEngineMode = viewModel::setEngineMode,
                onBack = onBack,
                onConvertToNotation = viewModel::convertActiveReferenceToNotation,
                onConvertOfflineFallback = viewModel::convertActiveReferenceOffline,
                onCancelConversion = viewModel::cancelSheetConversion,
                onNavigateToAiLab = onNavigateToAiLab
            )
        }
        is LoadedScoreContent.ImageReference -> {
            ReferenceSheetViewer(
                file = activeContent.file,
                title = activeContent.entity.title,
                isPdf = false,
                conversionState = sheetConversionState,
                engineMode = engineMode,
                onToggleEngineMode = viewModel::setEngineMode,
                onBack = onBack,
                onConvertToNotation = viewModel::convertActiveReferenceToNotation,
                onConvertOfflineFallback = viewModel::convertActiveReferenceOffline,
                onCancelConversion = viewModel::cancelSheetConversion,
                onNavigateToAiLab = onNavigateToAiLab
            )
        }
        is LoadedScoreContent.Notation -> {
            NotationScoreStudioContent(
                score = activeContent.score,
                playbackState = playbackState,
                playbackEngine = playbackEngine,
                viewModel = viewModel,
                uncertainIssues = uncertainIssues,
                onConfirmUncertainNote = onConfirmUncertainNote,
                onExportMusicXmlClick = { onExportMusicXmlClick(activeContent.score.title) },
                onExportMidiClick = { onExportMidiClick(activeContent.score.title) },
                onExportPdfClick = { onExportPdfClick(activeContent.score.title) },
                onBack = onBack,
                onNavigateToPlayer = onNavigateToPlayer,
                fullscreen = fullscreen,
                onToggleFullscreen = onToggleFullscreen,
                guiMode = guiMode,
                stageAppearanceSettings = stageAppearanceSettings,
                onGuiModeChange = onGuiModeChange,
                onStageAppearanceChange = onStageAppearanceChange,
                onPickCustomBackground = onPickCustomBackground,
                onOpenGuide = onOpenGuide
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotationScoreStudioContent(
    score: ScoreDocument,
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    viewModel: PianoStudioViewModel,
    uncertainIssues: List<VerificationIssue>,
    onConfirmUncertainNote: (Int, String, Boolean) -> Unit,
    onExportMusicXmlClick: () -> Unit,
    onExportMidiClick: () -> Unit,
    onExportPdfClick: () -> Unit,
    onBack: () -> Unit,
    onNavigateToPlayer: () -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    guiMode: AppGuiMode,
    stageAppearanceSettings: StageAppearanceSettings,
    onGuiModeChange: (AppGuiMode) -> Unit,
    onStageAppearanceChange: (StageAppearanceSettings) -> Unit,
    onPickCustomBackground: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val c = StudioTheme.colors
    var zoomFactor by remember { mutableFloatStateOf(1.0f) }
    var fitMode by remember { mutableStateOf(ScoreViewFitMode.FIT_WIDTH) }
    var continuousScroll by remember { mutableStateOf(true) }
    var currentPageIndex by remember(score.id) { mutableIntStateOf(0) }
    var autoScroll by remember { mutableStateOf(true) }
    var showFingerings by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }

    var selectedMeasureIndex by remember(score.id) { mutableIntStateOf(0) }
    var selectedNote by remember(score.id) { mutableStateOf<ScoreNote?>(null) }
    var targetBeatForAdd by remember { mutableDoubleStateOf(0.0) }
    var showMetadataDialog by remember { mutableStateOf(false) }
    var showLoopDialog by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showUncertainReviewDialog by remember { mutableStateOf(false) }
    val originalSource = remember(score.id) { viewModel.getOriginalSourceFile(score.id) }
    var showSourceComparison by remember(score.id) { mutableStateOf(false) }

    var editorHand by remember { mutableStateOf(Hand.RIGHT) }
    var editorNoteType by remember { mutableStateOf(NoteType.QUARTER) }
    var editorDotted by remember { mutableStateOf(false) }
    var editorPitchMidi by remember { mutableIntStateOf(60) }

    val engravedState by produceState<Pair<ScorePagePlan, Map<Int, PageEngravingCache>>?>(
        initialValue = null,
        key1 = score
    ) {
        value = withContext(Dispatchers.Default) {
            val plan = NotationLayoutEngine.layout(score, measuresPerSystem = 4)
            val caches = plan.pages.associate { page ->
                page.pageIndex to buildPageEngravingCache(page, score.pedalEvents)
            }
            plan to caches
        }
    }

    val pagePlan = engravedState?.first
    val pageCaches = engravedState?.second ?: emptyMap()

    val listState = rememberLazyListState()
    val beatProvider: () -> Double = remember(playbackEngine) {
        { playbackEngine.interpolatedBeat() }
    }
    val activeNoteIdsProvider: () -> Set<String> = remember(playbackEngine) {
        { playbackEngine.state.value.activeNoteIds }
    }

    LaunchedEffect(playbackState.currentMeasureIndex, autoScroll, pagePlan) {
        val plan = pagePlan ?: return@LaunchedEffect
        if (autoScroll) {
            val targetPage = plan.allMeasures
                .getOrNull(playbackState.currentMeasureIndex)
                ?.pageIndex
                ?.coerceIn(0, (plan.pages.size - 1).coerceAtLeast(0))
                ?: return@LaunchedEffect
            if (currentPageIndex != targetPage) {
                currentPageIndex = targetPage
                if (continuousScroll) {
                    listState.animateScrollToItem(targetPage)
                }
            }
        }
    }

    val insertNoteAction: () -> Unit = {
        val pitch = Pitch.fromMidi(editorPitchMidi, preferFlat = score.keySignature.fifths < 0)
        val keyAlter = score.keySignature.keyAlterForStep(pitch.step)
        val acc = if (pitch.alter != keyAlter) {
            when (pitch.alter) {
                1 -> Accidental.SHARP
                -1 -> Accidental.FLAT
                0 -> Accidental.NATURAL
                else -> Accidental.NONE
            }
        } else Accidental.NONE
        viewModel.addNoteToMeasure(
            measureIndex = selectedMeasureIndex,
            hand = editorHand,
            pitch = pitch,
            noteType = editorNoteType,
            startBeatInMeasure = targetBeatForAdd,
            accidental = acc,
            dotted = editorDotted
        )
        val stepAdvance = if (editorDotted) editorNoteType.baseBeats * 1.5 else editorNoteType.baseBeats
        val nextB = targetBeatForAdd + stepAdvance
        if (nextB < score.timeSignature.measureQuarterBeats) {
            targetBeatForAdd = snapBeat(nextB)
        } else {
            targetBeatForAdd = 0.0
            if (selectedMeasureIndex < score.measures.lastIndex) selectedMeasureIndex++
        }
    }

    val hasStageBackdrop = stageAppearanceSettings.backgroundPreset != StageBackgroundPreset.NONE ||
        stageAppearanceSettings.particlesEnabled

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasStageBackdrop) Color.Transparent else c.bg)
    ) {
        val isWideWorkspace = maxWidth >= 720.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // MuseScore / Dorico Single-Row Top Inspector Bar
            Surface(
                color = c.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(c.heroTop.copy(alpha = 0.72f), c.surface)
                                )
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { if (fullscreen) onToggleFullscreen(false) else onBack() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("studio_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay về",
                                tint = c.textPrimary
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = score.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    color = if (score.isAiArrangement) c.secondaryContainer else c.primaryContainer,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = if (score.isAiArrangement) "AI Arrangement" else score.sourceProvenance.ifBlank { "Original" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (score.isAiArrangement) c.secondary else c.onPrimaryContainer,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${score.keySignature.displayName} · ${score.timeSignature.displayName} · ${score.tempoBpm} BPM · ${score.measures.size} bars",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilterChip(
                            selected = editMode,
                            onClick = { editMode = !editMode },
                            shape = RoundedCornerShape(6.dp),
                            leadingIcon = {
                                Icon(
                                    imageVector = if (editMode) Icons.Filled.Edit else Icons.Outlined.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = { Text("Edit", style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.primaryContainer,
                                selectedLabelColor = c.onPrimaryContainer,
                                selectedLeadingIconColor = c.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("toggle_edit_mode")
                        )

                        if (originalSource != null) {
                            FilterChip(
                                selected = showSourceComparison,
                                onClick = { showSourceComparison = !showSourceComparison },
                                shape = RoundedCornerShape(6.dp),
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Compare,
                                        contentDescription = "Compare with original source",
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text("Source", style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = c.secondaryContainer,
                                    selectedLabelColor = c.onSecondaryContainer,
                                    selectedLeadingIconColor = c.onSecondaryContainer
                                ),
                                modifier = Modifier.testTag("toggle_source_comparison")
                            )
                        }

                        IconButton(
                            onClick = onOpenGuide,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("score_guide_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.HelpOutline,
                                contentDescription = "Hướng dẫn Score Studio",
                                tint = c.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = { onToggleFullscreen(!fullscreen) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fullscreen_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (fullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                contentDescription = "Toggle fullscreen",
                                tint = c.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Surface(
                            color = if (showSettingsSheet) c.primaryContainer else c.surfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (showSettingsSheet) c.primary.copy(alpha = 0.6f) else c.hairlineAccent.copy(alpha = 0.65f)
                            ),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showSettingsSheet = true }
                                .minimumInteractiveComponentSize()
                                .testTag("score_settings_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "Score settings",
                                    tint = if (showSettingsSheet) c.onPrimaryContainer else c.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Inspector",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (showSettingsSheet) c.onPrimaryContainer else c.textPrimary
                                )
                            }
                        }
                    }

                    if (uncertainIssues.isNotEmpty()) {
                        Surface(
                            color = c.warningSurface,
                            border = BorderStroke(0.7.dp, c.warning.copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("uncertain_notes_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = c.warning,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "${uncertainIssues.size} low-confidence note(s) flagged with '?' — review instead of guessing",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = c.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (originalSource != null) {
                                        TextButton(
                                            onClick = { showSourceComparison = !showSourceComparison },
                                            contentPadding = PaddingValues(horizontal = 8.dp),
                                            modifier = Modifier.minimumInteractiveComponentSize().testTag("compare_source_banner_button")
                                        ) {
                                            Text(
                                                if (showSourceComparison) "Hide Src" else "Compare",
                                                color = c.onSecondaryContainer,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = { showUncertainReviewDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        modifier = Modifier.minimumInteractiveComponentSize().testTag("review_uncertain_button")
                                    ) {
                                        Text("Review", color = c.warning, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.7.dp, color = c.hairlineAccent.copy(alpha = 0.45f))
                }
            }

            val selectedMeasure = score.measures.getOrNull(selectedMeasureIndex)

            // Compact Phone Editor Strip when Edit mode is toggled on
            if (!isWideWorkspace) {
                AnimatedVisibility(visible = editMode) {
                    NotationEditorToolbar(
                        measureIndex = selectedMeasureIndex,
                        measureCount = score.measures.size,
                        selectedMeasure = selectedMeasure,
                        targetBeat = targetBeatForAdd,
                        selectedNote = selectedNote,
                        editorHand = editorHand,
                        editorNoteType = editorNoteType,
                        editorDotted = editorDotted,
                        editorPitchMidi = editorPitchMidi,
                        onHandChange = { editorHand = it },
                        onNoteTypeChange = { editorNoteType = it },
                        onToggleDot = { editorDotted = !editorDotted },
                        onPitchShift = { delta -> editorPitchMidi = (editorPitchMidi + delta).coerceIn(36, 96) },
                        onBeatShift = { delta ->
                            val maxB = score.timeSignature.measureQuarterBeats - 0.25
                            targetBeatForAdd = snapBeat((targetBeatForAdd + delta).coerceIn(0.0, maxB))
                        },
                        onInsertNote = insertNoteAction,
                        onInsertRest = {
                            viewModel.addNoteToMeasure(
                                measureIndex = selectedMeasureIndex,
                                hand = editorHand,
                                pitch = null,
                                noteType = editorNoteType,
                                startBeatInMeasure = targetBeatForAdd,
                                dotted = editorDotted
                            )
                        },
                        onTransposeSelected = { delta ->
                            val n = selectedNote ?: return@NotationEditorToolbar
                            viewModel.transposeNoteInMeasure(selectedMeasureIndex, n.id, delta)
                        },
                        onDeleteSelected = {
                            val n = selectedNote ?: return@NotationEditorToolbar
                            viewModel.deleteNoteFromMeasure(selectedMeasureIndex, n.id)
                            selectedNote = null
                        },
                        onAddMeasure = { viewModel.appendMeasure() },
                        onRemoveLastMeasure = {
                            viewModel.removeLastMeasure()
                            selectedMeasureIndex = selectedMeasureIndex.coerceAtMost((score.measures.size - 2).coerceAtLeast(0))
                        },
                        onToggleRepeatStart = { viewModel.toggleMeasureRepeatStart(selectedMeasureIndex) },
                        onToggleRepeatEnd = { viewModel.toggleMeasureRepeatEnd(selectedMeasureIndex) },
                        onCycleVolta = { viewModel.cycleMeasureVolta(selectedMeasureIndex) },
                        onStampPedal = { pType, isDown ->
                            viewModel.stampPedalOnMeasure(selectedMeasureIndex, targetBeatForAdd, pType, isDown)
                        },
                        onClearPedals = { viewModel.clearPedalsFromScore() }
                    )
                }
            }

            // Split Workspace: Docked Left Palettes (on wide screens) + Spacious Sheet Music Desk
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (isWideWorkspace && !fullscreen) {
                    MuseScorePalettesSidebar(
                        editMode = editMode,
                        measureIndex = selectedMeasureIndex,
                        measureCount = score.measures.size,
                        selectedMeasure = selectedMeasure,
                        targetBeat = targetBeatForAdd,
                        selectedNote = selectedNote,
                        editorHand = editorHand,
                        editorNoteType = editorNoteType,
                        editorDotted = editorDotted,
                        editorPitchMidi = editorPitchMidi,
                        onToggleEditMode = { editMode = !editMode },
                        onHandChange = { editorHand = it },
                        onNoteTypeChange = { editorNoteType = it },
                        onToggleDot = { editorDotted = !editorDotted },
                        onPitchShift = { delta -> editorPitchMidi = (editorPitchMidi + delta).coerceIn(36, 96) },
                        onBeatShift = { delta ->
                            val maxB = score.timeSignature.measureQuarterBeats - 0.25
                            targetBeatForAdd = snapBeat((targetBeatForAdd + delta).coerceIn(0.0, maxB))
                        },
                        onInsertNote = insertNoteAction,
                        onInsertRest = {
                            viewModel.addNoteToMeasure(
                                measureIndex = selectedMeasureIndex,
                                hand = editorHand,
                                pitch = null,
                                noteType = editorNoteType,
                                startBeatInMeasure = targetBeatForAdd,
                                dotted = editorDotted
                            )
                        },
                        onTransposeSelected = { delta ->
                            val n = selectedNote ?: return@MuseScorePalettesSidebar
                            viewModel.transposeNoteInMeasure(selectedMeasureIndex, n.id, delta)
                        },
                        onDeleteSelected = {
                            val n = selectedNote ?: return@MuseScorePalettesSidebar
                            viewModel.deleteNoteFromMeasure(selectedMeasureIndex, n.id)
                            selectedNote = null
                        },
                        onAddMeasure = { viewModel.appendMeasure() },
                        onRemoveLastMeasure = {
                            viewModel.removeLastMeasure()
                            selectedMeasureIndex = selectedMeasureIndex.coerceAtMost((score.measures.size - 2).coerceAtLeast(0))
                        },
                        onToggleRepeatStart = { viewModel.toggleMeasureRepeatStart(selectedMeasureIndex) },
                        onToggleRepeatEnd = { viewModel.toggleMeasureRepeatEnd(selectedMeasureIndex) },
                        onCycleVolta = { viewModel.cycleMeasureVolta(selectedMeasureIndex) },
                        onStampPedal = { pType, isDown ->
                            viewModel.stampPedalOnMeasure(selectedMeasureIndex, targetBeatForAdd, pType, isDown)
                        },
                        onClearPedals = { viewModel.clearPedalsFromScore() }
                    )
                }

                // Sheet Music Paper Desk (with optional Side-by-Side Original Source Comparison)
                val showSplitSource = showSourceComparison && originalSource != null
                val comparisonContent: @Composable (Modifier) -> Unit = { paneMod ->
                    val src = originalSource!!
                    Surface(
                        color = c.surface,
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(8.dp),
                        modifier = paneMod
                            .padding(6.dp)
                            .testTag("source_comparison_pane")
                    ) {
                        ReferenceSheetViewer(
                            file = src.first,
                            title = score.title,
                            isPdf = src.second,
                            onBack = { showSourceComparison = false },
                            onConvertToNotation = {},
                            onNavigateToAiLab = {},
                            comparisonMode = true
                        )
                    }
                }
                if (showSplitSource && !isWideWorkspace) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        comparisonContent(
                            Modifier
                                .weight(0.45f)
                                .fillMaxWidth()
                        )
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxWidth()
                                .background(if (hasStageBackdrop) Color.Transparent else c.bg)
                        ) {
                            val baseWidth = (maxWidth - 20.dp).coerceAtLeast(240.dp)
                            val pageRenderWidth = (baseWidth * zoomFactor).coerceAtLeast(260.dp)
                            val listWidth = maxOf(maxWidth, pageRenderWidth + 20.dp)
                            val hScroll = rememberScrollState()
                            if (pagePlan == null) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = c.onSecondaryContainer, strokeWidth = 2.5.dp)
                                }
                            } else {
                                Box(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                                    LazyColumn(
                                        state = listState,
                                        modifier = Modifier.width(listWidth).fillMaxHeight(),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        items(pagePlan.pages, key = { it.pageIndex }) { page ->
                                            SheetMusicPageCanvas(
                                                score = score,
                                                page = page,
                                                totalPages = pagePlan.pages.size,
                                                activeNoteIds = emptySet(),
                                                selectedNoteId = selectedNote?.id,
                                                selectedMeasureIndex = selectedMeasureIndex,
                                                fingerMap = playbackState.activeFingers,
                                                showFingerings = showFingerings,
                                                editMode = editMode,
                                                isPlaying = playbackState.isPlaying,
                                                currentBeatSnapshot = if (playbackState.isPlaying) 0.0 else playbackState.currentBeat,
                                                beatProvider = beatProvider,
                                                precomputedCache = pageCaches[page.pageIndex],
                                                activeNoteIdsProvider = activeNoteIdsProvider,
                                                onNoteOrMeasureTapped = { mIdx, tappedNote, beat ->
                                                    selectedMeasureIndex = mIdx
                                                    selectedNote = tappedNote
                                                    targetBeatForAdd = beat
                                                    if (!editMode) {
                                                        playbackEngine.seekToBeat(score.firstPlaybackBeatForMeasure(mIdx) + beat)
                                                    } else if (tappedNote?.pitch != null) {
                                                        editorPitchMidi = tappedNote.pitch.midiNumber
                                                        editorHand = tappedNote.hand
                                                    }
                                                },
                                                modifier = Modifier.width(pageRenderWidth)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                if (showSplitSource && isWideWorkspace) {
                    comparisonContent(
                        Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                    )
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(if (showSplitSource && isWideWorkspace) 0.55f else 1f)
                        .fillMaxHeight()
                        .background(if (hasStageBackdrop) Color.Transparent else c.bg)
                ) {
                    val baseWidth = (maxWidth - 20.dp).coerceAtLeast(240.dp)
                    val pageRenderWidth = (baseWidth * zoomFactor).coerceAtLeast(260.dp)
                    val listWidth = maxOf(maxWidth, pageRenderWidth + 20.dp)
                    val hScroll = rememberScrollState()

                    if (pagePlan == null) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = c.onSecondaryContainer, strokeWidth = 2.5.dp)
                                Text(
                                    text = "Engraving score plates...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textSecondary
                                )
                            }
                        }
                    } else if (continuousScroll) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(hScroll)
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .width(listWidth)
                                    .fillMaxHeight(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                items(pagePlan.pages, key = { it.pageIndex }) { page ->
                                    SheetMusicPageCanvas(
                                        score = score,
                                        page = page,
                                        totalPages = pagePlan.pages.size,
                                        activeNoteIds = emptySet(),
                                        selectedNoteId = selectedNote?.id,
                                        selectedMeasureIndex = selectedMeasureIndex,
                                        fingerMap = playbackState.activeFingers,
                                        showFingerings = showFingerings,
                                        editMode = editMode,
                                        isPlaying = playbackState.isPlaying,
                                        currentBeatSnapshot = if (playbackState.isPlaying) 0.0 else playbackState.currentBeat,
                                        beatProvider = beatProvider,
                                        precomputedCache = pageCaches[page.pageIndex],
                                        activeNoteIdsProvider = activeNoteIdsProvider,
                                        onNoteOrMeasureTapped = { mIdx, tappedNote, beat ->
                                            selectedMeasureIndex = mIdx
                                            selectedNote = tappedNote
                                            targetBeatForAdd = beat
                                            if (!editMode) {
                                                playbackEngine.seekToBeat(score.firstPlaybackBeatForMeasure(mIdx) + beat)
                                            } else if (tappedNote?.pitch != null) {
                                                editorPitchMidi = tappedNote.pitch.midiNumber
                                                editorHand = tappedNote.hand
                                            }
                                        },
                                        modifier = Modifier.width(pageRenderWidth)
                                    )
                                }
                            }
                        }
                    } else {
                        val page = pagePlan.pages.getOrNull(currentPageIndex.coerceIn(0, (pagePlan.pages.size - 1).coerceAtLeast(0)))
                        if (page != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(hScroll)
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                SheetMusicPageCanvas(
                                    score = score,
                                    page = page,
                                    totalPages = pagePlan.pages.size,
                                    activeNoteIds = emptySet(),
                                    selectedNoteId = selectedNote?.id,
                                    selectedMeasureIndex = selectedMeasureIndex,
                                    fingerMap = playbackState.activeFingers,
                                    showFingerings = showFingerings,
                                    editMode = editMode,
                                    isPlaying = playbackState.isPlaying,
                                    currentBeatSnapshot = if (playbackState.isPlaying) 0.0 else playbackState.currentBeat,
                                    beatProvider = beatProvider,
                                    precomputedCache = pageCaches[page.pageIndex],
                                    activeNoteIdsProvider = activeNoteIdsProvider,
                                    onNoteOrMeasureTapped = { mIdx, tappedNote, beat ->
                                        selectedMeasureIndex = mIdx
                                        selectedNote = tappedNote
                                        targetBeatForAdd = beat
                                        if (!editMode) {
                                            playbackEngine.seekToBeat(score.firstPlaybackBeatForMeasure(mIdx) + beat)
                                        } else if (tappedNote?.pitch != null) {
                                            editorPitchMidi = tappedNote.pitch.midiNumber
                                            editorHand = tappedNote.hand
                                        }
                                    },
                                    modifier = Modifier.width(pageRenderWidth)
                                )
                            }
                        }
                    }
                }
                }
            }

            // Sleek Compact Bottom Scrubber & Transport
            ScoreTransportBar(
                playbackState = playbackState,
                playbackEngine = playbackEngine,
                onNavigateToPlayer = onNavigateToPlayer
            )
        }
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Score Inspector & Studio Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )

                GuiAndHandAppearanceSection(
                    guiMode = guiMode,
                    onGuiModeChange = onGuiModeChange,
                    stageSettings = stageAppearanceSettings,
                    onStageSettingsChange = onStageAppearanceChange,
                    onPickCustomBackground = onPickCustomBackground
                )

                SettingsSectionCard(title = "Page & Zoom") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = fitMode == ScoreViewFitMode.FIT_WIDTH,
                            onClick = {
                                fitMode = ScoreViewFitMode.FIT_WIDTH
                                zoomFactor = 1.0f
                            },
                            shape = RoundedCornerShape(50),
                            label = { Text("Fit Width", style = MaterialTheme.typography.labelSmall) }
                        )
                        FilterChip(
                            selected = fitMode == ScoreViewFitMode.FIT_PAGE,
                            onClick = {
                                fitMode = ScoreViewFitMode.FIT_PAGE
                                zoomFactor = 0.78f
                            },
                            shape = RoundedCornerShape(50),
                            label = { Text("Fit Page", style = MaterialTheme.typography.labelSmall) }
                        )
                        FilledTonalIconButton(
                            onClick = {
                                fitMode = ScoreViewFitMode.CUSTOM_ZOOM
                                zoomFactor = (zoomFactor - 0.15f).coerceAtLeast(0.55f)
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", modifier = Modifier.size(16.dp))
                        }
                        Text("${(zoomFactor * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
                        FilledTonalIconButton(
                            onClick = {
                                fitMode = ScoreViewFitMode.CUSTOM_ZOOM
                                zoomFactor = (zoomFactor + 0.15f).coerceAtMost(2.0f)
                            },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", modifier = Modifier.size(16.dp))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-Scroll During Playback", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Switch(checked = autoScroll, onCheckedChange = { autoScroll = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show Fingerings (1–5)", style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                        Switch(checked = showFingerings, onCheckedChange = { showFingerings = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (continuousScroll) "Continuous Vertical Scroll" else "Single Page View",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textPrimary
                        )
                        Switch(checked = continuousScroll, onCheckedChange = { continuousScroll = it })
                    }

                    if ((pagePlan?.pages?.size ?: 0) > 1) {
                        val totalP = pagePlan!!.pages.size
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Jump to Page", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(
                                    onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                                    enabled = currentPageIndex > 0,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Prev page")
                                }
                                Text("Page ${currentPageIndex + 1}/$totalP", style = MaterialTheme.typography.labelMedium)
                                IconButton(
                                    onClick = { if (currentPageIndex < totalP - 1) currentPageIndex++ },
                                    enabled = currentPageIndex < totalP - 1,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Next page")
                                }
                            }
                        }
                    }
                }

                SettingsSectionCard(title = "Playback & Practice") {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.25f, 0.50f, 0.75f, 1.0f, 1.25f).forEach { spd ->
                            FilterChip(
                                selected = kotlin.math.abs(playbackState.speedMultiplier - spd) < 0.02f,
                                onClick = { playbackEngine.setSpeed(spd) },
                                shape = RoundedCornerShape(50),
                                label = { Text("${(spd * 100).toInt()}%", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HandPlaybackMode.entries.forEach { mode ->
                            FilterChip(
                                selected = playbackState.handMode == mode,
                                onClick = { playbackEngine.setHandMode(mode) },
                                shape = RoundedCornerShape(50),
                                label = {
                                    Text(
                                        when (mode) {
                                            HandPlaybackMode.BOTH -> "Both"
                                            HandPlaybackMode.RIGHT_ONLY -> "RH Solo"
                                            HandPlaybackMode.LEFT_ONLY -> "LH Solo"
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                        FilterChip(
                            selected = playbackState.loopEnabled,
                            onClick = {
                                showSettingsSheet = false
                                showLoopDialog = true
                            },
                            shape = RoundedCornerShape(50),
                            leadingIcon = { Icon(Icons.Outlined.Repeat, null, modifier = Modifier.size(14.dp)) },
                            label = {
                                Text(
                                    if (playbackState.loopEnabled) "Loop ${playbackState.loopStartMeasure + 1}-${playbackState.loopEndMeasure + 1}" else "Loop",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }

                SettingsSectionCard(title = "Pedal Lyre & Full Score Pedal") {
                    ConcertPedalConsole(
                        softDown = playbackState.softPedal,
                        sostenutoDown = playbackState.sostenutoPedal,
                        sustainDown = playbackState.sustainPedal,
                        fullPedalPiece = playbackState.fullPedalPiece,
                        onToggleSoft = { playbackEngine.setSoftPedal(!playbackState.softPedal) },
                        onToggleSostenuto = { playbackEngine.setSostenutoPedal(!playbackState.sostenutoPedal) },
                        onToggleSustain = { playbackEngine.setSustainPedal(!playbackState.sustainPedal) },
                        onToggleFullPedalPiece = { viewModel.applyFullPedalToWholeScore() },
                        compact = false
                    )
                }

                SettingsSectionCard(title = "Score Properties & Export") {
                    OutlinedButton(
                        onClick = {
                            showSettingsSheet = false
                            showMetadataDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Edit Title, Key, Meter & Tempo")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showSettingsSheet = false
                                onExportPdfClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("PDF", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                showSettingsSheet = false
                                onExportMusicXmlClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("MusicXML", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = {
                                showSettingsSheet = false
                                onExportMidiClick()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("MIDI", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    if (showMetadataDialog) {
        ScoreMetadataDialog(
            score = score,
            onDismiss = { showMetadataDialog = false },
            onConfirm = { title, composer, bpm, fifths, beats, beatType ->
                showMetadataDialog = false
                viewModel.updateScoreSettings(title, composer, bpm, fifths, beats, beatType)
            }
        )
    }

    if (showUncertainReviewDialog && uncertainIssues.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showUncertainReviewDialog = false },
            title = { Text("Flagged Uncertain Notes (${uncertainIssues.size})") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    uncertainIssues.forEach { issue ->
                        Surface(
                            color = c.surfaceElevated,
                            border = BorderStroke(0.8.dp, c.warning.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "M.${issue.measureNumber} · Beat ${"%.2f".format(issue.beatPosition)} · ${issue.issueType}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = c.warning
                                )
                                Text(
                                    text = issue.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textSecondary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (issue.noteId.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = { viewModel.correctUncertainNotePitch(issue.measureNumber, issue.noteId, -1) },
                                            shape = RoundedCornerShape(6.dp),
                                            contentPadding = PaddingValues(horizontal = 6.dp),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("-½", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.correctUncertainNotePitch(issue.measureNumber, issue.noteId, +1) },
                                            shape = RoundedCornerShape(6.dp),
                                            contentPadding = PaddingValues(horizontal = 6.dp),
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Text("+½", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { onConfirmUncertainNote(issue.measureNumber, issue.noteId, true) },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                                    ) {
                                        Text("Confirm", style = MaterialTheme.typography.labelSmall, color = c.success)
                                    }
                                    OutlinedButton(
                                        onClick = { onConfirmUncertainNote(issue.measureNumber, issue.noteId, false) },
                                        shape = RoundedCornerShape(6.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp),
                                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                                    ) {
                                        Text("Remove", style = MaterialTheme.typography.labelSmall, color = c.error)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUncertainReviewDialog = false }) { Text("Done") }
            }
        )
    }

    if (showLoopDialog) {
        LoopMeasuresDialog(
            measureCount = score.measures.size,
            enabled = playbackState.loopEnabled,
            startMeasure = playbackState.loopStartMeasure,
            endMeasure = playbackState.loopEndMeasure,
            onDismiss = { showLoopDialog = false },
            onApply = { enabled, s, e ->
                showLoopDialog = false
                playbackEngine.setLoop(enabled, s, e)
            }
        )
    }
}

@Composable
private fun MuseScorePalettesSidebar(
    editMode: Boolean,
    measureIndex: Int,
    measureCount: Int,
    selectedMeasure: ScoreMeasure?,
    targetBeat: Double,
    selectedNote: ScoreNote?,
    editorHand: Hand,
    editorNoteType: NoteType,
    editorDotted: Boolean,
    editorPitchMidi: Int,
    onToggleEditMode: () -> Unit,
    onHandChange: (Hand) -> Unit,
    onNoteTypeChange: (NoteType) -> Unit,
    onToggleDot: () -> Unit,
    onPitchShift: (Int) -> Unit,
    onBeatShift: (Double) -> Unit,
    onInsertNote: () -> Unit,
    onInsertRest: () -> Unit,
    onTransposeSelected: (Int) -> Unit,
    onDeleteSelected: () -> Unit,
    onAddMeasure: () -> Unit,
    onRemoveLastMeasure: () -> Unit,
    onToggleRepeatStart: () -> Unit,
    onToggleRepeatEnd: () -> Unit,
    onCycleVolta: () -> Unit,
    onStampPedal: (PedalType, Boolean) -> Unit,
    onClearPedals: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        color = c.surface,
        modifier = Modifier
            .width(236.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "PALETTES & INPUT",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    fontWeight = FontWeight.Bold
                )
                Switch(
                    checked = editMode,
                    onCheckedChange = { onToggleEditMode() }
                )
            }

            HorizontalDivider(color = c.border)

            // Cursor / Measure section
            Surface(
                color = c.surfaceElevated,
                border = BorderStroke(1.dp, c.border),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Measure M.${measureIndex + 1}/$measureCount", style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { onBeatShift(-0.5) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(28.dp)) {
                            Text("-0.5b", style = MaterialTheme.typography.labelSmall)
                        }
                        Text("Beat ${"%.2f".format(targetBeat)}", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                        OutlinedButton(onClick = { onBeatShift(0.5) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(28.dp)) {
                            Text("+0.5b", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            // Staff / Hand
            Text("STAFF", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = editorHand == Hand.RIGHT,
                    onClick = { onHandChange(Hand.RIGHT) },
                    label = { Text("RH Treble", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = editorHand == Hand.LEFT,
                    onClick = { onHandChange(Hand.LEFT) },
                    label = { Text("LH Bass", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
            }

            // Duration Palette
            Text("NOTE DURATION", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NoteType.entries.chunked(3).forEach { rowTypes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        rowTypes.forEach { nt ->
                            FilterChip(
                                selected = editorNoteType == nt,
                                onClick = { onNoteTypeChange(nt) },
                                label = { Text(nt.displayName, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                FilterChip(
                    selected = editorDotted,
                    onClick = onToggleDot,
                    label = { Text("Dotted (1.5x)", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Pitch & Insert
            Text("PITCH & INSERT", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = { onPitchShift(-1) }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { Text("-1st") }
                Text(midiNoteName(editorPitchMidi), style = MaterialTheme.typography.titleSmall, color = c.onSecondaryContainer)
                OutlinedButton(onClick = { onPitchShift(1) }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+1st") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onInsertNote,
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f).testTag("editor_insert_note_button")
                ) {
                    Text("+ Note", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onInsertRest,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+ Rest", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (selectedNote != null) {
                HorizontalDivider(color = c.border)
                Text("SELECTED NOTE", style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { onTransposeSelected(1) }, modifier = Modifier.weight(1f).height(32.dp), contentPadding = PaddingValues(0.dp)) { Text("+1st") }
                    OutlinedButton(onClick = { onTransposeSelected(-1) }, modifier = Modifier.weight(1f).height(32.dp), contentPadding = PaddingValues(0.dp)) { Text("-1st") }
                    IconButton(onClick = onDeleteSelected, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Outlined.DeleteOutline, "Delete note", tint = c.error, modifier = Modifier.size(18.dp))
                    }
                }
            }

            HorizontalDivider(color = c.border)
            Text("MEASURES & REPEATS", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onAddMeasure, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("+ Bar") }
                OutlinedButton(onClick = onRemoveLastMeasure, enabled = measureCount > 1, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("- Bar") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = selectedMeasure?.repeatStart == true,
                    onClick = onToggleRepeatStart,
                    label = { Text("|:", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = selectedMeasure?.repeatEnd == true,
                    onClick = onToggleRepeatEnd,
                    label = { Text(":|", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
                val voltaLabel = when {
                    selectedMeasure?.endingNumbers?.isNotEmpty() == true -> "[${selectedMeasure.endingNumbers.joinToString(",")}."
                    else -> "[1/2"
                }
                FilterChip(
                    selected = selectedMeasure?.endingNumbers?.isNotEmpty() == true,
                    onClick = onCycleVolta,
                    label = { Text(voltaLabel, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = c.border)
            Text("PEDALS (M.${measureIndex + 1})", style = MaterialTheme.typography.labelSmall, color = c.onSecondaryContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onStampPedal(PedalType.SUSTAIN, true) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("Ped.", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onStampPedal(PedalType.SUSTAIN, false) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("* Lift", style = MaterialTheme.typography.labelSmall) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onStampPedal(PedalType.SOSTENUTO, true) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("Sost.", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = { onStampPedal(PedalType.UNA_CORDA, true) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("una c.", style = MaterialTheme.typography.labelSmall) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { onStampPedal(PedalType.UNA_CORDA, false) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("tre c.", style = MaterialTheme.typography.labelSmall) }
                OutlinedButton(
                    onClick = onClearPedals,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                ) { Text("Clear Ped", style = MaterialTheme.typography.labelSmall, color = c.error) }
            }
        }
    }
}

@Composable
private fun NotationEditorToolbar(
    measureIndex: Int,
    measureCount: Int,
    selectedMeasure: ScoreMeasure?,
    targetBeat: Double,
    selectedNote: ScoreNote?,
    editorHand: Hand,
    editorNoteType: NoteType,
    editorDotted: Boolean,
    editorPitchMidi: Int,
    onHandChange: (Hand) -> Unit,
    onNoteTypeChange: (NoteType) -> Unit,
    onToggleDot: () -> Unit,
    onPitchShift: (Int) -> Unit,
    onBeatShift: (Double) -> Unit,
    onInsertNote: () -> Unit,
    onInsertRest: () -> Unit,
    onTransposeSelected: (Int) -> Unit,
    onDeleteSelected: () -> Unit,
    onAddMeasure: () -> Unit,
    onRemoveLastMeasure: () -> Unit,
    onToggleRepeatStart: () -> Unit,
    onToggleRepeatEnd: () -> Unit,
    onCycleVolta: () -> Unit,
    onStampPedal: (PedalType, Boolean) -> Unit,
    onClearPedals: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        color = c.primaryContainer.copy(alpha = 0.8f),
        shape = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("M.${measureIndex + 1}/$measureCount", style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer)
                FilledTonalIconButton(onClick = { onBeatShift(-0.5) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Beat -0.5", modifier = Modifier.size(16.dp))
                }
                Text("B.${"%.2f".format(targetBeat)}", style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                FilledTonalIconButton(onClick = { onBeatShift(0.5) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Beat +0.5", modifier = Modifier.size(16.dp))
                }
                FilterChip(selected = editorHand == Hand.RIGHT, onClick = { onHandChange(Hand.RIGHT) }, shape = RoundedCornerShape(50), label = { Text("RH") })
                FilterChip(selected = editorHand == Hand.LEFT, onClick = { onHandChange(Hand.LEFT) }, shape = RoundedCornerShape(50), label = { Text("LH") })
                OutlinedButton(onClick = { onPitchShift(-1) }, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(32.dp)) { Text("-1") }
                Text(midiNoteName(editorPitchMidi), style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                OutlinedButton(onClick = { onPitchShift(1) }, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(32.dp)) { Text("+1") }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NoteType.entries.forEach { nt ->
                    FilterChip(
                        selected = editorNoteType == nt,
                        onClick = { onNoteTypeChange(nt) },
                        shape = RoundedCornerShape(50),
                        label = { Text(nt.displayName) }
                    )
                }
                FilterChip(selected = editorDotted, onClick = onToggleDot, shape = RoundedCornerShape(50), label = { Text("Dot •") })
                Button(
                    onClick = onInsertNote,
                    colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("editor_insert_note_button")
                ) {
                    Text("+ Note")
                }
                OutlinedButton(onClick = onInsertRest, shape = RoundedCornerShape(12.dp)) { Text("+ Rest") }
                if (selectedNote != null) {
                    OutlinedButton(onClick = { onTransposeSelected(1) }, shape = RoundedCornerShape(10.dp)) { Text("↑1") }
                    OutlinedButton(onClick = { onTransposeSelected(-1) }, shape = RoundedCornerShape(10.dp)) { Text("↓1") }
                    IconButton(onClick = onDeleteSelected) {
                        Icon(Icons.Outlined.DeleteOutline, "Delete note", tint = c.error)
                    }
                }
                FilterChip(
                    selected = selectedMeasure?.repeatStart == true,
                    onClick = onToggleRepeatStart,
                    shape = RoundedCornerShape(50),
                    label = { Text("|:") }
                )
                FilterChip(
                    selected = selectedMeasure?.repeatEnd == true,
                    onClick = onToggleRepeatEnd,
                    shape = RoundedCornerShape(50),
                    label = { Text(":|") }
                )
                val voltaLabel = when {
                    selectedMeasure?.endingNumbers?.isNotEmpty() == true -> "[${selectedMeasure.endingNumbers.joinToString(",")}."
                    else -> "[1/2"
                }
                FilterChip(
                    selected = selectedMeasure?.endingNumbers?.isNotEmpty() == true,
                    onClick = onCycleVolta,
                    shape = RoundedCornerShape(50),
                    label = { Text(voltaLabel) }
                )
                OutlinedButton(onClick = onAddMeasure, shape = RoundedCornerShape(10.dp)) { Text("+Bar") }
                OutlinedButton(onClick = onRemoveLastMeasure, enabled = measureCount > 1, shape = RoundedCornerShape(10.dp)) { Text("-Bar") }
                OutlinedButton(onClick = { onStampPedal(PedalType.SUSTAIN, true) }, shape = RoundedCornerShape(10.dp)) { Text("+Ped.") }
                OutlinedButton(onClick = { onStampPedal(PedalType.SUSTAIN, false) }, shape = RoundedCornerShape(10.dp)) { Text("+*") }
                OutlinedButton(onClick = { onStampPedal(PedalType.SOSTENUTO, true) }, shape = RoundedCornerShape(10.dp)) { Text("+Sost.") }
                OutlinedButton(onClick = { onStampPedal(PedalType.UNA_CORDA, true) }, shape = RoundedCornerShape(10.dp)) { Text("+una c.") }
                OutlinedButton(onClick = { onStampPedal(PedalType.UNA_CORDA, false) }, shape = RoundedCornerShape(10.dp)) { Text("+tre c.") }
                OutlinedButton(onClick = onClearPedals, shape = RoundedCornerShape(10.dp)) { Text("Clr Ped", color = c.error) }
            }
        }
    }
}

@Composable
fun ScoreTransportBar(
    playbackState: PlaybackState,
    playbackEngine: PlaybackEngine,
    onNavigateToPlayer: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        color = c.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.6.dp, color = c.border.copy(alpha = 0.55f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "M.${playbackState.currentMeasureIndex + 1}/${playbackState.measureCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.onPrimaryContainer
                    )
                    Slider(
                        value = playbackState.currentBeat.toFloat().coerceIn(0f, playbackState.totalBeats.toFloat().coerceAtLeast(1f)),
                        onValueChange = { playbackEngine.seekToBeat(it.toDouble()) },
                        valueRange = 0f..playbackState.totalBeats.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = c.onPrimaryContainer,
                            activeTrackColor = c.primary,
                            inactiveTrackColor = c.surfaceHighest
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                    )
                    Text(
                        text = "${playbackState.effectiveBpm} BPM",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${(playbackState.speedMultiplier * 100).toInt()}% · ${
                            when (playbackState.handMode) {
                                HandPlaybackMode.BOTH -> "Both"
                                HandPlaybackMode.RIGHT_ONLY -> "RH"
                                HandPlaybackMode.LEFT_ONLY -> "LH"
                            }
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { playbackEngine.rewind() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surfaceElevated,
                                contentColor = c.textPrimary
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.FastRewind, contentDescription = "Rewind", modifier = Modifier.size(18.dp))
                        }
                        FilledIconButton(
                            onClick = { playbackEngine.togglePlayPause() },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = c.primary,
                                contentColor = c.onPrimary
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("score_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { playbackEngine.stop() },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surfaceElevated,
                                contentColor = c.textPrimary
                            ),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                        }
                    }

                    FilledTonalButton(
                        onClick = onNavigateToPlayer,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = c.surfaceElevated,
                            contentColor = c.onSecondaryContainer
                        ),
                        border = BorderStroke(0.8.dp, c.hairlineAccent.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.Piano, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play Stage", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreMetadataDialog(
    score: ScoreDocument,
    onDismiss: () -> Unit,
    onConfirm: (title: String, composer: String, tempoBpm: Int, fifths: Int, beats: Int, beatType: Int) -> Unit
) {
    val c = StudioTheme.colors
    var title by remember { mutableStateOf(score.title) }
    var composer by remember { mutableStateOf(score.composer) }
    var bpm by remember { mutableStateOf(score.tempoBpm.toString()) }
    var fifths by remember { mutableIntStateOf(score.keySignature.fifths) }
    var beats by remember { mutableIntStateOf(score.timeSignature.beats) }
    var beatType by remember { mutableIntStateOf(score.timeSignature.beatType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Score Properties") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(value = composer, onValueChange = { composer = it }, label = { Text("Composer") }, singleLine = true)
                OutlinedTextField(value = bpm, onValueChange = { bpm = it.filter { ch -> ch.isDigit() } }, label = { Text("Tempo (BPM)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Key Fifths: $fifths (${KeySignature(fifths).displayName})", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { if (fifths > -7) fifths-- }) { Text("-") }
                    OutlinedButton(onClick = { if (fifths < 7) fifths++ }) { Text("+") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Time: $beats/$beatType", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { beats = if (beats == 4) 3 else if (beats == 3) 6 else 4; beatType = if (beats == 6) 8 else 4 }) {
                        Text("Cycle")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, composer, bpm.toIntOrNull() ?: score.tempoBpm, fifths, beats, beatType) },
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun LoopMeasuresDialog(
    measureCount: Int,
    enabled: Boolean,
    startMeasure: Int,
    endMeasure: Int,
    onDismiss: () -> Unit,
    onApply: (Boolean, Int, Int) -> Unit
) {
    val c = StudioTheme.colors
    val maxIdx = (measureCount - 1).coerceAtLeast(0)
    var isEnabled by remember { mutableStateOf(enabled) }
    var start by remember { mutableIntStateOf(startMeasure.coerceIn(0, maxIdx)) }
    var end by remember { mutableIntStateOf(endMeasure.coerceIn(start, maxIdx)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Measure Loop") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Enable Loop")
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Start Measure: ${start + 1}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { if (start > 0) start-- }) { Text("-") }
                        OutlinedButton(onClick = { if (start < end) start++ }) { Text("+") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("End Measure: ${end + 1}")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { if (end > start) end-- }) { Text("-") }
                        OutlinedButton(onClick = { if (end < maxIdx) end++ }) { Text("+") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(isEnabled, start, end) },
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
