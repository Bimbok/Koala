package com.koala.pdf.core

import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import androidx.annotation.RequiresApi
import kotlin.math.roundToInt

/**
 * Isolates Android 15+ (API 35) PdfRenderer content & selection APIs in a separate class
 * so pre-API 35 ART runtimes never trigger class verification errors on missing SDK types.
 */
@RequiresApi(35)
internal object PdfNativeContentHelper {

    fun getPageLinks(page: PdfRenderer.Page): PdfPageLinks {
        val externalLinks = try {
            page.linkContents.mapNotNull { link ->
                val uri = link.uri
                val bounds = link.bounds.mapNotNull { it.toLinkBound() }
                if (bounds.isEmpty()) null else PdfExternalLink(bounds = bounds, uri = uri)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val gotoLinks = try {
            page.gotoLinks.mapNotNull { gotoLink ->
                val targetPage = gotoLink.destination.pageNumber
                val bounds = gotoLink.bounds.mapNotNull { it.toLinkBound() }
                if (bounds.isEmpty() || targetPage < 0) null
                else PdfGotoLink(bounds = bounds, targetPageIndex = targetPage)
            }
        } catch (_: Exception) {
            emptyList()
        }

        return PdfPageLinks(externalLinks = externalLinks, gotoLinks = gotoLinks)
    }

    fun selectText(
        page: PdfRenderer.Page,
        pageIndex: Int,
        startPoint: Point,
        stopPoint: Point,
        startIndex: Int = -1,
        stopIndex: Int = -1
    ): PdfTextSelection? {
        return try {
            val clampedStart = clampPoint(startPoint, page.width, page.height)
            val clampedStop = clampPoint(stopPoint, page.width, page.height)

            // Prefer exact boundary index for the fixed side when available
            if (startIndex >= 0 || stopIndex >= 0) {
                val bStart = if (startIndex >= 0) SelectionBoundary(startIndex) else SelectionBoundary(clampedStart)
                val bStop = if (stopIndex >= 0) SelectionBoundary(stopIndex) else SelectionBoundary(clampedStop)
                trySelectPair(page, pageIndex, bStart, bStop)?.let { return it }
            }

            trySelectWithPointFallbacks(page, pageIndex, clampedStart, clampedStop, startIndex, stopIndex)
        } catch (_: Exception) {
            null
        }
    }

    fun selectAllText(page: PdfRenderer.Page, pageIndex: Int): PdfTextSelection? {
        return try {
            val contents = page.textContents
            if (contents.isEmpty()) return null

            val totalLength = contents.sumOf { it.text.length }
            if (totalLength <= 0) return null

            // 1. Try index-based full-page selection (getTextContents bounds may be empty on Android 15+)
            val indexCandidates = listOf(totalLength, (totalLength - 1).coerceAtLeast(0)).distinct()
            for (endIdx in indexCandidates) {
                trySelectPair(page, pageIndex, SelectionBoundary(0), SelectionBoundary(endIdx))?.let {
                    return it
                }
            }

            // 2. Fallback: find first & last non-whitespace words via searchText to anchor full selection
            val fullText = contents.map { it.text }.filter { it.isNotEmpty() }.joinToString("\n")
            val tokens = fullText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isNotEmpty()) {
                val firstToken = tokens.first()
                val lastToken = tokens.last()
                val firstMatch = try { page.searchText(firstToken).firstOrNull() } catch (_: Exception) { null }
                val lastMatch = try { page.searchText(lastToken).lastOrNull() } catch (_: Exception) { null }

                if (firstMatch != null && lastMatch != null) {
                    val startIdx = firstMatch.textStartIndex.coerceAtLeast(0)
                    val endIdx = (lastMatch.textStartIndex + lastToken.length).coerceAtLeast(startIdx)
                    trySelectPair(page, pageIndex, SelectionBoundary(startIdx), SelectionBoundary(endIdx))?.let {
                        return it
                    }

                    val firstRect = firstMatch.bounds.firstOrNull()?.toLinkBound()
                    val lastRect = lastMatch.bounds.lastOrNull()?.toLinkBound()
                    if (firstRect != null && lastRect != null) {
                        val p1 = clampPoint(firstRect.insetAnchorPoint(fromStart = true), page.width, page.height)
                        val p2 = clampPoint(lastRect.insetAnchorPoint(fromStart = false), page.width, page.height)
                        trySelectPair(page, pageIndex, SelectionBoundary(p1), SelectionBoundary(p2))?.let {
                            return it
                        }
                    }
                }
            }

            // 3. Final fallback if textContents included explicit bounds
            val allBounds = contents.flatMap { it.bounds }.mapNotNull { it.toLinkBound() }
            if (allBounds.isNotEmpty() && fullText.isNotEmpty()) {
                val startPt = allBounds.first().insetAnchorPoint(fromStart = true)
                val stopPt = allBounds.last().insetAnchorPoint(fromStart = false)
                return PdfTextSelection(
                    pageIndex = pageIndex,
                    selectedText = fullText,
                    highlightBounds = allBounds,
                    startX = startPt.x,
                    startY = startPt.y,
                    stopX = stopPt.x,
                    stopY = stopPt.y
                )
            }

            null
        } catch (_: Exception) {
            null
        }
    }

    private fun trySelectWithPointFallbacks(
        page: PdfRenderer.Page,
        pageIndex: Int,
        start: Point,
        stop: Point,
        startIndex: Int,
        stopIndex: Int
    ): PdfTextSelection? {
        // Direct points (normal & swapped)
        trySelectPair(page, pageIndex, SelectionBoundary(start), SelectionBoundary(stop))?.let { return it }

        // If one side was dragged into whitespace/line-gap, probe nearby points on the dragged side
        val nudges = listOf(
            Point(0, -4), Point(0, 4),
            Point(-6, 0), Point(6, 0),
            Point(-12, 0), Point(0, -8), Point(0, 8)
        )
        val dragIsStart = startIndex < 0 && stopIndex >= 0
        val dragIsStop = stopIndex < 0 && startIndex >= 0

        for (nudge in nudges) {
            val sPt = if (dragIsStop) start else clampPoint(Point(start.x + nudge.x, start.y + nudge.y), page.width, page.height)
            val ePt = if (dragIsStart) stop else clampPoint(Point(stop.x + nudge.x, stop.y + nudge.y), page.width, page.height)

            if (startIndex >= 0 && dragIsStop) {
                trySelectPair(page, pageIndex, SelectionBoundary(startIndex), SelectionBoundary(ePt))?.let { return it }
            }
            if (stopIndex >= 0 && dragIsStart) {
                trySelectPair(page, pageIndex, SelectionBoundary(sPt), SelectionBoundary(stopIndex))?.let { return it }
            }
            trySelectPair(page, pageIndex, SelectionBoundary(sPt), SelectionBoundary(ePt))?.let { return it }
        }
        return null
    }

    private fun trySelectPair(
        page: PdfRenderer.Page,
        pageIndex: Int,
        b1: SelectionBoundary,
        b2: SelectionBoundary
    ): PdfTextSelection? {
        var selection = try {
            page.selectContent(b1, b2)
        } catch (_: Exception) {
            null
        }
        if ((selection == null || selection.selectedTextContents.isEmpty())) {
            selection = try {
                page.selectContent(b2, b1)
            } catch (_: Exception) {
                null
            }
        }
        return selection?.toPdfTextSelection(pageIndex)
    }

    private fun PageSelection.toPdfTextSelection(pageIndex: Int): PdfTextSelection? {
        val contents = selectedTextContents
        if (contents.isEmpty()) return null

        val text = contents.map { it.text }.filter { it.isNotEmpty() }.joinToString("\n")
        if (text.isEmpty()) return null

        val bounds = contents.flatMap { it.bounds }.mapNotNull { it.toLinkBound() }
        if (bounds.isEmpty()) return null

        val startPt = bounds.first().insetAnchorPoint(fromStart = true)
        val stopPt = bounds.last().insetAnchorPoint(fromStart = false)

        return PdfTextSelection(
            pageIndex = pageIndex,
            selectedText = text,
            highlightBounds = bounds,
            startX = startPt.x,
            startY = startPt.y,
            stopX = stopPt.x,
            stopY = stopPt.y,
            startIndex = start.index,
            stopIndex = stop.index
        )
    }

    private fun RectF.toLinkBound(): PdfLinkBound? {
        if (right <= left || bottom <= top) return null
        return PdfLinkBound(left = left, top = top, right = right, bottom = bottom)
    }

    private fun clampPoint(point: Point, width: Int, height: Int): Point {
        return Point(
            point.x.coerceIn(0, (width - 1).coerceAtLeast(0)),
            point.y.coerceIn(0, (height - 1).coerceAtLeast(0))
        )
    }
}
