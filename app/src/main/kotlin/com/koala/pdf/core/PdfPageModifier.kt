package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import kotlin.math.roundToInt

data class PageEditItem(
    val originalIndex: Int,
    val rotationDegrees: Int = 0
)

object PdfPageModifier {

    suspend fun getPageCount(context: Context, source: PdfDocumentSource): Int = withContext(Dispatchers.IO) {
        try {
            source.openFileDescriptor(context)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    return@withContext renderer.pageCount
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        0
    }

    suspend fun renderThumbnail(
        context: Context,
        source: PdfDocumentSource,
        pageIndex: Int,
        targetWidth: Int = 180
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            source.openFileDescriptor(context)?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withContext null
                    renderer.openPage(pageIndex).use { page ->
                        val scale = targetWidth.toFloat() / page.width.toFloat()
                        val h = (page.height * scale).roundToInt()
                        val bitmap = Bitmap.createBitmap(targetWidth, h, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return@withContext bitmap
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    suspend fun exportModifiedPdf(
        context: Context,
        source: PdfDocumentSource,
        pages: List<PageEditItem>,
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) return@withContext Result.failure(Exception("No pages to export."))

        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to read source PDF file."))

            val pdfDocument = PdfDocument()

            srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for ((index, item) in pages.withIndex()) {
                        if (item.originalIndex < 0 || item.originalIndex >= renderer.pageCount) continue
                        renderPageIntoDocument(
                            renderer = renderer,
                            pageIndex = item.originalIndex,
                            outputPageNumber = index + 1,
                            rotationDegrees = item.rotationDegrees,
                            pdfDocument = pdfDocument
                        )
                        onProgress(index + 1, pages.size)
                    }
                }
            }

            outputStream.use { os ->
                pdfDocument.writeTo(os)
                os.flush()
            }
            pdfDocument.close()

            Result.success(Unit)
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    internal fun renderPageIntoDocument(
        renderer: PdfRenderer,
        pageIndex: Int,
        outputPageNumber: Int,
        rotationDegrees: Int = 0,
        pdfDocument: PdfDocument
    ) {
        renderer.openPage(pageIndex).use { page ->
            val origW = page.width
            val origH = page.height
            val isRotated90or270 = (rotationDegrees % 180) != 0
            val finalPageW = if (isRotated90or270) origH else origW
            val finalPageH = if (isRotated90or270) origW else origH

            val scale = 1.5f
            val rawBitmap = Bitmap.createBitmap((origW * scale).roundToInt(), (origH * scale).roundToInt(), Bitmap.Config.ARGB_8888)
            rawBitmap.eraseColor(Color.WHITE)
            page.render(rawBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

            val finalBitmap = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true).also {
                    rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            val pageInfo = PdfDocument.PageInfo.Builder(finalPageW, finalPageH, outputPageNumber).create()
            val docPage = pdfDocument.startPage(pageInfo)
            docPage.canvas.drawBitmap(finalBitmap, null, Rect(0, 0, finalPageW, finalPageH), null)
            pdfDocument.finishPage(docPage)
            finalBitmap.recycle()
        }
    }
}
