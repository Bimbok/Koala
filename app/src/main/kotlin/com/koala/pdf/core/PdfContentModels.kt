package com.koala.pdf.core

import android.graphics.Point
import android.net.Uri
import kotlin.math.roundToInt

data class PdfLinkBound(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun contains(x: Float, y: Float, padding: Float = 0f): Boolean {
        return x >= (left - padding) && x <= (right + padding) &&
            y >= (top - padding) && y <= (bottom + padding)
    }

    /** Returns an integer PDF coordinate safely inset inside this bound for selection queries. */
    fun insetAnchorPoint(fromStart: Boolean): Point {
        val midX = ((left + right) / 2f).roundToInt()
        val x = if (fromStart) {
            (left + 1.5f).roundToInt().coerceAtMost(midX)
        } else {
            (right - 1.5f).roundToInt().coerceAtLeast(midX)
        }
        val y = ((top + bottom) / 2f).roundToInt()
        return Point(x, y)
    }
}

data class PdfExternalLink(
    val bounds: List<PdfLinkBound>,
    val uri: Uri
)

data class PdfGotoLink(
    val bounds: List<PdfLinkBound>,
    val targetPageIndex: Int
)

data class PdfPageLinks(
    val externalLinks: List<PdfExternalLink> = emptyList(),
    val gotoLinks: List<PdfGotoLink> = emptyList()
) {
    val isEmpty: Boolean
        get() = externalLinks.isEmpty() && gotoLinks.isEmpty()
}

data class PdfTextSelection(
    val pageIndex: Int,
    val selectedText: String,
    val highlightBounds: List<PdfLinkBound>,
    val startX: Int,
    val startY: Int,
    val stopX: Int,
    val stopY: Int,
    val startIndex: Int = -1,
    val stopIndex: Int = -1
)
