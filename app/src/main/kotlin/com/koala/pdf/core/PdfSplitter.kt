package com.koala.pdf.core

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

enum class SplitMode(val title: String, val description: String) {
    EXTRACT_RANGE("Extract Page Range", "Save selected pages (e.g. 1-3, 5) into one PDF"),
    SPLIT_EVERY_N("Split Every N Pages", "Divide the PDF into equal multi-page files"),
    SPLIT_ALL("Split All Pages", "Save every page as a separate PDF file")
}

object PdfSplitter {

    suspend fun extractPages(
        context: Context,
        source: PdfDocumentSource,
        zeroBasedPages: List<Int>,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> {
        return PdfPageModifier.exportModifiedPdf(
            context = context,
            source = source,
            pages = zeroBasedPages.map { PageEditItem(originalIndex = it) },
            destUri = destUri,
            onProgress = onProgress
        )
    }

    suspend fun splitToFolder(
        context: Context,
        source: PdfDocumentSource,
        treeUri: Uri,
        baseName: String,
        pagesPerPart: Int,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Int> = pdfExportTransaction(context, listOf(source)) {
        val safeBase = baseName.removeSuffix(".pdf").ifBlank { "Document" }
        val srcPfd = source.openFileDescriptor(context)
            ?: throw IOException("Unable to read source PDF file.")

        var filesCreated = 0
        srcPfd.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val totalPages = renderer.pageCount
                if (totalPages <= 0) throw IOException("PDF has no pages.")

                val step = pagesPerPart.coerceAtLeast(1)
                val chunks = (0 until totalPages).chunked(step)
                var completedPages = 0

                chunks.forEachIndexed { chunkIdx, chunk ->
                    currentCoroutineContext().ensureActive()
                    val fileName = if (step == 1) {
                        "${safeBase}_page_${chunk.first() + 1}.pdf"
                    } else {
                        "${safeBase}_part_${chunkIdx + 1}.pdf"
                    }

                    val destUri = createDocumentInTree(context, treeUri, "application/pdf", fileName)
                        ?: throw IOException("Unable to create $fileName in selected folder.")
                    trackCreated(destUri)

                    val pdfDocument = PdfDocument()
                    try {
                        chunk.forEachIndexed { localIdx, pageIdx ->
                            currentCoroutineContext().ensureActive()
                            PdfPageModifier.renderPageIntoDocument(
                                renderer = renderer,
                                pageIndex = pageIdx,
                                outputPageNumber = localIdx + 1,
                                pdfDocument = pdfDocument
                            )
                            completedPages++
                            onProgress(completedPages, totalPages)
                        }
                        write(destUri) { pdfDocument.writeTo(it) }
                    } finally {
                        pdfDocument.close()
                    }
                    filesCreated++
                }
            }
        }
        filesCreated
    }
}
