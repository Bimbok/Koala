package com.koala.pdf.core

/**
 * Parses 1-based PDF page ranges (e.g., "1-3, 5, 8-10") into deduplicated 0-based page indices.
 */
object PdfPageRangeParser {

    fun parse(input: String, totalPages: Int): Result<List<Int>> {
        if (totalPages <= 0) {
            return Result.failure(IllegalArgumentException("Document has no pages."))
        }

        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter page numbers or ranges (e.g. 1-3, 5)."))
        }

        val indices = LinkedHashSet<Int>()
        val tokens = trimmed.split(",")
        for (rawToken in tokens) {
            val token = rawToken.trim()
            if (token.isEmpty()) {
                return Result.failure(IllegalArgumentException("Remove extra commas in page range."))
            }

            if (token.contains("-")) {
                val bounds = token.split("-")
                if (bounds.size != 2) {
                    return Result.failure(IllegalArgumentException("Invalid range '$token'. Use format start-end."))
                }
                val start = bounds[0].trim().toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("Invalid page number in '$token'."))
                val end = bounds[1].trim().toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("Invalid page number in '$token'."))
                if (start < 1 || end > totalPages || start > end) {
                    return Result.failure(IllegalArgumentException("Range '$token' must be within 1–$totalPages."))
                }
                for (page in start..end) {
                    indices.add(page - 1)
                }
            } else {
                val page = token.toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("Invalid page number '$token'."))
                if (page < 1 || page > totalPages) {
                    return Result.failure(IllegalArgumentException("Page $page is outside 1–$totalPages."))
                }
                indices.add(page - 1)
            }
        }

        if (indices.isEmpty()) {
            return Result.failure(IllegalArgumentException("Select at least one valid page."))
        }
        return Result.success(indices.toList())
    }

    /** Formats 0-based page indices into compact sorted 1-based ranges (e.g. "1-3, 5"). */
    fun formatRanges(zeroBasedIndices: Collection<Int>): String {
        if (zeroBasedIndices.isEmpty()) return ""
        val sorted = zeroBasedIndices.distinct().sorted()
        val parts = mutableListOf<String>()
        var rangeStart = sorted.first()
        var prev = rangeStart
        for (i in 1 until sorted.size) {
            val cur = sorted[i]
            if (cur == prev + 1) {
                prev = cur
            } else {
                parts.add(if (rangeStart == prev) "${rangeStart + 1}" else "${rangeStart + 1}-${prev + 1}")
                rangeStart = cur
                prev = cur
            }
        }
        parts.add(if (rangeStart == prev) "${rangeStart + 1}" else "${rangeStart + 1}-${prev + 1}")
        return parts.joinToString(", ")
    }

    fun togglePage(currentInput: String, pageIndex: Int, totalPages: Int): String {
        val currentSet = parse(currentInput, totalPages).getOrNull()?.toMutableSet() ?: mutableSetOf()
        if (!currentSet.add(pageIndex)) {
            currentSet.remove(pageIndex)
        }
        return formatRanges(currentSet)
    }
}
