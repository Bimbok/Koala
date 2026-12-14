package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Memory-bounded LruCache for small PDF page and photo thumbnails so utility screens scroll fast.
 */
object ThumbnailCache {

    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB cap

    @OptIn(ExperimentalCoroutinesApi::class)
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(2)

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun getCachedPdfThumbnail(source: PdfDocumentSource, pageIndex: Int): Bitmap? {
        val key = pdfKey(source, pageIndex)
        return cache.get(key)?.takeIf { !it.isRecycled }
    }

    suspend fun loadPdfThumbnail(
        context: Context,
        source: PdfDocumentSource,
        pageIndex: Int,
        targetWidth: Int = 128
    ): Bitmap? {
        val key = pdfKey(source, pageIndex)
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(decodeDispatcher) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            val rendered = PdfPageModifier.renderThumbnail(
                context = context,
                source = source,
                pageIndex = pageIndex,
                targetWidth = targetWidth
            )
            if (rendered != null && !rendered.isRecycled) {
                cache.put(key, rendered)
            }
            rendered
        }
    }

    fun getCachedImageThumbnail(file: File): Bitmap? {
        val key = imageKey(file)
        return cache.get(key)?.takeIf { !it.isRecycled }
    }

    suspend fun loadImageThumbnail(
        file: File,
        maxDimension: Int = 160
    ): Bitmap? {
        val key = imageKey(file)
        cache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(decodeDispatcher) {
            cache.get(key)?.takeIf { !it.isRecycled }?.let { return@withContext it }
            val decoded = ImageToPdfConverter.decodeSampledBitmapFromFile(file, maxDimension)
            if (decoded != null && !decoded.isRecycled) {
                cache.put(key, decoded)
            }
            decoded
        }
    }

    private fun pdfKey(source: PdfDocumentSource, pageIndex: Int): String {
        val id = when (source) {
            is PdfDocumentSource.FromUri -> source.uri.toString()
            is PdfDocumentSource.FromFile -> source.file.absolutePath
        }
        return "pdf#$id#$pageIndex"
    }

    private fun imageKey(file: File): String = "img#${file.absolutePath}"
}
