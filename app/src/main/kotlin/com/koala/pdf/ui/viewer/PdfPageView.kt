package com.koala.pdf.ui.viewer

import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.koala.pdf.core.PdfEngine
import com.koala.pdf.core.PdfPageInfo
import com.koala.pdf.core.PdfPageLinks
import com.koala.pdf.core.PdfTextSelection
import kotlin.math.roundToInt

@Composable
fun PdfPageView(
    engine: PdfEngine,
    pageIndex: Int,
    colorMode: PdfColorMode,
    fitToViewport: Boolean = false,
    activeSelection: PdfTextSelection? = null,
    onPageTap: () -> Unit = {},
    onPageDoubleTap: (LayoutCoordinates?, Offset) -> Unit = { _, _ -> },
    onExternalLinkClick: (Uri) -> Unit = {},
    onGotoLinkClick: (Int) -> Unit = {},
    onLongPressSelect: (pageIndex: Int, pdfPoint: Point) -> Unit = { _, _ -> },
    onUpdateSelection: (
        pageIndex: Int,
        startPoint: Point,
        stopPoint: Point,
        startIndex: Int,
        stopIndex: Int
    ) -> Unit = { _, _, _, _, _ -> },
    onClearSelection: () -> Unit = {},
    onSelectionDragStateChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    // Calculate target width in physical pixels based on device screen width
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.roundToPx() }
    val renderTargetWidthPx = (screenWidthPx * 1.5f).toInt().coerceIn(720, 2400)

    var pageInfo by remember(engine, pageIndex) { mutableStateOf<PdfPageInfo?>(null) }
    var pageLinks by remember(engine, pageIndex) { mutableStateOf(PdfPageLinks()) }
    var bitmap by remember(engine, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(engine, pageIndex) { mutableStateOf(true) }
    var boxSize by remember(engine, pageIndex) { mutableStateOf(IntSize.Zero) }
    var pageCoordinates by remember(engine, pageIndex) { mutableStateOf<LayoutCoordinates?>(null) }

    LaunchedEffect(engine, pageIndex) {
        pageInfo = engine.getPageInfo(pageIndex)
        if (Build.VERSION.SDK_INT >= 35) {
            pageLinks = engine.getPageLinks(pageIndex)
        }
    }

    LaunchedEffect(engine, pageIndex, renderTargetWidthPx) {
        isLoading = true
        val bmp = engine.renderPage(pageIndex, renderTargetWidthPx)
        bitmap = bmp
        isLoading = false
    }

    val info = pageInfo ?: PdfPageInfo(pageIndex, 595, 842)
    val ratio = info.aspectRatio
    val pageSelection = activeSelection?.takeIf { it.pageIndex == pageIndex }

    val latestInfo by rememberUpdatedState(info)
    val latestLinks by rememberUpdatedState(pageLinks)
    val latestSelection by rememberUpdatedState(activeSelection)
    val latestPageCoords by rememberUpdatedState(pageCoordinates)

    val primaryColor = MaterialTheme.colorScheme.primary
    val handleBorderColor = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier
            .then(
                if (fitToViewport) {
                    Modifier
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .aspectRatio(ratio)
                        .fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .aspectRatio(ratio)
                }
            )
            .shadow(2.dp, shape = RoundedCornerShape(4.dp))
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White)
            .onSizeChanged { boxSize = it }
            .onGloballyPositioned { pageCoordinates = it }
            .pointerInput(engine, pageIndex) {
                fun toPdfPoint(offset: Offset): Point? {
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    if (w <= 0f || h <= 0f) return null
                    val currentInfo = latestInfo
                    return Point(
                        (offset.x / w * currentInfo.widthPoints)
                            .roundToInt()
                            .coerceIn(0, (currentInfo.widthPoints - 1).coerceAtLeast(0)),
                        (offset.y / h * currentInfo.heightPoints)
                            .roundToInt()
                            .coerceIn(0, (currentInfo.heightPoints - 1).coerceAtLeast(0))
                    )
                }

                fun handleTap(tapOffset: Offset): Boolean {
                    if (latestSelection != null) {
                        onClearSelection()
                        return true
                    }

                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val currentInfo = latestInfo
                    if (w > 0f && h > 0f && !latestLinks.isEmpty) {
                        val pdfX = tapOffset.x / w * currentInfo.widthPoints
                        val pdfY = tapOffset.y / h * currentInfo.heightPoints
                        val padX = (6.dp.toPx() / w) * currentInfo.widthPoints

                        val extHit = latestLinks.externalLinks.firstOrNull { link ->
                            link.bounds.any { it.contains(pdfX, pdfY, 0f) }
                        } ?: latestLinks.externalLinks.firstOrNull { link ->
                            link.bounds.any { it.contains(pdfX, pdfY, padX) }
                        }
                        if (extHit != null) {
                            onExternalLinkClick(extHit.uri)
                            return true
                        }

                        val gotoHit = latestLinks.gotoLinks.firstOrNull { link ->
                            link.bounds.any { it.contains(pdfX, pdfY, 0f) }
                        } ?: latestLinks.gotoLinks.firstOrNull { link ->
                            link.bounds.any { it.contains(pdfX, pdfY, padX) }
                        }
                        if (gotoHit != null) {
                            onGotoLinkClick(gotoHit.targetPageIndex)
                            return true
                        }
                    }
                    return false
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val slop = viewConfiguration.touchSlop
                    val pointerId = down.id

                    var liftedPos: Offset? = null
                    var cancelled = false

                    val waitResult = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                cancelled = true
                                break
                            }
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) {
                                change?.consume()
                                liftedPos = change?.position ?: down.position
                                break
                            }
                            if (change.isConsumed || (change.position - down.position).getDistance() > slop) {
                                cancelled = true
                                break
                            }
                        }
                        true
                    }

                    if (cancelled) return@awaitEachGesture

                    if (waitResult == null) {
                        // Long press triggered -> select initial word, then continuously track drag to select section
                        val anchorPdf = toPdfPoint(down.position) ?: return@awaitEachGesture
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSelectionDragStateChange(true)
                        onLongPressSelect(pageIndex, anchorPdf)

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) break
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                if (change.positionChange() != Offset.Zero) {
                                    toPdfPoint(change.position)?.let { currentPdf ->
                                        onUpdateSelection(pageIndex, anchorPdf, currentPdf, -1, -1)
                                    }
                                }
                            }
                        } finally {
                            onSelectionDragStateChange(false)
                        }
                        return@awaitEachGesture
                    }

                    val tapPos = liftedPos ?: return@awaitEachGesture
                    if (handleTap(tapPos)) return@awaitEachGesture

                    // Wait briefly to distinguish single tap from double tap
                    var sawSecondDown = false
                    val secondTapUp = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                        val secondDown = awaitFirstDown(requireUnconsumed = true)
                        sawSecondDown = true
                        var secondUpPos: Offset? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) break
                            val change = event.changes.firstOrNull { it.id == secondDown.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                secondUpPos = change.position
                                break
                            }
                            if ((change.position - secondDown.position).getDistance() > slop) break
                        }
                        secondUpPos
                    }

                    if (secondTapUp != null) {
                        onPageDoubleTap(latestPageCoords, secondTapUp)
                    } else if (!sawSecondDown) {
                        onPageTap()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val currentBitmap = bitmap
        if (currentBitmap != null && !currentBitmap.isRecycled) {
            Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                colorFilter = colorMode.getColorFilter(),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            Text(
                text = "Page ${pageIndex + 1}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Link affordances & selection highlight overlay
        val allLinkBounds = remember(pageLinks) {
            pageLinks.externalLinks.flatMap { it.bounds } + pageLinks.gotoLinks.flatMap { it.bounds }
        }
        if (boxSize.width > 0 && boxSize.height > 0 && (allLinkBounds.isNotEmpty() || pageSelection != null)) {
            val scaleX = boxSize.width.toFloat() / info.widthPoints.toFloat().coerceAtLeast(1f)
            val scaleY = boxSize.height.toFloat() / info.heightPoints.toFloat().coerceAtLeast(1f)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val underlineStroke = 1.dp.toPx()
                val linkFill = primaryColor.copy(alpha = 0.06f)
                val linkStroke = primaryColor.copy(alpha = 0.45f)

                allLinkBounds.forEach { b ->
                    val l = b.left * scaleX
                    val t = b.top * scaleY
                    val r = b.right * scaleX
                    val bot = b.bottom * scaleY
                    drawRect(
                        color = linkFill,
                        topLeft = Offset(l, t),
                        size = Size(r - l, bot - t)
                    )
                    drawLine(
                        color = linkStroke,
                        start = Offset(l, bot),
                        end = Offset(r, bot),
                        strokeWidth = underlineStroke
                    )
                }

                if (pageSelection != null) {
                    val highlightColor = primaryColor.copy(alpha = 0.32f)
                    val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    pageSelection.highlightBounds.forEach { b ->
                        val l = b.left * scaleX
                        val t = b.top * scaleY
                        val r = b.right * scaleX
                        val bot = b.bottom * scaleY
                        drawRoundRect(
                            color = highlightColor,
                            topLeft = Offset(l, t),
                            size = Size(r - l, bot - t),
                            cornerRadius = radius
                        )
                    }
                }
            }

            // Draggable start & stop selection handles (TopStart-aligned to match Canvas page coords)
            if (pageSelection != null && pageSelection.highlightBounds.isNotEmpty()) {
                val firstBound = pageSelection.highlightBounds.first()
                val lastBound = pageSelection.highlightBounds.last()

                val startAnchorPx = Offset(firstBound.left * scaleX, firstBound.bottom * scaleY)
                val stopAnchorPx = Offset(lastBound.right * scaleX, lastBound.bottom * scaleY)

                val startLinePoint = Point(pageSelection.startX, pageSelection.startY)
                val stopLinePoint = Point(pageSelection.stopX, pageSelection.stopY)

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopStart
                ) {
                    SelectionHandle(
                        isStart = true,
                        anchorPx = startAnchorPx,
                        dragPointPdf = startLinePoint,
                        fixedPointPdf = stopLinePoint,
                        fixedIndex = pageSelection.stopIndex,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        pageWidthPoints = info.widthPoints,
                        pageHeightPoints = info.heightPoints,
                        handleColor = primaryColor,
                        borderColor = handleBorderColor,
                        onDragStateChange = onSelectionDragStateChange,
                        onUpdatePoints = { draggedPt, fixedPt, fixedIdx ->
                            onUpdateSelection(pageIndex, draggedPt, fixedPt, -1, fixedIdx)
                        }
                    )

                    SelectionHandle(
                        isStart = false,
                        anchorPx = stopAnchorPx,
                        dragPointPdf = stopLinePoint,
                        fixedPointPdf = startLinePoint,
                        fixedIndex = pageSelection.startIndex,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        pageWidthPoints = info.widthPoints,
                        pageHeightPoints = info.heightPoints,
                        handleColor = primaryColor,
                        borderColor = handleBorderColor,
                        onDragStateChange = onSelectionDragStateChange,
                        onUpdatePoints = { draggedPt, fixedPt, fixedIdx ->
                            onUpdateSelection(pageIndex, fixedPt, draggedPt, fixedIdx, -1)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionHandle(
    isStart: Boolean,
    anchorPx: Offset,
    dragPointPdf: Point,
    fixedPointPdf: Point,
    fixedIndex: Int,
    scaleX: Float,
    scaleY: Float,
    pageWidthPoints: Int,
    pageHeightPoints: Int,
    handleColor: Color,
    borderColor: Color,
    onDragStateChange: (Boolean) -> Unit,
    onUpdatePoints: (draggedPdf: Point, fixedPdf: Point, fixedIndex: Int) -> Unit
) {
    val density = LocalDensity.current
    val touchBoxSize = 44.dp
    val touchBoxPx = with(density) { touchBoxSize.toPx() }
    val halfTouchPx = touchBoxPx / 2f
    val lateralShiftPx = with(density) { 7.dp.toPx() }

    // Shift handle touch box slightly outward so start/stop handles never overlap on short words
    val centerXOffset = if (isStart) -lateralShiftPx else lateralShiftPx
    val offsetX = (anchorPx.x + centerXOffset - halfTouchPx).roundToInt()
    val offsetY = anchorPx.y.roundToInt()

    var placedOffset by remember { mutableStateOf(Offset.Zero) }
    val latestPlacedOffset by rememberUpdatedState(placedOffset)
    val latestDragPdf by rememberUpdatedState(dragPointPdf)
    val latestFixedPdf by rememberUpdatedState(fixedPointPdf)
    val latestFixedIndex by rememberUpdatedState(fixedIndex)
    val latestScaleX by rememberUpdatedState(scaleX)
    val latestScaleY by rememberUpdatedState(scaleY)
    val latestMaxW by rememberUpdatedState(pageWidthPoints)
    val latestMaxH by rememberUpdatedState(pageHeightPoints)

    val handlePath = remember { Path() }

    Box(
        modifier = Modifier
            .offset { IntOffset(offsetX, offsetY) }
            .onPlaced { placedOffset = it.positionInParent() }
            .size(touchBoxSize)
            .pointerInput(isStart) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onDragStateChange(true)

                    val sx = latestScaleX.coerceAtLeast(0.01f)
                    val sy = latestScaleY.coerceAtLeast(0.01f)
                    val startTouchPage = latestPlacedOffset + down.position
                    val grabOffsetPdfX = latestDragPdf.x - (startTouchPage.x / sx)
                    val grabOffsetPdfY = latestDragPdf.y - (startTouchPage.y / sy)
                    val fixedSnapshot = Point(latestFixedPdf.x, latestFixedPdf.y)
                    val fixedIndexSnapshot = latestFixedIndex

                    try {
                        var pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            pointerId = change.id
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                                val currentPagePos = latestPlacedOffset + change.position
                                val targetX = ((currentPagePos.x / latestScaleX.coerceAtLeast(0.01f)) + grabOffsetPdfX)
                                    .roundToInt()
                                    .coerceIn(0, (latestMaxW - 1).coerceAtLeast(0))
                                val targetY = ((currentPagePos.y / latestScaleY.coerceAtLeast(0.01f)) + grabOffsetPdfY)
                                    .roundToInt()
                                    .coerceIn(0, (latestMaxH - 1).coerceAtLeast(0))
                                onUpdatePoints(Point(targetX, targetY), fixedSnapshot, fixedIndexSnapshot)
                            }
                        }
                    } finally {
                        onDragStateChange(false)
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = 7.dp.toPx()
            val circleCenterX = size.width / 2f
            val tipX = if (isStart) circleCenterX + r else circleCenterX - r
            val cy = r + 3.dp.toPx()

            handlePath.apply {
                reset()
                moveTo(tipX, 0f)
                lineTo(circleCenterX, cy)
                if (isStart) {
                    lineTo(circleCenterX - r, cy)
                } else {
                    lineTo(circleCenterX + r, cy)
                }
                close()
            }
            drawPath(path = handlePath, color = handleColor)
            drawCircle(
                color = handleColor,
                radius = r,
                center = Offset(circleCenterX, cy)
            )
            drawCircle(
                color = borderColor,
                radius = r,
                center = Offset(circleCenterX, cy),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}
