package com.koala.pdf.core

data class PdfPageInfo(
    val index: Int,
    val widthPoints: Int,
    val heightPoints: Int
) {
    val aspectRatio: Float
        get() = if (heightPoints > 0) widthPoints.toFloat() / heightPoints.toFloat() else 1f
}
