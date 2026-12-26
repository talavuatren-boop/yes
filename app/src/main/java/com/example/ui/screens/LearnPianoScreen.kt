package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.PlaybackState
import com.example.data.local.ScoreEntity
import com.example.music.model.Hand
import com.example.music.model.ScoreDocument
import com.example.music.model.midiNoteName
import com.example.ui.learn.*
import com.example.ui.notation.NotationLayoutEngine
import com.example.ui.notation.SheetMusicPageCanvas
import com.example.ui.piano.PianoKeyboardGeometry
import com.example.ui.theme.AppGuiMode
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun LearnPianoScreen(
    score: ScoreDocument?,
    allScores: List<ScoreEntity>,
    activeScoreId: String?,
    playbackState: PlaybackState,
    manualMidiKeys: Set<Int>,
    guiMode: AppGuiMode,
    onSelectScore: (String) -> Unit,
    onKeyDown: (Int) -> Unit,
    onKeyUp: (Int) -> Unit,
    onAuditionMidis: (List<Int>) -> Unit,
    onOpenGuide: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("learn_curriculum_prefs", android.content.Context.MODE_PRIVATE) }
    var completedLessonIds by remember {
        mutableStateOf(prefs.getStringSet("completed_lesson_ids", emptySet())?.toSet() ?: emptySet())
    }
    fun markLessonCompleted(lessonId: String) {
        if (lessonId !in completedLessonIds) {
            val next = completedLessonIds + lessonId
            completedLessonIds = next
            prefs.edit().putStringSet("completed_lesson_ids", next).apply()
        }
    }

    var activeLesson by remember { mutableStateOf<PianoLesson?>(null) }
    val effectiveScore: ScoreDocument? = remember(activeLesson, score) {
        activeLesson?.let { PianoCurriculum.buildScore(it) } ?: score
    }

    var showSongPicker by remember { mutableStateOf(true) }
    var layoutMode by remember { mutableStateOf(LearnLayoutMode.KEYS_2_3) }
    var drillTab by remember { mutableStateOf(LearnDrillTab.NOTES) }
    var handFilter by remember { mutableStateOf(LearnHandFilter.BOTH) }
    var lessonCompletedBanner by remember(activeLesson?.id) { mutableStateOf(false) }

    // Comfortable default learning keyboard span (2 octaves C3..C5 for crisp playable keys on mobile)
    var keyboardSpanIdx by remember { mutableIntStateOf(0) }
    var tipExpanded by remember(activeLesson?.id) { mutableStateOf(false) }
    val spans = remember {
        listOf(
            "2 Q.8 (C3–C5)" to (48 to 72),
            "1.5 Q.8 (C4–E5)" to (60 to 76),
            "3 Q.8 (C3–C6)" to (48 to 84),
            "4 Q.8 (C2–C6)" to (36 to 84)
        )
    }
    val (minMidi, maxMidi) = spans[keyboardSpanIdx].second
    val pianoKeys = remember(minMidi, maxMidi) { PianoKeyboardGeometry.buildKeys(minMidi, maxMidi) }
    val whiteKeyCount = remember(pianoKeys) { pianoKeys.count { !it.isBlack }.coerceAtLeast(1) }

    // Build large readable sheet plan (2 measures per system so notes & rests are super clear)
    val pagePlan = remember(effectiveScore) {
        effectiveScore?.let { NotationLayoutEngine.layout(it, measuresPerSystem = 2) }
    }
    val steps = remember(effectiveScore, handFilter) {
        effectiveScore?.let { MusicTheoryEngine.buildPracticeSteps(it, handFilter) } ?: emptyList()
    }

    // ── Note Practice (Wait-for-Note) State ──
    var stepIndex by remember(effectiveScore?.id, handFilter) { mutableIntStateOf(0) }
    var pressedForStep by remember(effectiveScore?.id, handFilter, stepIndex) { mutableStateOf(emptySet<Int>()) }
    var streak by remember(effectiveScore?.id) { mutableIntStateOf(0) }
    var correctSteps by remember(effectiveScore?.id, handFilter) { mutableIntStateOf(0) }
    var wrongAttempts by remember(effectiveScore?.id, handFilter) { mutableIntStateOf(0) }
    var lastHitBanner by remember { mutableStateOf<String?>(null) }
    var showHints by remember { mutableStateOf(true) }

    val currentStep = steps.getOrNull(stepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0)))
    var manualPageIndex by remember(effectiveScore?.id) { mutableIntStateOf(0) }

    // Auto-follow sheet page to the active practice step
    LaunchedEffect(currentStep?.measureIndex, pagePlan) {
        val mIdx = currentStep?.measureIndex ?: return@LaunchedEffect
        val targetPage = pagePlan?.allMeasures?.getOrNull(mIdx)?.pageIndex ?: return@LaunchedEffect
        manualPageIndex = targetPage
    }

    // ── Rest & Rhythm Metronome State ──
    var rhythmRunning by remember { mutableStateOf(false) }
    var bpm by remember(effectiveScore?.id) { mutableIntStateOf((effectiveScore?.tempoBpm ?: 90).coerceIn(48, 168)) }
    var currentMetroBeat by remember { mutableDoubleStateOf(0.0) }
    var lastMetroTickMs by remember { mutableLongStateOf(0L) }
    var rhythmJudgement by remember { mutableStateOf<RhythmJudgement?>(null) }
    var rhythmCombo by remember { mutableIntStateOf(0) }
    var rhythmTapCount by remember { mutableIntStateOf(0) }
    var rhythmGoodCount by remember { mutableIntStateOf(0) }

    val activeTimeSig = effectiveScore?.timeSignature?.beats?.coerceIn(2, 8) ?: 4
    LaunchedEffect(rhythmRunning, bpm, drillTab) {
        if (!rhythmRunning || drillTab != LearnDrillTab.RHYTHM_RESTS) return@LaunchedEffect
        val beatMs = (60_000.0 / bpm.coerceIn(40, 200)).toLong()
        while (rhythmRunning && drillTab == LearnDrillTab.RHYTHM_RESTS) {
            lastMetroTickMs = System.currentTimeMillis()
            currentMetroBeat += 1.0
            delay(beatMs)
        }
    }

    // Find whether current rhythm beat falls inside a rest step
    val totalScoreBeats = remember(effectiveScore) {
        effectiveScore?.measureTimelines?.lastOrNull()?.let { it.startBeatGlobal + it.durationBeats }?.coerceAtLeast(4.0) ?: 16.0
    }
    val wrappedRhythmBeat = currentMetroBeat % totalScoreBeats
    val activeRhythmStep = remember(steps, wrappedRhythmBeat) {
        steps.firstOrNull { wrappedRhythmBeat >= it.startBeatGlobal - 0.1 && wrappedRhythmBeat < it.startBeatGlobal + it.durationBeats }
            ?: steps.firstOrNull()
    }

    // ── Music Theory Quiz State ──
    var theoryCategory by remember { mutableStateOf(TheoryCategory.ALL) }
    val theoryBank = remember(theoryCategory) { MusicTheoryEngine.buildQuizBank(theoryCategory) }
    var theoryIdx by remember(theoryCategory) { mutableIntStateOf(0) }
    var theorySelected by remember(theoryCategory, theoryIdx) { mutableStateOf<Int?>(null) }
    var theoryCorrect by remember(theoryCategory, theoryIdx) { mutableStateOf<Boolean?>(null) }
    var theoryScore by remember { mutableIntStateOf(0) }
    var theoryAnswered by remember { mutableIntStateOf(0) }
    val currentQuestion = theoryBank.getOrNull(theoryIdx % theoryBank.size.coerceAtLeast(1))

    // Handle real piano key presses (touch or PC keyboard via MainActivity)
    fun handlePracticeKeyDown(midi: Int) {
        onKeyDown(midi)
        when (drillTab) {
            LearnDrillTab.NOTES -> {
                val step = currentStep ?: return
                if (step.isRest) {
                    lastHitBanner = "Đây là dấu lặng — Hãy giữ im lặng!"
                    return
                }
                if (midi in step.midis) {
                    val updated = pressedForStep + midi
                    pressedForStep = updated
                    if (step.midis.all { it in updated }) {
                        correctSteps++
                        streak++
                        lastHitBanner = "Chuẩn! ${step.label}"
                        pressedForStep = emptySet()
                        if (stepIndex < steps.lastIndex) {
                            stepIndex++
                        } else {
                            activeLesson?.let {
                                markLessonCompleted(it.id)
                                lessonCompletedBanner = true
                            }
                            stepIndex = 0
                        }
                    }
                } else {
                    wrongAttempts++
                    streak = 0
                    lastHitBanner = "Bạn vừa bấm ${midiNoteName(midi)} • Cần: ${step.midis.joinToString("+") { midiNoteName(it) }}"
                }
            }
            LearnDrillTab.THEORY -> {
                val q = currentQuestion ?: return
                if (theorySelected == null && q.answerMidis.isNotEmpty()) {
                    if (q.answerMidis.size == 1 && midi == q.answerMidis.first()) {
                        theorySelected = q.correctIndex
                        theoryCorrect = true
                        theoryScore++
                        theoryAnswered++
                    } else if (q.answerMidis.size > 1 && midi in q.answerMidis) {
                        val updated = pressedForStep + midi
                        pressedForStep = updated
                        if (q.answerMidis.all { it in updated }) {
                            theorySelected = q.correctIndex
                            theoryCorrect = true
                            theoryScore++
                            theoryAnswered++
                            pressedForStep = emptySet()
                        }
                    }
                }
            }
            LearnDrillTab.RHYTHM_RESTS -> Unit
        }
    }

    // Intercept hardware/PC keys arriving via manualMidiKeys
    var prevManualKeys by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(manualMidiKeys) {
        val newlyPressed = manualMidiKeys - prevManualKeys
        prevManualKeys = manualMidiKeys
        for (k in newlyPressed) {
            if (drillTab == LearnDrillTab.NOTES) {
                val step = currentStep ?: continue
                if (!step.isRest && k in step.midis) {
                    val updated = pressedForStep + k
                    pressedForStep = updated
                    if (step.midis.all { it in updated }) {
                        correctSteps++
                        streak++
                        lastHitBanner = "Chuẩn! ${step.label}"
                        pressedForStep = emptySet()
                        if (stepIndex < steps.lastIndex) {
                            stepIndex++
                        } else {
                            activeLesson?.let {
                                markLessonCompleted(it.id)
                                lessonCompletedBanner = true
                            }
                            stepIndex = 0
                        }
                    }
                }
            } else if (drillTab == LearnDrillTab.THEORY) {
                val q = currentQuestion ?: continue
                if (theorySelected == null && q.answerMidis.isNotEmpty() && k in q.answerMidis) {
                    val updated = pressedForStep + k
                    pressedForStep = updated
                    if (q.answerMidis.all { it in updated }) {
                        theorySelected = q.correctIndex
                        theoryCorrect = true
                        theoryScore++
                        theoryAnswered++
                        pressedForStep = emptySet()
                    }
                }
            }
        }
    }

    // Highlight expected keys cleanly on the reused Waterfall keyboard (NO hands!)
    val highlightedMidiHands: Map<Int, Hand> = remember(drillTab, currentStep, currentQuestion, showHints, theorySelected) {
        when (drillTab) {
            LearnDrillTab.NOTES -> {
                if (!showHints || currentStep == null || currentStep.isRest) emptyMap()
                else currentStep.midis.associateWith { currentStep.primaryHand }
            }
            LearnDrillTab.THEORY -> {
                if (theorySelected != null && currentQuestion != null) {
                    currentQuestion.answerMidis.associateWith { Hand.RIGHT }
                } else emptyMap()
            }
            LearnDrillTab.RHYTHM_RESTS -> emptyMap()
        }
    }

    val targetBeatSnapshot = when (drillTab) {
        LearnDrillTab.RHYTHM_RESTS -> wrappedRhythmBeat
        else -> currentStep?.startBeatGlobal ?: 0.0
    }

    // Sync waterfall preview playbackState with learn beat (paused so user learns at own pace)
    val learnPlaybackState = remember(playbackState, targetBeatSnapshot, rhythmRunning, bpm, drillTab, handFilter) {
        playbackState.copy(
            isPlaying = drillTab == LearnDrillTab.RHYTHM_RESTS && rhythmRunning,
            currentBeat = targetBeatSnapshot,
            bpmOverride = bpm,
            handMode = when (handFilter) {
                LearnHandFilter.BOTH -> com.example.audio.HandPlaybackMode.BOTH
                LearnHandFilter.RIGHT -> com.example.audio.HandPlaybackMode.RIGHT_ONLY
                LearnHandFilter.LEFT -> com.example.audio.HandPlaybackMode.LEFT_ONLY
            }
        )
    }

    BackHandler {
        if (!showSongPicker && effectiveScore != null) showSongPicker = true else onBack()
    }

    fun openLesson(lesson: PianoLesson) {
        activeLesson = lesson
        drillTab = lesson.defaultTab
        theoryCategory = lesson.theoryCategory
        bpm = lesson.bpm
        handFilter = LearnHandFilter.BOTH
        lessonCompletedBanner = false
        showSongPicker = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        // ── Compact Top Workspace Bar ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(c.surface)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = { if (!showSongPicker && effectiveScore != null) showSongPicker = true else onBack() },
                modifier = Modifier.testTag("learn_back_btn")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = c.textPrimary)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showSongPicker = !showSongPicker }
                    .padding(horizontal = 4.dp)
                    .testTag("learn_song_selector_trigger")
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (effectiveScore != null && !showSongPicker) effectiveScore.title else "Lộ trình Học đàn Piano",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        if (showSongPicker) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Đổi bài học",
                        tint = c.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = if (showSongPicker) {
                        "${completedLessonIds.size}/${PianoCurriculum.allLessons.size} bài đã hoàn thành"
                    } else {
                        "${effectiveScore?.composer ?: ""} • Nhấn để chọn bài khác"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = { showSongPicker = !showSongPicker },
                modifier = Modifier.testTag("learn_pick_song_btn")
            ) {
                Icon(Icons.Default.LibraryMusic, contentDescription = "Lộ trình bài học", tint = c.secondary)
            }
            IconButton(
                onClick = onOpenGuide,
                modifier = Modifier.testTag("learn_guide_btn")
            ) {
                Icon(Icons.Default.HelpOutline, contentDescription = "Hướng dẫn", tint = c.primary)
            }
        }
        HorizontalDivider(color = c.border, thickness = 0.7.dp)

        if (showSongPicker || effectiveScore == null) {
            LearnSongPickerPanel(
                scores = allScores,
                activeScoreId = activeScoreId,
                activeLessonId = activeLesson?.id,
                completedLessonIds = completedLessonIds,
                onSelectLesson = ::openLesson,
                onSelectScore = { entity ->
                    activeLesson = null
                    lessonCompletedBanner = false
                    onSelectScore(entity.id)
                    showSongPicker = false
                },
                onContinueCurrent = if (effectiveScore != null) { { showSongPicker = false } } else null
            )
            return@Column
        }

        // Compact collapsible coaching tip pill + completion action
        val curLesson = activeLesson
        if (curLesson != null) {
            val nextLesson = PianoCurriculum.nextLessonAfter(curLesson.id)
            val isDone = curLesson.id in completedLessonIds
            Surface(
                color = if (lessonCompletedBanner) Color(0xFF1A4030) else c.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { tipExpanded = !tipExpanded }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        if (lessonCompletedBanner || isDone) Icons.Default.CheckCircle else Icons.Default.Lightbulb,
                        contentDescription = null,
                        tint = if (lessonCompletedBanner || isDone) Color(0xFF5CE8AF) else c.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (lessonCompletedBanner) "Hoàn thành Bài ${curLesson.number}! Tuyệt vời!" else curLesson.tipVi,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (lessonCompletedBanner) Color(0xFFB5F7DA) else c.textSecondary,
                        maxLines = if (tipExpanded) 4 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!isDone) {
                        TextButton(
                            onClick = {
                                markLessonCompleted(curLesson.id)
                                lessonCompletedBanner = true
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("learn_mark_done_btn")
                        ) {
                            Text("Xong", fontSize = 11.sp, color = Color(0xFF5CE8AF), fontWeight = FontWeight.Bold)
                        }
                    } else if (nextLesson != null) {
                        Button(
                            onClick = { openLesson(nextLesson) },
                            colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .testTag("learn_next_lesson_btn")
                        ) {
                            Text("Bài ${nextLesson.number} →", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            HorizontalDivider(color = c.border, thickness = 0.6.dp)
        }

        // ── Full-Width Equal 3-Slot Drill Mode Bar (never clips labels!) ──
        Surface(
            color = c.surfaceElevated,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(0.7.dp, c.border),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LearnDrillTab.entries.forEach { tab ->
                    val selected = tab == drillTab
                    Surface(
                        onClick = {
                            drillTab = tab
                            if (tab != LearnDrillTab.RHYTHM_RESTS) rhythmRunning = false
                        },
                        color = if (selected) c.primary else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .testTag("learn_tab_${tab.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                tab.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) c.onPrimary else c.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // ── Main Learning Content ──
        if (drillTab == LearnDrillTab.THEORY && currentQuestion != null) {
            // Music Theory Quiz + Live Piano Keyboard for answering directly on keys!
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                LearnTheoryQuizCard(
                    category = theoryCategory,
                    question = currentQuestion,
                    selectedIndex = theorySelected,
                    isCorrect = theoryCorrect,
                    scoreCount = theoryScore,
                    answeredCount = theoryAnswered,
                    onCategorySelected = {
                        theoryCategory = it
                        theoryIdx = 0
                        theorySelected = null
                        theoryCorrect = null
                        pressedForStep = emptySet()
                    },
                    onAnswerSelected = { idx ->
                        val ok = idx == currentQuestion.correctIndex
                        theorySelected = idx
                        theoryCorrect = ok
                        if (ok) theoryScore++
                        theoryAnswered++
                        if (currentQuestion.answerMidis.isNotEmpty()) {
                            onAuditionMidis(currentQuestion.answerMidis)
                        }
                    },
                    onAudition = { onAuditionMidis(currentQuestion.answerMidis) },
                    onNext = {
                        theoryIdx++
                        theorySelected = null
                        theoryCorrect = null
                        pressedForStep = emptySet()
                    }
                )
            }
            // Piano Keyboard for hearing & answering intervals/notes/chords
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            ) {
                InteractivePianoKeyboard(
                    keys = pianoKeys,
                    activeMidiHands = highlightedMidiHands,
                    manualMidiKeys = manualMidiKeys + pressedForStep,
                    showLabels = true,
                    guiMode = guiMode,
                    onKeyDown = ::handlePracticeKeyDown,
                    onKeyUp = onKeyUp,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            // NOTES or RHYTHM_RESTS mode
            // 1. Contextual Practice Control Card
            if (drillTab == LearnDrillTab.NOTES) {
                NotePracticeBanner(
                    step = currentStep,
                    stepIndex = stepIndex,
                    totalSteps = steps.size,
                    streak = streak,
                    correct = correctSteps,
                    wrong = wrongAttempts,
                    lastFeedback = lastHitBanner,
                    handFilter = handFilter,
                    showHints = showHints,
                    onHandFilter = { handFilter = it },
                    onToggleHints = { showHints = !showHints },
                    onAudition = { currentStep?.midis?.takeIf { it.isNotEmpty() }?.let(onAuditionMidis) },
                    onSkip = {
                        pressedForStep = emptySet()
                        if (steps.isNotEmpty()) stepIndex = (stepIndex + 1) % steps.size
                    },
                    onRestart = {
                        stepIndex = 0
                        pressedForStep = emptySet()
                        streak = 0
                        correctSteps = 0
                        wrongAttempts = 0
                        lastHitBanner = null
                    }
                )
            } else {
                RhythmRestsControlBanner(
                    isRunning = rhythmRunning,
                    bpm = bpm,
                    beatsPerBar = activeTimeSig,
                    currentBeat = currentMetroBeat,
                    activeStep = activeRhythmStep,
                    judgement = rhythmJudgement,
                    combo = rhythmCombo,
                    goodCount = rhythmGoodCount,
                    totalTaps = rhythmTapCount,
                    onToggleRun = { rhythmRunning = !rhythmRunning },
                    onBpmChange = { bpm = it },
                    onTapBeat = {
                        val beatMs = 60_000.0 / bpm.coerceIn(40, 200)
                        val elapsed = (System.currentTimeMillis() - lastMetroTickMs).coerceAtLeast(0L)
                        val frac = if (lastMetroTickMs == 0L) 0.0 else (elapsed / beatMs) % 1.0
                        val err = minOf(frac, 1.0 - frac)
                        rhythmTapCount++
                        val judge = when {
                            activeRhythmStep?.isRest == true -> RhythmJudgement.HOLD_REST
                            err <= 0.16 -> RhythmJudgement.PERFECT
                            err <= 0.28 -> RhythmJudgement.GOOD
                            frac < 0.5 -> RhythmJudgement.LATE
                            else -> RhythmJudgement.EARLY
                        }
                        rhythmJudgement = judge
                        if (judge == RhythmJudgement.PERFECT || judge == RhythmJudgement.GOOD) {
                            rhythmCombo++
                            rhythmGoodCount++
                        } else {
                            rhythmCombo = 0
                        }
                    }
                )
            }

            // 2. Adaptive Learning Stage (smart proportions for portrait phones vs. 1/3–2/3 landscape!)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val isLandscapeCompact = maxWidth > maxHeight
                val stageWidthDp = maxWidth
                val density = LocalDensity.current

                // Respect exact 1/3 <-> 2/3 weights in landscape; guarantee crisp readable sheet music in portrait
                val baseWeights = LearnLayoutWeights.forMode(layoutMode)
                val targetSheetW = if (isLandscapeCompact) {
                    baseWeights.sheetWeight
                } else when (layoutMode) {
                    LearnLayoutMode.KEYS_2_3 -> 0.50f
                    LearnLayoutMode.SHEET_2_3 -> 0.62f
                    LearnLayoutMode.SPLIT_WATERFALL -> 0.36f
                }
                val targetWaterfallW = if (isLandscapeCompact) {
                    baseWeights.waterfallWeight
                } else when (layoutMode) {
                    LearnLayoutMode.SPLIT_WATERFALL -> 0.26f
                    else -> 0f
                }
                val targetKeysW = (1f - targetSheetW - targetWaterfallW).coerceAtLeast(0.28f)

                val sheetW by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetSheetW,
                    label = "learn_sheet_weight"
                )
                val waterfallW by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetWaterfallW,
                    label = "learn_waterfall_weight"
                )
                val keysW by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetKeysW,
                    label = "learn_keys_weight"
                )

                // Auto-scroll SheetMusicPageCanvas straight to the active Grand Staff system (skips blank title header!)
                val sheetScrollState = rememberScrollState()
                val keyboardScrollState = rememberScrollState()
                val safePageIdx = (pagePlan?.pages?.let { manualPageIndex.coerceIn(0, it.lastIndex) }) ?: 0
                val activePage = pagePlan?.pages?.getOrNull(safePageIdx)

                LaunchedEffect(currentStep?.measureIndex, safePageIdx, stageWidthDp, activePage) {
                    val p = activePage ?: return@LaunchedEffect
                    val mIdx = currentStep?.measureIndex ?: 0
                    val measureLayout = p.measures.firstOrNull { it.measureIndex == mIdx } ?: p.measures.firstOrNull() ?: return@LaunchedEffect
                    val canvasWidthPx = with(density) { (stageWidthDp - 16.dp).coerceAtLeast(180.dp).toPx() }
                    val scale = canvasWidthPx / p.width.coerceAtLeast(1f)
                    val targetY = ((measureLayout.trebleTopY - 38f).coerceAtLeast(0f) * scale).toInt()
                    sheetScrollState.animateScrollTo(targetY)
                }

                // Auto-center scrollable piano keyboard on the current target note
                val minWhiteKeyW = if (isLandscapeCompact) 32.dp else 38.dp
                val keyboardContentW = (minWhiteKeyW * whiteKeyCount).coerceAtLeast(stageWidthDp)
                LaunchedEffect(currentStep?.midis, minMidi, maxMidi, keyboardContentW, stageWidthDp) {
                    val targetMidi = currentStep?.midis?.average()?.toInt() ?: return@LaunchedEffect
                    val targetKey = pianoKeys.firstOrNull { it.midi == targetMidi }
                        ?: pianoKeys.minByOrNull { abs(it.midi - targetMidi) }
                        ?: return@LaunchedEffect
                    val totalWpx = with(density) { keyboardContentW.toPx() }
                    val viewWpx = with(density) { stageWidthDp.toPx() }
                    val keyCenterPx = (targetKey.xFraction + targetKey.widthFraction * 0.5f) * totalWpx
                    val desiredScroll = (keyCenterPx - viewWpx * 0.5f).toInt().coerceIn(0, (totalWpx - viewWpx).toInt().coerceAtLeast(0))
                    keyboardScrollState.animateScrollTo(desiredScroll)
                }

                Column(modifier = Modifier.fillMaxSize()) {
                    // Sheet Music Toolbar + Compact Layout Switcher
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (pagePlan != null && pagePlan.pages.isNotEmpty() && sheetW > 0.01f) {
                            Text(
                                "Ô ${currentStep?.measureNumber ?: 1} · Tr ${safePageIdx + 1}/${pagePlan.pages.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textMuted,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { manualPageIndex = (safePageIdx - 1).coerceAtLeast(0) },
                                enabled = safePageIdx > 0,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("learn_sheet_prev_page")
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Trang trước", tint = if (safePageIdx > 0) c.primary else c.textMuted, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { manualPageIndex = (safePageIdx + 1).coerceAtMost(pagePlan.pages.lastIndex) },
                                enabled = safePageIdx < pagePlan.pages.lastIndex,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("learn_sheet_next_page")
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Trang sau", tint = if (safePageIdx < pagePlan.pages.lastIndex) c.primary else c.textMuted, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        LearnLayoutMode.entries.forEach { mode ->
                            val active = layoutMode == mode
                            val label = when (mode) {
                                LearnLayoutMode.KEYS_2_3 -> "Phím"
                                LearnLayoutMode.SHEET_2_3 -> "Sheet"
                                LearnLayoutMode.SPLIT_WATERFALL -> "Rơi"
                            }
                            Surface(
                                onClick = { layoutMode = mode },
                                color = if (active) c.secondary else c.surfaceElevated,
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(0.7.dp, if (active) c.secondary else c.border),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("learn_layout_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = when (mode) {
                                            LearnLayoutMode.KEYS_2_3 -> Icons.Default.Piano
                                            LearnLayoutMode.SHEET_2_3 -> Icons.AutoMirrored.Filled.MenuBook
                                            LearnLayoutMode.SPLIT_WATERFALL -> Icons.Default.VerticalSplit
                                        },
                                        contentDescription = mode.label,
                                        tint = if (active) Color.White else c.textSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = label,
                                        fontSize = 10.5.sp,
                                        color = if (active) Color.White else c.textSecondary,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    // Sheet Music Area (auto-scrolled directly onto the active Grand Staff!)
                    if (activePage != null && pagePlan != null && sheetW > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(sheetW)
                                .verticalScroll(sheetScrollState)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            SheetMusicPageCanvas(
                                score = effectiveScore,
                                page = activePage,
                                totalPages = pagePlan.pages.size,
                                activeNoteIds = currentStep?.noteIds ?: emptySet(),
                                selectedNoteId = null,
                                selectedMeasureIndex = currentStep?.measureIndex,
                                fingerMap = emptyMap(),
                                showFingerings = true,
                                editMode = false,
                                isPlaying = drillTab == LearnDrillTab.RHYTHM_RESTS && rhythmRunning,
                                currentBeatSnapshot = targetBeatSnapshot,
                                beatProvider = { targetBeatSnapshot },
                                onNoteOrMeasureTapped = { measureIdx, _, _ ->
                                    val jumpIdx = steps.indexOfFirst { it.measureIndex >= measureIdx }
                                    if (jumpIdx >= 0) {
                                        stepIndex = jumpIdx
                                        pressedForStep = emptySet()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Optional Waterfall strip (SPLIT_WATERFALL mode)
                    if (waterfallW > 0.02f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(waterfallW)
                        ) {
                            WaterfallCanvas(
                                score = effectiveScore,
                                keys = pianoKeys,
                                playbackState = learnPlaybackState,
                                guiMode = guiMode,
                                beatProvider = { targetBeatSnapshot },
                                pausedBeatSnapshot = targetBeatSnapshot,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Wide, Comfortable, Horizontally Scrollable Piano Keyboard (≥38dp wide keys on portrait!)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(keysW)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(c.surface)
                                .padding(horizontal = 10.dp, vertical = 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (keyboardContentW > stageWidthDp) "Vuốt ngang phím để xem thêm" else "Bàn phím • ${handFilter.label}",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { keyboardSpanIdx = (keyboardSpanIdx + 1) % spans.size },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("learn_span_toggle")
                            ) {
                                Text(spans[keyboardSpanIdx].first, fontSize = 11.sp, color = c.primary, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .horizontalScroll(keyboardScrollState)
                        ) {
                            InteractivePianoKeyboard(
                                keys = pianoKeys,
                                activeMidiHands = highlightedMidiHands,
                                manualMidiKeys = manualMidiKeys + pressedForStep,
                                showLabels = true,
                                guiMode = guiMode,
                                onKeyDown = ::handlePracticeKeyDown,
                                onKeyUp = onKeyUp,
                                modifier = Modifier
                                    .width(keyboardContentW)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotePracticeBanner(
    step: PracticeStep?,
    stepIndex: Int,
    totalSteps: Int,
    streak: Int,
    correct: Int,
    wrong: Int,
    lastFeedback: String?,
    handFilter: LearnHandFilter,
    showHints: Boolean,
    onHandFilter: (LearnHandFilter) -> Unit,
    onToggleHints: () -> Unit,
    onAudition: () -> Unit,
    onSkip: () -> Unit,
    onRestart: () -> Unit
) {
    val c = StudioTheme.colors
    val progress = if (totalSteps > 0) (stepIndex + 1).toFloat() / totalSteps else 0f
    val accuracy = if (correct + wrong > 0) (correct * 100) / (correct + wrong) else 100

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surfaceElevated)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = when {
                        step == null -> "Chưa có nốt cho lựa chọn này"
                        step.isRest -> "DẤU LẶNG: ${step.label}"
                        else -> "BẤM: ${step.label}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (step?.isRest == true) c.secondary else c.primary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = buildString {
                    if (step != null) {
                        append("Ô ${step.measureNumber}")
                        if (!step.label.startsWith("Hai tay")) {
                            append(" • ")
                            append(if (step.primaryHand == Hand.RIGHT) "Tay phải" else "Tay trái")
                        }
                        step.primaryFinger?.let { append(" • Ngón $it") }
                    }
                    if (!lastFeedback.isNullOrBlank()) {
                        append(" • $lastFeedback")
                    }
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onAudition, modifier = Modifier.testTag("learn_audition_step_btn")) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Nghe nốt", tint = c.primary)
            }
            IconButton(onClick = onToggleHints, modifier = Modifier.testTag("learn_toggle_hint_btn")) {
                Icon(
                    if (showHints) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = "Bật/tắt gợi ý phím",
                    tint = if (showHints) c.secondary else c.textMuted
                )
            }
            IconButton(onClick = onSkip, modifier = Modifier.testTag("learn_skip_step_btn")) {
                Icon(Icons.Default.SkipNext, contentDescription = "Bước tiếp", tint = c.textPrimary)
            }
            IconButton(onClick = onRestart, modifier = Modifier.testTag("learn_restart_btn")) {
                Icon(Icons.Default.Replay, contentDescription = "Tập lại từ đầu", tint = c.textMuted)
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = c.primary,
            trackColor = c.border
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LearnHandFilter.entries.forEach { hf ->
                    val active = hf == handFilter
                    Surface(
                        onClick = { onHandFilter(hf) },
                        color = if (active) c.secondary.copy(alpha = 0.22f) else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(0.7.dp, if (active) c.secondary else c.border),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                            Text(hf.label, fontSize = 10.sp, color = if (active) c.secondary else c.textMuted, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Text(
                "Bước ${if (totalSteps == 0) 0 else stepIndex + 1}/$totalSteps • $accuracy% • Chuỗi $streak",
                fontSize = 10.sp,
                color = c.textMuted,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun RhythmRestsControlBanner(
    isRunning: Boolean,
    bpm: Int,
    beatsPerBar: Int,
    currentBeat: Double,
    activeStep: PracticeStep?,
    judgement: RhythmJudgement?,
    combo: Int,
    goodCount: Int,
    totalTaps: Int,
    onToggleRun: () -> Unit,
    onBpmChange: (Int) -> Unit,
    onTapBeat: () -> Unit
) {
    val c = StudioTheme.colors
    val activeBeatInBar = currentBeat.toInt() % beatsPerBar.coerceAtLeast(1)
    val isRestNow = activeStep?.isRest == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surfaceElevated)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalIconButton(
                onClick = onToggleRun,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("rhythm_play_toggle")
            ) {
                Icon(
                    if (isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isRunning) "Tạm dừng nhịp" else "Bắt đầu nhịp",
                    tint = c.primary
                )
            }

            // Metronome pulse dots
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (b in 0 until beatsPerBar) {
                    val lit = isRunning && b == activeBeatInBar
                    val pulseColor by animateColorAsState(
                        targetValue = when {
                            lit && b == 0 -> c.primary
                            lit -> c.secondary
                            else -> c.border
                        },
                        label = "metro_dot"
                    )
                    Box(
                        modifier = Modifier
                            .size(if (b == 0) 20.dp else 15.dp)
                            .clip(CircleShape)
                            .background(pulseColor)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text("$bpm BPM", fontSize = 11.sp, color = c.textPrimary, fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = onTapBeat,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRestNow) Color(0xFF4A3A20) else c.primary,
                    contentColor = if (isRestNow) Color(0xFFFFD57A) else c.onPrimary
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("rhythm_tap_pad")
            ) {
                Text(if (isRestNow) "NGHỈ!" else "GÕ NHỊP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = when {
                    activeStep == null -> "Sẵn sàng luyện nhịp & dấu lặng"
                    activeStep.isRest -> "GIỮ IM LẶNG • ${activeStep.label}"
                    else -> "Đánh nốt • ${activeStep.label} (${MusicTheoryEngine.formatBeats(activeStep.durationBeats)} phách)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isRestNow) Color(0xFFFFD57A) else c.secondary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (judgement != null) {
                Text(
                    "${judgement.label} • Chuỗi $combo ($goodCount/$totalTaps)",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (judgement) {
                        RhythmJudgement.PERFECT -> Color(0xFF45E0A0)
                        RhythmJudgement.GOOD -> c.secondary
                        RhythmJudgement.HOLD_REST -> Color(0xFFFFB24D)
                        else -> Color(0xFFFF8585)
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Slider(
            value = bpm.toFloat(),
            onValueChange = { onBpmChange(it.toInt()) },
            valueRange = 48f..168f,
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp),
            colors = SliderDefaults.colors(thumbColor = c.primary, activeTrackColor = c.primary)
        )
    }
}
