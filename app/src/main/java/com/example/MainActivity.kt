package com.example

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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
import com.example.account.SubscriptionTier
import com.example.audio.PlaybackState
import com.example.audio.SampleLoadState
import com.example.data.repository.LoadedScoreContent
import com.example.ui.components.CompactPedalStatusStrip
import com.example.ui.components.GuiAndHandAppearanceSection
import com.example.ui.components.StageBackdropLayer
import com.example.ui.components.StageBackgroundPreset
import com.example.ui.screens.*
import com.example.ui.theme.*
import com.example.ui.viewmodel.PianoStudioViewModel
import com.example.ui.viewmodel.StudioDestination

class MainActivity : ComponentActivity() {
    private var incomingShareUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val activeContent by viewModel.activeContent.collectAsStateWithLifecycle()
    val isLoadingScore by viewModel.isLoadingScore.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val sampleLoadState by viewModel.sampleLoadState.collectAsStateWithLifecycle()
    val connectedMidiDevices by viewModel.connectedMidiDevices.collectAsStateWithLifecycle()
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
    var showGlobalLoopDialog by remember { mutableStateOf(false) }
    var showGlobalAppearanceSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }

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
                if (keyEvent.key == Key.ShiftLeft || keyEvent.key == Key.ShiftRight) {
                    if (currentRoute == StudioDestination.PLAYER.route || currentRoute == StudioDestination.HANDS.route) {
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
                    currentRoute == StudioDestination.HANDS.route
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
            currentRoute == StudioDestination.HANDS.route
        val showChrome = !(studioFullscreen && currentRoute == StudioDestination.STUDIO.route)
        val showGlobalTopBar = showChrome && !isStageRoute && (
            (isWideScreen && !isCompactHeight) ||
                currentRoute == StudioDestination.LIBRARY.route ||
                currentRoute == StudioDestination.AI_LAB.route
            )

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
                                StudioDestination.entries.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    val isAiDest = dest == StudioDestination.AI_LAB
                                    val activeTint = if (isAiDest) c.secondary else c.primary
                                    val activeBg = if (isAiDest) c.secondaryContainer else c.primaryContainer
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
                                                text = when (dest) {
                                                    StudioDestination.LIBRARY -> "Home"
                                                    StudioDestination.STUDIO -> "Score"
                                                    StudioDestination.PLAYER -> "Player"
                                                    StudioDestination.HANDS -> "Hands"
                                                    StudioDestination.AI_LAB -> "AI Lab"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = activeTint,
                                            selectedTextColor = activeTint,
                                            indicatorColor = activeBg,
                                            unselectedIconColor = c.textMuted,
                                            unselectedTextColor = c.textMuted
                                        ),
                                        modifier = Modifier.testTag("nav_${dest.route}")
                                    )
                                }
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
                                StudioDestination.PLAYER -> "Player"
                                StudioDestination.HANDS -> "Hands"
                                StudioDestination.AI_LAB -> "AI Lab"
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
                                hasStageBackdrop = hasStageBackdrop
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
                                onNavigateToScore = { navigateTo(StudioDestination.STUDIO) }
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
                                onConvertActiveReference = viewModel::convertActiveReferenceToNotation
                            )
                        }

                        composable(StudioDestination.AI_LAB.route) {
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
                                onImportAudioClick = {
                                    audioFileImporter.launch(arrayOf("audio/*", "video/*"))
                                },
                                onToggleAudioPreview = viewModel::toggleAudioPreview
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
                Text(
                    text = "Appearance, Stage & 3D Hands",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary
                )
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
            onDismiss = { showAccountSheet = false }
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
    StudioDestination.PLAYER -> if (selected) Icons.Filled.Piano else Icons.Outlined.Piano
    StudioDestination.HANDS -> if (selected) Icons.Filled.PanTool else Icons.Outlined.PanTool
    StudioDestination.AI_LAB -> Icons.Filled.AutoAwesome
}
