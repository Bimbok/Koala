package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.roundToInt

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
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val totalPages = items.sumOf { it.pageCount }
        if (totalPages <= 0) return@withContext false

        val pdfDocument = PdfDocument()
        var targetPageNumber = 1

        try {
            for (item in items) {
                val source = PdfDocumentSource.FromUri.create(context, item.uri)
                val pfd = source.openFileDescriptor(context) ?: continue

                PdfRenderer(pfd).use { renderer ->
                    for (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { page ->
                            val pageWidth = page.width
                            val pageHeight = page.height

                            // 1.5x scale maintains sharpness while keeping memory light
                            val scale = 1.5f
                            val renderW = (pageWidth * scale).roundToInt()
                            val renderH = (pageHeight * scale).roundToInt()

                            val bitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Color.WHITE)

                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, targetPageNumber).create()
                            val nativePage = pdfDocument.startPage(pageInfo)

                            val destRect = Rect(0, 0, pageWidth, pageHeight)
                            nativePage.canvas.drawBitmap(bitmap, null, destRect, null)

                            pdfDocument.finishPage(nativePage)
                            bitmap.recycle()

                            onProgress(targetPageNumber, totalPages)
                            targetPageNumber++
                        }
                    }
                }
                pfd.close()
            }

            outputStream.use { os ->
                pdfDocument.writeTo(os)
                os.flush()
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            try {
                pdfDocument.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
