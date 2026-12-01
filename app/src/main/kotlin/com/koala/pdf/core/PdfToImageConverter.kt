package com.koala.pdf.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class ExportImageFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val compressFormat: Bitmap.CompressFormat,
    val quality: Int
) {
    PNG("PNG (Lossless)", "png", "image/png", Bitmap.CompressFormat.PNG, 100),
    JPEG("JPEG (Smaller)", "jpg", "image/jpeg", Bitmap.CompressFormat.JPEG, 92)
}

enum class ExportImageScale(
    val title: String,
    val description: String,
    val scale: Float
) {
    STANDARD("Standard (150 DPI)", "Fast export, great for sharing", 1.5f),
    HIGH("High (200 DPI)", "Sharp text & crisp diagrams", 2.0f),
    ULTRA("Ultra (300 DPI)", "Maximum print-grade detail", 3.0f)
}

data class ImageExportResult(
    val count: Int,
    val firstImageUri: Uri?,
    val locationLabel: String
)

object PdfToImageConverter {

    suspend fun exportToImages(
        context: Context,
        source: PdfDocumentSource,
        baseName: String,
        zeroBasedPages: List<Int>,
        format: ExportImageFormat,
        scaleOption: ExportImageScale,
        treeUri: Uri? = null,
        onProgress: (current: Int, total: Int) -> Unit
    ): Result<ImageExportResult> = withContext(Dispatchers.IO) {
        if (zeroBasedPages.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No pages selected to export."))
        }

        val safeBase = baseName
            .removeSuffix(".pdf")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "Document" }

        try {
            val srcPfd = source.openFileDescriptor(context)
                ?: return@withContext Result.failure(Exception("Unable to read source PDF file."))

            var firstUri: Uri? = null
            var exportedCount = 0

            srcPfd.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val validPages = zeroBasedPages.filter { it in 0 until renderer.pageCount }
                    if (validPages.isEmpty()) {
                        return@withContext Result.failure(Exception("Selected pages are out of bounds."))
                    }

                    validPages.forEachIndexed { idx, pageIndex ->
                        renderer.openPage(pageIndex).use { page ->
                            val rawW = page.width.coerceAtLeast(1)
                            val rawH = page.height.coerceAtLeast(1)
                            val targetW = (rawW * scaleOption.scale).roundToInt().coerceIn(rawW, 3000)
                            val actualScale = targetW.toFloat() / rawW.toFloat()
                            val targetH = (rawH * actualScale).roundToInt().coerceAtLeast(1)

                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                                val fileName = "${safeBase}_page_${pageIndex + 1}.${format.extension}"
                                val outUri = if (treeUri != null) {
                                    writeBitmapToTree(context, treeUri, fileName, format, bitmap)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    writeBitmapToMediaStore(context, safeBase, fileName, format, bitmap)
                                } else {
                                    null
                                } ?: return@withContext Result.failure(Exception("Unable to save $fileName."))

                                if (firstUri == null) firstUri = outUri
                                exportedCount++
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        onProgress(idx + 1, validPages.size)
                    }
                }
            }

            val location = if (treeUri != null) {
                "selected folder"
            } else {
                "Pictures/Koala/$safeBase"
            }
            Result.success(ImageExportResult(exportedCount, firstUri, location))
        } catch (e: Exception) {
            e.printStackTrace()
            Result.failure(e)
        }
    }

    private fun writeBitmapToTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        format: ExportImageFormat,
        bitmap: Bitmap
    ): Uri? {
        val docUri = createDocumentInTree(context, treeUri, format.mimeType, fileName) ?: return null
        val success = context.contentResolver.openOutputStream(docUri, "wt")?.use { os ->
            bitmap.compress(format.compressFormat, format.quality, os)
        } ?: false
        return if (success) docUri else null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeBitmapToMediaStore(
        context: Context,
        folderName: String,
        fileName: String,
        format: ExportImageFormat,
        bitmap: Bitmap
    ): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Koala/$folderName")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val saved = try {
            resolver.openOutputStream(itemUri)?.use { os ->
                bitmap.compress(format.compressFormat, format.quality, os)
            } ?: false
        } catch (_: Exception) {
            false
        }

        if (!saved) {
            resolver.delete(itemUri, null, null)
            return null
        }

        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(itemUri, values, null, null)
        return itemUri
    }
}
