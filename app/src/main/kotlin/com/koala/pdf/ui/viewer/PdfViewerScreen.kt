package com.koala.pdf.ui.viewer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfEngine
import com.koala.pdf.core.PdfInitResult
import com.koala.pdf.core.PdfTextSelection
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class SelectionDragRequest(
    val pageIndex: Int,
    val startPoint: Point,
    val stopPoint: Point,
    val startIndex: Int = -1,
    val stopIndex: Int = -1
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    source: PdfDocumentSource,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activityWindow = LocalActivity.current?.window
    val view = LocalView.current
    val systemBarsController = remember(activityWindow, view) {
        activityWindow?.let { WindowCompat.getInsetsController(it, view) }
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var engine by remember { mutableStateOf<PdfEngine?>(null) }
    var isReady by remember { mutableStateOf(false) }
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Viewer states
    var viewMode by rememberSaveable { mutableStateOf(PdfViewMode.CONTINUOUS) }
    var colorMode by rememberSaveable { mutableStateOf(PdfColorMode.NORMAL) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var isPasswordRetry by remember { mutableStateOf(false) }

    // Zoom and pan states
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // Selection and link navigation states
    var activeSelection by remember { mutableStateOf<PdfTextSelection?>(null) }
    var isDraggingHandle by remember { mutableStateOf(false) }
    val isDraggingHandleState by rememberUpdatedState(isDraggingHandle)
    var containerCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val selectionDragFlow = remember {
        MutableSharedFlow<SelectionDragRequest>(
            replay = 0,
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )
    }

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

    fun loadDocument(eng: PdfEngine, password: String? = null) {
        scope.launch {
            when (val result = eng.initialize(password)) {
                is PdfInitResult.Success -> {
                    pageCount = eng.pageCount
                    isReady = true
                    showPasswordDialog = false
                    isPasswordRetry = false
                    errorMessage = null
                }
                is PdfInitResult.PasswordRequired -> {
                    showPasswordDialog = true
                    isPasswordRetry = result.isRetry
                    errorMessage = null
                }
                is PdfInitResult.Error -> {
                    showPasswordDialog = false
                    errorMessage = result.message
                }
            }
        }
    }

    // Initialize PdfEngine
    DisposableEffect(source) {
        val eng = PdfEngine(context, source)
        engine = eng
        loadDocument(eng)

        onDispose {
            eng.close()
            engine = null
        }
    }

    LaunchedEffect(systemBarsController, isFullscreen) {
        val controller = systemBarsController ?: return@LaunchedEffect
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(systemBarsController) {
        onDispose {
            systemBarsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(engine, isReady) {
        val eng = engine ?: return@LaunchedEffect
        if (!isReady) return@LaunchedEffect
        selectionDragFlow.collect { req ->
            val updated = eng.selectText(
                pageIndex = req.pageIndex,
                startPoint = req.startPoint,
                stopPoint = req.stopPoint,
                startIndex = req.startIndex,
                stopIndex = req.stopIndex
            )
            if (updated != null) {
                activeSelection = updated
            }
        }
    }

    BackHandler {
        if (activeSelection != null) {
            activeSelection = null
        } else if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    fun jumpToPage(targetPage: Int) {
        activeSelection = null
        val clamped = targetPage.coerceIn(1, pageCount.coerceAtLeast(1))
        scope.launch {
            if (viewMode == PdfViewMode.CONTINUOUS) {
                lazyListState.scrollToItem(clamped - 1)
            } else {
                pagerState.scrollToPage(clamped - 1)
            }
        }
    }

    fun handleDoubleTap(pageCoords: LayoutCoordinates?, localTapOffset: Offset) {
        if (scale > 1.1f) {
            scale = 1f
            offset = Offset.Zero
        } else {
            val cCoords = containerCoordinates
            val tapInContainer = if (
                cCoords != null && pageCoords != null &&
                cCoords.isAttached && pageCoords.isAttached
            ) {
                cCoords.localPositionOf(pageCoords, localTapOffset)
            } else {
                Offset(containerSize.width / 2f, containerSize.height / 2f)
            }
            scale = 2.5f
            val maxOffsetX = (containerSize.width * (2.5f - 1f)) / 2f
            val maxOffsetY = (containerSize.height * (2.5f - 1f)) / 2f
            offset = Offset(
                x = ((containerSize.width / 2f - tapInContainer.x) * 1.5f).coerceIn(-maxOffsetX, maxOffsetX),
                y = ((containerSize.height / 2f - tapInContainer.y) * 1.5f).coerceIn(-maxOffsetY, maxOffsetY)
            )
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
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = onBack) {
                            Text("Go Back")
                        }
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

        val onExternalLink: (android.net.Uri) -> Unit = { uri ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: Exception) {
                scope.launch {
                    snackbarHostState.showSnackbar("Unable to open link")
                }
            }
        }

        val onGotoLink: (Int) -> Unit = { targetPageIndex ->
            jumpToPage(targetPageIndex + 1)
        }

        val onLongPressSelect: (Int, Point) -> Unit = { pageIdx, point ->
            if (Build.VERSION.SDK_INT < 35) {
                scope.launch {
                    snackbarHostState.showSnackbar("Direct text selection requires Android 15 or higher")
                }
            } else {
                scope.launch {
                    val sel = activeEngine.selectText(pageIdx, point, point)
                    if (sel != null) {
                        activeSelection = sel
                    }
                }
            }
        }

        val onUpdateSelection: (Int, Point, Point, Int, Int) -> Unit = { pageIdx, startPt, stopPt, startIdx, stopIdx ->
            selectionDragFlow.tryEmit(
                SelectionDragRequest(
                    pageIndex = pageIdx,
                    startPoint = startPt,
                    stopPoint = stopPt,
                    startIndex = startIdx,
                    stopIndex = stopIdx
                )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { containerSize = it }
                .onGloballyPositioned { containerCoordinates = it }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (activeSelection != null) {
                                activeSelection = null
                            } else {
                                isFullscreen = !isFullscreen
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (isDraggingHandleState) return@detectTransformGestures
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
            @Composable
            fun PageContent(index: Int) {
                PdfPageView(
                    engine = activeEngine,
                    pageIndex = index,
                    colorMode = colorMode,
                    fitToViewport = viewMode == PdfViewMode.PAGED,
                    activeSelection = activeSelection,
                    onPageTap = { isFullscreen = !isFullscreen },
                    onPageDoubleTap = ::handleDoubleTap,
                    onExternalLinkClick = onExternalLink,
                    onGotoLinkClick = onGotoLink,
                    onLongPressSelect = onLongPressSelect,
                    onUpdateSelection = onUpdateSelection,
                    onClearSelection = { activeSelection = null },
                    onSelectionDragStateChange = { dragging -> isDraggingHandle = dragging }
                )
            }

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
                        userScrollEnabled = !isDraggingHandle,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 76.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(pageCount, key = { it }) { index ->
                            PageContent(index)
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        userScrollEnabled = !isDraggingHandle,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 76.dp, bottom = 16.dp)
                    ) { pageIndex ->
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            PageContent(pageIndex)
                        }
                    }
                }
            }

            // Floating, Rounded, Thinner Top Bar (Slides in/out)
            AnimatedVisibility(
                visible = !isFullscreen,
                enter = slideInVertically(animationSpec = tween(180), initialOffsetY = { -it }) +
                    fadeIn(animationSpec = tween(180)),
                exit = slideOutVertically(animationSpec = tween(180), targetOffsetY = { -it }) +
                    fadeOut(animationSpec = tween(150)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                KoalaFloatingTopBar(
                    title = source.displayName,
                    subtitle = "$currentPage / $pageCount",
                    onBack = onBack,
                    actions = {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_jump_to_page,
                            contentDescription = "Jump to page",
                            onClick = { showJumpDialog = true }
                        )
                        KoalaTopBarIconButton(
                            iconRes = if (viewMode == PdfViewMode.CONTINUOUS) R.drawable.ic_view_carousel else R.drawable.ic_view_stream,
                            contentDescription = "Toggle view mode",
                            onClick = {
                                val current = currentPage
                                activeSelection = null
                                viewMode = if (viewMode == PdfViewMode.CONTINUOUS) {
                                    PdfViewMode.PAGED
                                } else {
                                    PdfViewMode.CONTINUOUS
                                }
                                jumpToPage(current)
                            }
                        )
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_contrast,
                            contentDescription = "Reading theme: ${colorMode.label}",
                            onClick = {
                                colorMode = when (colorMode) {
                                    PdfColorMode.NORMAL -> PdfColorMode.NIGHT
                                    PdfColorMode.NIGHT -> PdfColorMode.SEPIA
                                    PdfColorMode.SEPIA -> PdfColorMode.NORMAL
                                }
                            }
                        )
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_info,
                            contentDescription = "Document Info",
                            onClick = { showInfoSheet = true }
                        )
                    }
                )
            }

            // Floating Selection Action Pill (Copy / Select All / Clear)
            AnimatedVisibility(
                visible = activeSelection != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 8.dp,
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val selection = activeSelection ?: return@FilledTonalButton
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Selected PDF text", selection.selectedText))
                                activeSelection = null
                                scope.launch {
                                    snackbarHostState.showSnackbar("Copied to clipboard")
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_content_copy),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Copy",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.width(4.dp))

                        TextButton(
                            onClick = {
                                val targetPageIndex = activeSelection?.pageIndex ?: (currentPage - 1)
                                scope.launch {
                                    val allSel = activeEngine.selectAllTextOnPage(targetPageIndex)
                                    if (allSel != null) {
                                        activeSelection = allSel
                                    } else {
                                        snackbarHostState.showSnackbar("Unable to select all text on this page")
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_select_all),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Select All",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        IconButton(
                            onClick = { activeSelection = null },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Clear selection",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Floating Page Badge in Fullscreen mode
            AnimatedVisibility(
                visible = isFullscreen && activeSelection == null,
                enter = fadeIn(animationSpec = tween(180)),
                exit = fadeOut(animationSpec = tween(150)),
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
                    .padding(bottom = 16.dp)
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

    if (showPasswordDialog) {
        val eng = engine
        PasswordPromptDialog(
            isRetry = isPasswordRetry,
            onUnlock = { password ->
                if (eng != null) {
                    loadDocument(eng, password)
                }
            },
            onCancel = {
                showPasswordDialog = false
                onBack()
            }
        )
    }
}
