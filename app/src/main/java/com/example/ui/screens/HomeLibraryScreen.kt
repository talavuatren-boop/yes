package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.account.AuthSessionState
import com.example.account.SubscriptionTier
import com.example.account.UserCloudScore
import com.example.data.local.ScoreEntity
import com.example.data.repository.OnlineCatalogState
import com.example.data.repository.OnlineItemFormat
import com.example.data.repository.OnlineSheetItem
import com.example.music.model.ScoreFormat
import com.example.ui.theme.*
import com.example.ui.viewmodel.LibraryCollectionTab
import com.example.ui.viewmodel.LibraryFilterState

private val GENRE_FILTERS = listOf(
    "All", "Classical", "Piano Arrangements", "Ballads",
    "Film Music", "Game Music", "Pop", "Vietnamese Pop", "Rock"
)

private val DIFFICULTY_FILTERS = listOf("All", "Beginner", "Intermediate", "Advanced", "Custom", "Reference")

enum class LibrarySourceTab(val label: String) {
    LOCAL("My Library"),
    ONLINE("Online Sheets")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeLibraryScreen(
    scores: List<ScoreEntity>,
    activeScoreId: String?,
    filterState: LibraryFilterState,
    onlineCatalog: OnlineCatalogState,
    onSearchChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onDifficultyChange: (String) -> Unit,
    onCollectionTabChange: (LibraryCollectionTab) -> Unit,
    onOpenInStudio: (ScoreEntity) -> Unit,
    onOpenInPlayer: (ScoreEntity) -> Unit,
    onToggleFavorite: (ScoreEntity) -> Unit,
    onDeletePersonal: (ScoreEntity) -> Unit,
    onImportFileClick: () -> Unit,
    onCreateBlankScoreClick: (String) -> Unit,
    onRefreshOnlineCatalog: () -> Unit,
    onDownloadOnlineItem: (OnlineSheetItem) -> Unit,
    onImportFromUrl: (url: String, title: String, composer: String, genre: String) -> Unit,
    onNavigateToAiLab: () -> Unit = {},
    onOpenAppearanceSettings: () -> Unit = {},
    authSession: AuthSessionState = AuthSessionState.Guest,
    activeTier: SubscriptionTier = SubscriptionTier.FREE,
    cloudScores: List<UserCloudScore> = emptyList(),
    onOpenAccountSheet: () -> Unit = {},
    onOpenCloudScore: (UserCloudScore) -> Unit = {},
    hasStageBackdrop: Boolean = false
) {
    val c = StudioTheme.colors
    var activeTab by remember { mutableStateOf(LibrarySourceTab.LOCAL) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showUrlImportDialog by remember { mutableStateOf(false) }
    var showImportMenu by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var onlineSearchQuery by remember { mutableStateOf("") }
    var selectedOnlineFormat by remember { mutableStateOf<OnlineItemFormat?>(null) }

    val filteredOnlineItems = remember(onlineCatalog.items, onlineSearchQuery, selectedOnlineFormat) {
        val q = onlineSearchQuery.trim()
        onlineCatalog.items.filter { item ->
            val fmtMatch = selectedOnlineFormat == null || item.format == selectedOnlineFormat
            val queryMatch = q.isEmpty() ||
                item.title.contains(q, ignoreCase = true) ||
                item.composer.contains(q, ignoreCase = true) ||
                item.sourceName.contains(q, ignoreCase = true) ||
                item.keyLabel.contains(q, ignoreCase = true)
            fmtMatch && queryMatch
        }
    }

    BackHandler(enabled = activeTab == LibrarySourceTab.ONLINE) {
        activeTab = LibrarySourceTab.LOCAL
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasStageBackdrop) Color.Transparent else MaterialTheme.colorScheme.background)
    ) {
        // Commercial Conservatory Library Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            c.heroTop.copy(alpha = if (hasStageBackdrop) 0.85f else 0.94f),
                            c.surface.copy(alpha = if (hasStageBackdrop) 0.90f else 1f)
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 920.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Piano Atelier",
                            style = MaterialTheme.typography.headlineMedium,
                            color = c.textPrimary
                        )
                        Text(
                            text = "${scores.size} saved · MusicXML, MIDI & personal sheets",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSecondaryContainer.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val accountChipLabel = when (authSession) {
                            is AuthSessionState.SignedIn -> "${activeTier.displayName}"
                            AuthSessionState.Guest -> "Guest · ${activeTier.displayName}"
                        }
                        Surface(
                            color = c.surfaceElevated,
                            border = BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpenAccountSheet() }
                                .minimumInteractiveComponentSize()
                                .testTag("home_account_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (authSession is AuthSessionState.SignedIn) Icons.Filled.AccountCircle else Icons.Outlined.PersonOutline,
                                    contentDescription = "Account and Plans",
                                    tint = c.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = accountChipLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }

                        FilledTonalIconButton(
                            onClick = onOpenAppearanceSettings,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = c.surfaceElevated,
                                contentColor = c.onSecondaryContainer
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("home_appearance_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Palette,
                                contentDescription = "Appearance Settings",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Box {
                            FilledTonalButton(
                                onClick = { showImportMenu = true },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = c.surfaceElevated,
                                    contentColor = c.textPrimary
                                ),
                                border = BorderStroke(0.9.dp, c.border),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("import_score_button")
                            ) {
                                Icon(
                                    Icons.Outlined.UploadFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = c.onSecondaryContainer
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Import", style = MaterialTheme.typography.labelMedium)
                            }
                            DropdownMenu(expanded = showImportMenu, onDismissRequest = { showImportMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Import File (.xml / .mid / .pdf / image)") },
                                    leadingIcon = { Icon(Icons.Outlined.UploadFile, null) },
                                    onClick = {
                                        showImportMenu = false
                                        onImportFileClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Download from URL") },
                                    leadingIcon = { Icon(Icons.Outlined.Link, null) },
                                    onClick = {
                                        showImportMenu = false
                                        showUrlImportDialog = true
                                    },
                                    modifier = Modifier.testTag("add_url_button")
                                )
                            }
                        }

                        Button(
                            onClick = { showCreateDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.secondary,
                                contentColor = c.onSecondary
                            ),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("new_blank_score_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Segmented Source Switcher: My Library vs Ready Online Sheets
                Surface(
                    color = c.bg.copy(alpha = 0.72f),
                    border = BorderStroke(0.8.dp, c.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LibrarySourceTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val containerBg = if (selected) c.secondaryContainer else Color.Transparent
                            val borderColor = if (selected) c.secondary.copy(alpha = 0.6f) else Color.Transparent
                            val textColor = if (selected) c.onSecondaryContainer else c.textSecondary
                            Surface(
                                color = containerBg,
                                border = BorderStroke(0.8.dp, borderColor),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(50))
                                    .clickable { activeTab = tab }
                                    .minimumInteractiveComponentSize()
                                    .testTag("source_tab_${tab.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (tab == LibrarySourceTab.LOCAL) Icons.Outlined.Folder else Icons.Outlined.Public,
                                        contentDescription = null,
                                        tint = textColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (tab == LibrarySourceTab.ONLINE) {
                                            "${tab.label} (${onlineCatalog.items.size})"
                                        } else {
                                            tab.label
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = textColor,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.7.dp, color = c.hairlineAccent.copy(alpha = 0.48f))
        }

        AnimatedContent(
            targetState = activeTab,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (fadeIn(tween(220)) + slideInHorizontally(tween(250)) { fullW -> if (forward) fullW / 8 else -fullW / 8 }) togetherWith
                    (fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { fullW -> if (forward) -fullW / 10 else fullW / 10 })
            },
            label = "librarySourceSwitch"
        ) { currentTab ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                if (currentTab == LibrarySourceTab.LOCAL) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 920.dp)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            ConcertHeroShowcaseCard(
                                scoreCount = scores.size,
                                onOpenAiLab = onNavigateToAiLab,
                                onBrowseOnline = { activeTab = LibrarySourceTab.ONLINE },
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }

                        if (cloudScores.isNotEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "CLOUD VAULT (${cloudScores.size} SYNCED)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = c.secondary
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(cloudScores, key = { it.id }) { cloud ->
                                            Surface(
                                                color = c.surface,
                                                border = BorderStroke(0.9.dp, c.secondary.copy(alpha = 0.45f)),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .widthIn(min = 180.dp, max = 240.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { onOpenCloudScore(cloud) }
                                                    .minimumInteractiveComponentSize()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.CloudDone,
                                                        contentDescription = null,
                                                        tint = c.secondary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = cloud.title,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = c.textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = "${cloud.measureCount} bars · ${if (cloud.aiArrangement) "AI" else "Original"}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = c.textMuted,
                                                            maxLines = 1
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedTextField(
                                        value = filterState.query,
                                        onValueChange = onSearchChange,
                                        placeholder = { Text("Search pieces or composers...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search") },
                                        trailingIcon = {
                                            if (filterState.query.isNotEmpty()) {
                                                IconButton(onClick = { onSearchChange("") }) {
                                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = c.primary,
                                            unfocusedBorderColor = c.border,
                                            focusedContainerColor = c.surface,
                                            unfocusedContainerColor = c.surface
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("library_search_input")
                                    )

                                    val hasExtraFilters = filterState.selectedGenre != "All" || filterState.selectedDifficulty != "All"
                                    FilledTonalIconButton(
                                        onClick = { showFilterSheet = true },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = if (hasExtraFilters) c.primaryContainer else c.surface,
                                            contentColor = if (hasExtraFilters) c.onPrimaryContainer else c.textSecondary
                                        ),
                                        modifier = Modifier
                                            .size(52.dp)
                                            .testTag("library_filter_button")
                                    ) {
                                        Icon(Icons.Outlined.Tune, contentDescription = "Filter by genre or level")
                                    }
                                }

                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(LibraryCollectionTab.entries) { tab ->
                                        val selected = filterState.collectionTab == tab
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onCollectionTabChange(tab) },
                                            shape = RoundedCornerShape(50),
                                            label = {
                                                Text(
                                                    text = if (tab == LibraryCollectionTab.ALL) "All" else tab.label,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = when (tab) {
                                                        LibraryCollectionTab.ALL -> Icons.Outlined.LibraryMusic
                                                        LibraryCollectionTab.FAVORITES -> Icons.Filled.Favorite
                                                        LibraryCollectionTab.RECENT -> Icons.Outlined.History
                                                        LibraryCollectionTab.PERSONAL -> Icons.Outlined.FolderSpecial
                                                    },
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = c.primaryContainer,
                                                selectedLabelColor = c.onPrimaryContainer,
                                                selectedLeadingIconColor = c.onPrimaryContainer
                                            ),
                                            modifier = Modifier.testTag("collection_tab_${tab.name.lowercase()}")
                                        )
                                    }
                                }
                            }
                        }

                        if (scores.isEmpty()) {
                            val hasActiveFilters = filterState.query.isNotBlank() ||
                                filterState.selectedGenre != "All" ||
                                filterState.selectedDifficulty != "All" ||
                                filterState.collectionTab != LibraryCollectionTab.ALL
                            item {
                                LibraryEmptyStateCard(
                                    selectedGenre = filterState.selectedGenre,
                                    hasActiveFilters = hasActiveFilters,
                                    onImportFileClick = onImportFileClick,
                                    onBrowseOnlineClick = { activeTab = LibrarySourceTab.ONLINE },
                                    onResetFilters = {
                                        onGenreChange("All")
                                        onDifficultyChange("All")
                                        onSearchChange("")
                                        onCollectionTabChange(LibraryCollectionTab.ALL)
                                    }
                                )
                            }
                        } else {
                            items(scores, key = { it.id }) { score ->
                                MuseScoreCard(
                                    score = score,
                                    isActive = score.id == activeScoreId,
                                    onOpenInStudio = { onOpenInStudio(score) },
                                    onOpenInPlayer = { onOpenInPlayer(score) },
                                    onToggleFavorite = { onToggleFavorite(score) },
                                    onDeletePersonal = { onDeletePersonal(score) },
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .animateItem()
                                )
                            }
                        }

                        item {
                            PublicDomainNoticeFooter(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                } else {
                    // Ready-to-Play Online Catalog (Studio Urtext MusicXML + Mutopia MIDI + GitHub MusicXML/MIDI)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 920.dp)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Surface(
                                color = c.surface,
                                border = BorderStroke(0.9.dp, c.hairlineAccent.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(22.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            IconButton(
                                                onClick = { activeTab = LibrarySourceTab.LOCAL },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("online_back_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                                    contentDescription = "Back to My Library",
                                                    tint = c.textPrimary
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Ready-to-Play Repertoire",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = c.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "Verified MusicXML & MIDI scores — tap Add to play immediately with repeats & pedals.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = c.textSecondary
                                                )
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = onRefreshOnlineCatalog,
                                                enabled = !onlineCatalog.isLoading,
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                if (onlineCatalog.isLoading) {
                                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onPrimaryContainer)
                                                } else {
                                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh online catalog", tint = c.textSecondary)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = { showUrlImportDialog = true },
                                                shape = RoundedCornerShape(50),
                                                border = BorderStroke(1.dp, c.primary.copy(alpha = 0.7f)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Icon(Icons.Outlined.AddLink, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.onPrimaryContainer)
                                                Spacer(Modifier.width(4.dp))
                                                Text("Paste URL", style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = onlineSearchQuery,
                                        onValueChange = { onlineSearchQuery = it },
                                        placeholder = { Text("Search MusicXML & MIDI sheets (Mozart, Beethoven, Yiruma, Bach...)") },
                                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Search online") },
                                        trailingIcon = {
                                            if (onlineSearchQuery.isNotEmpty()) {
                                                IconButton(onClick = { onlineSearchQuery = "" }) {
                                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(16.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = c.secondary,
                                            unfocusedBorderColor = c.border,
                                            focusedContainerColor = c.bg.copy(alpha = 0.6f),
                                            unfocusedContainerColor = c.bg.copy(alpha = 0.6f)
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("online_search_input")
                                    )

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = selectedOnlineFormat == null,
                                            onClick = { selectedOnlineFormat = null },
                                            shape = RoundedCornerShape(50),
                                            label = { Text("All (${onlineCatalog.items.size})", style = MaterialTheme.typography.labelSmall) }
                                        )
                                        OnlineItemFormat.entries.forEach { fmt ->
                                            FilterChip(
                                                selected = selectedOnlineFormat == fmt,
                                                onClick = { selectedOnlineFormat = fmt },
                                                shape = RoundedCornerShape(50),
                                                label = { Text(fmt.label, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }

                                    if (onlineCatalog.error != null) {
                                        Text(
                                            text = "Live index offline — Studio Urtext repertoire, Mutopia MIDI & Paste URL remain available.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = c.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        items(filteredOnlineItems, key = { it.id }) { item ->
                            val isDownloading = onlineCatalog.downloadingId == item.id
                            OnlineSheetCard(
                                item = item,
                                isDownloading = isDownloading,
                                busy = onlineCatalog.downloadingId != null,
                                onDownloadAndAdd = { onDownloadOnlineItem(item) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateBlankScoreDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { title ->
                showCreateDialog = false
                onCreateBlankScoreClick(title)
            }
        )
    }

    if (showUrlImportDialog) {
        ImportFromUrlDialog(
            onDismiss = { showUrlImportDialog = false },
            onConfirm = { url, title, composer, genre ->
                showUrlImportDialog = false
                onImportFromUrl(url, title, composer, genre)
            }
        )
    }

    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            containerColor = c.surface,
            contentColor = c.textPrimary,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Filter Library",
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Narrow scores by genre and skill level",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                    TextButton(
                        onClick = {
                            onGenreChange("All")
                            onDifficultyChange("All")
                        }
                    ) {
                        Text("Reset", color = c.onPrimaryContainer)
                    }
                }

                SettingsSectionCard(title = "Genre") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        GENRE_FILTERS.forEach { genre ->
                            val selected = filterState.selectedGenre == genre
                            FilterChip(
                                selected = selected,
                                onClick = { onGenreChange(genre) },
                                shape = RoundedCornerShape(50),
                                label = { Text(genre, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = c.surfaceHighest,
                                    selectedContainerColor = c.primaryContainer,
                                    selectedLabelColor = c.onPrimaryContainer
                                )
                            )
                        }
                    }
                }

                SettingsSectionCard(title = "Difficulty") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DIFFICULTY_FILTERS.forEach { level ->
                            val selected = filterState.selectedDifficulty == level
                            FilterChip(
                                selected = selected,
                                onClick = { onDifficultyChange(level) },
                                shape = RoundedCornerShape(50),
                                label = { Text(level, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = c.surfaceHighest,
                                    selectedContainerColor = c.secondaryContainer,
                                    selectedLabelColor = c.onSecondaryContainer
                                )
                            )
                        }
                    }
                }

                Button(
                    onClick = { showFilterSheet = false },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.primary,
                        contentColor = c.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Apply Filters", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun OnlineSheetCard(
    item: OnlineSheetItem,
    isDownloading: Boolean,
    busy: Boolean,
    onDownloadAndAdd: () -> Unit
) {
    val c = StudioTheme.colors
    val isCurated = item.assetPath != null
    Surface(
        color = c.surface,
        border = BorderStroke(
            0.8.dp,
            if (isCurated) c.hairlineAccent.copy(alpha = 0.65f) else c.border.copy(alpha = 0.65f)
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = when (item.format) {
                    OnlineItemFormat.MUSIC_XML -> c.primaryContainer
                    OnlineItemFormat.MIDI -> c.secondaryContainer
                },
                border = BorderStroke(
                    0.8.dp,
                    if (item.format == OnlineItemFormat.MUSIC_XML) c.primary.copy(alpha = 0.45f) else c.secondary.copy(alpha = 0.45f)
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when (item.format) {
                            OnlineItemFormat.MUSIC_XML -> Icons.Outlined.MusicNote
                            OnlineItemFormat.MIDI -> Icons.Outlined.Piano
                        },
                        contentDescription = null,
                        tint = when (item.format) {
                            OnlineItemFormat.MUSIC_XML -> c.onPrimaryContainer
                            OnlineItemFormat.MIDI -> c.onSecondaryContainer
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.composer} · ${item.sourceName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetadataTag(item.format.label, c.surfaceHighest, c.textPrimary)
                    MetadataTag(item.keyLabel, c.surfaceHighest, c.textSecondary)
                    if (isCurated) {
                        MetadataTag("Ready", c.successContainer, c.success)
                    }
                }
            }

            Button(
                onClick = onDownloadAndAdd,
                enabled = !busy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isCurated) c.secondary else c.primary,
                    contentColor = if (isCurated) c.onSecondary else c.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = if (isCurated) c.onSecondary else c.onPrimary
                    )
                } else {
                    Icon(
                        imageVector = if (isCurated) Icons.Filled.PlayArrow else Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Add", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MuseScoreCard(
    score: ScoreEntity,
    isActive: Boolean,
    onOpenInStudio: () -> Unit,
    onOpenInPlayer: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDeletePersonal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val isNotation = score.sourceFormat == ScoreFormat.MUSIC_XML.name || score.sourceFormat == ScoreFormat.MIDI.name
    val isPdf = score.sourceFormat == ScoreFormat.PDF_REFERENCE.name
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onOpenInStudio() }
            .testTag("score_card_${score.id}"),
        color = if (isActive) c.surfaceElevated else c.surface,
        border = BorderStroke(
            width = if (isActive) 1.3.dp else 0.8.dp,
            color = if (isActive) c.secondary.copy(alpha = 0.85f) else c.border.copy(alpha = 0.7f)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (isNotation || isPdf) MusicPaper else c.surfaceHighest,
                border = BorderStroke(0.7.dp, if (isNotation || isPdf) MusicPaperBorder else c.border),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(width = 48.dp, height = 64.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MusicInkSubtle.copy(alpha = 0.35f))
                        )
                    }
                    Icon(
                        imageVector = when (score.sourceFormat) {
                            ScoreFormat.PDF_REFERENCE.name -> Icons.Outlined.PictureAsPdf
                            ScoreFormat.IMAGE_REFERENCE.name -> Icons.Outlined.Image
                            ScoreFormat.MIDI.name -> Icons.Outlined.Piano
                            else -> Icons.Outlined.MusicNote
                        },
                        contentDescription = null,
                        tint = if (isPdf) c.error else MusicInk,
                        modifier = Modifier.size(18.dp)
                    )
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MusicInkSubtle.copy(alpha = 0.35f))
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = score.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = score.composer,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fav_button_${score.id}")
                        ) {
                            Icon(
                                imageVector = if (score.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Toggle favorite",
                                tint = if (score.isFavorite) c.secondary else c.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (score.isPersonal) {
                            IconButton(
                                onClick = onDeletePersonal,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete personal score",
                                    tint = c.textMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { MetadataTag(score.genre, c.primaryContainer, c.onPrimaryContainer) }
                    item {
                        MetadataTag(
                            if (isPdf) "${score.measureCount} pages" else "${score.measureCount} bars",
                            c.surfaceHighest,
                            c.textSecondary
                        )
                    }
                    item { MetadataTag("${score.keyLabel} · ${score.timeLabel}", c.surfaceHighest, c.textSecondary) }
                    if (isNotation) {
                        item { MetadataTag("${score.tempoBpm} BPM", c.secondaryContainer, c.onSecondaryContainer) }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onOpenInStudio,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.border),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                    ) {
                        Icon(
                            if (isPdf) Icons.Outlined.PictureAsPdf else Icons.AutoMirrored.Outlined.Article,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(if (isNotation) "Open Score" else if (isPdf) "Open PDF" else "View", style = MaterialTheme.typography.labelMedium)
                    }
                    if (isNotation) {
                        Button(
                            onClick = onOpenInPlayer,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.primary,
                                contentColor = c.onPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataTag(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun LibraryEmptyStateCard(
    selectedGenre: String,
    hasActiveFilters: Boolean,
    onImportFileClick: () -> Unit,
    onBrowseOnlineClick: () -> Unit,
    onResetFilters: () -> Unit
) {
    val c = StudioTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        color = c.surface,
        border = BorderStroke(1.dp, c.border),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(c.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.LibraryMusic, contentDescription = null, tint = c.onPrimaryContainer)
            }
            Text(
                text = when {
                    !hasActiveFilters -> "My Library Is Empty"
                    selectedGenre != "All" -> "No $selectedGenre Scores Yet"
                    else -> "No Matching Scores"
                },
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary
            )
            Text(
                text = "Add ready-to-play classical & modern sheets from Online Sheets, import your own MusicXML / MIDI / PDF / sheet photo, or compose from scratch.",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onBrowseOnlineClick,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = c.secondary, contentColor = c.onSecondary),
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Online Sheets", fontWeight = FontWeight.Bold)
                }
                if (hasActiveFilters) {
                    OutlinedButton(
                        onClick = onResetFilters,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Show All")
                    }
                } else {
                    OutlinedButton(
                        onClick = onImportFileClick,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Import File")
                    }
                }
            }
        }
    }
}

@Composable
private fun ConcertHeroShowcaseCard(
    scoreCount: Int,
    onOpenAiLab: () -> Unit,
    onBrowseOnline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 148.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, c.hairlineAccent.copy(alpha = if (c.isLight) 0.35f else 0.85f)),
        color = c.surface
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_hero),
                contentDescription = "Concert Grand Piano Studio Showcase",
                contentScale = ContentScale.Crop,
                alpha = if (c.isLight) 0.14f else 0.45f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                c.bg.copy(alpha = 0.96f),
                                c.surface.copy(alpha = 0.88f),
                                c.heroTop.copy(alpha = if (c.isLight) 0.72f else 0.50f)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = c.successContainer,
                        border = BorderStroke(0.8.dp, c.success.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "ON-DEVICE AI · 100% OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.success,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = c.surfaceElevated.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "$scoreCount Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "Video, Audio & PDFs → Playable Piano",
                    style = MaterialTheme.typography.titleLarge,
                    color = c.textPrimary
                )
                Text(
                    text = "Transcribe recordings or sheet photos completely offline on-device — zero tokens, full repeats, hands & pedals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenAiLab,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.secondary,
                            contentColor = c.onSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("AI Transcribe", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onBrowseOnline,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, c.primary.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.onPrimaryContainer)
                        Spacer(Modifier.width(5.dp))
                        Text("Online Catalog", style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicDomainNoticeFooter(modifier: Modifier = Modifier) {
    val c = StudioTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = c.surface,
        border = BorderStroke(0.8.dp, c.border.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Verified,
                contentDescription = null,
                tint = c.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Self-Add & Ready Catalog",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.textPrimary
                )
                Text(
                    text = "Browse ready MusicXML & MIDI repertoire in Online Sheets, or import your own PDFs, sheet photos, videos, and audio in AI Lab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )
            }
        }
    }
}

@Composable
private fun CreateBlankScoreDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val c = StudioTheme.colors
    var title by remember { mutableStateOf("Nocturne Sketch") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New Piano Score") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Score Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title) },
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ImportFromUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, title: String, composer: String, genre: String) -> Unit
) {
    val c = StudioTheme.colors
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("Classical") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Sheet from URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste a direct link to your own .musicxml, .mxl, .mid, .pdf, .png, or .jpg sheet music file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("File URL (https://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text("Composer / Artist (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GENRE_FILTERS.drop(1)) { g ->
                        FilterChip(
                            selected = genre == g,
                            onClick = { genre = g },
                            label = { Text(g, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url.trim(), title.trim(), composer.trim(), genre) },
                enabled = url.trim().startsWith("http://", true) || url.trim().startsWith("https://", true),
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) {
                Text("Download & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
