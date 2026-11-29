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
import java.io.File
import java.io.OutputStream

data class ImageItem(
    val file: File,
    val displayName: String,
    val sizeBytes: Long
)

object ImageToPdfConverter {

    suspend fun inspectAndCacheImage(context: Context, uri: Uri): ImageItem? = withContext(Dispatchers.IO) {
        try {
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
            } catch (_: Exception) {
                name = uri.lastPathSegment ?: "image.jpg"
            }

            val cacheDir = File(context.cacheDir, "img_to_pdf").apply { mkdirs() }
            val tempFile = File(cacheDir, "img_${System.currentTimeMillis()}_${name.hashCode().coerceAtLeast(0)}.tmp")

            // Copy stream to cache file immediately so we never lose SAF read permission
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            if (tempFile.length() <= 0L) {
                tempFile.delete()
                return@withContext null
            }

            if (size <= 0L) {
                size = tempFile.length()
            }

            ImageItem(
                file = tempFile,
                displayName = name,
                sizeBytes = size
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun convertImagesToPdf(
        images: List<ImageItem>,
        outputStream: OutputStream,
        onProgress: (current: Int, total: Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext false

        val pdfDocument = PdfDocument()
        var pagesAdded = 0
        val total = images.size

        try {
            for ((index, item) in images.withIndex()) {
                val bitmap = decodeSampledBitmapFromFile(item.file, maxDimension = 2048)
                if (bitmap != null) {
                    val a4Width = 595
                    val a4Height = 842

                    // Landscape or portrait based on image aspect ratio
                    val isLandscape = bitmap.width > bitmap.height
                    val pageWidth = if (isLandscape) a4Height else a4Width
                    val pageHeight = if (isLandscape) a4Width else a4Height

                    pagesAdded++
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pagesAdded).create()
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
                    val destRect = RectF(left, top, left + drawWidth, top + drawHeight)

                    canvas.drawBitmap(bitmap, null, destRect, null)
                    pdfDocument.finishPage(page)

                    bitmap.recycle()
                }

                onProgress(index + 1, total)
            }

            if (pagesAdded == 0) {
                return@withContext false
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

    private fun decodeSampledBitmapFromFile(file: File, maxDimension: Int): Bitmap? {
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
