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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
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
    val locationLabel: String,
    val format: ExportImageFormat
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
    ): Result<ImageExportResult> = pdfExportTransaction(context, listOf(source)) {
        require(zeroBasedPages.isNotEmpty()) { "No pages selected to export." }
        val safeBase = baseName
            .removeSuffix(".pdf")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "Document" }

        val srcPfd = source.openFileDescriptor(context)
            ?: throw IOException("Unable to read source PDF file.")
        var firstUri: Uri? = null
        var exportedCount = 0

        srcPfd.use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                require(zeroBasedPages.all { it in 0 until renderer.pageCount }) {
                    "Selected pages are out of bounds."
                }
                val validPages = zeroBasedPages

                validPages.forEachIndexed { index, pageIndex ->
                    currentCoroutineContext().ensureActive()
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
                            val outUri = when {
                                treeUri != null -> writeBitmapToTree(this, context, treeUri, fileName, format, bitmap)
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                                    writeBitmapToMediaStore(this, context, safeBase, fileName, format, bitmap)
                                }
                                else -> throw IOException("Unable to save $fileName.")
                            }
                            if (firstUri == null) firstUri = outUri
                            exportedCount++
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    onProgress(index + 1, validPages.size)
                }
            }
        }

        val location = if (treeUri != null) "selected folder" else "Pictures/Koala/$safeBase"
        ImageExportResult(exportedCount, firstUri, location, format)
    }

    private suspend fun writeBitmapToTree(
        transaction: PdfExportTransaction,
        context: Context,
        treeUri: Uri,
        fileName: String,
        format: ExportImageFormat,
        bitmap: Bitmap
    ): Uri {
        val docUri = createDocumentInTree(context, treeUri, format.mimeType, fileName)
            ?: throw IOException("Unable to create $fileName.")
        transaction.trackCreated(docUri)
        transaction.write(docUri) { output ->
            if (!bitmap.compress(format.compressFormat, format.quality, output)) {
                throw IOException("Unable to write $fileName.")
            }
        }
        return docUri
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun writeBitmapToMediaStore(
        transaction: PdfExportTransaction,
        context: Context,
        folderName: String,
        fileName: String,
        format: ExportImageFormat,
        bitmap: Bitmap
    ): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Koala/$folderName")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create $fileName in the gallery.")
        transaction.trackCreated(itemUri)
        transaction.write(itemUri, mode = "w") { output ->
            if (!bitmap.compress(format.compressFormat, format.quality, output)) {
                throw IOException("Unable to write $fileName.")
            }
        }

        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        if (resolver.update(itemUri, values, null, null) <= 0) {
            throw IOException("Unable to publish $fileName in the gallery.")
        }
        return itemUri
    }
}
