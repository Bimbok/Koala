package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException

object PdfSecurityManager {

    suspend fun removePassword(
        context: Context,
        source: PdfDocumentSource,
        password: String,
        destUri: Uri
    ): Result<Unit> = pdfExportTransaction(context, listOf(source)) {
        prepare(destUri)
        if (Build.VERSION.SDK_INT < 35) {
            throw UnsupportedOperationException("Native password removal requires Android 15 or higher.")
        }
        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: throw IOException("Unable to read source PDF file.")
            srcPfd.use { inPfd ->
                val loadParams = android.graphics.pdf.LoadParams.Builder()
                    .setPassword(password)
                    .build()
                PdfRenderer(inPfd, loadParams).use { renderer ->
                    writeDescriptor(destUri) { outPfd ->
                        renderer.write(outPfd, true)
                    }
                }
            }
            Unit
        } catch (_: SecurityException) {
            throw IllegalArgumentException("Incorrect password. Please verify and try again.")
        }
    }

    suspend fun protectPdf(
        context: Context,
        source: PdfDocumentSource,
        password: String,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = pdfExportTransaction(context, listOf(source)) {
        prepare(destUri)
        LegacyPdfEncryptor.validatePassword(password)
        val srcPfd = source.openFileDescriptor(context)
            ?: throw IOException("Unable to read source PDF file.")

        val unencryptedBytes: ByteArray = srcPfd.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val totalPages = renderer.pageCount
                if (totalPages <= 0) throw IOException("Source PDF has no pages.")

                val pdfDocument = PdfDocument()
                try {
                    for (i in 0 until totalPages) {
                        currentCoroutineContext().ensureActive()
                        renderer.openPage(i).use { page ->
                            val pw = page.width
                            val ph = page.height
                            val scale = 1.5f
                            val rw = (pw * scale).toInt()
                            val rh = (ph * scale).toInt()

                            val bitmap = Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                val pageInfo = PdfDocument.PageInfo.Builder(pw, ph, i + 1).create()
                                val docPage = pdfDocument.startPage(pageInfo)
                                docPage.canvas.drawBitmap(bitmap, null, Rect(0, 0, pw, ph), null)
                                pdfDocument.finishPage(docPage)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        onProgress(i + 1, totalPages)
                    }

                    val baos = ByteArrayOutputStream()
                    pdfDocument.writeTo(baos)
                    baos.toByteArray()
                } finally {
                    pdfDocument.close()
                }
            }
        }

        currentCoroutineContext().ensureActive()
        val encryptedBytes = LegacyPdfEncryptor.encrypt(unencryptedBytes, password)
        write(destUri) { it.write(encryptedBytes) }
        Unit
    }
}
