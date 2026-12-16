package com.koala.pdf.core

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

data class MergeFileItem(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val pageCount: Int
)

object PdfMerger {

    suspend fun inspectPdf(context: Context, uri: Uri): MergeFileItem = withContext(Dispatchers.IO) {
        val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
        var count = 0
        try {
            val source = PdfDocumentSource.FromUri(uri, name, size)
            source.openFileDescriptor(context)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    count = renderer.pageCount
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (e: Exception) {
            e.printStackTrace()
        }
        MergeFileItem(
            uri = uri,
            displayName = name,
            sizeBytes = size,
            pageCount = count
        )
    }

    suspend fun mergeDocuments(
        context: Context,
        items: List<MergeFileItem>,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> {
        val sources = items.map { PdfDocumentSource.FromUri(it.uri, it.displayName, it.sizeBytes) }
        return pdfExportTransaction(context, sources) {
            prepare(destUri)
            val totalPages = items.sumOf { it.pageCount }
            if (totalPages <= 0) throw IOException("No readable pages to merge.")

            val pdfDocument = PdfDocument()
            var targetPageNumber = 1
            try {
                items.forEachIndexed { itemIndex, item ->
                    currentCoroutineContext().ensureActive()
                    val source = sources[itemIndex]
                    val pfd = source.openFileDescriptor(context)
                        ?: throw IOException("Unable to open ${item.displayName}.")
                    pfd.use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            if (renderer.pageCount != item.pageCount) {
                                throw IOException("${item.displayName} changed after selection. Please add it again.")
                            }
                            for (pageIndex in 0 until renderer.pageCount) {
                                currentCoroutineContext().ensureActive()
                                PdfPageModifier.renderPageIntoDocument(
                                    renderer = renderer,
                                    pageIndex = pageIndex,
                                    outputPageNumber = targetPageNumber,
                                    pdfDocument = pdfDocument
                                )
                                onProgress(targetPageNumber, totalPages)
                                targetPageNumber++
                            }
                        }
                    }
                }
                write(destUri) { pdfDocument.writeTo(it) }
                Unit
            } finally {
                pdfDocument.close()
            }
        }
    }
}
