package com.koala.pdf.core

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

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
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least one image to add."))
        }

        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to read source PDF file."))

            val pdfDocument = PdfDocument()
            try {
                srcPfd.use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val pdfPages = renderer.pageCount
                        if (pdfPages <= 0) {
                            return@withContext Result.failure(Exception("Source PDF has no pages."))
                        }

                        val splitPoint = insertAfterPageCount.coerceIn(0, pdfPages)
                        val totalSteps = pdfPages + images.size
                        var outPageNum = 0
                        var completed = 0

                        fun copyRange(range: IntRange) {
                            for (pageIdx in range) {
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
                            if (ImageToPdfConverter.appendImagePageToDocument(pdfDocument, outPageNum + 1, image)) {
                                outPageNum++
                            }
                            completed++
                            onProgress(completed, totalSteps)
                        }

                        copyRange(splitPoint until pdfPages)
                    }
                }

                outputStream.use { os ->
                    pdfDocument.writeTo(os)
                    os.flush()
                }
            } finally {
                pdfDocument.close()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }
}
