package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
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
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = pdfExportTransaction(context, listOf(source)) {
        prepare(destUri)
        val pdfDocument = PdfDocument()
        val srcPfd = source.openFileDescriptor(context)
            ?: throw IOException("Unable to open source PDF.")
        try {
            srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val totalPages = renderer.pageCount
                    if (totalPages <= 0) throw IOException("PDF has no pages.")

                    for (i in 0 until totalPages) {
                        currentCoroutineContext().ensureActive()
                        renderer.openPage(i).use { page ->
                            var renderBitmap: Bitmap? = null
                            var compressedBitmap: Bitmap? = null
                            try {
                                val origW = page.width
                                val origH = page.height
                                val targetW = (origW * level.scale).roundToInt()
                                val targetH = (origH * level.scale).roundToInt()

                                renderBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also {
                                    it.eraseColor(Color.WHITE)
                                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                }

                                val baos = ByteArrayOutputStream()
                                if (!renderBitmap.compress(Bitmap.CompressFormat.JPEG, level.quality, baos)) {
                                    throw IOException("Unable to compress page ${i + 1}.")
                                }
                                val compressedBytes = baos.toByteArray()
                                compressedBitmap = BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)
                                    ?: throw IOException("Unable to decode compressed page ${i + 1}.")

                                val pageInfo = PdfDocument.PageInfo.Builder(origW, origH, i + 1).create()
                                val docPage = pdfDocument.startPage(pageInfo)
                                docPage.canvas.drawBitmap(compressedBitmap, null, Rect(0, 0, origW, origH), null)
                                pdfDocument.finishPage(docPage)
                            } finally {
                                compressedBitmap?.recycle()
                                renderBitmap?.recycle()
                            }
                        }
                        onProgress(i + 1, totalPages)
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
