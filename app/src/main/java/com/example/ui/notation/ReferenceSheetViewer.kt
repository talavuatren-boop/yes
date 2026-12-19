package com.example.ui.notation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.SheetConversionUiState
import com.example.ai.TranscriptionEngineMode
import com.example.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs

@Composable
fun ReferenceSheetViewer(
    file: File,
    title: String,
    isPdf: Boolean,
    conversionState: SheetConversionUiState = SheetConversionUiState.Idle,
    engineMode: TranscriptionEngineMode = TranscriptionEngineMode.ON_DEVICE_STUDIO_AI,
    onToggleEngineMode: (TranscriptionEngineMode) -> Unit = {},
    onBack: () -> Unit,
    onConvertToNotation: () -> Unit,
    onConvertOfflineFallback: () -> Unit = onConvertToNotation,
    onCancelConversion: () -> Unit = {},
    onNavigateToAiLab: () -> Unit,
    comparisonMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = StudioTheme.colors
    var pageCount by remember(file) { mutableIntStateOf(1) }
    var currentPage by remember(file) { mutableIntStateOf(0) }
    var continuousScroll by remember(file) { mutableStateOf(true) }
    var zoom by remember(file) { mutableFloatStateOf(1.0f) }
    var loadError by remember(file) { mutableStateOf<String?>(null) }
    var retryTrigger by remember(file) { mutableIntStateOf(0) }

    // Store Compose ImageBitmap without manual .recycle() so draw passes never touch recycled bitmaps
    val pageImages = remember(file) { mutableStateMapOf<Int, ImageBitmap>() }
    var singleImage by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    val pdfMutex = remember(file) { Mutex() }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Single sequential loader + page window renderer: never cancels PdfRenderer.openPage mid-flight
    LaunchedEffect(file, isPdf, retryTrigger) {
        loadError = null
        try {
            if (!file.exists() || file.length() <= 0L) {
                throw IllegalStateException("Không tìm thấy tệp hoặc tệp rỗng.")
            }

            if (!isPdf) {
                val img = withContext(Dispatchers.IO) {
                    val decoded = decodeDownsampledImage(file, maxDim = 2048)
                        ?: throw IllegalStateException("Ảnh bản nhạc bị hỏng hoặc không hỗ trợ.")
                    decoded.asImageBitmap()
                }
                pageCount = 1
                singleImage = img
                return@LaunchedEffect
            }

            val total = withContext(Dispatchers.IO) {
                if (!hasValidPdfSignature(file)) {
                    throw IllegalStateException("Tệp không đúng định dạng PDF (có thể là trang web lỗi).")
                }
                pdfMutex.withLock {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { pdf ->
                            pdf.pageCount.coerceAtLeast(1)
                        }
                    }
                }
            }
            pageCount = total

            snapshotFlow { currentPage }
                .distinctUntilChanged()
                .collect { targetPage ->
                    withContext(Dispatchers.IO) {
                        pdfMutex.withLock {
                            if (!file.exists()) return@withLock
                            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                                PdfRenderer(pfd).use { pdf ->
                                    val safeTotal = pdf.pageCount.coerceAtLeast(1)
                                    val start = (targetPage - 1).coerceAtLeast(0)
                                    val end = (targetPage + 3).coerceAtMost(safeTotal - 1)
                                    for (idx in start..end) {
                                        if (!pageImages.containsKey(idx)) {
                                            pdf.openPage(idx).use { page ->
                                                val pw = page.width.coerceAtLeast(1)
                                                val ph = page.height.coerceAtLeast(1)
                                                val targetW = 1240
                                                val targetH = ((targetW.toFloat() / pw) * ph).toInt().coerceIn(120, 2400)
                                                val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                                bmp.eraseColor(android.graphics.Color.WHITE)
                                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                                val img = bmp.asImageBitmap()
                                                withContext(Dispatchers.Main) { pageImages[idx] = img }
                                            }
                                        }
                                    }
                                    withContext(Dispatchers.Main) {
                                        val keysToDrop = pageImages.keys.filter { abs(it - targetPage) > 4 }
                                        keysToDrop.forEach { pageImages.remove(it) }
                                    }
                                }
                            }
                        }
                    }
                }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            loadError = "Lỗi đọc bản nhạc: ${e.message ?: "Không thể mở tệp"}"
        }
    }

    // Track current visible page in continuous scroll mode
    LaunchedEffect(listState.firstVisibleItemIndex, continuousScroll, pageCount) {
        if (continuousScroll && isPdf && pageCount > 0) {
            currentPage = listState.firstVisibleItemIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        }
    }

    val isConverting = conversionState is SheetConversionUiState.Converting

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        // Two-Row Clean Header with Prominent Back Button & Controls
        Surface(
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!comparisonMode) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("reference_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Quay về",
                                    tint = c.textPrimary
                                )
                            }
                        }

                        Surface(
                            color = c.primaryContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (comparisonMode) "SRC" else if (isPdf) "PDF" else "IMG",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (comparisonMode) "Original: $title" else title,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isPdf) "$pageCount trang · ${if (comparisonMode) "Source PDF" else "Trình đọc PDF"}" else if (comparisonMode) "Source Image" else "Ảnh bản nhạc",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textSecondary
                            )
                        }
                    }

                    if (!comparisonMode) {
                        Button(
                            onClick = onConvertToNotation,
                            enabled = !isConverting && loadError == null,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.secondary,
                                contentColor = c.onSecondary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 38.dp)
                                .testTag("convert_reference_ai_button")
                        ) {
                            if (isConverting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = c.onSecondary
                                )
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (isConverting) "Đang dịch..." else "Dịch Sheet",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("close_source_comparison_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close source comparison",
                                tint = c.textSecondary
                            )
                        }
                    }
                }

                // Row 2: Page switcher + Scroll/Single + Zoom
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isPdf && pageCount > 1) {
                        IconButton(
                            onClick = {
                                val prev = (currentPage - 1).coerceAtLeast(0)
                                currentPage = prev
                                if (continuousScroll) scope.launch { listState.animateScrollToItem(prev) }
                            },
                            enabled = currentPage > 0,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Trang trước", modifier = Modifier.size(18.dp))
                        }
                        Text(
                            text = "${currentPage + 1}/$pageCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textPrimary
                        )
                        IconButton(
                            onClick = {
                                val next = (currentPage + 1).coerceAtMost(pageCount - 1)
                                currentPage = next
                                if (continuousScroll) scope.launch { listState.animateScrollToItem(next) }
                            },
                            enabled = currentPage < pageCount - 1,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Trang sau", modifier = Modifier.size(18.dp))
                        }

                        FilterChip(
                            selected = continuousScroll,
                            onClick = { continuousScroll = !continuousScroll },
                            shape = RoundedCornerShape(50),
                            label = {
                                Text(
                                    if (continuousScroll) "Cuộn dọc" else "Từng trang",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    IconButton(
                        onClick = { zoom = (zoom - 0.2f).coerceAtLeast(0.75f) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Outlined.ZoomOut, contentDescription = "Thu nhỏ", modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = "${(zoom * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.onPrimaryContainer,
                        modifier = Modifier.testTag("pdf_zoom_label")
                    )
                    IconButton(
                        onClick = { zoom = (zoom + 0.2f).coerceAtMost(2.5f) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Outlined.ZoomIn, contentDescription = "Phóng to", modifier = Modifier.size(16.dp))
                    }
                    TextButton(
                        onClick = { zoom = 1.0f },
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text("Vừa khung", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                    }

                    if (!comparisonMode) {
                        FilterChip(
                            selected = true,
                            onClick = { onToggleEngineMode(TranscriptionEngineMode.ON_DEVICE_STUDIO_AI) },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = c.successContainer,
                                selectedLabelColor = c.success
                            ),
                            label = {
                                Text(
                                    text = engineMode.shortLabel,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier.testTag("reference_engine_mode_chip")
                        )
                    }
                }
            }
        }

        // AI Conversion Progress / CTA Strip
        if (loadError == null && !comparisonMode) {
            when (conversionState) {
                is SheetConversionUiState.Converting -> {
                    Surface(
                        color = c.secondaryContainer.copy(alpha = 0.88f),
                        border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = conversionState.detail,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.onSecondaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onCancelConversion, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("Hủy", style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                }
                            }
                            LinearProgressIndicator(
                                color = c.onSecondaryContainer,
                                trackColor = c.bg,
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                            if (conversionState.streamedChars > 0) {
                                Text(
                                    text = "Đang xử lý trực tiếp trên máy (${conversionState.streamedChars.coerceAtMost(100)}%)...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary
                                )
                            }
                        }
                    }
                }
                is SheetConversionUiState.Error -> {
                    Surface(
                        color = c.errorSurface,
                        border = BorderStroke(0.8.dp, c.error.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = c.error, modifier = Modifier.size(18.dp))
                                Text(
                                    text = conversionState.message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.textSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = onConvertToNotation) {
                                    Text("Thử lại", style = MaterialTheme.typography.labelMedium, color = c.onSecondaryContainer)
                                }
                            }
                        }
                    }
                }
                SheetConversionUiState.Idle -> {
                    Surface(
                        color = c.surfaceElevated,
                        border = BorderStroke(0.8.dp, c.hairlineAccent.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clickable(onClick = onConvertToNotation)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = c.onSecondaryContainer, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Dịch bản PDF/ảnh này ngay trên máy (On-Device OMR · Miễn phí 100%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Chuyển ngay",
                                style = MaterialTheme.typography.labelSmall,
                                color = c.onSecondaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Multi-Page Sheet Canvas
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(c.bg)
        ) {
            val baseWidth = (maxWidth - 24.dp).coerceAtLeast(240.dp)
            val pageWidth = baseWidth * zoom
            val hScroll = rememberScrollState()

            if (loadError != null) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = c.error, modifier = Modifier.size(36.dp))
                        Text(loadError!!, color = c.error, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) {
                                Text("Quay về")
                            }
                            Button(
                                onClick = { retryTrigger++ },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
                            ) {
                                Text("Thử lại")
                            }
                            OutlinedButton(onClick = onNavigateToAiLab, shape = RoundedCornerShape(12.dp)) {
                                Text("AI Tools")
                            }
                        }
                    }
                }
            } else if (isPdf) {
                val pdfListWidth = maxOf(maxWidth, pageWidth + 24.dp)
                if (continuousScroll) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .width(pdfListWidth)
                                .fillMaxHeight()
                                .testTag("pdf_multipage_list"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            items((0 until pageCount).toList(), key = { it }) { pageIndex ->
                                val img = pageImages[pageIndex]
                                PdfSheetPageCard(
                                    pageNumber = pageIndex + 1,
                                    totalPages = pageCount,
                                    bitmap = img,
                                    title = title,
                                    modifier = Modifier.width(pageWidth)
                                )
                            }
                        }
                    }
                } else {
                    val img = pageImages[currentPage]
                    val singlePageVScroll = rememberScrollState(0)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                            .verticalScroll(singlePageVScroll)
                            .padding(12.dp),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        PdfSheetPageCard(
                            pageNumber = currentPage + 1,
                            totalPages = pageCount,
                            bitmap = img,
                            title = title,
                            modifier = Modifier.width(pageWidth)
                        )
                    }
                }
            } else {
                val img = singleImage
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(hScroll)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (img != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MusicPaperBorder),
                            modifier = Modifier
                                .width(pageWidth)
                                .clip(RoundedCornerShape(14.dp))
                        ) {
                            Image(
                                bitmap = img,
                                contentDescription = title,
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        CircularProgressIndicator(color = c.onPrimaryContainer)
                    }
                }
            }
        }
    }
}

private fun hasValidPdfSignature(file: File): Boolean {
    return runCatching {
        FileInputStream(file).use { input ->
            val buf = ByteArray(1024)
            val read = input.read(buf)
            if (read < 5) return@use false
            val head = buf.copyOfRange(0, read).toString(Charsets.US_ASCII)
            head.contains("%PDF-")
        }
    }.getOrDefault(false)
}

private fun decodeDownsampledImage(file: File, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
    val rotationDeg = runCatching {
        when (ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
    if (rotationDeg == 0f) return decoded
    val matrix = Matrix().apply { postRotate(rotationDeg) }
    val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (rotated !== decoded) decoded.recycle()
    return rotated
}

@Composable
private fun PdfSheetPageCard(
    pageNumber: Int,
    totalPages: Int,
    bitmap: ImageBitmap?,
    title: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MusicPaperBorder),
        modifier = modifier.clip(RoundedCornerShape(14.dp))
    ) {
        if (bitmap != null) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "$title page $pageNumber of $totalPages",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth()
                )
                if (totalPages > 1) {
                    Surface(
                        color = StudioBadgeOverlay,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "$pageNumber / $totalPages",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.707f)
                    .background(MusicPaper),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = MusicInkSubtle, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    Text("Đang tải trang $pageNumber...", style = MaterialTheme.typography.labelSmall, color = MusicInkSubtle)
                }
            }
        }
    }
}
