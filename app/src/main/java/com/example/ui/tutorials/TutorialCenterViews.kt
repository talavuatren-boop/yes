package com.example.ui.tutorials

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StudioTheme

internal fun tutorialCategoryIcon(category: TutorialCategory): ImageVector = when (category) {
    TutorialCategory.GETTING_STARTED -> Icons.Outlined.RocketLaunch
    TutorialCategory.LEARN_PIANO -> Icons.Outlined.School
    TutorialCategory.CREATE_MUSIC -> Icons.Outlined.GraphicEq
    TutorialCategory.SHEET_MUSIC -> Icons.AutoMirrored.Outlined.MenuBook
    TutorialCategory.CONNECT_PIANO -> Icons.Outlined.Cable
    TutorialCategory.AI_TOOLS -> Icons.Outlined.AutoAwesome
    TutorialCategory.ADVANCED -> Icons.Outlined.ViewInAr
}

/**
 * Dedicated "Tutorials & Help Center" section embedded directly inside HomeLibraryScreen.
 */
@Composable
fun HomeTutorialCenterSection(
    progress: TutorialProgressSnapshot,
    onOpenTutorial: (TutorialArticle) -> Unit,
    onViewAll: (TutorialCategory?) -> Unit,
    onOpenFaq: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    val allTutorials = remember { TutorialCatalog.all }
    val completedCount = remember(progress.completedIds) {
        allTutorials.count { it.id in progress.completedIds }
    }
    val progressFrac = if (allTutorials.isEmpty()) 0f else completedCount.toFloat() / allTutorials.size
    val searchResults = remember(searchQuery) {
        if (searchQuery.isBlank()) emptyList() else TutorialCatalog.search(searchQuery).take(5)
    }
    val recentArticles = remember(progress.recentlyViewedIds) {
        progress.recentlyViewedIds.mapNotNull { TutorialCatalog.findById(it) }.take(4)
    }
    val recommended = remember(progress.completedIds) {
        TutorialCatalog.recommendedIds.mapNotNull { TutorialCatalog.findById(it) }
            .sortedBy { if (it.id in progress.completedIds) 1 else 0 }
    }

    Surface(
        color = c.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.9.dp, c.border),
        modifier = modifier.fillMaxWidth().testTag("home_tutorial_center_section")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Progress + View All
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.MenuBook, contentDescription = null, tint = c.secondary, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Tutorials & Help Center",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary
                        )
                    }
                    Text(
                        text = "$completedCount / ${allTutorials.size} bài hoàn thành · Hướng dẫn đầy đủ mọi tính năng",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary
                    )
                }
                TextButton(
                    onClick = { onViewAll(null) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("home_view_all_tutorials_btn")
                ) {
                    Text("Xem tất cả", color = c.secondary, fontWeight = FontWeight.Bold)
                }
            }

            // Overall Progress Bar
            LinearProgressIndicator(
                progress = { progressFrac },
                color = Color(0xFF56D89B),
                trackColor = c.surfaceElevated,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp))
            )

            // Quick Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm hướng dẫn (VD: MIDI, Keys, OMR, Bass, WAV...)", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = "Tìm hướng dẫn", modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Xoá", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.secondary,
                    unfocusedBorderColor = c.border,
                    focusedContainerColor = c.bg,
                    unfocusedContainerColor = c.bg
                ),
                modifier = Modifier.fillMaxWidth().testTag("home_tutorial_search_input")
            )

            // Instant search preview results
            if (searchQuery.isNotBlank()) {
                if (searchResults.isEmpty()) {
                    Text("Không tìm thấy hướng dẫn phù hợp. Thử từ khoá khác hoặc mở FAQ.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        searchResults.forEach { art ->
                            CompactTutorialRowCard(
                                article = art,
                                isCompleted = art.id in progress.completedIds,
                                onClick = { onOpenTutorial(art) }
                            )
                        }
                    }
                }
            }

            // Recently Viewed / Continue Learning
            if (recentArticles.isNotEmpty() && searchQuery.isBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Xem gần đây & Tiếp tục học", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentArticles, key = { it.id }) { art ->
                            MiniTutorialCard(
                                article = art,
                                isCompleted = art.id in progress.completedIds,
                                onClick = { onOpenTutorial(art) }
                            )
                        }
                    }
                }
            }

            // Recommended Tutorials
            if (searchQuery.isBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Đề xuất cho bạn", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recommended, key = { it.id }) { art ->
                            MiniTutorialCard(
                                article = art,
                                isCompleted = art.id in progress.completedIds,
                                onClick = { onOpenTutorial(art) }
                            )
                        }
                    }
                }

                // 7 Category Cards Row/Grid
                Text("Chủ đề hướng dẫn (7 nhóm)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TutorialCategory.entries, key = { it.name }) { cat ->
                        val itemsInCat = TutorialCatalog.byCategory(cat)
                        val doneInCat = itemsInCat.count { it.id in progress.completedIds }
                        val catCol = Color(cat.colorArgb)
                        Surface(
                            onClick = { onViewAll(cat) },
                            color = c.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, catCol.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .width(154.dp)
                                .testTag("home_tutorial_cat_${cat.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(catCol.copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(tutorialCategoryIcon(cat), contentDescription = null, tint = catCol, modifier = Modifier.size(17.dp))
                                    }
                                    Text("$doneInCat/${itemsInCat.size}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = catCol)
                                }
                                Text(cat.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cat.subtitle, fontSize = 10.sp, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp)
                                LinearProgressIndicator(
                                    progress = { if (itemsInCat.isEmpty()) 0f else doneInCat.toFloat() / itemsInCat.size },
                                    color = catCol,
                                    trackColor = c.bg,
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(99.dp))
                                )
                            }
                        }
                    }
                }

                // Quick FAQ & View All footer bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenFaq,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.9.dp, c.border),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Quiz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("FAQ & Sửa lỗi", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = { onViewAll(null) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = c.secondary, contentColor = c.onSecondary),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Tất cả bài (${allTutorials.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Full "View All Tutorials" Library Page with search, category/level filters,
 * progress tracking, walkthrough settings, and expandable FAQ & troubleshooting tab.
 */
@Composable
fun TutorialLibraryScreen(
    initialCategory: TutorialCategory? = null,
    initialShowFaq: Boolean = false,
    progress: TutorialProgressSnapshot,
    onOpenTutorial: (TutorialArticle) -> Unit,
    onToggleAutoWalkthroughs: (Boolean) -> Unit,
    onResetWalkthroughs: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var selectedLevel by remember { mutableStateOf<TutorialLevel?>(null) }
    var showingFaq by remember(initialShowFaq) { mutableStateOf(initialShowFaq) }
    var settingsMenuOpen by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    val filtered = remember(searchQuery, selectedCategory, selectedLevel) {
        TutorialCatalog.search(searchQuery, selectedCategory, selectedLevel)
    }
    val grouped = remember(filtered) { filtered.groupBy { it.subcategory } }
    val completedCount = remember(progress.completedIds) {
        TutorialCatalog.all.count { it.id in progress.completedIds }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize().background(c.bg)
    ) {
        val isWide = maxWidth >= 720.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Surface(color = c.surface, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("tutorials_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = c.textPrimary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Trung tâm Hướng dẫn", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = c.textPrimary)
                            Text(
                                "$completedCount / ${TutorialCatalog.all.size} bài đã hoàn thành · Phủ đủ 13 mô-đun",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary
                            )
                        }
                        Box {
                            IconButton(onClick = { settingsMenuOpen = true }, modifier = Modifier.testTag("tutorials_settings_menu")) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "Tuỳ chọn walkthrough", tint = c.textSecondary)
                            }
                            DropdownMenu(expanded = settingsMenuOpen, onDismissRequest = { settingsMenuOpen = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (progress.disableAutoWalkthroughs) "Bật lại gợi ý lần đầu" else "Tắt gợi ý tự động lần đầu"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.TipsAndUpdates, contentDescription = null) },
                                    onClick = {
                                        onToggleAutoWalkthroughs(!progress.disableAutoWalkthroughs)
                                        settingsMenuOpen = false
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Đặt lại tất cả Walkthrough") },
                                    leadingIcon = { Icon(Icons.Outlined.Replay, contentDescription = null) },
                                    onClick = {
                                        onResetWalkthroughs()
                                        settingsMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    // Mode toggle: Guides vs FAQ
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { showingFaq = false },
                            color = if (!showingFaq) c.secondaryContainer else c.surfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.9.dp, if (!showingFaq) c.secondary else c.border),
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("tutorials_mode_guides")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("Thư viện (${filtered.size})", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (!showingFaq) c.secondary else c.textSecondary)
                            }
                        }
                        Surface(
                            onClick = { showingFaq = true },
                            color = if (showingFaq) c.secondaryContainer else c.surfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.9.dp, if (showingFaq) c.secondary else c.border),
                            modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("tutorials_mode_faq")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("FAQ & Khắc phục (${TutorialCatalog.faqs.size})", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (showingFaq) c.secondary else c.textSecondary)
                            }
                        }
                    }

                    if (!showingFaq) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Tìm tính năng, nút bấm, định dạng...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Xoá") }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("tutorials_library_search")
                        )

                        // Category Filter Strip
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                label = { Text("Tất cả", fontSize = 11.5.sp) }
                            )
                            TutorialCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                    label = { Text(cat.title, fontSize = 11.5.sp) }
                                )
                            }
                        }

                        // Level Filter Strip
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TutorialLevel.entries.forEach { lvl ->
                                val col = Color(lvl.colorArgb)
                                FilterChip(
                                    selected = selectedLevel == lvl,
                                    onClick = { selectedLevel = if (selectedLevel == lvl) null else lvl },
                                    label = { Text(lvl.label, fontSize = 11.sp, color = if (selectedLevel == lvl) col else c.textSecondary) }
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.7.dp, color = c.border)

            if (showingFaq) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().widthIn(max = 920.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(TutorialCatalog.faqs, key = { it.id }) { faq ->
                        var expanded by remember { mutableStateOf(false) }
                        val catCol = Color(faq.category.colorArgb)
                        Surface(
                            onClick = { expanded = !expanded },
                            color = c.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.8.dp, c.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Outlined.HelpOutline, contentDescription = null, tint = catCol, modifier = Modifier.size(18.dp))
                                    Text(faq.question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.textPrimary, modifier = Modifier.weight(1f))
                                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = c.textMuted)
                                }
                                AnimatedVisibility(visible = expanded) {
                                    Text(faq.answer, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, lineHeight = 19.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().widthIn(max = 960.dp).align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (grouped.isEmpty()) {
                        item {
                            Text("Không có hướng dẫn nào khớp bộ lọc hiện tại.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                        }
                    } else {
                        grouped.forEach { (subcat, articles) ->
                            item(key = "hdr_$subcat") {
                                Text(subcat.uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = c.secondary)
                            }
                            if (isWide) {
                                val rows = articles.chunked(2)
                                items(rows.size, key = { "row_${subcat}_$it" }) { rIdx ->
                                    val pair = rows[rIdx]
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        pair.forEach { art ->
                                            FullTutorialCard(
                                                article = art,
                                                isCompleted = art.id in progress.completedIds,
                                                onClick = { onOpenTutorial(art) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(articles, key = { it.id }) { art ->
                                    FullTutorialCard(
                                        article = art,
                                        isCompleted = art.id in progress.completedIds,
                                        onClick = { onOpenTutorial(art) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Optional first-time contextual walkthrough shown once per major screen (skippable, replayable, disable-able).
 */
@Composable
fun FirstTimeWalkthroughDialog(
    context: TutorialModuleContext,
    onOpenFullGuide: () -> Unit,
    onSkip: () -> Unit,
    onDisableForever: () -> Unit
) {
    val c = StudioTheme.colors
    AlertDialog(
        onDismissRequest = onSkip,
        containerColor = c.surface,
        icon = { Icon(Icons.Outlined.TipsAndUpdates, contentDescription = null, tint = c.secondary) },
        title = {
            Text("Chào mừng tới ${context.shortTitle}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = c.textPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(context.walkthroughSummary, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, lineHeight = 18.sp)
                context.walkthroughBullets.forEach { b ->
                    Text("• $b", style = MaterialTheme.typography.bodySmall, color = c.textPrimary, lineHeight = 18.sp)
                }
                TextButton(
                    onClick = onDisableForever,
                    contentPadding = PaddingValues(horizontal = 0.dp)
                ) {
                    Text("Không hiện lại gợi ý lần đầu", fontSize = 11.sp, color = c.textMuted)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenFullGuide,
                colors = ButtonDefaults.buttonColors(containerColor = c.secondary, contentColor = c.onSecondary)
            ) {
                Text("Xem hướng dẫn", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text("Bỏ qua", color = c.textSecondary) }
        }
    )
}

@Composable
private fun MiniTutorialCard(
    article: TutorialArticle,
    isCompleted: Boolean,
    onClick: () -> Unit
) {
    val c = StudioTheme.colors
    val catCol = Color(article.category.colorArgb)
    Surface(
        onClick = onClick,
        color = c.surfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.8.dp, if (isCompleted) Color(0xFF56D89B).copy(alpha = 0.6f) else c.border),
        modifier = Modifier.width(210.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TutorialTagBadge(article.level.label, Color(article.level.colorArgb))
                if (isCompleted) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Hoàn thành", tint = Color(0xFF56D89B), modifier = Modifier.size(16.dp))
                } else {
                    Text("${article.estimatedMinutes}p", fontSize = 10.sp, color = c.textMuted)
                }
            }
            Text(article.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(article.category.title, fontSize = 10.sp, color = catCol, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CompactTutorialRowCard(
    article: TutorialArticle,
    isCompleted: Boolean,
    onClick: () -> Unit
) {
    val c = StudioTheme.colors
    val catCol = Color(article.category.colorArgb)
    Surface(
        onClick = onClick,
        color = c.surfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.7.dp, c.border),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(catCol))
            Column(modifier = Modifier.weight(1f)) {
                Text(article.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${article.category.title} · ${article.level.label} · ${article.availability.label}", fontSize = 10.sp, color = c.textSecondary, maxLines = 1)
            }
            if (isCompleted) Icon(Icons.Filled.CheckCircle, contentDescription = "Đã học", tint = Color(0xFF56D89B), modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FullTutorialCard(
    article: TutorialArticle,
    isCompleted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    val catCol = Color(article.category.colorArgb)
    Surface(
        onClick = onClick,
        color = c.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.8.dp, if (isCompleted) Color(0xFF56D89B).copy(alpha = 0.65f) else c.border),
        modifier = modifier.fillMaxWidth().testTag("tutorial_card_${article.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    TutorialTagBadge(article.category.title, catCol)
                    TutorialTagBadge(article.level.label, Color(article.level.colorArgb))
                    if (article.availability != TutorialAvailability.AVAILABLE) {
                        TutorialTagBadge(article.availability.label, Color(article.availability.colorArgb))
                    }
                }
                if (isCompleted) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Đã hoàn thành", tint = Color(0xFF56D89B), modifier = Modifier.size(18.dp))
                }
            }
            Text(article.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = c.textPrimary)
            Text(article.subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${article.steps.size} bước · ~${article.estimatedMinutes} phút", fontSize = 10.5.sp, color = c.textMuted)
        }
    }
}
