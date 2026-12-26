package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.account.AccountAndPlansSheet
import com.example.account.AuthSessionState
import com.example.account.OwnerDashboardScreen
import com.example.account.SubscriptionTier
import com.example.audio.PlaybackState
import com.example.audio.SampleLoadState
import com.example.data.repository.LoadedScoreContent
import com.example.music.audio.LiveMicTranscriber
import com.example.studio.StudioWorkspaceScreen
import com.example.ui.components.CompactPedalStatusStrip
import com.example.ui.components.FocusModeRestorePill
import com.example.ui.components.GuiAndHandAppearanceSection
import com.example.ui.components.MidiConnectionSheet
import com.example.ui.components.StageBackdropLayer
import com.example.ui.components.StageBackgroundPreset
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.ui.tutorials.FirstTimeWalkthroughDialog
import com.example.ui.tutorials.TutorialArticle
import com.example.ui.tutorials.TutorialCatalog
import com.example.ui.tutorials.TutorialCategory
import com.example.ui.tutorials.TutorialDetailSheet
import com.example.ui.tutorials.TutorialLibraryScreen
import com.example.ui.tutorials.TutorialModuleContext
import com.example.ui.tutorials.TutorialProgressStore
import kotlinx.coroutines.launch
import com.example.ui.viewmodel.OWNER_DASHBOARD_ROUTE
import com.example.ui.viewmodel.PianoStudioViewModel
import com.example.ui.viewmodel.StudioDestination

class MainActivity : ComponentActivity() {
    private var incomingShareUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.ai.configureAppCheck(this, intent)
        incomingShareUri = extractSharedMediaUri(intent)
        enableEdgeToEdge()
        setContent {
            val viewModel: PianoStudioViewModel = viewModel()
            val guiMode by viewModel.guiMode.collectAsStateWithLifecycle()
            val stageAppearanceSettings by viewModel.stageAppearanceSettings.collectAsStateWithLifecycle()
            val view = LocalView.current

            PianoStudioTheme(
                guiMode = guiMode,
                themeAdaptationMode = stageAppearanceSettings.themeAdaptationMode
            ) {
                val isLightPalette = StudioTheme.colors.isLight
                if (!view.isInEditMode) {
                    SideEffect {
                        val window = (view.context as? Activity)?.window
                        if (window != null) {
                            val controller = WindowCompat.getInsetsController(window, view)
                            controller.isAppearanceLightStatusBars = isLightPalette
                            controller.isAppearanceLightNavigationBars = isLightPalette
                        }
                    }
                }
                PianoStudioAppShell(
                    incomingShareUri = incomingShareUri,
                    onConsumeShareUri = { incomingShareUri = null },
                    viewModel = viewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val uri = extractSharedMediaUri(intent)
        if (uri != null) {
            incomingShareUri = uri
        }
    }

    private fun extractSharedMediaUri(intent: Intent?): Uri? {
        if (intent?.action != Intent.ACTION_SEND) return null
        return IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
    }
}

private val COMPUTER_PIANO_KEYMAP: Map<Key, Int> = mapOf(
    Key.Z to 48, Key.S to 49, Key.X to 50, Key.D to 51, Key.C to 52, Key.V to 53,
    Key.G to 54, Key.B to 55, Key.H to 56, Key.N to 57, Key.J to 58, Key.M to 59,
    Key.Q to 60, Key.Two to 61, Key.W to 62, Key.Three to 63, Key.E to 64, Key.R to 65,
    Key.Five to 66, Key.T to 67, Key.Six to 68, Key.Y to 69, Key.Seven to 70, Key.U to 71,
    Key.I to 72, Key.Nine to 73, Key.O to 74, Key.Zero to 75, Key.P to 76
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PianoStudioAppShell(
    incomingShareUri: Uri? = null,
    onConsumeShareUri: () -> Unit = {},
    viewModel: PianoStudioViewModel = viewModel()
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: StudioDestination.LIBRARY.route

    val filteredScores by viewModel.filteredScores.collectAsStateWithLifecycle()
    val allScores by viewModel.allScores.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val activeContent by viewModel.activeContent.collectAsStateWithLifecycle()
    val isLoadingScore by viewModel.isLoadingScore.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val sampleLoadState by viewModel.sampleLoadState.collectAsStateWithLifecycle()
    val connectedMidiDevices by viewModel.connectedMidiDevices.collectAsStateWithLifecycle()
    val availableMidiDevices by viewModel.availableMidiDevices.collectAsStateWithLifecycle()
    val lastMidiEventSummary by viewModel.lastMidiEventSummary.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val audioImportInfo by viewModel.audioImportInfo.collectAsStateWithLifecycle()
    val transcriptionState by viewModel.transcriptionState.collectAsStateWithLifecycle()
    val sheetConversionState by viewModel.sheetConversionState.collectAsStateWithLifecycle()
    val pendingSharedMedia by viewModel.pendingSharedMedia.collectAsStateWithLifecycle()
    val onlineCatalog by viewModel.onlineCatalog.collectAsStateWithLifecycle()
    val engineMode by viewModel.engineMode.collectAsStateWithLifecycle()
    val guiMode by viewModel.guiMode.collectAsStateWithLifecycle()
    val handSkinPreset by viewModel.handSkinPreset.collectAsStateWithLifecycle()

    val authSession by viewModel.authSession.collectAsStateWithLifecycle()
    val authBusy by viewModel.authBusy.collectAsStateWithLifecycle()
    val cloudScores by viewModel.cloudScores.collectAsStateWithLifecycle()
    val activeTier by viewModel.activeTier.collectAsStateWithLifecycle()
    val monthlyAiUsageCount by viewModel.monthlyAiUsageCount.collectAsStateWithLifecycle()
    val stageAppearanceSettings by viewModel.stageAppearanceSettings.collectAsStateWithLifecycle()
    val separatedStems by viewModel.separatedStems.collectAsStateWithLifecycle()
    val isSeparatingStems by viewModel.isSeparatingStems.collectAsStateWithLifecycle()
    val playingStemType by viewModel.playingStemType.collectAsStateWithLifecycle()
    val uncertainIssues by viewModel.uncertainIssues.collectAsStateWithLifecycle()
    val omrBackendUrl by viewModel.omrBackendUrl.collectAsStateWithLifecycle()
    val engineStatuses by viewModel.engineStatuses.collectAsStateWithLifecycle()
    val lastConsensusResult by viewModel.lastConsensusResult.collectAsStateWithLifecycle()

    var studioFullscreen by remember { mutableStateOf(false) }
    var playerFocusMode by remember { mutableStateOf(false) }
    var handsFocusMode by remember { mutableStateOf(false) }
    var perf3dFocusMode by remember { mutableStateOf(false) }
    var dawFocusMode by remember { mutableStateOf(false) }
    var showMoreNavSheet by remember { mutableStateOf(false) }
    var showGlobalLoopDialog by remember { mutableStateOf(false) }
    var showGlobalAppearanceSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showMidiSheet by remember { mutableStateOf(false) }
    var showUserGuideSheet by remember { mutableStateOf(false) }
    var showWelcomeBanner by remember { mutableStateOf(!viewModel.hasSeenUserGuide()) }
    val liveMicTranscriber = remember { LiveMicTranscriber() }
    val liveMicSnapshot by liveMicTranscriber.snapshot.collectAsStateWithLifecycle()
    DisposableEffect(liveMicTranscriber) {
        onDispose { liveMicTranscriber.stop() }
    }
    val mediaChordSyncEngine = remember(context) { com.example.music.harmony.MediaChordSyncEngine(context.applicationContext) }
    var chordSyncPlan by remember { mutableStateOf<com.example.music.harmony.SongArrangementPlan?>(null) }
    var chordSyncAnalyzing by remember { mutableStateOf(false) }
    var chordSyncStage by remember { mutableStateOf("") }
    var chordSyncProgressPct by remember { mutableIntStateOf(0) }
    var chordSyncError by remember { mutableStateOf<String?>(null) }
    val liveMicPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            liveMicTranscriber.start().onFailure { err ->
                viewModel.postStatusMessage(err.message ?: "Không thể khởi động microphone.")
            }
        } else {
            viewModel.postStatusMessage("Cần quyền Microphone để thu và nhận diện nốt trực tiếp.")
        }
    }
    val tutorialStore = remember(context) { TutorialProgressStore(context.applicationContext) }
    val tutorialProgress by tutorialStore.state.collectAsStateWithLifecycle()
    var activeTutorialArticle by remember { mutableStateOf<TutorialArticle?>(null) }
    var showTutorialLibrary by remember { mutableStateOf(false) }
    var tutorialLibraryCategory by remember { mutableStateOf<TutorialCategory?>(null) }
    var tutorialLibraryShowFaq by remember { mutableStateOf(false) }
    var activeWalkthroughContext by remember { mutableStateOf<TutorialModuleContext?>(null) }
    val appScope = rememberCoroutineScope()
    val chordSyncMediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            chordSyncError = null
            chordSyncAnalyzing = true
            chordSyncStage = "Đang đọc file âm thanh / video..."
            chordSyncProgressPct = 8
            appScope.launch {
                runCatching {
                    mediaChordSyncEngine.analyzeMediaUri(
                        uri = uri,
                        onProgress = { stage, pct ->
                            chordSyncStage = stage
                            chordSyncProgressPct = pct
                        }
                    )
                }.onSuccess { result ->
                    chordSyncPlan = result
                    chordSyncAnalyzing = false
                    viewModel.postStatusMessage("Đã phân tích xong: ${result.estimatedKeyLabel} · ${result.tempoBpm} BPM · ${result.measures.size} ô nhịp.")
                }.onFailure { err ->
                    chordSyncAnalyzing = false
                    chordSyncError = err.message ?: "Không thể phân tích file media này."
                }
            }
        }
    }

    fun openTutorialArticle(article: TutorialArticle) {
        tutorialStore.markViewed(article.id)
        activeTutorialArticle = article
    }

    fun openTutorialContext(ctx: TutorialModuleContext) {
        viewModel.markUserGuideSeen()
        showWelcomeBanner = false
        val article = TutorialCatalog.findByContext(ctx)
        if (article != null) {
            openTutorialArticle(article)
        } else {
            tutorialLibraryCategory = null
            tutorialLibraryShowFaq = false
            showTutorialLibrary = true
        }
    }

    fun openTutorialLibrary(category: TutorialCategory? = null, showFaq: Boolean = false) {
        viewModel.markUserGuideSeen()
        showWelcomeBanner = false
        tutorialLibraryCategory = category
        tutorialLibraryShowFaq = showFaq
        showTutorialLibrary = true
    }

    LaunchedEffect(Unit) {
        viewModel.attemptSilentSignInIfNeeded(context)
        viewModel.refreshOmrEngineStatuses()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onAppResume()
                Lifecycle.Event.ON_STOP -> viewModel.onAppPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val heldHardwareKeys = remember { mutableMapOf<Key, Int>() }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    fun navigateTo(dest: StudioDestination) {
        if (dest != StudioDestination.STUDIO) studioFullscreen = false
        if (dest != StudioDestination.PLAYER) playerFocusMode = false
        if (dest != StudioDestination.HANDS) handsFocusMode = false
        if (dest != StudioDestination.PERFORMANCE_3D) perf3dFocusMode = false
        if (dest != StudioDestination.DAW_STUDIO) dawFocusMode = false
        showTutorialLibrary = false
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun navigateBack() {
        studioFullscreen = false
        playerFocusMode = false
        handsFocusMode = false
        perf3dFocusMode = false
        dawFocusMode = false
        if (!navController.popBackStack()) {
            navigateTo(StudioDestination.LIBRARY)
        }
    }

    LaunchedEffect(incomingShareUri) {
        val uri = incomingShareUri ?: return@LaunchedEffect
        viewModel.handleIncomingShareIntent(uri)
        onConsumeShareUri()
        navigateTo(StudioDestination.AI_LAB)
    }

    val scoreFileImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importScoreFile(uri) {
                navigateTo(StudioDestination.STUDIO)
            }
        }
    }

    val audioFileImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importAudioForInspection(uri)
        }
    }

    val videoTranscribePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.transcribeMediaUri(uri)
        }
    }

    val mediaTranscribePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.transcribeMediaUri(uri)
        }
    }

    val midiToSheetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importMidiToSheet(uri)
        }
    }

    val stemAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.separateAudioStems(uri)
        }
    }

    val customBgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            viewModel.setCustomStageBackgroundUri(uri)
        }
    }

    val musicXmlExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.recordare.musicxml+xml")
    ) { uri ->
        if (uri != null) viewModel.exportActiveScoreAsMusicXml(uri)
    }

    val midiExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/midi")
    ) { uri ->
        if (uri != null) viewModel.exportActiveScoreAsMidi(uri)
    }

    val pdfExporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) viewModel.exportActiveScoreAsPdf(uri)
    }

    val activeScoreId = when (val ac = activeContent) {
        is LoadedScoreContent.Notation -> ac.entity.id
        is LoadedScoreContent.PdfReference -> ac.entity.id
        is LoadedScoreContent.ImageReference -> ac.entity.id
        null -> null
    }
    val activeScoreTitle = when (val ac = activeContent) {
        is LoadedScoreContent.Notation -> ac.score.title
        is LoadedScoreContent.PdfReference -> ac.entity.title
        is LoadedScoreContent.ImageReference -> ac.entity.title
        null -> "No Score"
    }
    val activeScoreIsAiArrangement = (activeContent as? LoadedScoreContent.Notation)?.score?.isAiArrangement == true
    val activeScoreProvenance = (activeContent as? LoadedScoreContent.Notation)?.score?.sourceProvenance ?: "Original"
    val hasStageBackdrop = stageAppearanceSettings.backgroundPreset != StageBackgroundPreset.NONE ||
        stageAppearanceSettings.particlesEnabled

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.key == Key.Escape && keyEvent.type == KeyEventType.KeyDown) {
                    when {
                        currentRoute == StudioDestination.STUDIO.route && studioFullscreen -> {
                            studioFullscreen = false; return@onPreviewKeyEvent true
                        }
                        currentRoute == StudioDestination.PLAYER.route && playerFocusMode -> {
                            playerFocusMode = false; return@onPreviewKeyEvent true
                        }
                        currentRoute == StudioDestination.HANDS.route && handsFocusMode -> {
                            handsFocusMode = false; return@onPreviewKeyEvent true
                        }
                        currentRoute == StudioDestination.PERFORMANCE_3D.route && perf3dFocusMode -> {
                            perf3dFocusMode = false; return@onPreviewKeyEvent true
                        }
                        currentRoute == StudioDestination.DAW_STUDIO.route && dawFocusMode -> {
                            dawFocusMode = false; return@onPreviewKeyEvent true
                        }
                    }
                }
                if (keyEvent.key == Key.ShiftLeft || keyEvent.key == Key.ShiftRight) {
                    if (currentRoute == StudioDestination.PLAYER.route ||
                        currentRoute == StudioDestination.HANDS.route ||
                        currentRoute == StudioDestination.LEARN.route
                    ) {
                        when (keyEvent.type) {
                            KeyEventType.KeyDown -> if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                viewModel.playbackEngine.setSustainPedal(true)
                            }
                            KeyEventType.KeyUp -> viewModel.playbackEngine.setSustainPedal(false)
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                val mappedMidi = COMPUTER_PIANO_KEYMAP[keyEvent.key] ?: return@onPreviewKeyEvent false
                val allowPianoKeys = currentRoute == StudioDestination.PLAYER.route ||
                    currentRoute == StudioDestination.HANDS.route ||
                    currentRoute == StudioDestination.LEARN.route
                if (!allowPianoKeys && keyEvent.type == KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                when (keyEvent.type) {
                    KeyEventType.KeyDown -> {
                        if (keyEvent.nativeKeyEvent.repeatCount == 0 && !heldHardwareKeys.containsKey(keyEvent.key)) {
                            heldHardwareKeys[keyEvent.key] = mappedMidi
                            viewModel.playbackEngine.triggerManualKeyDown(mappedMidi, velocity = 98)
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        val prev = heldHardwareKeys.remove(keyEvent.key)
                        if (prev != null) {
                            viewModel.playbackEngine.triggerManualKeyUp(prev)
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
    ) {
        // Global Stage Backdrop Layer (Custom Photos, Blur, Clarity & Ambient Particles)
        StageBackdropLayer(
            settings = stageAppearanceSettings,
            modifier = Modifier.fillMaxSize()
        )

        val isWideScreen = maxWidth >= 720.dp
        val isCompactHeight = maxHeight < 500.dp
        val useNavigationRail = isWideScreen || isCompactHeight
        val isStageRoute = currentRoute == StudioDestination.PLAYER.route ||
            currentRoute == StudioDestination.HANDS.route ||
            currentRoute == StudioDestination.LEARN.route ||
            currentRoute == StudioDestination.PERFORMANCE_3D.route ||
            currentRoute == StudioDestination.DAW_STUDIO.route ||
            currentRoute == StudioDestination.CHORD_SYNC.route ||
            currentRoute == StudioDestination.LIVE_SHEET.route ||
            currentRoute == OWNER_DASHBOARD_ROUTE
        val showChrome = !(studioFullscreen && currentRoute == StudioDestination.STUDIO.route) &&
            !(playerFocusMode && currentRoute == StudioDestination.PLAYER.route) &&
            !(handsFocusMode && currentRoute == StudioDestination.HANDS.route) &&
            !(perf3dFocusMode && currentRoute == StudioDestination.PERFORMANCE_3D.route) &&
            !(dawFocusMode && currentRoute == StudioDestination.DAW_STUDIO.route) &&
            currentRoute != OWNER_DASHBOARD_ROUTE
        // Only show global workspace bar on wide screens where header isn't duplicated on compact mobile
        val showGlobalTopBar = showChrome && !isStageRoute && isWideScreen && !isCompactHeight

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (showGlobalTopBar) {
                    MuseScoreTopWorkspaceBar(
                        isWideScreen = isWideScreen,
                        currentRoute = currentRoute,
                        activeScoreTitle = activeScoreTitle,
                        playbackState = playbackState,
                        sampleLoadState = sampleLoadState,
                        authSession = authSession,
                        activeTier = activeTier,
                        onNavigate = ::navigateTo,
                        onRetrySamples = viewModel::retrySampleDownload,
                        onOpenAppearanceSettings = { showGlobalAppearanceSheet = true },
                        onOpenAccountSheet = { showAccountSheet = true }
                    )
                }
            },
            bottomBar = {
                if (!useNavigationRail && showChrome) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.glassTint)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(
                                thickness = 0.7.dp,
                                color = c.border.copy(alpha = 0.75f)
                            )
                            NavigationBar(
                                containerColor = Color.Transparent,
                                contentColor = c.textPrimary,
                                tonalElevation = 0.dp,
                                windowInsets = WindowInsets(0, 0, 0, 0),
                                modifier = Modifier.heightIn(min = 64.dp)
                            ) {
                                val primaryMobileDests = listOf(
                                    StudioDestination.LIBRARY to "Home",
                                    StudioDestination.STUDIO to "Score",
                                    StudioDestination.PLAYER to "Play",
                                    StudioDestination.DAW_STUDIO to "Studio"
                                )
                                primaryMobileDests.forEach { (dest, shortLabel) ->
                                    val selected = currentRoute == dest.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTo(dest) },
                                        icon = {
                                            Icon(
                                                imageVector = iconForDestination(dest, selected),
                                                contentDescription = dest.label,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = shortLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = c.primary,
                                            selectedTextColor = c.primary,
                                            indicatorColor = c.primaryContainer,
                                            unselectedIconColor = c.textMuted,
                                            unselectedTextColor = c.textMuted
                                        ),
                                        modifier = Modifier.testTag("nav_${dest.route}")
                                    )
                                }
                                val isMoreActive = currentRoute == StudioDestination.HANDS.route ||
                                    currentRoute == StudioDestination.PERFORMANCE_3D.route ||
                                    currentRoute == StudioDestination.AI_LAB.route ||
                                    currentRoute == StudioDestination.CHORD_SYNC.route ||
                                    currentRoute == StudioDestination.LIVE_SHEET.route
                                NavigationBarItem(
                                    selected = isMoreActive || showMoreNavSheet,
                                    onClick = { showMoreNavSheet = true },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Apps,
                                            contentDescription = "More tools",
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "More",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = c.secondary,
                                        selectedTextColor = c.secondary,
                                        indicatorColor = c.secondaryContainer,
                                        unselectedIconColor = c.textMuted,
                                        unselectedTextColor = c.textMuted
                                    ),
                                    modifier = Modifier.testTag("nav_more")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail && showChrome && !(isStageRoute && isCompactHeight)) {
                    NavigationRail(
                        containerColor = c.surface.copy(alpha = if (hasStageBackdrop) 0.90f else 1f),
                        contentColor = c.textPrimary,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(10.dp))
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val isAiDest = dest == StudioDestination.AI_LAB
                            val activeTint = if (isAiDest) c.secondary else c.primary
                            val activeBg = if (isAiDest) c.secondaryContainer else c.primaryContainer
                            val tabLabel = when (dest) {
                                StudioDestination.LIBRARY -> "Home"
                                StudioDestination.STUDIO -> "Score"
                                StudioDestination.LEARN -> "Learn"
                                StudioDestination.PLAYER -> "Play"
                                StudioDestination.HANDS -> "Hands"
                                StudioDestination.PERFORMANCE_3D -> "3D"
                                StudioDestination.DAW_STUDIO -> "Studio"
                                StudioDestination.AI_LAB -> "AI Lab"
                                StudioDestination.CHORD_SYNC -> "Hợp âm"
                                StudioDestination.LIVE_SHEET -> "Ghi Sheet"
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(
                                        imageVector = iconForDestination(dest, selected),
                                        contentDescription = tabLabel,
                                        modifier = Modifier.size(21.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tabLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = activeTint,
                                    selectedTextColor = activeTint,
                                    indicatorColor = activeBg,
                                    unselectedIconColor = c.textMuted,
                                    unselectedTextColor = c.textMuted
                                ),
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                    VerticalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.75f))
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = StudioDestination.LIBRARY.route,
                        modifier = Modifier.fillMaxSize(),
                        enterTransition = {
                            fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 16 } +
                                scaleIn(tween(240, easing = FastOutSlowInEasing), initialScale = 0.985f)
                        },
                        exitTransition = {
                            fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 24 }
                        },
                        popEnterTransition = {
                            fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                                slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 16 }
                        },
                        popExitTransition = {
                            fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 24 }
                        }
                    ) {
                        composable(StudioDestination.LIBRARY.route) {
                            HomeLibraryScreen(
                                scores = filteredScores,
                                activeScoreId = activeScoreId,
                                filterState = filterState,
                                onlineCatalog = onlineCatalog,
                                onSearchChange = viewModel::updateSearch,
                                onGenreChange = viewModel::updateGenre,
                                onDifficultyChange = viewModel::updateDifficulty,
                                onCollectionTabChange = viewModel::updateCollectionTab,
                                onOpenInStudio = { score ->
                                    viewModel.openScore(score.id) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onOpenInPlayer = { score ->
                                    viewModel.openScore(score.id) {
                                        navigateTo(StudioDestination.PLAYER)
                                    }
                                },
                                onToggleFavorite = viewModel::toggleFavorite,
                                onDeletePersonal = viewModel::deletePersonalScore,
                                onImportFileClick = {
                                    scoreFileImporter.launch(arrayOf("*/*"))
                                },
                                onCreateBlankScoreClick = { title ->
                                    viewModel.createNewBlankScore(title) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onRefreshOnlineCatalog = viewModel::refreshOnlineCatalog,
                                onDownloadOnlineItem = { item ->
                                    viewModel.downloadAndImportOnlineItem(item) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onImportFromUrl = { url, title, composer, genre ->
                                    viewModel.importFromInternetUrl(url, title, composer, genre) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onNavigateToAiLab = {
                                    navigateTo(StudioDestination.AI_LAB)
                                },
                                onNavigateToLearn = {
                                    navigateTo(StudioDestination.LEARN)
                                },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.HOME_LIBRARY)
                                },
                                showWelcomeBanner = showWelcomeBanner,
                                onDismissWelcomeBanner = {
                                    viewModel.markUserGuideSeen()
                                    showWelcomeBanner = false
                                },
                                onOpenAppearanceSettings = { showGlobalAppearanceSheet = true },
                                authSession = authSession,
                                activeTier = activeTier,
                                cloudScores = cloudScores,
                                onOpenAccountSheet = { showAccountSheet = true },
                                onOpenCloudScore = { cloud ->
                                    viewModel.openCloudScore(cloud) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                hasStageBackdrop = hasStageBackdrop,
                                tutorialProgress = tutorialProgress,
                                onOpenTutorial = ::openTutorialArticle,
                                onViewAllTutorials = { cat -> openTutorialLibrary(cat, showFaq = false) },
                                onOpenTutorialFaq = { openTutorialLibrary(null, showFaq = true) }
                            )
                        }

                        composable(StudioDestination.LEARN.route) {
                            LearnPianoScreen(
                                score = (activeContent as? LoadedScoreContent.Notation)?.score,
                                allScores = allScores,
                                activeScoreId = activeScoreId,
                                playbackState = playbackState,
                                manualMidiKeys = playbackState.manualMidiKeys,
                                guiMode = guiMode,
                                onSelectScore = { scoreId -> viewModel.openScore(scoreId) },
                                onKeyDown = { midi -> viewModel.playbackEngine.triggerManualKeyDown(midi, 94) },
                                onKeyUp = { midi -> viewModel.playbackEngine.triggerManualKeyUp(midi) },
                                onAuditionMidis = { midis ->
                                    appScope.launch {
                                        midis.forEach { m -> viewModel.playbackEngine.triggerManualKeyDown(m, 92) }
                                        kotlinx.coroutines.delay(550)
                                        midis.forEach { m -> viewModel.playbackEngine.triggerManualKeyUp(m) }
                                    }
                                },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.LEARN_PIANO)
                                },
                                onBack = ::navigateBack
                            )
                        }

                        composable(StudioDestination.STUDIO.route) {
                            ScoreStudioScreen(
                                activeContent = activeContent,
                                isLoadingScore = isLoadingScore,
                                playbackState = playbackState,
                                playbackEngine = viewModel.playbackEngine,
                                viewModel = viewModel,
                                sheetConversionState = sheetConversionState,
                                uncertainIssues = uncertainIssues,
                                onConfirmUncertainNote = viewModel::confirmUncertainNote,
                                onExportMusicXmlClick = { title ->
                                    val safeName = title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    musicXmlExporter.launch("$safeName.musicxml")
                                },
                                onExportMidiClick = { title ->
                                    val safeName = title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    midiExporter.launch("$safeName.mid")
                                },
                                onExportPdfClick = { title ->
                                    val safeName = title.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    pdfExporter.launch("$safeName.pdf")
                                },
                                onBack = ::navigateBack,
                                onNavigateToLibrary = { navigateTo(StudioDestination.LIBRARY) },
                                onNavigateToPlayer = { navigateTo(StudioDestination.PLAYER) },
                                onNavigateToAiLab = { navigateTo(StudioDestination.AI_LAB) },
                                fullscreen = studioFullscreen,
                                onToggleFullscreen = { studioFullscreen = it },
                                guiMode = guiMode,
                                stageAppearanceSettings = stageAppearanceSettings,
                                onGuiModeChange = viewModel::setGuiMode,
                                onStageAppearanceChange = viewModel::updateStageAppearance,
                                onPickCustomBackground = {
                                    customBgPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.SCORE_STUDIO)
                                }
                            )
                        }

                        composable(StudioDestination.PLAYER.route) {
                            PianoPlayerScreen(
                                activeContent = activeContent,
                                playbackState = playbackState,
                                playbackEngine = viewModel.playbackEngine,
                                guiMode = guiMode,
                                stageAppearanceSettings = stageAppearanceSettings,
                                onGuiModeChange = viewModel::setGuiMode,
                                onStageAppearanceChange = viewModel::updateStageAppearance,
                                onPickCustomBackground = {
                                    customBgPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                sampleLoadState = sampleLoadState,
                                connectedMidiDevices = connectedMidiDevices,
                                sheetConversionState = sheetConversionState,
                                onRetrySamples = viewModel::retrySampleDownload,
                                onOpenLoopDialog = { showGlobalLoopDialog = true },
                                onBack = ::navigateBack,
                                onConvertActiveReference = viewModel::convertActiveReferenceToNotation,
                                onNavigateToScore = { navigateTo(StudioDestination.STUDIO) },
                                focusMode = playerFocusMode,
                                onToggleFocusMode = { playerFocusMode = it },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.WATERFALL_PLAYER)
                                }
                            )
                        }

                        composable(StudioDestination.HANDS.route) {
                            VirtualHandsScreen(
                                activeContent = activeContent,
                                playbackState = playbackState,
                                playbackEngine = viewModel.playbackEngine,
                                guiMode = guiMode,
                                handSkinPreset = handSkinPreset,
                                stageSettings = stageAppearanceSettings,
                                onGuiModeChange = viewModel::setGuiMode,
                                onHandSkinChange = viewModel::setHandSkinPreset,
                                onStageSettingsChange = viewModel::updateStageAppearance,
                                onPickCustomBackground = {
                                    customBgPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                sheetConversionState = sheetConversionState,
                                onBack = ::navigateBack,
                                onConvertActiveReference = viewModel::convertActiveReferenceToNotation,
                                focusMode = handsFocusMode,
                                onToggleFocusMode = { handsFocusMode = it },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.VIRTUAL_HANDS)
                                }
                            )
                        }

                        composable(StudioDestination.PERFORMANCE_3D.route) {
                            PerformanceStudioScreen(
                                activeContent = activeContent,
                                playbackState = playbackState,
                                playbackEngine = viewModel.playbackEngine,
                                focusMode = perf3dFocusMode,
                                onToggleFocusMode = { perf3dFocusMode = it },
                                onOpenLoopDialog = { showGlobalLoopDialog = true },
                                onImportMidiClick = {
                                    midiToSheetPicker.launch(
                                        arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*")
                                    )
                                },
                                onBack = ::navigateBack,
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.STAGE_3D)
                                }
                            )
                        }

                        composable(StudioDestination.DAW_STUDIO.route) {
                            StudioWorkspaceScreen(
                                pianoAudioEngine = viewModel.audioEngine,
                                activeScoreDocument = (activeContent as? LoadedScoreContent.Notation)?.score,
                                focusMode = dawFocusMode,
                                onToggleFocusMode = { dawFocusMode = it },
                                onSendScoreToDestination = { scoreDoc, target ->
                                    val dest = when (target) {
                                        "score" -> StudioDestination.STUDIO
                                        "play" -> StudioDestination.PLAYER
                                        "learn" -> StudioDestination.LEARN
                                        "hands" -> StudioDestination.HANDS
                                        "3d" -> StudioDestination.PERFORMANCE_3D
                                        else -> StudioDestination.STUDIO
                                    }
                                    viewModel.openStudioScoreDocument(scoreDoc) {
                                        navigateTo(dest)
                                    }
                                },
                                onImportMidiIntoStudio = {
                                    midiToSheetPicker.launch(
                                        arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*")
                                    )
                                },
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.STUDIO_ARRANGE)
                                },
                                onOpenContextGuide = { ctx ->
                                    openTutorialContext(ctx)
                                },
                                midiInputController = viewModel.midiInputController,
                                connectedMidiCount = connectedMidiDevices.size,
                                onOpenMidiSheet = {
                                    viewModel.refreshMidiDevices()
                                    showMidiSheet = true
                                },
                                onNotify = viewModel::postStatusMessage
                            )
                        }

                        composable(OWNER_DASHBOARD_ROUTE) {
                            OwnerDashboardScreen(
                                onBack = ::navigateBack
                            )
                        }

                        composable(StudioDestination.AI_LAB.route) {
                            var playingStyleId by remember { mutableStateOf<String?>(null) }
                            var stylePreviewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                            DisposableEffect(Unit) {
                                onDispose {
                                    stylePreviewJob?.cancel()
                                    stylePreviewJob = null
                                    playingStyleId = null
                                }
                            }
                            val activeNotationScore = (activeContent as? LoadedScoreContent.Notation)?.score
                            AiMusicLabScreen(
                                audioImportInfo = audioImportInfo,
                                transcriptionState = transcriptionState,
                                pendingSharedFileName = pendingSharedMedia?.second,
                                activeScoreTitle = activeScoreTitle,
                                hasActiveNotationScore = activeContent is LoadedScoreContent.Notation,
                                activeScoreIsAiArrangement = activeScoreIsAiArrangement,
                                activeScoreProvenance = activeScoreProvenance,
                                uncertainIssues = uncertainIssues,
                                separatedStems = separatedStems,
                                isSeparatingStems = isSeparatingStems,
                                playingStemType = playingStemType,
                                hasStageBackdrop = hasStageBackdrop,
                                engineMode = engineMode,
                                onEngineModeChange = viewModel::setEngineMode,
                                onRetryOfflineMedia = viewModel::transcribeLastMediaOffline,
                                onBack = ::navigateBack,
                                onPickSheetFileForOmr = {
                                    scoreFileImporter.launch(arrayOf("application/pdf", "image/*"))
                                },
                                onPickVideoForTranscription = {
                                    videoTranscribePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                onPickMediaFileForTranscription = {
                                    mediaTranscribePicker.launch(arrayOf("audio/*", "video/*"))
                                },
                                onPickMidiToSheet = {
                                    midiToSheetPicker.launch(arrayOf("audio/midi", "audio/x-midi", "application/x-midi", "*/*"))
                                },
                                onPickAudioForStems = {
                                    stemAudioPicker.launch(arrayOf("audio/*", "video/*"))
                                },
                                onSeparateLoadedAudioStems = {
                                    audioImportInfo?.uri?.let { viewModel.separateAudioStems(it) }
                                },
                                onTogglePlayStem = viewModel::togglePlaySeparatedStem,
                                onTranscribeStem = viewModel::transcribeSeparatedStem,
                                onTranscribeLoadedAudio = {
                                    audioImportInfo?.uri?.let { viewModel.transcribeMediaUri(it) }
                                },
                                onAnalyzeActiveScore = viewModel::analyzeActiveScoreWithAi,
                                onApplyAiFingering = viewModel::applyAiFingeringToActiveScore,
                                onApplyAiPedal = viewModel::applyAiSmartPedalToActiveScore,
                                onGenerateAutoArrangement = viewModel::generateAutoArrangement,
                                onConfirmUncertainNote = viewModel::confirmUncertainNote,
                                omrBackendUrl = omrBackendUrl,
                                engineStatuses = engineStatuses,
                                lastConsensusResult = lastConsensusResult,
                                onSaveOmrBackendUrl = viewModel::updateOmrBackendUrl,
                                onRefreshOmrStatuses = viewModel::refreshOmrEngineStatuses,
                                onExportActiveXml = {
                                    val safeName = activeScoreTitle.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    musicXmlExporter.launch("$safeName.musicxml")
                                },
                                onExportActiveMidi = {
                                    val safeName = activeScoreTitle.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    midiExporter.launch("$safeName.mid")
                                },
                                onExportActivePdf = {
                                    val safeName = activeScoreTitle.replace(Regex("[^A-Za-z0-9_\\- ]"), "").ifBlank { "score" }
                                    pdfExporter.launch("$safeName.pdf")
                                },
                                onClearTranscription = viewModel::clearTranscriptionState,
                                onOpenTranscribedInScore = { navigateTo(StudioDestination.STUDIO) },
                                onOpenTranscribedInWaterfall = { navigateTo(StudioDestination.PLAYER) },
                                onOpenTranscribedInHands = { navigateTo(StudioDestination.HANDS) },
                                onSendActiveToStudio = { navigateTo(StudioDestination.DAW_STUDIO) },
                                onImportAudioClick = {
                                    audioFileImporter.launch(arrayOf("audio/*", "video/*"))
                                },
                                onToggleAudioPreview = viewModel::toggleAudioPreview,
                                onOpenGuide = {
                                    openTutorialContext(TutorialModuleContext.AI_LAB)
                                },
                                liveMicSnapshot = liveMicSnapshot,
                                connectedMidiCount = connectedMidiDevices.size,
                                onStartLiveMic = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        liveMicTranscriber.start().onFailure { err ->
                                            viewModel.postStatusMessage(err.message ?: "Không thể mở Microphone.")
                                        }
                                    } else {
                                        liveMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                onPauseLiveMic = { liveMicTranscriber.pause() },
                                onResumeLiveMic = { liveMicTranscriber.resume() },
                                onStopLiveMic = {
                                    val captured = liveMicTranscriber.stop()
                                    viewModel.postStatusMessage("Đã dừng Live Mic — thu được ${captured.size} nốt.")
                                },
                                onClearLiveMic = { liveMicTranscriber.clear() },
                                onConvertLiveMicToScore = {
                                    val doc = liveMicTranscriber.buildScoreDocument()
                                    viewModel.openStudioScoreDocument(doc) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onOpenMidiSheet = {
                                    viewModel.refreshMidiDevices()
                                    showMidiSheet = true
                                },
                                activeScore = activeNotationScore,
                                playingStyleId = playingStyleId,
                                onAuditionMidis = { midis ->
                                    if (midis.isNotEmpty()) {
                                        appScope.launch {
                                            midis.forEach { midi -> viewModel.playbackEngine.triggerManualKeyDown(midi) }
                                            kotlinx.coroutines.delay(950L)
                                            midis.forEach { midi -> viewModel.playbackEngine.triggerManualKeyUp(midi) }
                                        }
                                    }
                                },
                                onPlayStylePreview = { style, rootMidi, isMinor ->
                                    stylePreviewJob?.cancel()
                                    val notes = com.example.music.harmony.HarmonyRhythmAnalyzer.buildPreviewNotes(
                                        style = style,
                                        rootMidi = rootMidi,
                                        isMinor = isMinor,
                                        bpm = style.defaultBpm,
                                        bars = 2
                                    )
                                    playingStyleId = style.id
                                    stylePreviewJob = appScope.launch {
                                        val activeHeld = mutableSetOf<Int>()
                                        try {
                                            val startWall = System.currentTimeMillis()
                                            val grouped = notes.groupBy { it.startMs }.toSortedMap()
                                            for ((offsetMs, batch) in grouped) {
                                                val waitMs = (offsetMs - (System.currentTimeMillis() - startWall)).coerceAtLeast(0L)
                                                if (waitMs > 0L) kotlinx.coroutines.delay(waitMs)
                                                batch.forEach { note ->
                                                    viewModel.playbackEngine.triggerManualKeyDown(note.midi)
                                                    activeHeld.add(note.midi)
                                                    launch {
                                                        kotlinx.coroutines.delay(note.durationMs)
                                                        viewModel.playbackEngine.triggerManualKeyUp(note.midi)
                                                        activeHeld.remove(note.midi)
                                                    }
                                                }
                                            }
                                            val tailMs = notes.maxOfOrNull { it.startMs + it.durationMs } ?: 600L
                                            val remain = (tailMs - (System.currentTimeMillis() - startWall)).coerceAtLeast(0L)
                                            if (remain > 0L) kotlinx.coroutines.delay(remain)
                                        } finally {
                                            activeHeld.toList().forEach { viewModel.playbackEngine.triggerManualKeyUp(it) }
                                            if (playingStyleId == style.id) playingStyleId = null
                                        }
                                    }
                                },
                                onStopStylePreview = {
                                    stylePreviewJob?.cancel()
                                    stylePreviewJob = null
                                    playingStyleId = null
                                },
                                onOpenChordSyncMode = {
                                    navigateTo(StudioDestination.CHORD_SYNC)
                                },
                                onOpenLiveSheetMode = {
                                    navigateTo(StudioDestination.LIVE_SHEET)
                                }
                            )
                        }

                        composable(StudioDestination.LIVE_SHEET.route) {
                            LivePianoSheetScreen(
                                liveMicSnapshot = liveMicSnapshot,
                                connectedMidiCount = connectedMidiDevices.size,
                                onBack = ::navigateBack,
                                onStartLiveMic = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        liveMicTranscriber.start().onFailure { err ->
                                            viewModel.postStatusMessage(err.message ?: "Không thể mở Microphone.")
                                        }
                                    } else {
                                        liveMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                onPauseLiveMic = { liveMicTranscriber.pause() },
                                onResumeLiveMic = { liveMicTranscriber.resume() },
                                onStopLiveMic = {
                                    val captured = liveMicTranscriber.stop()
                                    viewModel.postStatusMessage("Đã dừng Ghi Sheet — thu được ${captured.size} nốt.")
                                },
                                onUndoLastNote = { liveMicTranscriber.undoLastNote() },
                                onClearLiveMic = { liveMicTranscriber.clear() },
                                onExportScore = { bpm, ts, grid ->
                                    val doc = liveMicTranscriber.buildScoreDocument(
                                        title = "Bản thu Piano trực tiếp",
                                        tempoBpm = bpm,
                                        timeSignature = ts,
                                        quantizeGrid = grid
                                    )
                                    viewModel.openStudioScoreDocument(doc) {
                                        navigateTo(StudioDestination.STUDIO)
                                    }
                                },
                                onUploadAudio = {
                                    navigateTo(StudioDestination.AI_LAB)
                                    mediaTranscribePicker.launch(arrayOf("audio/*", "video/*"))
                                },
                                onOpenMidiSheet = {
                                    viewModel.refreshMidiDevices()
                                    showMidiSheet = true
                                },
                                onOpenWaterfall = { navigateTo(StudioDestination.PLAYER) },
                                onManualKeyDown = { midi -> viewModel.playbackEngine.triggerManualKeyDown(midi) },
                                onManualKeyUp = { midi -> viewModel.playbackEngine.triggerManualKeyUp(midi) }
                            )
                        }

                        composable(StudioDestination.CHORD_SYNC.route) {
                            var playingStyleId by remember { mutableStateOf<String?>(null) }
                            var stylePreviewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                            DisposableEffect(Unit) {
                                onDispose {
                                    stylePreviewJob?.cancel()
                                    stylePreviewJob = null
                                    playingStyleId = null
                                }
                            }
                            val activeNotationScore = (activeContent as? LoadedScoreContent.Notation)?.score
                            ChordSyncTrainerScreen(
                                plan = chordSyncPlan,
                                isAnalyzing = chordSyncAnalyzing,
                                analyzeStage = chordSyncStage,
                                analyzeProgressPct = chordSyncProgressPct,
                                errorMessage = chordSyncError,
                                activeScore = activeNotationScore,
                                playingStyleId = playingStyleId,
                                onBack = ::navigateBack,
                                onPickMedia = {
                                    chordSyncMediaPicker.launch(arrayOf("video/*", "audio/*"))
                                },
                                onUseActiveScore = {
                                    activeNotationScore?.let { sc ->
                                        chordSyncError = null
                                        chordSyncPlan = com.example.music.harmony.AccompanimentStyleEngine.fromScoreDocument(
                                            score = sc,
                                            tier = com.example.music.harmony.ArrangementTier.BASIC
                                        )
                                    }
                                },
                                onChangeTier = { newTier ->
                                    chordSyncPlan?.let { cur ->
                                        chordSyncPlan = com.example.music.harmony.AccompanimentStyleEngine.transposePlan(
                                            source = cur,
                                            newTransposeSemitones = cur.transposeSemitones,
                                            newTier = newTier
                                        )
                                    }
                                },
                                onTranspose = { semitones ->
                                    chordSyncPlan?.let { cur ->
                                        chordSyncPlan = com.example.music.harmony.AccompanimentStyleEngine.transposePlan(
                                            source = cur,
                                            newTransposeSemitones = semitones,
                                            newTier = cur.tier
                                        )
                                    }
                                },
                                onSendToScore = {
                                    chordSyncPlan?.let { cur ->
                                        val doc = com.example.music.harmony.AccompanimentStyleEngine.buildScoreDocument(cur)
                                        viewModel.openStudioScoreDocument(doc) {
                                            navigateTo(StudioDestination.STUDIO)
                                        }
                                    }
                                },
                                onManualKeyDown = { midi -> viewModel.playbackEngine.triggerManualKeyDown(midi) },
                                onManualKeyUp = { midi -> viewModel.playbackEngine.triggerManualKeyUp(midi) },
                                onAuditionMidis = { midis ->
                                    if (midis.isNotEmpty()) {
                                        appScope.launch {
                                            midis.forEach { midi -> viewModel.playbackEngine.triggerManualKeyDown(midi) }
                                            kotlinx.coroutines.delay(900L)
                                            midis.forEach { midi -> viewModel.playbackEngine.triggerManualKeyUp(midi) }
                                        }
                                    }
                                },
                                onPlayStylePreview = { style, rootMidi, isMinor ->
                                    stylePreviewJob?.cancel()
                                    val notes = com.example.music.harmony.HarmonyRhythmAnalyzer.buildPreviewNotes(
                                        style = style,
                                        rootMidi = rootMidi,
                                        isMinor = isMinor,
                                        bpm = style.defaultBpm,
                                        bars = 2
                                    )
                                    playingStyleId = style.id
                                    stylePreviewJob = appScope.launch {
                                        val activeHeld = mutableSetOf<Int>()
                                        try {
                                            val startWall = System.currentTimeMillis()
                                            val grouped = notes.groupBy { it.startMs }.toSortedMap()
                                            for ((offsetMs, batch) in grouped) {
                                                val waitMs = (offsetMs - (System.currentTimeMillis() - startWall)).coerceAtLeast(0L)
                                                if (waitMs > 0L) kotlinx.coroutines.delay(waitMs)
                                                batch.forEach { note ->
                                                    viewModel.playbackEngine.triggerManualKeyDown(note.midi)
                                                    activeHeld.add(note.midi)
                                                    launch {
                                                        kotlinx.coroutines.delay(note.durationMs)
                                                        viewModel.playbackEngine.triggerManualKeyUp(note.midi)
                                                        activeHeld.remove(note.midi)
                                                    }
                                                }
                                            }
                                            val tailMs = notes.maxOfOrNull { it.startMs + it.durationMs } ?: 600L
                                            val remain = (tailMs - (System.currentTimeMillis() - startWall)).coerceAtLeast(0L)
                                            if (remain > 0L) kotlinx.coroutines.delay(remain)
                                        } finally {
                                            activeHeld.toList().forEach { viewModel.playbackEngine.triggerManualKeyUp(it) }
                                            if (playingStyleId == style.id) playingStyleId = null
                                        }
                                    }
                                },
                                onStopStylePreview = {
                                    stylePreviewJob?.cancel()
                                    stylePreviewJob = null
                                    playingStyleId = null
                                },
                                onClearError = { chordSyncError = null }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showGlobalLoopDialog) {
        LoopMeasuresDialog(
            measureCount = playbackState.measureCount,
            enabled = playbackState.loopEnabled,
            startMeasure = playbackState.loopStartMeasure,
            endMeasure = playbackState.loopEndMeasure,
            onDismiss = { showGlobalLoopDialog = false },
            onApply = { enabled, s, e ->
                showGlobalLoopDialog = false
                viewModel.playbackEngine.setLoop(enabled, s, e)
            }
        )
    }

    if (showMidiSheet) {
        MidiConnectionSheet(
            isMidiSupported = viewModel.isMidiSupported,
            devices = availableMidiDevices,
            lastEventSummary = lastMidiEventSummary,
            onRefresh = viewModel::refreshMidiDevices,
            onConnect = viewModel::connectMidiDevice,
            onDisconnect = viewModel::disconnectMidiDevice,
            onReconnectAll = viewModel::reconnectAllMidiDevices,
            onDismiss = { showMidiSheet = false }
        )
    }

    if (showGlobalAppearanceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showGlobalAppearanceSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Appearance, Stage & 3D Hands",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            showGlobalAppearanceSheet = false
                            openTutorialContext(TutorialModuleContext.APPEARANCE_SETTINGS)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("appearance_guide_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HelpOutline,
                            contentDescription = "Hướng dẫn giao diện & sân khấu",
                            tint = c.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                GuiAndHandAppearanceSection(
                    guiMode = guiMode,
                    onGuiModeChange = viewModel::setGuiMode,
                    handSkinPreset = handSkinPreset,
                    onHandSkinChange = viewModel::setHandSkinPreset,
                    stageSettings = stageAppearanceSettings,
                    onStageSettingsChange = viewModel::updateStageAppearance,
                    onPickCustomBackground = {
                        customBgPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
            }
        }
    }

    if (showAccountSheet) {
        AccountAndPlansSheet(
            sessionState = authSession,
            activeTier = activeTier,
            monthlyUsageCount = monthlyAiUsageCount,
            cloudScoresCount = cloudScores.size,
            hasActiveScore = activeContent is LoadedScoreContent.Notation,
            authBusy = authBusy,
            onSignInWithGoogle = { viewModel.signInWithGoogle(context) },
            onContinueAsGuest = viewModel::continueAsGuest,
            onSignOut = { viewModel.signOut(context) },
            onSelectTier = viewModel::selectSubscriptionTier,
            onSyncActiveScoreToCloud = viewModel::syncActiveScoreToCloud,
            onOpenOwnerDashboard = {
                showAccountSheet = false
                navController.navigate(OWNER_DASHBOARD_ROUTE) {
                    launchSingleTop = true
                }
            },
            onDismiss = { showAccountSheet = false },
            onOpenGuide = {
                showAccountSheet = false
                openTutorialContext(TutorialModuleContext.ACCOUNT_PLANS)
            }
        )
    }

    if (showMoreNavSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreNavSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = c.border) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Workspaces & Account",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Surface(
                    color = if (connectedMidiDevices.isNotEmpty()) c.successContainer else c.surfaceElevated,
                    border = BorderStroke(
                        0.8.dp,
                        if (connectedMidiDevices.isNotEmpty()) c.success.copy(alpha = 0.5f) else c.border.copy(alpha = 0.7f)
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            showMoreNavSheet = false
                            viewModel.refreshMidiDevices()
                            showMidiSheet = true
                        }
                        .testTag("more_nav_midi")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cable,
                            contentDescription = "Kết nối MIDI",
                            tint = if (connectedMidiDevices.isNotEmpty()) c.success else c.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kết nối MIDI Toàn cục",
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (connectedMidiDevices.isNotEmpty()) {
                                    "${connectedMidiDevices.size} thiết bị đang kết nối"
                                } else {
                                    "USB & Bluetooth MIDI dùng chung cho Learn, Waterfall & Studio"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = c.textMuted)
                    }
                }
                listOf(
                    Triple(StudioDestination.LIVE_SHEET, "Ghi Sheet Trực Tiếp", "Phòng thu khắc nốt trực tiếp · FFT 24 băng · MIDI/Micro → Sheet"),
                    Triple(StudioDestination.CHORD_SYNC, "Hợp âm & Đệm MP4/MP3", "Đối chiếu từng giây video/audio · Sheet trên · Phím sáng dưới"),
                    Triple(StudioDestination.LEARN, "Học đàn (Learn Mode)", "Sheet lớn + phím Waterfall không tay, Bấm nốt & Nhạc lý"),
                    Triple(StudioDestination.HANDS, "Waterfall Hands", "Practice with animated LH/RH fingers"),
                    Triple(StudioDestination.PERFORMANCE_3D, "3D Performance Studio", "Grand & Upright pianist stage"),
                    Triple(StudioDestination.AI_LAB, "AI Music Lab", "PDF / MIDI / Audio / Video & Tách Stem → Sheet")
                ).forEach { (dest, title, subtitle) ->
                    val selected = currentRoute == dest.route
                    Surface(
                        color = if (selected) c.secondaryContainer else c.surfaceElevated,
                        border = BorderStroke(
                            0.8.dp,
                            if (selected) c.secondary else c.border.copy(alpha = 0.7f)
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                showMoreNavSheet = false
                                navigateTo(dest)
                            }
                            .testTag("more_nav_${dest.route}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = iconForDestination(dest, selected),
                                contentDescription = title,
                                tint = if (selected) c.secondary else c.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = c.border.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            showMoreNavSheet = false
                            showAccountSheet = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("more_open_account")
                    ) {
                        Icon(Icons.Outlined.PersonOutline, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Account", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = {
                            showMoreNavSheet = false
                            showGlobalAppearanceSheet = true
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("more_open_appearance")
                    ) {
                        Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Theme", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = {
                            showMoreNavSheet = false
                            openTutorialLibrary(category = null, showFaq = false)
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("more_open_guide")
                    ) {
                        Icon(Icons.Outlined.HelpOutline, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Guide", maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    if (showUserGuideSheet) {
        com.example.ui.components.UserGuideSheet(
            onDismiss = { showUserGuideSheet = false },
            onJumpToLearn = { navigateTo(StudioDestination.LEARN) },
            onJumpToStudio = { navigateTo(StudioDestination.DAW_STUDIO) },
            onJumpToPlay = { navigateTo(StudioDestination.PLAYER) },
            onJumpToStage3D = { navigateTo(StudioDestination.PERFORMANCE_3D) }
        )
    }

    LaunchedEffect(currentRoute, tutorialProgress.disableAutoWalkthroughs, showTutorialLibrary) {
        if (showTutorialLibrary || activeTutorialArticle != null) return@LaunchedEffect
        val ctx = when (currentRoute) {
            StudioDestination.STUDIO.route -> TutorialModuleContext.SCORE_STUDIO
            StudioDestination.LEARN.route -> TutorialModuleContext.LEARN_PIANO
            StudioDestination.PLAYER.route -> TutorialModuleContext.WATERFALL_PLAYER
            StudioDestination.HANDS.route -> TutorialModuleContext.VIRTUAL_HANDS
            StudioDestination.PERFORMANCE_3D.route -> TutorialModuleContext.STAGE_3D
            StudioDestination.DAW_STUDIO.route -> TutorialModuleContext.STUDIO_ARRANGE
            StudioDestination.AI_LAB.route -> TutorialModuleContext.AI_LAB
            else -> null
        } ?: return@LaunchedEffect
        if (tutorialStore.shouldShowWalkthrough(ctx)) {
            activeWalkthroughContext = ctx
        }
    }

    if (showTutorialLibrary) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
        ) {
            TutorialLibraryScreen(
                initialCategory = tutorialLibraryCategory,
                initialShowFaq = tutorialLibraryShowFaq,
                progress = tutorialProgress,
                onOpenTutorial = ::openTutorialArticle,
                onToggleAutoWalkthroughs = { enabled ->
                    tutorialStore.setDisableAutoWalkthroughs(!enabled)
                },
                onResetWalkthroughs = {
                    tutorialStore.resetAllWalkthroughs()
                    viewModel.postStatusMessage("Đã đặt lại gợi ý lần đầu cho mọi tính năng.")
                },
                onBack = { showTutorialLibrary = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    val currentTutorial = activeTutorialArticle
    if (currentTutorial != null) {
        TutorialDetailSheet(
            article = currentTutorial,
            isCompleted = currentTutorial.id in tutorialProgress.completedIds,
            onToggleCompleted = { tutorialStore.toggleCompleted(currentTutorial.id) },
            onOpenRelated = { related -> openTutorialArticle(related) },
            onJumpToFeature = { navKey ->
                activeTutorialArticle = null
                showTutorialLibrary = false
                when (navKey) {
                    "home" -> navigateTo(StudioDestination.LIBRARY)
                    "score" -> navigateTo(StudioDestination.STUDIO)
                    "studio" -> navigateTo(StudioDestination.DAW_STUDIO)
                    "learn" -> navigateTo(StudioDestination.LEARN)
                    "play" -> navigateTo(StudioDestination.PLAYER)
                    "hands" -> navigateTo(StudioDestination.HANDS)
                    "3d" -> navigateTo(StudioDestination.PERFORMANCE_3D)
                    "ai" -> navigateTo(StudioDestination.AI_LAB)
                    "account" -> showAccountSheet = true
                    "appearance" -> showGlobalAppearanceSheet = true
                }
            },
            onDismiss = { activeTutorialArticle = null }
        )
    }

    val walkthroughCtx = activeWalkthroughContext
    if (walkthroughCtx != null) {
        FirstTimeWalkthroughDialog(
            context = walkthroughCtx,
            onOpenFullGuide = {
                tutorialStore.markWalkthroughSeen(walkthroughCtx)
                activeWalkthroughContext = null
                openTutorialContext(walkthroughCtx)
            },
            onSkip = {
                tutorialStore.markWalkthroughSeen(walkthroughCtx)
                activeWalkthroughContext = null
            },
            onDisableForever = {
                tutorialStore.markWalkthroughSeen(walkthroughCtx)
                tutorialStore.setDisableAutoWalkthroughs(true)
                activeWalkthroughContext = null
                viewModel.postStatusMessage("Đã tắt gợi ý tự động. Bấm (?) bất kỳ lúc nào để xem hướng dẫn.")
            }
        )
    }
}

@Composable
private fun MuseScoreTopWorkspaceBar(
    isWideScreen: Boolean,
    currentRoute: String,
    activeScoreTitle: String,
    playbackState: PlaybackState,
    sampleLoadState: SampleLoadState,
    authSession: AuthSessionState,
    activeTier: SubscriptionTier,
    onNavigate: (StudioDestination) -> Unit,
    onRetrySamples: () -> Unit,
    onOpenAppearanceSettings: () -> Unit,
    onOpenAccountSheet: () -> Unit
) {
    val c = StudioTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(c.heroTop.copy(alpha = 0.90f), c.glassTint)
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = c.secondaryContainer,
                    border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = "Piano Studio",
                            tint = c.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (isWideScreen) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Piano Studio · $activeScoreTitle",
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${activeTier.displayName} Plan · ${playbackState.effectiveBpm} BPM",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeScoreTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subLabel = when (sampleLoadState) {
                            is SampleLoadState.Loading -> "Grand ${sampleLoadState.loadedCount}/${sampleLoadState.totalCount}"
                            is SampleLoadState.Error -> "Acoustic Grand · Tap to sync"
                            else -> "Concert Grand · ${playbackState.effectiveBpm} BPM"
                        }
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sampleLoadState is SampleLoadState.Error) c.secondary else c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (sampleLoadState is SampleLoadState.Error) Modifier.clickable { onRetrySamples() } else Modifier
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isWideScreen) {
                    CompactPedalStatusStrip(
                        softDown = playbackState.softPedal,
                        sostenutoDown = playbackState.sostenutoPedal,
                        sustainDown = playbackState.sustainPedal,
                        fullPedalPiece = playbackState.fullPedalPiece
                    )
                    val sampleLabel = when (sampleLoadState) {
                        is SampleLoadState.Loading -> "Grand ${sampleLoadState.loadedCount}/${sampleLoadState.totalCount}"
                        is SampleLoadState.Ready -> "Concert Grand"
                        is SampleLoadState.Error -> "Sync Grand"
                        SampleLoadState.Idle -> "Grand Audio"
                    }
                    val sampleColor = when (sampleLoadState) {
                        is SampleLoadState.Ready -> c.success
                        else -> c.secondary
                    }
                    Surface(
                        color = c.surfaceElevated,
                        shape = RoundedCornerShape(6.dp),
                        modifier = if (sampleLoadState is SampleLoadState.Error) {
                            Modifier.clip(RoundedCornerShape(6.dp)).clickable { onRetrySamples() }
                        } else Modifier
                    ) {
                        Text(
                            text = sampleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = sampleColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Account & Subscription Tier Pill
                Surface(
                    color = c.surfaceElevated,
                    border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenAccountSheet() }
                        .minimumInteractiveComponentSize()
                        .testTag("account_plan_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = if (authSession is AuthSessionState.SignedIn) Icons.Filled.AccountCircle else Icons.Outlined.PersonOutline,
                            contentDescription = "Account and Subscription Plan",
                            tint = c.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = activeTier.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                IconButton(
                    onClick = onOpenAppearanceSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("global_appearance_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "GUI & Hand Settings",
                        tint = c.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Surface(
                    color = if (playbackState.isPlaying) c.secondaryContainer else c.surfaceElevated,
                    border = BorderStroke(
                        0.8.dp,
                        if (playbackState.isPlaying) c.secondary else c.border.copy(alpha = 0.75f)
                    ),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onNavigate(StudioDestination.PLAYER) }
                        .minimumInteractiveComponentSize()
                        .testTag("now_playing_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                            contentDescription = "Open Player",
                            tint = c.secondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isWideScreen) {
                                "M.${playbackState.currentMeasureIndex + 1} · ${playbackState.effectiveBpm} BPM · Play"
                            } else {
                                "M.${playbackState.currentMeasureIndex + 1} · Play"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (playbackState.isPlaying) c.onSecondaryContainer else c.textPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.7.dp, color = c.border.copy(alpha = 0.7f))
    }
}

private fun iconForDestination(dest: StudioDestination, selected: Boolean) = when (dest) {
    StudioDestination.LIBRARY -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
    StudioDestination.STUDIO -> if (selected) Icons.Filled.MusicNote else Icons.Outlined.MusicNote
    StudioDestination.LEARN -> if (selected) Icons.Filled.School else Icons.Outlined.School
    StudioDestination.PLAYER -> if (selected) Icons.Filled.Piano else Icons.Outlined.Piano
    StudioDestination.HANDS -> if (selected) Icons.Filled.PanTool else Icons.Outlined.PanTool
    StudioDestination.PERFORMANCE_3D -> if (selected) Icons.Filled.ViewInAr else Icons.Outlined.ViewInAr
    StudioDestination.DAW_STUDIO -> if (selected) Icons.Filled.GraphicEq else Icons.Outlined.Tune
    StudioDestination.AI_LAB -> Icons.Filled.AutoAwesome
    StudioDestination.CHORD_SYNC -> if (selected) Icons.Filled.GraphicEq else Icons.Outlined.GraphicEq
    StudioDestination.LIVE_SHEET -> if (selected) Icons.Filled.Mic else Icons.Outlined.Mic
}
