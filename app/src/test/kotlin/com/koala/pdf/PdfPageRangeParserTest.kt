package com.koala.pdf

import com.koala.pdf.core.PdfPageRangeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageRangeParserTest {

    @Test
    fun parsesSingleAndRangeTokensIntoDeduplicatedZeroBasedIndices() {
        val result = PdfPageRangeParser.parse("1-3, 5, 2, 8-10", totalPages = 10)
        assertTrue(result.isSuccess)
        assertEquals(listOf(0, 1, 2, 4, 7, 8, 9), result.getOrNull())
    }

    @Test
    fun handlesWhitespaceCleanly() {
        val result = PdfPageRangeParser.parse(" 2 - 4 , 7 ", totalPages = 8)
        assertTrue(result.isSuccess)
        assertEquals(listOf(1, 2, 3, 6), result.getOrNull())
    }

    @Test
    fun rejectsEmptyOutOfBoundsReversedAndMalformedRanges() {
        assertTrue(PdfPageRangeParser.parse("", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("0-3", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("1-6", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("4-2", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("1-2-3", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("1, ,3", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("abc", 5).isFailure)
        assertTrue(PdfPageRangeParser.parse("1", 0).isFailure)
    }

    @Test
    fun formatsAndTogglesRangesCompactly() {
        assertEquals("1-3, 5, 8-10", PdfPageRangeParser.formatRanges(listOf(0, 1, 2, 4, 7, 8, 9)))
        assertEquals("", PdfPageRangeParser.formatRanges(emptyList()))
        assertEquals("1-2, 4", PdfPageRangeParser.togglePage("1-4", pageIndex = 2, totalPages = 5))
        assertEquals("1-3, 5", PdfPageRangeParser.togglePage("1-2, 5", pageIndex = 2, totalPages = 5))
    }
}
