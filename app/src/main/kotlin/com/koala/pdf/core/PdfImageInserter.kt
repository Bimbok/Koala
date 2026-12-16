package com.koala.pdf.core

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

object PdfImageInserter {

    /**
     * Copies pages from [source] and inserts [images] after [insertAfterPageCount] PDF pages
     * (0 = beginning, totalPages = end).
     */
    suspend fun insertImages(
        context: Context,
        source: PdfDocumentSource,
        images: List<ImageItem>,
        insertAfterPageCount: Int,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = pdfExportTransaction(context, listOf(source)) {
        prepare(destUri)
        require(images.isNotEmpty()) { "Select at least one image to add." }
        val pdfDocument = PdfDocument()
        val srcPfd = source.openFileDescriptor(context)
            ?: throw IOException("Unable to read source PDF file.")
        try {
            srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pdfPages = renderer.pageCount
                    if (pdfPages <= 0) throw IOException("Source PDF has no pages.")

                    val splitPoint = insertAfterPageCount.coerceIn(0, pdfPages)
                    val totalSteps = pdfPages + images.size
                    var outPageNum = 0
                    var completed = 0

                    suspend fun copyRange(range: IntRange) {
                        for (pageIdx in range) {
                            currentCoroutineContext().ensureActive()
                            outPageNum++
                            PdfPageModifier.renderPageIntoDocument(
                                renderer = renderer,
                                pageIndex = pageIdx,
                                outputPageNumber = outPageNum,
                                pdfDocument = pdfDocument
                            )
                            completed++
                            onProgress(completed, totalSteps)
                        }
                    }

                    copyRange(0 until splitPoint)

                    for (image in images) {
                        currentCoroutineContext().ensureActive()
                        if (!ImageToPdfConverter.appendImagePageToDocument(pdfDocument, outPageNum + 1, image)) {
                            throw IOException("Unable to decode ${image.displayName}.")
                        }
                        outPageNum++
                        completed++
                        onProgress(completed, totalSteps)
                    }

                    copyRange(splitPoint until pdfPages)
                }
            }
            write(destUri) { pdfDocument.writeTo(it) }
            Unit
        } finally {
            pdfDocument.close()
        }
    }
}
