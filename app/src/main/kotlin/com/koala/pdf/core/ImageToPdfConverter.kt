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
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

data class ImageItem(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

object ImageToPdfConverter {

    suspend fun inspectImage(context: Context, uri: Uri): ImageItem = withContext(Dispatchers.IO) {
        var name = "image.jpg"
        var size = 0L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) name = cursor.getString(nameIndex) ?: name
                    if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            name = uri.lastPathSegment ?: "image.jpg"
        }
        ImageItem(uri, name, size)
    }

    suspend fun convertImagesToPdf(
        context: Context,
        images: List<ImageItem>,
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext false

        val pdfDocument = PdfDocument()
        val total = images.size

        try {
            for ((index, item) in images.withIndex()) {
                val bitmap = decodeSampledBitmap(context, item.uri, maxDimension = 2048)
                if (bitmap != null) {
                    // Standard A4 dimensions in PDF points (72 DPI)
                    val a4Width = 595
                    val a4Height = 842

                    // Adjust page orientation based on image aspect ratio
                    val isLandscape = bitmap.width > bitmap.height
                    val pageWidth = if (isLandscape) a4Height else a4Width
                    val pageHeight = if (isLandscape) a4Width else a4Height

                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas

                    // Clean white background
                    canvas.drawColor(Color.WHITE)

                    // Calculate centered aspect-fit destination rectangle with 16pt margin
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
                    val destRect = RectF(left, top, left + drawWidth, top + drawHeight)

                    canvas.drawBitmap(bitmap, null, destRect, null)
                    pdfDocument.finishPage(page)

                    bitmap.recycle()
                }

                onProgress(index + 1, total)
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

    private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            // 1. Decode bounds
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            } ?: return null

            // 2. Calculate inSampleSize
            val origWidth = options.outWidth
            val origHeight = options.outHeight
            var inSampleSize = 1
            if (origWidth > maxDimension || origHeight > maxDimension) {
                val halfWidth = origWidth / 2
                val halfHeight = origHeight / 2
                while ((halfWidth / inSampleSize) >= maxDimension || (halfHeight / inSampleSize) >= maxDimension) {
                    inSampleSize *= 2
                }
            }

            // 3. Decode bitmap
            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            } ?: return null

            // 4. Handle EXIF rotation
            val rotationDegrees = context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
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
            } ?: 0f

            if (rotationDegrees != 0f) {
                val matrix = Matrix().apply { postRotate(rotationDegrees) }
                val rotated = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                rawBitmap.recycle()
                rotated
            } else {
                rawBitmap
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
