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
    onNavigateToAiLab: () -> Unit = {}
) {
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
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Concert Atelier Obsidian & Satin Brass Library Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(StudioHeroTop.copy(alpha = 0.9f), MaterialTheme.colorScheme.surface)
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
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "${scores.size} saved · Ready MusicXML, MIDI & personal sheets",
                            style = MaterialTheme.typography.bodySmall,
                            color = ChampagneGoldBright.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box {
                            FilledTonalButton(
                                onClick = { showImportMenu = true },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = StudioSurfaceElevated,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = BorderStroke(0.9.dp, StudioBorder),
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("import_score_button")
                            ) {
                                Icon(
                                    Icons.Outlined.UploadFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = ChampagneGoldBright
                                )
                                Spacer(Modifier.width(5.dp))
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
                                containerColor = ChampagneGold,
                                contentColor = StudioBg
                            ),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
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
                    color = StudioBg.copy(alpha = 0.65f),
                    border = BorderStroke(0.8.dp, StudioBorder),
                    shape = RoundedCornerShape(50),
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
                            val containerBg = if (selected) ChampagneGoldContainer else Color.Transparent
                            val borderColor = if (selected) ChampagneGold.copy(alpha = 0.6f) else Color.Transparent
                            val textColor = if (selected) ChampagneGoldBright else StudioTextSecondary
                            Surface(
                                color = containerBg,
                                border = BorderStroke(0.8.dp, borderColor),
                                shape = RoundedCornerShape(50),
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
            HorizontalDivider(thickness = 0.7.dp, color = StudioHairlineGold.copy(alpha = 0.48f))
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
                                            focusedBorderColor = MuseBlue,
                                            unfocusedBorderColor = StudioBorder,
                                            focusedContainerColor = StudioSurface,
                                            unfocusedContainerColor = StudioSurface
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("library_search_input")
                                    )

                                    val hasExtraFilters = filterState.selectedGenre != "All" || filterState.selectedDifficulty != "All"
                                    FilledTonalIconButton(
                                        onClick = { showFilterSheet = true },
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                                            containerColor = if (hasExtraFilters) MuseBlueContainer else StudioSurface,
                                            contentColor = if (hasExtraFilters) MuseBlueBright else StudioTextSecondary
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
                                                selectedContainerColor = MuseBlueContainer,
                                                selectedLabelColor = MuseBlueBright,
                                                selectedLeadingIconColor = MuseBlueBright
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
                                color = StudioSurface,
                                border = BorderStroke(0.9.dp, StudioHairlineGold.copy(alpha = 0.55f)),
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
                                                    tint = StudioTextPrimary
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Ready-to-Play Repertoire",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = StudioTextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "Verified MusicXML & MIDI scores — tap Add to play immediately with repeats & pedals.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = StudioTextSecondary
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
                                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MuseBlueBright)
                                                } else {
                                                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh online catalog", tint = StudioTextSecondary)
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = { showUrlImportDialog = true },
                                                shape = RoundedCornerShape(50),
                                                border = BorderStroke(1.dp, MuseBlue.copy(alpha = 0.7f)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.minimumInteractiveComponentSize()
                                            ) {
                                                Icon(Icons.Outlined.AddLink, contentDescription = null, modifier = Modifier.size(16.dp), tint = MuseBlueBright)
                                                Spacer(Modifier.width(4.dp))
                                                Text("Paste URL", style = MaterialTheme.typography.labelMedium, color = MuseBlueBright)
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
                                            focusedBorderColor = ChampagneGold,
                                            unfocusedBorderColor = StudioBorder,
                                            focusedContainerColor = StudioBg.copy(alpha = 0.6f),
                                            unfocusedContainerColor = StudioBg.copy(alpha = 0.6f)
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
                                            color = ChampagneGoldBright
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
            containerColor = StudioSurface,
            contentColor = StudioTextPrimary,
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
                            color = StudioTextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Narrow scores by genre and skill level",
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextMuted
                        )
                    }
                    TextButton(
                        onClick = {
                            onGenreChange("All")
                            onDifficultyChange("All")
                        }
                    ) {
                        Text("Reset", color = MuseBlueBright)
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
                                    containerColor = StudioSurfaceHighest,
                                    selectedContainerColor = MuseBlueContainer,
                                    selectedLabelColor = MuseBlueBright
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
                                    containerColor = StudioSurfaceHighest,
                                    selectedContainerColor = ChampagneGoldContainer,
                                    selectedLabelColor = ChampagneGoldBright
                                )
                            )
                        }
                    }
                }

                Button(
                    onClick = { showFilterSheet = false },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MuseBlue,
                        contentColor = StudioTextPrimary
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
    val isCurated = item.assetPath != null
    Surface(
        color = StudioSurface,
        border = BorderStroke(
            0.8.dp,
            if (isCurated) StudioHairlineGold.copy(alpha = 0.65f) else StudioBorder.copy(alpha = 0.65f)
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
                    OnlineItemFormat.MUSIC_XML -> MuseBlueContainer
                    OnlineItemFormat.MIDI -> ChampagneGoldContainer
                },
                border = BorderStroke(
                    0.8.dp,
                    if (item.format == OnlineItemFormat.MUSIC_XML) MuseBlue.copy(alpha = 0.45f) else ChampagneGold.copy(alpha = 0.45f)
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
                            OnlineItemFormat.MUSIC_XML -> MuseBlueBright
                            OnlineItemFormat.MIDI -> ChampagneGoldBright
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.composer} · ${item.sourceName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetadataTag(item.format.label, StudioSurfaceHighest, StudioTextPrimary)
                    MetadataTag(item.keyLabel, StudioSurfaceHighest, StudioTextSecondary)
                    if (isCurated) {
                        MetadataTag("Ready", StudioSuccessContainer, StudioSuccess)
                    }
                }
            }

            Button(
                onClick = onDownloadAndAdd,
                enabled = !busy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isCurated) ChampagneGold else MuseBlue,
                    contentColor = if (isCurated) StudioBg else StudioTextPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = if (isCurated) StudioBg else StudioTextPrimary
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
    val isNotation = score.sourceFormat == ScoreFormat.MUSIC_XML.name || score.sourceFormat == ScoreFormat.MIDI.name
    val isPdf = score.sourceFormat == ScoreFormat.PDF_REFERENCE.name
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onOpenInStudio() }
            .testTag("score_card_${score.id}"),
        color = if (isActive) StudioSurfaceElevated else StudioSurface,
        border = BorderStroke(
            width = if (isActive) 1.3.dp else 0.8.dp,
            color = if (isActive) ChampagneGold.copy(alpha = 0.85f) else StudioBorder.copy(alpha = 0.7f)
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (isNotation || isPdf) MusicPaper else StudioSurfaceHighest,
                border = BorderStroke(0.7.dp, if (isNotation || isPdf) MusicPaperBorder else StudioBorder),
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
                        tint = if (isPdf) StudioError else MusicInk,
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
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = score.composer,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary,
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
                                tint = if (score.isFavorite) ChampagneGold else StudioTextMuted,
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
                                    tint = StudioTextMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { MetadataTag(score.genre, MuseBlueContainer, MuseBlueBright) }
                    item {
                        MetadataTag(
                            if (isPdf) "${score.measureCount} pages" else "${score.measureCount} bars",
                            StudioSurfaceHighest,
                            StudioTextSecondary
                        )
                    }
                    item { MetadataTag("${score.keyLabel} · ${score.timeLabel}", StudioSurfaceHighest, StudioTextSecondary) }
                    if (isNotation) {
                        item { MetadataTag("${score.tempoBpm} BPM", ChampagneGoldContainer, ChampagneGoldBright) }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onOpenInStudio,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StudioBorder),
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
                                containerColor = MuseBlue,
                                contentColor = StudioTextPrimary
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        color = StudioSurface,
        border = BorderStroke(1.dp, StudioBorder),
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
                    .background(MuseBlueContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.LibraryMusic, contentDescription = null, tint = MuseBlueBright)
            }
            Text(
                text = when {
                    !hasActiveFilters -> "My Library Is Empty"
                    selectedGenre != "All" -> "No $selectedGenre Scores Yet"
                    else -> "No Matching Scores"
                },
                style = MaterialTheme.typography.titleMedium,
                color = StudioTextPrimary
            )
            Text(
                text = "Add ready-to-play classical & modern sheets from Online Sheets, import your own MusicXML / MIDI / PDF / sheet photo, or compose from scratch.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onBrowseOnlineClick,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = ChampagneGold, contentColor = StudioBg),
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
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, StudioHairlineGold.copy(alpha = 0.85f)),
        color = StudioSurface
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_studio_hero),
                contentDescription = "Concert Grand Piano Studio Showcase",
                contentScale = ContentScale.Crop,
                alpha = 0.45f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                StudioBg.copy(alpha = 0.96f),
                                StudioSurface.copy(alpha = 0.86f),
                                StudioHeroTop.copy(alpha = 0.50f)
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
                        color = StudioSuccessContainer,
                        border = BorderStroke(0.8.dp, StudioSuccess.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "ON-DEVICE AI · 100% OFFLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioSuccess,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        color = StudioSurfaceElevated.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "$scoreCount Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = ChampagneGoldBright,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "Video, Audio & PDFs → Playable Piano",
                    style = MaterialTheme.typography.titleLarge,
                    color = StudioTextPrimary
                )
                Text(
                    text = "Transcribe recordings or sheet photos completely offline on-device — zero tokens, full repeats, hands & pedals.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary,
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
                            containerColor = ChampagneGold,
                            contentColor = StudioBg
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
                        border = BorderStroke(1.dp, MuseBlue.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp), tint = MuseBlueBright)
                        Spacer(Modifier.width(5.dp))
                        Text("Online Catalog", style = MaterialTheme.typography.labelMedium, color = MuseBlueBright)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicDomainNoticeFooter(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = StudioSurface,
        border = BorderStroke(0.8.dp, StudioBorder.copy(alpha = 0.6f)),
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
                tint = ChampagneGoldBright,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Self-Add & Ready Catalog",
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioTextPrimary
                )
                Text(
                    text = "Browse ready MusicXML & MIDI repertoire in Online Sheets, or import your own PDFs, sheet photos, videos, and audio in AI Lab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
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
                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary)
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
                    color = StudioTextSecondary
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
                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue, contentColor = StudioTextPrimary)
            ) {
                Text("Download & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
