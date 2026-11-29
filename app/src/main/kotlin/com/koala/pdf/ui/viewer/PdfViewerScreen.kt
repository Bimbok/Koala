package com.koala.pdf.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfEngine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    source: PdfDocumentSource,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var engine by remember { mutableStateOf<PdfEngine?>(null) }
    var isReady by remember { mutableStateOf(false) }
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Viewer states
    var viewMode by remember { mutableStateOf(PdfViewMode.CONTINUOUS) }
    var colorMode by remember { mutableStateOf(PdfColorMode.NORMAL) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showTextSelectionSheet by remember { mutableStateOf(false) }

    // Zoom and pan states
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // Scroll states
    val lazyListState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { pageCount })

    // Active page tracking
    val currentPage by remember(viewMode, pageCount) {
        derivedStateOf {
            if (pageCount <= 0) 1
            else if (viewMode == PdfViewMode.CONTINUOUS) {
                (lazyListState.firstVisibleItemIndex + 1).coerceIn(1, pageCount)
            } else {
                (pagerState.currentPage + 1).coerceIn(1, pageCount)
            }
        }
    }

    // Initialize PdfEngine
    DisposableEffect(source) {
        val eng = PdfEngine(context, source)
        engine = eng

        scope.launch {
            val success = eng.initialize()
            if (success) {
                pageCount = eng.pageCount
                isReady = true
            } else {
                errorMessage = "Failed to load PDF document."
            }
        }

        onDispose {
            eng.close()
            engine = null
        }
    }

    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    fun jumpToPage(targetPage: Int) {
        val clamped = targetPage.coerceIn(1, pageCount.coerceAtLeast(1))
        scope.launch {
            if (viewMode == PdfViewMode.CONTINUOUS) {
                lazyListState.scrollToItem(clamped - 1)
            } else {
                pagerState.scrollToPage(clamped - 1)
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = if (colorMode == PdfColorMode.NIGHT) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surfaceContainer
    ) {
        if (!isReady) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (errorMessage != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            return@Surface
        }

        val activeEngine = engine ?: return@Surface

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            // Single tap toggles full screen immersive mode
                            isFullscreen = !isFullscreen
                        },
                        onDoubleTap = { tapOffset ->
                            // Double tap toggles zoom
                            if (scale > 1.1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                                offset = Offset(
                                    x = (size.width / 2f - tapOffset.x) * 1.5f,
                                    y = (size.height / 2f - tapOffset.y) * 1.5f
                                )
                            }
                        },
                        onLongPress = {
                            // Long press opens text selection & copy tool
                            showTextSelectionSheet = true
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = newScale
                        if (newScale > 1f) {
                            val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                            val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                            offset = Offset(
                                x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                            )
                        } else {
                            offset = Offset.Zero
                        }
                    }
                }
        ) {
            // PDF Pages Viewport
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            ) {
                if (viewMode == PdfViewMode.CONTINUOUS) {
                    LazyColumn(
                        state = lazyListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = if (isFullscreen) 16.dp else 72.dp,
                            bottom = if (isFullscreen) 56.dp else 120.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pageCount, key = { it }) { index ->
                            PdfPageView(
                                engine = activeEngine,
                                pageIndex = index,
                                colorMode = colorMode
                            )
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = if (isFullscreen) 16.dp else 72.dp,
                                bottom = if (isFullscreen) 56.dp else 120.dp
                            )
                    ) { pageIndex ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            PdfPageView(
                                engine = activeEngine,
                                pageIndex = pageIndex,
                                colorMode = colorMode
                            )
                        }
                    }
                }
            }

            // Top App Bar (Slides in/out)
            AnimatedVisibility(
                visible = !isFullscreen,
                enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                TopAppBar(
                    modifier = Modifier.statusBarsPadding(),
                    title = {
                        Column {
                            Text(
                                text = source.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Page $currentPage of $pageCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = "Back",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    },
                    actions = {
                        // Select & Copy Text button
                        IconButton(onClick = { showTextSelectionSheet = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_content_copy),
                                contentDescription = "Select & Copy Text",
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Jump to page
                        IconButton(onClick = { showJumpDialog = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_jump_to_page),
                                contentDescription = "Jump to page",
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // View mode toggle (Continuous vs Paged)
                        IconButton(
                            onClick = {
                                val current = currentPage
                                viewMode = if (viewMode == PdfViewMode.CONTINUOUS) {
                                    PdfViewMode.PAGED
                                } else {
                                    PdfViewMode.CONTINUOUS
                                }
                                jumpToPage(current)
                            }
                        ) {
                            Icon(
                                painter = painterResource(
                                    if (viewMode == PdfViewMode.CONTINUOUS) R.drawable.ic_view_carousel
                                    else R.drawable.ic_view_stream
                                ),
                                contentDescription = "Toggle view mode",
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Color mode toggle (Normal -> Night -> Sepia)
                        IconButton(
                            onClick = {
                                colorMode = when (colorMode) {
                                    PdfColorMode.NORMAL -> PdfColorMode.NIGHT
                                    PdfColorMode.NIGHT -> PdfColorMode.SEPIA
                                    PdfColorMode.SEPIA -> PdfColorMode.NORMAL
                                }
                            }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_contrast),
                                contentDescription = "Reading theme: ${colorMode.label}",
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Document info
                        IconButton(onClick = { showInfoSheet = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_info),
                                contentDescription = "Document Info",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }

            // Bottom Scrubber Bar (Slides in/out)
            AnimatedVisibility(
                visible = !isFullscreen,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                    shadowElevation = 4.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Page $currentPage",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (scale > 1.05f) {
                                Text(
                                    text = "${(scale * 100).roundToInt()}% zoom",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(
                                text = "Total $pageCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (pageCount > 1) {
                            Slider(
                                value = currentPage.toFloat(),
                                onValueChange = { newPageFloat ->
                                    jumpToPage(newPageFloat.roundToInt())
                                },
                                valueRange = 1f..pageCount.toFloat(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // Floating Page Badge in Fullscreen mode
            AnimatedVisibility(
                visible = isFullscreen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    shadowElevation = 6.dp,
                    onClick = { isFullscreen = false }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$currentPage / $pageCount",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (scale > 1.05f) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "• ${(scale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Snackbar Host
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (isFullscreen) 64.dp else 110.dp)
            )
        }
    }

    // Dialogs & Sheets
    if (showJumpDialog) {
        JumpToPageDialog(
            currentPage = currentPage,
            pageCount = pageCount,
            onDismiss = { showJumpDialog = false },
            onJump = { target ->
                jumpToPage(target)
            }
        )
    }

    if (showInfoSheet) {
        DocumentInfoSheet(
            source = source,
            pageCount = pageCount,
            onDismiss = { showInfoSheet = false }
        )
    }

    val currentEngine = engine
    if (showTextSelectionSheet && currentEngine != null) {
        TextSelectionSheet(
            engine = currentEngine,
            pageIndex = (currentPage - 1).coerceAtLeast(0),
            onDismiss = { showTextSelectionSheet = false },
            onCopiedFeedback = { message ->
                scope.launch {
                    snackbarHostState.showSnackbar(message)
                }
            }
        )
    }
}
