package com.koala.pdf

import com.koala.pdf.core.PdfPageInfo
import com.koala.pdf.ui.viewer.formatFileSize
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfModelsTest {

    @Test
    fun testPdfPageInfoAspectRatio() {
        val pageA4 = PdfPageInfo(index = 0, widthPoints = 595, heightPoints = 842)
        assertEquals(595f / 842f, pageA4.aspectRatio, 0.001f)

        val pageSquare = PdfPageInfo(index = 1, widthPoints = 500, heightPoints = 500)
        assertEquals(1.0f, pageSquare.aspectRatio, 0.001f)

        val pageZero = PdfPageInfo(index = 2, widthPoints = 100, heightPoints = 0)
        assertEquals(1.0f, pageZero.aspectRatio, 0.001f)
    }

    @Test
    fun testFormatFileSize() {
        assertEquals("500 Bytes", formatFileSize(500L))
        assertEquals("1.0 KB", formatFileSize(1024L))
        assertEquals("2.5 MB", formatFileSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
