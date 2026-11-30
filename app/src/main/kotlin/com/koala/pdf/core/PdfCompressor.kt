package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

enum class CompressionLevel(val title: String, val description: String, val scale: Float, val quality: Int) {
    HIGH("High Quality", "Slight compression, crisp details", 1.2f, 85),
    BALANCED("Balanced", "Recommended ratio of size and quality", 1.0f, 70),
    MAXIMUM("Max Compression", "Smallest file size for upload limits", 0.75f, 50)
}

object PdfCompressor {

    suspend fun compressPdf(
        context: Context,
        source: PdfDocumentSource,
        level: CompressionLevel,
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to open source PDF."))

            val pdfDocument = PdfDocument()

            srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) {
                        return@withContext Result.failure(Exception("PDF has no pages."))
                    }

                    for (i in 0 until totalPages) {
                        renderer.openPage(i).use { page ->
                            val origW = page.width
                            val origH = page.height

                            val targetW = (origW * level.scale).roundToInt()
                            val targetH = (origH * level.scale).roundToInt()

                            val renderBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            renderBitmap.eraseColor(Color.WHITE)
                            page.render(renderBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                            // Compress through JPEG stream
                            val baos = ByteArrayOutputStream()
                            renderBitmap.compress(Bitmap.CompressFormat.JPEG, level.quality, baos)
                            renderBitmap.recycle()

                            val compressedBytes = baos.toByteArray()
                            val compressedBitmap = BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)

                            val pageInfo = PdfDocument.PageInfo.Builder(origW, origH, i + 1).create()
                            val docPage = pdfDocument.startPage(pageInfo)
                            docPage.canvas.drawBitmap(compressedBitmap, null, Rect(0, 0, origW, origH), null)
                            pdfDocument.finishPage(docPage)

                            compressedBitmap.recycle()
                        }
                        onProgress(i + 1, totalPages)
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
}
