package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class ImageItem(
    val file: File,
    val displayName: String,
    val sizeBytes: Long
)

object ImageToPdfConverter {

    suspend fun inspectAndCacheImage(context: Context, uri: Uri): ImageItem? = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            var (name, size) = uri.queryFileNameAndSize(context, "image.jpg")
            val cacheDir = File(context.cacheDir, "img_to_pdf").apply { mkdirs() }
            val cachedFile = File(
                cacheDir,
                "img_${System.currentTimeMillis()}_${name.hashCode().coerceAtLeast(0)}.tmp"
            )
            tempFile = cachedFile

            // Copy stream to cache file immediately so we never lose SAF read permission.
            context.contentResolver.openInputStream(uri)?.use { input ->
                cachedFile.outputStream().use { output -> input.copyTo(output) }
            } ?: run {
                cachedFile.delete()
                return@withContext null
            }
            currentCoroutineContext().ensureActive()

            if (cachedFile.length() <= 0L) {
                cachedFile.delete()
                return@withContext null
            }
            if (size <= 0L) size = cachedFile.length()

            ImageItem(file = cachedFile, displayName = name, sizeBytes = size)
        } catch (error: CancellationException) {
            tempFile?.delete()
            throw error
        } catch (error: Exception) {
            tempFile?.delete()
            error.printStackTrace()
            null
        }
    }

    suspend fun convertImagesToPdf(
        context: Context,
        images: List<ImageItem>,
        destUri: Uri,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<Unit> = pdfExportTransaction(context) {
        prepare(destUri)
        require(images.isNotEmpty()) { "Select at least one image." }
        val pdfDocument = PdfDocument()
        try {
            for ((index, item) in images.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (!appendImagePageToDocument(pdfDocument, index + 1, item)) {
                    throw IOException("Unable to decode ${item.displayName}.")
                }
                onProgress(index + 1, images.size)
            }
            write(destUri) { pdfDocument.writeTo(it) }
            Unit
        } finally {
            pdfDocument.close()
        }
    }

    internal fun appendImagePageToDocument(
        pdfDocument: PdfDocument,
        pageNumber: Int,
        item: ImageItem
    ): Boolean {
        val bitmap = decodeSampledBitmapFromFile(item.file, maxDimension = 2048) ?: return false
        try {
            val a4Width = 595
            val a4Height = 842
            val isLandscape = bitmap.width > bitmap.height
            val pageWidth = if (isLandscape) a4Height else a4Width
            val pageHeight = if (isLandscape) a4Width else a4Height

            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            val page = pdfDocument.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val margin = 16f
            val availWidth = pageWidth - (margin * 2)
            val availHeight = pageHeight - (margin * 2)
            val imgAspect = bitmap.width.toFloat() / bitmap.height.toFloat()
            val pageAspect = availWidth / availHeight

            val drawWidth: Float
            val drawHeight: Float
            if (imgAspect > pageAspect) {
                drawWidth = availWidth
                drawHeight = availWidth / imgAspect
            } else {
                drawHeight = availHeight
                drawWidth = availHeight * imgAspect
            }

            val left = margin + (availWidth - drawWidth) / 2f
            val top = margin + (availHeight - drawHeight) / 2f
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawWidth, top + drawHeight), null)
            pdfDocument.finishPage(page)
            return true
        } finally {
            bitmap.recycle()
        }
    }

    internal fun decodeSampledBitmapFromFile(file: File, maxDimension: Int): Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val origWidth = options.outWidth
            val origHeight = options.outHeight

            if (origWidth <= 0 || origHeight <= 0) return null

            var inSampleSize = 1
            if (origWidth > maxDimension || origHeight > maxDimension) {
                val halfWidth = origWidth / 2
                val halfHeight = origHeight / 2
                while ((halfWidth / inSampleSize) >= maxDimension || (halfHeight / inSampleSize) >= maxDimension) {
                    inSampleSize *= 2
                }
            }

            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null

            // Read EXIF from file path
            val rotationDegrees = try {
                val exif = ExifInterface(file.absolutePath)
                val orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) {
                0f
            }

            if (rotationDegrees != 0f) {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                try {
                    Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                } finally {
                    rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
