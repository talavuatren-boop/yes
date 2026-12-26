package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.account.AuthSessionState
import com.example.account.CloudAccountRepository
import com.example.account.GoogleAuthHelper
import com.example.account.SubscriptionTier
import com.example.account.UserCloudProfile
import com.example.account.UserCloudScore
import com.example.ai.AiTranscriptionUiState
import com.example.ai.LocalPianoAiEngine
import com.example.ai.SeparatedStemResult
import com.example.ai.SheetConversionUiState
import com.example.ai.StemType
import com.example.ai.TranscriptionEngineMode
import com.example.ai.VerificationIssue
import com.example.audio.HandPlaybackMode
import com.example.audio.MidiInputController
import com.example.audio.PianoAudioEngine
import com.example.audio.PlaybackEngine
import com.example.audio.PlaybackState
import com.example.audio.SalamanderSampleBank
import com.example.audio.SampleLoadState
import com.example.data.local.PianoStudioDatabase
import com.example.data.local.ScoreEntity
import com.example.data.repository.LoadedScoreContent
import com.example.data.repository.OnlineCatalogState
import com.example.data.repository.OnlineSheetItem
import com.example.data.repository.OnlineSheetRepository
import com.example.data.repository.ScoreRepository
import com.example.music.midi.MidiCodec
import com.example.music.model.*
import com.example.music.xml.MusicXmlParser
import com.example.music.xml.MusicXmlSerializer
import com.example.ui.components.ParticleStyle
import com.example.ui.components.StageAppearanceSettings
import com.example.ui.components.StageBackgroundPreset
import com.example.ui.hands.HandSkinPreset
import com.example.ui.theme.AppGuiMode
import com.example.ui.theme.ThemeAdaptationMode
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class StudioDestination(val route: String, val label: String) {
    LIBRARY("home_library", "Home"),
    STUDIO("score_studio", "Score"),
    LEARN("learn_piano", "Learn"),
    PLAYER("piano_player", "Play"),
    HANDS("virtual_hands", "Hands"),
    PERFORMANCE_3D("performance_3d", "3D"),
    DAW_STUDIO("daw_studio", "Studio"),
    AI_LAB("ai_music_lab", "AI Lab"),
    CHORD_SYNC("chord_sync_trainer", "Hợp âm"),
    LIVE_SHEET("live_piano_sheet", "Ghi Sheet")
}

const val OWNER_DASHBOARD_ROUTE = "owner_dashboard"

enum class LibraryCollectionTab(val label: String) {
    ALL("Discover"),
    FAVORITES("Favorites"),
    RECENT("Recent"),
    PERSONAL("Personal")
}

data class AudioImportInfo(
    val uri: Uri,
    val fileName: String,
    val durationMs: Long,
    val sampleRateHz: Int,
    val channelCount: Int,
    val mimeType: String,
    val isPlayingPreview: Boolean = false
)

data class LibraryFilterState(
    val query: String = "",
    val selectedGenre: String = "All",
    val selectedDifficulty: String = "All",
    val collectionTab: LibraryCollectionTab = LibraryCollectionTab.ALL
)

class PianoStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val database = PianoStudioDatabase.getInstance(application)
    private val repository = ScoreRepository(application, database.scoreDao())
    private val onlineRepository = OnlineSheetRepository()
    private val sampleBank = SalamanderSampleBank(application)
    val audioEngine = PianoAudioEngine(application, sampleBank)
    val playbackEngine = PlaybackEngine(audioEngine, viewModelScope)
    val midiInputController = MidiInputController(application, playbackEngine)
    private val localAiEngine = LocalPianoAiEngine(application)

    val playbackState: StateFlow<PlaybackState> = playbackEngine.state
    val sampleLoadState: StateFlow<SampleLoadState> = sampleBank.loadState
    val connectedMidiDevices: StateFlow<List<String>> = midiInputController.connectedDevices
    val availableMidiDevices = midiInputController.availableDevices
    val lastMidiEventSummary: StateFlow<String> = midiInputController.lastEventSummary
    val isMidiSupported: Boolean get() = midiInputController.isMidiSupported
    fun refreshMidiDevices() = midiInputController.refreshDevices()
    fun connectMidiDevice(deviceId: Int) = midiInputController.connectDevice(deviceId)
    fun disconnectMidiDevice(deviceId: Int) = midiInputController.disconnectDevice(deviceId)
    fun reconnectAllMidiDevices() = midiInputController.reconnectAll()

    private val _filterState = MutableStateFlow(LibraryFilterState())
    val filterState: StateFlow<LibraryFilterState> = _filterState.asStateFlow()

    val allScores: StateFlow<List<ScoreEntity>> = repository.allScores
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredScores: StateFlow<List<ScoreEntity>> = combine(allScores, _filterState) { list, f ->
        list.filter { item ->
            val matchesCollection = when (f.collectionTab) {
                LibraryCollectionTab.ALL -> true
                LibraryCollectionTab.FAVORITES -> item.isFavorite
                LibraryCollectionTab.RECENT -> item.lastOpenedAt > 0L
                LibraryCollectionTab.PERSONAL -> item.isPersonal
            }
            val matchesGenre = f.selectedGenre == "All" ||
                item.genre.equals(f.selectedGenre, ignoreCase = true)
            val matchesDifficulty = f.selectedDifficulty == "All" ||
                item.difficulty.equals(f.selectedDifficulty, ignoreCase = true)
            val q = f.query.trim()
            val matchesQuery = q.isEmpty() ||
                item.title.contains(q, ignoreCase = true) ||
                item.composer.contains(q, ignoreCase = true) ||
                item.genre.contains(q, ignoreCase = true)
            matchesCollection && matchesGenre && matchesDifficulty && matchesQuery
        }.let { filtered ->
            if (f.collectionTab == LibraryCollectionTab.RECENT) {
                filtered.sortedByDescending { it.lastOpenedAt }
            } else {
                filtered
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeContent = MutableStateFlow<LoadedScoreContent?>(null)
    val activeContent: StateFlow<LoadedScoreContent?> = _activeContent.asStateFlow()

    private val _isLoadingScore = MutableStateFlow(false)
    val isLoadingScore: StateFlow<Boolean> = _isLoadingScore.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _audioImportInfo = MutableStateFlow<AudioImportInfo?>(null)
    val audioImportInfo: StateFlow<AudioImportInfo?> = _audioImportInfo.asStateFlow()

    private val _transcriptionState = MutableStateFlow<AiTranscriptionUiState>(AiTranscriptionUiState.Idle)
    val transcriptionState: StateFlow<AiTranscriptionUiState> = _transcriptionState.asStateFlow()

    private val _sheetConversionState = MutableStateFlow<SheetConversionUiState>(SheetConversionUiState.Idle)
    val sheetConversionState: StateFlow<SheetConversionUiState> = _sheetConversionState.asStateFlow()

    private val _pendingSharedMedia = MutableStateFlow<Pair<Uri, String>?>(null)
    val pendingSharedMedia: StateFlow<Pair<Uri, String>?> = _pendingSharedMedia.asStateFlow()

    private val _engineMode = MutableStateFlow(TranscriptionEngineMode.ON_DEVICE_STUDIO_AI)
    val engineMode: StateFlow<TranscriptionEngineMode> = _engineMode.asStateFlow()

    private val studioPrefs by lazy {
        application.getSharedPreferences("piano_studio_appearance_prefs", Context.MODE_PRIVATE)
    }

    private val _guiMode = MutableStateFlow(
        runCatching {
            val saved = studioPrefs.getString("app_gui_mode", AppGuiMode.LUXURY_NOIR.name)
            AppGuiMode.valueOf(saved ?: AppGuiMode.LUXURY_NOIR.name)
        }.getOrDefault(AppGuiMode.LUXURY_NOIR)
    )
    val guiMode: StateFlow<AppGuiMode> = _guiMode.asStateFlow()

    private val _handSkinPreset = MutableStateFlow(
        runCatching {
            val saved = studioPrefs.getString("hand_skin_preset", HandSkinPreset.STUDIO_3D.name)
            HandSkinPreset.valueOf(saved ?: HandSkinPreset.STUDIO_3D.name)
        }.getOrDefault(HandSkinPreset.STUDIO_3D)
    )
    val handSkinPreset: StateFlow<HandSkinPreset> = _handSkinPreset.asStateFlow()

    private val cloudRepository = CloudAccountRepository(application)

    private val _authUid = MutableStateFlow<String?>(Firebase.auth.currentUser?.uid)
    private val _authSession = MutableStateFlow<AuthSessionState>(currentFirebaseSessionState())
    val authSession: StateFlow<AuthSessionState> = _authSession.asStateFlow()

    private val _authBusy = MutableStateFlow(false)
    val authBusy: StateFlow<Boolean> = _authBusy.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val userCloudProfile: StateFlow<UserCloudProfile?> = _authUid
        .flatMapLatest { uid -> cloudRepository.observeProfile(uid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val cloudScores: StateFlow<List<UserCloudScore>> = _authUid
        .flatMapLatest { uid -> cloudRepository.observeCloudScores(uid) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _localTier = MutableStateFlow(
        SubscriptionTier.fromCode(studioPrefs.getString("local_subscription_tier", SubscriptionTier.FREE.code))
    )
    val activeTier: StateFlow<SubscriptionTier> = combine(userCloudProfile, _localTier) { profile, localTier ->
        if (profile != null) SubscriptionTier.fromCode(profile.subscriptionTier) else localTier
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _localTier.value)

    private val _localMonthlyAiRuns = MutableStateFlow(studioPrefs.getInt("local_monthly_ai_runs", 0))
    val monthlyAiUsageCount: StateFlow<Int> = combine(userCloudProfile, _localMonthlyAiRuns) { profile, localRuns ->
        profile?.monthlyAiTranscriptions ?: localRuns
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _localMonthlyAiRuns.value)

    private val _stageAppearanceSettings = MutableStateFlow(loadStageAppearanceSettings())
    val stageAppearanceSettings: StateFlow<StageAppearanceSettings> = _stageAppearanceSettings.asStateFlow()

    private val _separatedStems = MutableStateFlow<List<SeparatedStemResult>>(emptyList())
    val separatedStems: StateFlow<List<SeparatedStemResult>> = _separatedStems.asStateFlow()

    private val _isSeparatingStems = MutableStateFlow(false)
    val isSeparatingStems: StateFlow<Boolean> = _isSeparatingStems.asStateFlow()

    private val _playingStemType = MutableStateFlow<StemType?>(null)
    val playingStemType: StateFlow<StemType?> = _playingStemType.asStateFlow()

    private val _omrBackendUrl = MutableStateFlow(localAiEngine.getOmrBackendUrl())
    val omrBackendUrl: StateFlow<String> = _omrBackendUrl.asStateFlow()

    private val _engineStatuses = MutableStateFlow<List<com.example.music.omr.EngineHealthInfo>>(emptyList())
    val engineStatuses: StateFlow<List<com.example.music.omr.EngineHealthInfo>> = _engineStatuses.asStateFlow()

    private val _lastConsensusResult = MutableStateFlow<com.example.music.omr.MultiEngineConsensusResult?>(null)
    val lastConsensusResult: StateFlow<com.example.music.omr.MultiEngineConsensusResult?> = _lastConsensusResult.asStateFlow()

    // Tracks noteIds explicitly resolved (confirmed, corrected, or deleted) by the user so stale flags do not repeat.
    private val _resolvedIssueNoteIds = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    val uncertainIssues: StateFlow<List<VerificationIssue>> = combine(
        _activeContent,
        _lastConsensusResult,
        _resolvedIssueNoteIds
    ) { content, consensus, resolvedMap ->
        if (content is LoadedScoreContent.Notation) {
            val resolvedIds = resolvedMap[content.score.id].orEmpty()
            val base = localAiEngine.listUncertainNotes(content.score)
                .filterNot { it.noteId != null && it.noteId in resolvedIds && it.issueType != "Duplicate Note" && it.issueType != "Accidental Mismatch" }
            val consensusExtra = if (consensus?.verifiedScore?.id == content.score.id) {
                consensus.verificationIssues.filter {
                    it.issueType.startsWith("Engine Disagreement:") && (it.noteId == null || it.noteId !in resolvedIds)
                }
            } else {
                emptyList()
            }
            (base + consensusExtra).distinctBy { "${it.measureNumber}_${it.issueType}_${it.noteId}" }
        } else {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun refreshOmrEngineStatuses() {
        viewModelScope.launch {
            _engineStatuses.value = localAiEngine.fetchOmrEngineStatuses()
        }
    }

    fun updateOmrBackendUrl(rawUrl: String) {
        runCatching {
            localAiEngine.setOmrBackendUrl(rawUrl)
            _omrBackendUrl.value = localAiEngine.getOmrBackendUrl()
            _statusMessage.value = if (_omrBackendUrl.value.isBlank()) {
                "Using on-device Score Reader only."
            } else {
                "Saved self-hosted OMR server: ${_omrBackendUrl.value}"
            }
            refreshOmrEngineStatuses()
        }.onFailure { err ->
            _statusMessage.value = err.message ?: "Invalid server URL."
        }
    }

    private var lastMediaUriForRetry: Uri? = null
    private var transcriptionJob: Job? = null
    private var sheetConversionJob: Job? = null
    private var stemSeparationJob: Job? = null

    private val _onlineCatalog = MutableStateFlow(
        OnlineCatalogState(items = onlineRepository.getReadyCatalog())
    )
    val onlineCatalog: StateFlow<OnlineCatalogState> = _onlineCatalog.asStateFlow()

    private var previewPlayer: MediaPlayer? = null
    private var stemPlayer: MediaPlayer? = null

    init {
        sampleBank.startLoadingAsync(viewModelScope)
        midiInputController.start()
        viewModelScope.launch {
            repository.ensureSeeded()
            val initialList = repository.allScores.first()
            val defaultScore = initialList.firstOrNull()
            if (defaultScore != null && _activeContent.value == null) {
                openScore(defaultScore.id)
            }
        }
        refreshOnlineCatalog()
        viewModelScope.launch {
            val u = Firebase.auth.currentUser
            if (u != null) {
                _authUid.value = u.uid
                _authSession.value = currentFirebaseSessionState()
                cloudRepository.ensureUserProfile(
                    email = u.email.orEmpty(),
                    displayName = u.displayName.orEmpty(),
                    guiMode = _guiMode.value.name,
                    handSkin = _handSkinPreset.value.name
                )
            }
        }
    }

    private fun currentFirebaseSessionState(): AuthSessionState {
        val u = Firebase.auth.currentUser ?: return AuthSessionState.Guest
        return AuthSessionState.SignedIn(
            uid = u.uid,
            email = u.email.orEmpty(),
            displayName = u.displayName?.takeIf { it.isNotBlank() } ?: u.email?.substringBefore('@') ?: "Pianist",
            photoUrl = u.photoUrl?.toString()
        )
    }

    private fun loadStageAppearanceSettings(): StageAppearanceSettings {
        val adapt = runCatching {
            ThemeAdaptationMode.valueOf(
                studioPrefs.getString("theme_adaptation_mode", ThemeAdaptationMode.LIGHT.name) ?: ThemeAdaptationMode.LIGHT.name
            )
        }.getOrDefault(ThemeAdaptationMode.LIGHT)
        val preset = runCatching {
            StageBackgroundPreset.valueOf(
                studioPrefs.getString("stage_bg_preset", StageBackgroundPreset.NONE.name) ?: StageBackgroundPreset.NONE.name
            )
        }.getOrDefault(StageBackgroundPreset.NONE)
        val particleStyle = runCatching {
            ParticleStyle.valueOf(
                studioPrefs.getString("stage_particle_style", ParticleStyle.GOLD_DUST.name) ?: ParticleStyle.GOLD_DUST.name
            )
        }.getOrDefault(ParticleStyle.GOLD_DUST)
        return StageAppearanceSettings(
            themeAdaptationMode = adapt,
            waterfallRequireLandscape = studioPrefs.getBoolean("waterfall_require_landscape", false),
            backgroundPreset = preset,
            customBackgroundUri = studioPrefs.getString("stage_custom_bg_uri", null),
            backgroundBlurDp = studioPrefs.getFloat("stage_bg_blur_dp", 8f),
            backgroundClarity = studioPrefs.getFloat("stage_bg_clarity", 0.72f),
            particlesEnabled = studioPrefs.getBoolean("stage_particles_enabled", false),
            particleStyle = particleStyle
        )
    }

    fun updateStageAppearance(settings: StageAppearanceSettings) {
        _stageAppearanceSettings.value = settings
        studioPrefs.edit()
            .putString("theme_adaptation_mode", settings.themeAdaptationMode.name)
            .putBoolean("waterfall_require_landscape", settings.waterfallRequireLandscape)
            .putString("stage_bg_preset", settings.backgroundPreset.name)
            .putString("stage_custom_bg_uri", settings.customBackgroundUri)
            .putFloat("stage_bg_blur_dp", settings.backgroundBlurDp)
            .putFloat("stage_bg_clarity", settings.backgroundClarity)
            .putBoolean("stage_particles_enabled", settings.particlesEnabled)
            .putString("stage_particle_style", settings.particleStyle.name)
            .apply()
    }

    fun setCustomStageBackgroundUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val app = getApplication<Application>()
                val dest = File(app.filesDir, "stage_backdrop.jpg")
                app.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Cannot read selected image")
                val localUri = Uri.fromFile(dest).toString()
                updateStageAppearance(
                    _stageAppearanceSettings.value.copy(
                        backgroundPreset = StageBackgroundPreset.CUSTOM_PHOTO,
                        customBackgroundUri = localUri
                    )
                )
                _statusMessage.value = "Updated custom stage background."
            }.onFailure {
                _statusMessage.value = "Could not load custom background image: ${it.message}"
            }
        }
    }

    fun attemptSilentSignInIfNeeded(context: Context) {
        if (Firebase.auth.currentUser != null || studioPrefs.getBoolean("guest_mode_selected", false)) return
        viewModelScope.launch {
            val res = GoogleAuthHelper.attemptSilentGoogleSignIn(context).getOrNull()
            val u = res?.user ?: Firebase.auth.currentUser
            if (u != null) {
                _authUid.value = u.uid
                _authSession.value = currentFirebaseSessionState()
                cloudRepository.ensureUserProfile(
                    email = u.email.orEmpty(),
                    displayName = u.displayName.orEmpty(),
                    guiMode = _guiMode.value.name,
                    handSkin = _handSkinPreset.value.name
                )
            }
        }
    }

    fun signInWithGoogle(context: Context) {
        if (_authBusy.value) return
        viewModelScope.launch {
            _authBusy.value = true
            try {
                val res = GoogleAuthHelper.signInWithGoogle(context)
                res.onSuccess {
                    studioPrefs.edit().putBoolean("guest_mode_selected", false).apply()
                    val u = Firebase.auth.currentUser
                    _authUid.value = u?.uid
                    _authSession.value = currentFirebaseSessionState()
                    if (u != null) {
                        cloudRepository.ensureUserProfile(
                            email = u.email.orEmpty(),
                            displayName = u.displayName.orEmpty(),
                            guiMode = _guiMode.value.name,
                            handSkin = _handSkinPreset.value.name
                        )
                    }
                    _statusMessage.value = "Signed in as ${u?.displayName ?: u?.email ?: "Google Pianist"}."
                }.onFailure { err ->
                    _statusMessage.value = err.message ?: "Google Sign-In could not be completed."
                }
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun continueAsGuest() {
        studioPrefs.edit().putBoolean("guest_mode_selected", true).apply()
        _statusMessage.value = "Guest mode active · Local studio features ready."
    }

    fun signOut(context: Context) {
        if (_authBusy.value) return
        viewModelScope.launch {
            _authBusy.value = true
            try {
                GoogleAuthHelper.signOut(context)
                studioPrefs.edit().putBoolean("guest_mode_selected", true).apply()
                _authUid.value = null
                _authSession.value = AuthSessionState.Guest
                _statusMessage.value = "Signed out · Switched to Guest mode."
            } finally {
                _authBusy.value = false
            }
        }
    }

    fun selectSubscriptionTier(tier: SubscriptionTier) {
        viewModelScope.launch {
            if (_authUid.value != null) {
                val res = cloudRepository.updateSubscriptionTier(tier)
                res.onSuccess {
                    _localTier.value = tier
                    studioPrefs.edit().putString("local_subscription_tier", tier.code).apply()
                    _statusMessage.value = "${tier.displayName} plan active (${tier.aiQuotaLabel})."
                }.onFailure { err ->
                    val isDenied = err.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true
                    _statusMessage.value = if (isDenied) {
                        "Signed-in plan upgrades require verified billing or an Owner/Admin grant."
                    } else {
                        err.message ?: "Could not update subscription tier."
                    }
                }
            } else {
                _localTier.value = tier
                studioPrefs.edit().putString("local_subscription_tier", tier.code).apply()
                _statusMessage.value = "Guest preview: ${tier.displayName} (${tier.aiQuotaLabel})."
            }
        }
    }

    fun syncActiveScoreToCloud() {
        val notation = _activeContent.value as? LoadedScoreContent.Notation ?: run {
            _statusMessage.value = "Open a notation score before backing up to cloud."
            return
        }
        viewModelScope.launch {
            val res = cloudRepository.syncScoreToCloud(notation.score)
            res.onSuccess {
                _statusMessage.value = "Backed up \"${notation.score.title}\" to Cloud Vault."
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "Cloud backup failed."
            }
        }
    }

    fun openCloudScore(cloudScore: UserCloudScore, onOpened: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching {
                val parsed = MusicXmlParser.parseXmlString(
                    xml = cloudScore.musicXmlContent,
                    fallbackTitle = cloudScore.title,
                    scoreId = cloudScore.scoreId.ifBlank { "cloud_${cloudScore.id}" }
                )
                val entity = repository.saveEditedScore(parsed)
                _activeContent.value = LoadedScoreContent.Notation(parsed, entity)
                playbackEngine.loadScore(parsed)
                onOpened()
            }.onFailure {
                _statusMessage.value = "Could not load cloud score: ${it.message}"
            }
        }
    }

    private fun recordAiTranscriptionUsage() {
        val next = _localMonthlyAiRuns.value + 1
        _localMonthlyAiRuns.value = next
        studioPrefs.edit().putInt("local_monthly_ai_runs", next).apply()
        viewModelScope.launch {
            if (_authUid.value != null) {
                cloudRepository.incrementMonthlyTranscriptions()
            }
        }
    }

    fun setGuiMode(mode: AppGuiMode) {
        _guiMode.value = mode
        studioPrefs.edit().putString("app_gui_mode", mode.name).apply()
        viewModelScope.launch {
            if (_authUid.value != null) {
                cloudRepository.updateAppearanceSync(mode.name, _handSkinPreset.value.name)
            }
        }
    }

    fun setHandSkinPreset(preset: HandSkinPreset) {
        _handSkinPreset.value = preset
        studioPrefs.edit().putString("hand_skin_preset", preset.name).apply()
        viewModelScope.launch {
            if (_authUid.value != null) {
                cloudRepository.updateAppearanceSync(_guiMode.value.name, preset.name)
            }
        }
    }

    fun retrySampleDownload() {
        sampleBank.retryLoading(viewModelScope)
    }

    fun onAppResume() {
        playbackEngine.ensureAudioActive()
    }

    fun onAppPause() {
        playbackEngine.releaseAllExternalMidiNotes()
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun postStatusMessage(message: String) {
        _statusMessage.value = message
    }

    fun hasSeenUserGuide(): Boolean = studioPrefs.getBoolean("has_seen_user_guide", false)

    fun markUserGuideSeen() {
        studioPrefs.edit().putBoolean("has_seen_user_guide", true).apply()
    }

    fun updateSearch(query: String) {
        _filterState.update { it.copy(query = query) }
    }

    fun updateGenre(genre: String) {
        _filterState.update { it.copy(selectedGenre = genre) }
    }

    fun updateDifficulty(difficulty: String) {
        _filterState.update { it.copy(selectedDifficulty = difficulty) }
    }

    fun updateCollectionTab(tab: LibraryCollectionTab) {
        _filterState.update { it.copy(collectionTab = tab) }
    }

    fun toggleFavorite(entity: ScoreEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(entity.id, entity.isFavorite)
        }
    }

    fun deletePersonalScore(entity: ScoreEntity) {
        viewModelScope.launch {
            val activeId = when (val c = _activeContent.value) {
                is LoadedScoreContent.Notation -> c.entity.id
                is LoadedScoreContent.PdfReference -> c.entity.id
                is LoadedScoreContent.ImageReference -> c.entity.id
                null -> null
            }
            if (activeId == entity.id) {
                playbackEngine.pause()
                _activeContent.value = null
            }
            repository.deletePersonalScore(entity.id)
            _statusMessage.value = "Removed \"${entity.title}\" from personal library."
        }
    }

    fun openScore(scoreId: String, onLoaded: (() -> Unit)? = null) {
        viewModelScope.launch {
            _isLoadingScore.value = true
            try {
                val loaded = repository.loadScore(scoreId)
                _activeContent.value = loaded
                if (loaded is LoadedScoreContent.Notation) {
                    playbackEngine.loadScore(loaded.score)
                } else {
                    playbackEngine.pause()
                }
                onLoaded?.invoke()
            } catch (e: Exception) {
                _statusMessage.value = "Could not open score: ${e.message ?: "Unknown error"}"
            } finally {
                _isLoadingScore.value = false
            }
        }
    }

    fun createNewBlankScore(title: String, onCreated: () -> Unit) {
        viewModelScope.launch {
            try {
                val entity = repository.createBlankScore(title.ifBlank { "Untitled Composition" })
                openScore(entity.id) {
                    onCreated()
                }
            } catch (e: Exception) {
                _statusMessage.value = "Failed to create score: ${e.message}"
            }
        }
    }

    fun importScoreFile(uri: Uri, onImported: () -> Unit) {
        viewModelScope.launch {
            _isLoadingScore.value = true
            try {
                val entity = repository.importDocumentFromUri(uri)
                _statusMessage.value = when (entity.sourceFormat) {
                    ScoreFormat.PDF_REFERENCE.name, ScoreFormat.IMAGE_REFERENCE.name ->
                        "Đã nhập \"${entity.title}\" — đang chuyển AI sang Waterfall, Sheet & Bàn tay..."
                    else -> "Đã nhập \"${entity.title}\" (sẵn sàng Sheet, Waterfall & Bàn tay)"
                }
                openScore(entity.id) {
                    onImported()
                }
                if (entity.sourceFormat == ScoreFormat.PDF_REFERENCE.name ||
                    entity.sourceFormat == ScoreFormat.IMAGE_REFERENCE.name
                ) {
                    convertEntityToNotation(entity)
                }
            } catch (e: Exception) {
                _statusMessage.value = e.message ?: "Unable to import selected file."
            } finally {
                _isLoadingScore.value = false
            }
        }
    }

    fun refreshOnlineCatalog() {
        if (_onlineCatalog.value.isLoading) return
        viewModelScope.launch {
            _onlineCatalog.update { it.copy(isLoading = true, error = null) }
            try {
                val live = onlineRepository.fetchLiveCatalog()
                _onlineCatalog.update {
                    it.copy(isLoading = false, items = live, error = null)
                }
            } catch (e: Exception) {
                _onlineCatalog.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Unable to fetch online sheet index"
                    )
                }
            }
        }
    }

    fun downloadAndImportOnlineItem(item: OnlineSheetItem, onImported: () -> Unit) {
        viewModelScope.launch {
            _onlineCatalog.update { it.copy(downloadingId = item.id, error = null) }
            try {
                val (bytes, fileName) = onlineRepository.downloadItemBytes(item, getApplication())
                val entity = repository.importDownloadedBytes(
                    bytes = bytes,
                    fileName = fileName,
                    customTitle = item.title,
                    customComposer = item.composer,
                    customGenre = item.genre
                )
                _statusMessage.value = "Đã thêm \"${entity.title}\" (sẵn sàng chơi ngay)"
                openScore(entity.id) {
                    onImported()
                }
            } catch (e: Exception) {
                _statusMessage.value = "Download failed: ${e.message ?: "Network error"}"
            } finally {
                _onlineCatalog.update { it.copy(downloadingId = null) }
            }
        }
    }

    fun importFromInternetUrl(
        url: String,
        customTitle: String,
        customComposer: String,
        customGenre: String,
        onImported: () -> Unit
    ) {
        viewModelScope.launch {
            _isLoadingScore.value = true
            try {
                val (bytes, fileName) = onlineRepository.downloadCustomUrlBytes(url)
                val entity = repository.importDownloadedBytes(
                    bytes = bytes,
                    fileName = fileName,
                    customTitle = customTitle,
                    customComposer = customComposer,
                    customGenre = customGenre
                )
                _statusMessage.value = "Đã tải \"${entity.title}\" vào thư viện"
                openScore(entity.id) {
                    onImported()
                }
                if (entity.sourceFormat == ScoreFormat.PDF_REFERENCE.name ||
                    entity.sourceFormat == ScoreFormat.IMAGE_REFERENCE.name
                ) {
                    convertEntityToNotation(entity)
                }
            } catch (e: Exception) {
                _statusMessage.value = "URL download failed: ${e.message ?: "Invalid or unreachable file"}"
            } finally {
                _isLoadingScore.value = false
            }
        }
    }

    fun setEngineMode(mode: TranscriptionEngineMode) {
        _engineMode.value = mode
    }

    fun convertActiveReferenceToNotation() {
        val entity = when (val c = _activeContent.value) {
            is LoadedScoreContent.PdfReference -> c.entity
            is LoadedScoreContent.ImageReference -> c.entity
            else -> return
        }
        convertEntityToNotation(entity, mode = _engineMode.value)
    }

    fun convertActiveReferenceOffline() {
        _engineMode.value = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI
        val entity = when (val c = _activeContent.value) {
            is LoadedScoreContent.PdfReference -> c.entity
            is LoadedScoreContent.ImageReference -> c.entity
            else -> return
        }
        convertEntityToNotation(entity, mode = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI)
    }

    fun cancelSheetConversion() {
        sheetConversionJob?.cancel()
        sheetConversionJob = null
        _sheetConversionState.value = SheetConversionUiState.Idle
    }

    private fun convertEntityToNotation(
        entity: ScoreEntity,
        mode: TranscriptionEngineMode = _engineMode.value
    ) {
        val isPdf = entity.sourceFormat == ScoreFormat.PDF_REFERENCE.name
        val isImage = entity.sourceFormat == ScoreFormat.IMAGE_REFERENCE.name
        if (!isPdf && !isImage) return

        val file = File(entity.storagePath)
        if (!file.exists()) {
            _sheetConversionState.value = SheetConversionUiState.Error(
                entityId = entity.id,
                title = entity.title,
                message = "Không tìm thấy tệp bản nhạc trên máy."
            )
            return
        }

        sheetConversionJob?.cancel()
        sheetConversionJob = viewModelScope.launch {
            val initialDetail = if (isPdf) {
                "Đang quét khuông nhạc PDF trực tiếp trên máy (On-Device OMR)..."
            } else {
                "Đang quét nốt nhạc từ ảnh trực tiếp trên máy (On-Device OMR)..."
            }
            _sheetConversionState.value = SheetConversionUiState.Converting(
                entityId = entity.id,
                title = entity.title,
                detail = initialDetail,
                streamedChars = 0
            )
            try {
                val (scoreDoc, report, consensus) = localAiEngine.transcribeSheetMultiEngine(
                    file = file,
                    title = entity.title,
                    isPdf = isPdf
                ) { stageDetail, pct ->
                    val current = _sheetConversionState.value
                    if (current is SheetConversionUiState.Converting && current.entityId == entity.id) {
                        _sheetConversionState.value = current.copy(
                            detail = stageDetail,
                            streamedChars = pct
                        )
                    }
                }
                val finalDoc = scoreDoc.copy(
                    id = entity.id,
                    title = entity.title.ifBlank { scoreDoc.title },
                    composer = entity.composer.takeIf {
                        it.isNotBlank() && it != "PDF Sheet Music" && it != "Image Sheet"
                    } ?: scoreDoc.composer
                )
                _lastConsensusResult.value = consensus.copy(verifiedScore = finalDoc)
                val updatedEntity = repository.saveConvertedScoreForEntity(entity.id, finalDoc)
                val currentActiveId = when (val c = _activeContent.value) {
                    is LoadedScoreContent.PdfReference -> c.entity.id
                    is LoadedScoreContent.ImageReference -> c.entity.id
                    is LoadedScoreContent.Notation -> c.entity.id
                    null -> null
                }
                if (currentActiveId == entity.id) {
                    _activeContent.value = LoadedScoreContent.Notation(finalDoc, updatedEntity)
                    playbackEngine.loadScore(finalDoc)
                }
                _sheetConversionState.value = SheetConversionUiState.Idle
                val okEngines = consensus.perEngineResults.count { it.status == com.example.music.omr.EngineRunStatus.OK }
                _statusMessage.value =
                    "Đã chuyển \"${finalDoc.title}\" ($okEngines/3 engine · ${report.confidencePercent}% verified · ${report.measureCount} ô nhịp)!"
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                _sheetConversionState.value = SheetConversionUiState.Error(
                    entityId = entity.id,
                    title = entity.title,
                    message = "Xử lý PDF/ảnh quá thời gian. Hãy thử lại."
                )
            } catch (e: Exception) {
                Log.e("PianoStudioViewModel", "Sheet OMR conversion failed", e)
                _sheetConversionState.value = SheetConversionUiState.Error(
                    entityId = entity.id,
                    title = entity.title,
                    message = e.localizedMessage ?: "Không thể chuyển PDF/ảnh sang nốt nhạc."
                )
            }
        }
    }

    fun exportActiveScoreAsMusicXml(uri: Uri) {
        val current = _activeContent.value
        if (current !is LoadedScoreContent.Notation) {
            _statusMessage.value = "MusicXML export requires an editable notation score."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val xml = MusicXmlSerializer.serialize(current.score)
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(xml.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open destination stream")
                _statusMessage.value = "Exported MusicXML: ${current.score.title}"
            } catch (e: Exception) {
                _statusMessage.value = "MusicXML export failed: ${e.message}"
            }
        }
    }

    fun exportActiveScoreAsMidi(uri: Uri) {
        val current = _activeContent.value
        if (current !is LoadedScoreContent.Notation) {
            _statusMessage.value = "MIDI export requires a notation score."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val midiBytes = MidiCodec.encodeToMidi(current.score)
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(midiBytes)
                } ?: error("Cannot open destination stream")
                _statusMessage.value = "Exported MIDI: ${current.score.title}"
            } catch (e: Exception) {
                _statusMessage.value = "MIDI export failed: ${e.message}"
            }
        }
    }

    fun exportActiveScoreAsPdf(uri: Uri) {
        val current = _activeContent.value
        if (current !is LoadedScoreContent.Notation) {
            _statusMessage.value = "PDF export requires a notation score."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pdfBytes = repository.exportScoreToPdfBytes(current.score)
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pdfBytes)
                } ?: error("Cannot open destination stream")
                _statusMessage.value = "Exported PDF: ${current.score.title}"
            } catch (e: Exception) {
                _statusMessage.value = "PDF export failed: ${e.message}"
            }
        }
    }

    // --- Score Studio Notation Editing Operations ---

    private fun updateActiveNotation(transform: (ScoreDocument) -> ScoreDocument) {
        val current = _activeContent.value as? LoadedScoreContent.Notation ?: return
        val wasPlaying = playbackState.value.isPlaying
        if (wasPlaying) playbackEngine.pause()

        val updatedDoc = transform(current.score)
        _activeContent.value = current.copy(score = updatedDoc)
        playbackEngine.loadScore(updatedDoc)
        viewModelScope.launch {
            runCatching { repository.saveEditedScore(updatedDoc) }
        }
    }

    fun updateScoreSettings(title: String, composer: String, tempoBpm: Int, fifths: Int, timeBeats: Int, timeType: Int) {
        updateActiveNotation { doc ->
            doc.copy(
                title = title.ifBlank { doc.title },
                composer = composer.ifBlank { doc.composer },
                tempoBpm = tempoBpm.coerceIn(30, 260),
                keySignature = doc.keySignature.copy(fifths = fifths.coerceIn(-7, 7)),
                timeSignature = TimeSignature(timeBeats.coerceIn(1, 12), timeType)
            )
        }
    }

    fun addNoteToMeasure(
        measureIndex: Int,
        hand: Hand,
        pitch: Pitch?,
        noteType: NoteType,
        startBeatInMeasure: Double,
        accidental: Accidental = Accidental.NONE,
        dotted: Boolean = false
    ) {
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            val dur = if (dotted) noteType.baseBeats * 1.5 else noteType.baseBeats
            val newNote = ScoreNote(
                id = "${doc.id}_edit_${UUID.randomUUID().toString().take(6)}",
                pitch = pitch,
                isRest = pitch == null,
                hand = hand,
                staff = if (hand == Hand.RIGHT) 1 else 2,
                voice = if (hand == Hand.RIGHT) 1 else 2,
                startBeatInMeasure = snapBeat(startBeatInMeasure),
                durationBeats = dur,
                noteType = noteType,
                dotted = dotted,
                accidental = accidental
            )
            // Replace rest at exact same beat/hand if present
            val cleaned = m.notes.filterNot {
                it.isRest && it.hand == hand && kotlin.math.abs(it.startBeatInMeasure - newNote.startBeatInMeasure) < 0.05
            }
            val updatedNotes = (cleaned + newNote).sortedWith(
                compareBy({ it.startBeatInMeasure }, { it.staff }, { -(it.pitch?.midiNumber ?: 0) })
            )
            measures[measureIndex] = m.copy(notes = updatedNotes)
            doc.copy(measures = measures)
        }
    }

    fun deleteNoteFromMeasure(measureIndex: Int, noteId: String) {
        val currentDoc = (_activeContent.value as? LoadedScoreContent.Notation)?.score
        if (currentDoc != null) {
            markNoteIssueResolved(currentDoc.id, noteId)
        }
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            measures[measureIndex] = m.copy(notes = m.notes.filterNot { it.id == noteId })
            doc.copy(measures = measures)
        }
    }

    fun getOriginalSourceFile(scoreId: String): Pair<File, Boolean>? {
        return repository.getOriginalSourceForScore(scoreId)
    }

    fun transposeNoteInMeasure(measureIndex: Int, noteId: String, semitones: Int) {
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            val effectiveKey = m.keySignature ?: doc.keySignature
            val updated = m.notes.map { n ->
                if (n.id == noteId && n.pitch != null) {
                    val newMidi = (n.pitch.midiNumber + semitones).coerceIn(21, 108)
                    val newPitch = Pitch.fromMidi(newMidi, preferFlat = effectiveKey.fifths < 0)
                    val keyAlter = effectiveKey.keyAlterForStep(newPitch.step)
                    val acc = if (newPitch.alter != keyAlter) {
                        when (newPitch.alter) {
                            1 -> Accidental.SHARP
                            -1 -> Accidental.FLAT
                            0 -> Accidental.NATURAL
                            else -> Accidental.NONE
                        }
                    } else Accidental.NONE
                    n.copy(
                        pitch = newPitch,
                        accidental = acc,
                        isUncertain = false,
                        confidence = 1.0f,
                        userVerified = true
                    )
                } else n
            }
            measures[measureIndex] = m.copy(notes = updated)
            doc.copy(measures = measures)
        }
        (_activeContent.value as? LoadedScoreContent.Notation)?.score?.id?.let { scoreId ->
            markNoteIssueResolved(scoreId, noteId)
        }
    }

    fun appendMeasure() {
        updateActiveNotation { doc ->
            val nextNum = (doc.measures.lastOrNull()?.number ?: 0) + 1
            val beatDur = doc.timeSignature.measureQuarterBeats
            val newMeasure = ScoreMeasure(
                number = nextNum,
                notes = listOf(
                    ScoreNote(
                        id = "${doc.id}_m${nextNum}_r_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.RIGHT,
                        staff = 1,
                        voice = 1,
                        startBeatInMeasure = 0.0,
                        durationBeats = beatDur,
                        noteType = NoteType.WHOLE
                    ),
                    ScoreNote(
                        id = "${doc.id}_m${nextNum}_l_rest",
                        pitch = null,
                        isRest = true,
                        hand = Hand.LEFT,
                        staff = 2,
                        voice = 2,
                        startBeatInMeasure = 0.0,
                        durationBeats = beatDur,
                        noteType = NoteType.WHOLE
                    )
                )
            )
            doc.copy(measures = doc.measures + newMeasure)
        }
    }

    fun removeLastMeasure() {
        updateActiveNotation { doc ->
            if (doc.measures.size <= 1) return@updateActiveNotation doc
            doc.copy(measures = doc.measures.dropLast(1))
        }
    }

    fun toggleMeasureRepeatStart(measureIndex: Int) {
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            measures[measureIndex] = m.copy(repeatStart = !m.repeatStart)
            doc.copy(measures = measures)
        }
    }

    fun toggleMeasureRepeatEnd(measureIndex: Int) {
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            measures[measureIndex] = m.copy(repeatEnd = !m.repeatEnd)
            doc.copy(measures = measures)
        }
    }

    fun cycleMeasureVolta(measureIndex: Int) {
        updateActiveNotation { doc ->
            val measures = doc.measures.toMutableList()
            val m = measures.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            val nextEndings = when {
                m.endingNumbers.isEmpty() -> listOf(1)
                m.endingNumbers == listOf(1) -> listOf(2)
                else -> emptyList()
            }
            measures[measureIndex] = m.copy(
                endingNumbers = nextEndings,
                endingStop = nextEndings.isNotEmpty()
            )
            doc.copy(measures = measures)
        }
    }

    fun stampPedalOnMeasure(
        measureIndex: Int,
        beatInMeasure: Double,
        pedalType: PedalType,
        isDown: Boolean
    ) {
        updateActiveNotation { doc ->
            val tl = doc.measureTimelines.getOrNull(measureIndex) ?: return@updateActiveNotation doc
            val beatGlobal = snapBeat(tl.startBeatGlobal + beatInMeasure.coerceIn(0.0, tl.durationBeats))
            val existing = doc.pedalEvents.filterNot {
                it.pedalType == pedalType && kotlin.math.abs(it.beatGlobal - beatGlobal) < 0.12
            }
            val updated = (existing + PedalEvent(beatGlobal = beatGlobal, isDown = isDown, pedalType = pedalType))
                .sortedWith(compareBy({ it.beatGlobal }, { if (it.isDown) 1 else 0 }))
            doc.copy(pedalEvents = updated)
        }
    }

    fun applyFullPedalToWholeScore() {
        val current = _activeContent.value as? LoadedScoreContent.Notation ?: return
        val newEnabled = !playbackState.value.fullPedalPiece
        playbackEngine.setFullPedalPiece(newEnabled)
        if (newEnabled) {
            val endBeat = (current.score.totalBeats - 0.25).coerceAtLeast(1.0)
            val hasFullMark = current.score.pedalEvents.any {
                it.pedalType == PedalType.SUSTAIN && it.isDown && it.beatGlobal <= 0.1
            }
            if (!hasFullMark) {
                updateActiveNotation { doc ->
                    val cleaned = doc.pedalEvents.filterNot { it.pedalType == PedalType.SUSTAIN }
                    doc.copy(
                        pedalEvents = (cleaned + listOf(
                            PedalEvent(0.0, isDown = true, pedalType = PedalType.SUSTAIN),
                            PedalEvent(endBeat, isDown = false, pedalType = PedalType.SUSTAIN)
                        )).sortedBy { it.beatGlobal }
                    )
                }
            }
            _statusMessage.value = "Full Pedal nguyên bài: BẬT (Ped. → *)"
        } else {
            _statusMessage.value = "Full Pedal nguyên bài: TẮT"
        }
    }

    fun clearPedalsFromScore() {
        playbackEngine.setFullPedalPiece(false)
        updateActiveNotation { doc ->
            doc.copy(pedalEvents = emptyList())
        }
        _statusMessage.value = "Cleared pedal markings from score"
    }

    // --- AI Music Lab Local Audio Inspection ---

    fun importAudioForInspection(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val name = resolveUriDisplayName(uri) ?: "audio_track"
                var durationMs = 0L
                var sampleRate = 44100
                var channels = 2
                val mime = app.contentResolver.getType(uri) ?: "audio/*"

                val retriever = MediaMetadataRetriever()
                runCatching {
                    retriever.setDataSource(app, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                }
                runCatching { retriever.release() }

                val extractor = MediaExtractor()
                runCatching {
                    extractor.setDataSource(app, uri, null)
                    if (extractor.trackCount > 0) {
                        val fmt = extractor.getTrackFormat(0)
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
                runCatching { extractor.release() }

                stopAudioPreview()
                _audioImportInfo.value = AudioImportInfo(
                    uri = uri,
                    fileName = name,
                    durationMs = durationMs,
                    sampleRateHz = sampleRate,
                    channelCount = channels,
                    mimeType = mime,
                    isPlayingPreview = false
                )
            } catch (e: Exception) {
                _statusMessage.value = "Failed to inspect audio file: ${e.message}"
            }
        }
    }

    fun toggleAudioPreview() {
        val info = _audioImportInfo.value ?: return
        if (info.isPlayingPreview) {
            stopAudioPreview()
        } else {
            runCatching {
                previewPlayer?.release()
                previewPlayer = MediaPlayer().apply {
                    setDataSource(getApplication(), info.uri)
                    setOnCompletionListener {
                        _audioImportInfo.update { it?.copy(isPlayingPreview = false) }
                    }
                    setOnErrorListener { mp, _, _ ->
                        runCatching { mp.release() }
                        previewPlayer = null
                        _audioImportInfo.update { it?.copy(isPlayingPreview = false) }
                        true
                    }
                    prepare()
                    start()
                }
                _audioImportInfo.value = info.copy(isPlayingPreview = true)
            }.onFailure {
                runCatching { previewPlayer?.release() }
                previewPlayer = null
                _statusMessage.value = "Audio preview failed: ${it.message}"
            }
        }
    }

    fun stopAudioPreview() {
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        _audioImportInfo.update { it?.copy(isPlayingPreview = false) }
    }

    // --- Studio On-Device AI Video, Audio & Score Intelligence ---

    fun applyAiFingeringToActiveScore() {
        val current = _activeContent.value as? LoadedScoreContent.Notation
        if (current == null) {
            _statusMessage.value = "Open a notation score first to run AI Fingering."
            return
        }
        viewModelScope.launch {
            val enhanced = withContext(Dispatchers.Default) {
                localAiEngine.applySmartFingering(current.score)
            }
            val updatedEntity = repository.saveEditedScore(enhanced)
            _activeContent.value = LoadedScoreContent.Notation(enhanced, updatedEntity)
            playbackEngine.loadScore(enhanced)
            val report = withContext(Dispatchers.Default) { localAiEngine.analyzeScore(enhanced) }
            _transcriptionState.value = AiTranscriptionUiState.Success(report, enhanced)
            _statusMessage.value = "Applied Conservatory AI Fingerings (1–5) to \"${enhanced.title}\"."
        }
    }

    fun applyAiSmartPedalToActiveScore() {
        val current = _activeContent.value as? LoadedScoreContent.Notation
        if (current == null) {
            _statusMessage.value = "Open a notation score first to run AI Smart Pedal."
            return
        }
        viewModelScope.launch {
            val enhanced = withContext(Dispatchers.Default) {
                localAiEngine.applySmartPedaling(current.score)
            }
            val updatedEntity = repository.saveEditedScore(enhanced)
            _activeContent.value = LoadedScoreContent.Notation(enhanced, updatedEntity)
            playbackEngine.loadScore(enhanced)
            val report = withContext(Dispatchers.Default) { localAiEngine.analyzeScore(enhanced) }
            _transcriptionState.value = AiTranscriptionUiState.Success(report, enhanced)
            _statusMessage.value = "Generated ${enhanced.pedalEvents.size} harmonic sustain pedal events."
        }
    }

    fun analyzeActiveScoreWithAi() {
        val current = _activeContent.value as? LoadedScoreContent.Notation
        if (current == null) {
            _statusMessage.value = "Open a notation score first to analyze harmony & difficulty."
            return
        }
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                localAiEngine.analyzeScore(current.score)
            }
            _transcriptionState.value = AiTranscriptionUiState.Success(report, current.score)
            _statusMessage.value = "Analyzed \"${current.score.title}\": ${report.detectedKey}, ${report.difficultyEstimate}."
        }
    }

    fun handleIncomingShareIntent(uri: Uri) {
        val displayName = resolveUriDisplayName(uri) ?: "Shared Media"
        _pendingSharedMedia.value = uri to displayName
        transcribeMediaUri(uri)
    }

    fun clearTranscriptionState() {
        transcriptionJob?.cancel()
        transcriptionJob = null
        _transcriptionState.value = AiTranscriptionUiState.Idle
        _pendingSharedMedia.value = null
    }

    fun transcribeLastMediaOffline() {
        val uri = lastMediaUriForRetry ?: _audioImportInfo.value?.uri ?: return
        _engineMode.value = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI
        transcribeMediaUri(uri, mode = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI)
    }

    fun transcribeMediaUri(
        uri: Uri,
        mode: TranscriptionEngineMode = _engineMode.value
    ) {
        lastMediaUriForRetry = uri
        transcriptionJob?.cancel()
        val fileName = resolveUriDisplayName(uri) ?: "piano_media"
        transcriptionJob = viewModelScope.launch {
            _transcriptionState.value = AiTranscriptionUiState.PreparingMedia(
                fileName = fileName,
                detail = "Decoding audio stream on device (Studio Neural-DSP AI)..."
            )
            try {
                val (scoreDoc, report) = localAiEngine.transcribeMedia(uri) { stage, pct ->
                    _transcriptionState.value = AiTranscriptionUiState.Transcribing(
                        fileName = fileName,
                        stageLabel = stage,
                        streamedChars = pct
                    )
                }
                val savedEntity = repository.saveEditedScore(scoreDoc)
                _activeContent.value = LoadedScoreContent.Notation(scoreDoc, savedEntity)
                playbackEngine.loadScore(scoreDoc)
                _transcriptionState.value = AiTranscriptionUiState.Success(report, scoreDoc)
                _pendingSharedMedia.value = null
                recordAiTranscriptionUsage()
                _statusMessage.value = "Transcribed \"${scoreDoc.title}\" (${report.detectedKey}, ${report.tempoBpm} BPM)"
            } catch (e: TimeoutCancellationException) {
                Log.e("PianoStudioViewModel", "Transcription timed out", e)
                _transcriptionState.value = AiTranscriptionUiState.Error(
                    message = "Xử lý quá thời gian cho phép. Vui lòng thử video/audio ngắn hơn.",
                    fileName = fileName
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("PianoStudioViewModel", "Transcription failed", e)
                _transcriptionState.value = AiTranscriptionUiState.Error(
                    message = e.localizedMessage ?: "Không thể phiên âm video/âm thanh này.",
                    fileName = fileName
                )
            }
        }
    }

    fun importMidiToSheet(uri: Uri, onImported: () -> Unit = {}) {
        val fileName = resolveUriDisplayName(uri) ?: "imported.mid"
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Unable to read selected MIDI file.")
                }
                val (doc, report) = withContext(Dispatchers.Default) {
                    localAiEngine.transcribeMidiToSheet(bytes, fileName)
                }
                val savedEntity = repository.saveEditedScore(doc)
                _activeContent.value = LoadedScoreContent.Notation(doc, savedEntity)
                playbackEngine.loadScore(doc)
                _transcriptionState.value = AiTranscriptionUiState.Success(report, doc)
                recordAiTranscriptionUsage()
                _statusMessage.value = "Quantized MIDI → Sheet: \"${doc.title}\" (${doc.measures.size} bars)"
                onImported()
            } catch (e: Exception) {
                _statusMessage.value = "MIDI transcription failed: ${e.message}"
            }
        }
    }

    fun openStudioScoreDocument(doc: ScoreDocument, onOpened: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                val savedEntity = repository.saveEditedScore(doc)
                _activeContent.value = LoadedScoreContent.Notation(doc, savedEntity)
                playbackEngine.loadScore(doc)
                _statusMessage.value = "Loaded \"${doc.title}\" from Studio"
                onOpened()
            } catch (e: Exception) {
                _statusMessage.value = "Unable to open Studio score: ${e.message}"
            }
        }
    }

    fun separateAudioStems(uri: Uri) {
        stemSeparationJob?.cancel()
        stopStemPreview()
        val fileName = resolveUriDisplayName(uri) ?: "audio_track"
        stemSeparationJob = viewModelScope.launch {
            _isSeparatingStems.value = true
            _transcriptionState.value = AiTranscriptionUiState.PreparingMedia(
                fileName = fileName,
                detail = "Decoding stereo audio for Vocal / Piano / Bass / Drums separation..."
            )
            try {
                val stems = localAiEngine.separateStems(uri) { stage, pct ->
                    _transcriptionState.value = AiTranscriptionUiState.Transcribing(
                        fileName = fileName,
                        stageLabel = stage,
                        streamedChars = pct
                    )
                }
                _separatedStems.value = stems
                _transcriptionState.value = AiTranscriptionUiState.Idle
                recordAiTranscriptionUsage()
                _statusMessage.value = "Separated ${stems.size} playable stereo WAV stems."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _transcriptionState.value = AiTranscriptionUiState.Error(
                    message = e.localizedMessage ?: "Stem separation failed.",
                    fileName = fileName
                )
            } finally {
                _isSeparatingStems.value = false
            }
        }
    }

    fun togglePlaySeparatedStem(stem: SeparatedStemResult) {
        if (_playingStemType.value == stem.stemType) {
            stopStemPreview()
            return
        }
        stopAudioPreview()
        stopStemPreview()
        runCatching {
            stemPlayer = MediaPlayer().apply {
                setDataSource(stem.outputFile.absolutePath)
                setOnCompletionListener { _playingStemType.value = null }
                setOnErrorListener { mp, _, _ ->
                    runCatching { mp.release() }
                    stemPlayer = null
                    _playingStemType.value = null
                    true
                }
                prepare()
                start()
            }
            _playingStemType.value = stem.stemType
        }.onFailure {
            runCatching { stemPlayer?.release() }
            stemPlayer = null
            _playingStemType.value = null
            _statusMessage.value = "Unable to play stem: ${it.message}"
        }
    }

    fun stopStemPreview() {
        runCatching {
            stemPlayer?.stop()
            stemPlayer?.release()
        }
        stemPlayer = null
        _playingStemType.value = null
    }

    fun transcribeSeparatedStem(stem: SeparatedStemResult) {
        stopStemPreview()
        transcriptionJob?.cancel()
        val label = "${stem.stemType.label} Stem"
        transcriptionJob = viewModelScope.launch {
            _transcriptionState.value = AiTranscriptionUiState.PreparingMedia(
                fileName = label,
                detail = "Transcribing isolated ${stem.stemType.label} WAV stem to piano sheet..."
            )
            try {
                val (scoreDoc, report) = localAiEngine.transcribeLocalAudioFile(stem.outputFile) { stage, pct ->
                    _transcriptionState.value = AiTranscriptionUiState.Transcribing(
                        fileName = label,
                        stageLabel = stage,
                        streamedChars = pct
                    )
                }
                val tagged = scoreDoc.copy(sourceProvenance = "Original · ${stem.stemType.label} Stem AI")
                val savedEntity = repository.saveEditedScore(tagged)
                _activeContent.value = LoadedScoreContent.Notation(tagged, savedEntity)
                playbackEngine.loadScore(tagged)
                _transcriptionState.value = AiTranscriptionUiState.Success(report, tagged)
                _statusMessage.value = "Transcribed ${stem.stemType.label} stem → \"${tagged.title}\""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _transcriptionState.value = AiTranscriptionUiState.Error(
                    message = e.localizedMessage ?: "Failed to transcribe stem.",
                    fileName = label
                )
            }
        }
    }

    fun generateAutoArrangement() {
        val current = _activeContent.value as? LoadedScoreContent.Notation ?: run {
            _statusMessage.value = "Open a notation score first to generate an AI LH/RH arrangement."
            return
        }
        viewModelScope.launch {
            val arrangedBase = withContext(Dispatchers.Default) {
                localAiEngine.createAutoArrangement(current.score)
            }
            val arranged = arrangedBase.copy(
                id = "${current.score.id.take(24)}_ai_${UUID.randomUUID().toString().take(5)}",
                title = "${current.score.title} (AI Arrangement)",
                isAiArrangement = true,
                sourceProvenance = "AI Arrangement · LH/RH"
            )
            val savedEntity = repository.saveEditedScore(arranged)
            _activeContent.value = LoadedScoreContent.Notation(arranged, savedEntity)
            playbackEngine.loadScore(arranged)
            val report = withContext(Dispatchers.Default) { localAiEngine.analyzeScore(arranged) }
            _transcriptionState.value = AiTranscriptionUiState.Success(report, arranged)
            _statusMessage.value = "Created distinct AI LH/RH Arrangement: \"${arranged.title}\""
        }
    }

    fun confirmUncertainNote(measureNumber: Int, noteId: String, keepNote: Boolean) {
        val currentDoc = (_activeContent.value as? LoadedScoreContent.Notation)?.score ?: return
        val measureIndex = currentDoc.measures.indexOfFirst { it.number == measureNumber }
        if (measureIndex < 0) return
        if (!keepNote) {
            deleteNoteFromMeasure(measureIndex, noteId)
            _statusMessage.value = "Removed uncertain note in M.$measureNumber."
        } else {
            markNoteIssueResolved(currentDoc.id, noteId)
            updateActiveNotation { doc ->
                val idx = doc.measures.indexOfFirst { it.number == measureNumber }
                if (idx < 0) return@updateActiveNotation doc
                val measures = doc.measures.toMutableList()
                val m = measures[idx]
                val updated = m.notes.map { n ->
                    if (n.id == noteId) n.copy(isUncertain = false, confidence = 1.0f, userVerified = true) else n
                }
                measures[idx] = m.copy(notes = updated)
                doc.copy(measures = measures)
            }
            _statusMessage.value = "Confirmed note pitch in M.$measureNumber."
        }
    }

    fun correctUncertainNotePitch(measureNumber: Int, noteId: String, semitones: Int) {
        val currentDoc = (_activeContent.value as? LoadedScoreContent.Notation)?.score ?: return
        val measureIndex = currentDoc.measures.indexOfFirst { it.number == measureNumber }
        if (measureIndex < 0) return
        markNoteIssueResolved(currentDoc.id, noteId)
        transposeNoteInMeasure(measureIndex, noteId, semitones)
        val direction = if (semitones > 0) "+$semitones" else "$semitones"
        _statusMessage.value = "Adjusted note in M.$measureNumber by $direction semitone(s) and revalidated."
    }

    private fun markNoteIssueResolved(scoreId: String, noteId: String) {
        _resolvedIssueNoteIds.update { map ->
            val next = map[scoreId].orEmpty() + noteId
            map + (scoreId to next)
        }
        _lastConsensusResult.update { current ->
            if (current != null && current.verifiedScore.id == scoreId) {
                current.copy(verificationIssues = current.verificationIssues.filterNot { it.noteId == noteId })
            } else current
        }
    }

    private fun resolveUriDisplayName(uri: Uri): String? {
        val app = getApplication<Application>()
        if (uri.scheme == "content") {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    override fun onCleared() {
        super.onCleared()
        stopAudioPreview()
        stopStemPreview()
        midiInputController.stop()
        playbackEngine.release()
    }
}
