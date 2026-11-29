package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.math.roundToInt

class PdfEngine(
    private val context: Context,
    val source: PdfDocumentSource
) : Closeable {

    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val renderMutex = Mutex()

    private val cache: LruCache<Int, Bitmap>
    private val pageInfoCache = mutableMapOf<Int, PdfPageInfo>()
    private val textCache = mutableMapOf<Int, String>()

    var pageCount: Int = 0
        private set

    var isInitialized: Boolean = false
        private set

    init {
        // Allocate ~25% of available JVM memory up to 64MB for rendered bitmaps cache
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSizeKb = (maxMemoryKb / 4).coerceIn(16 * 1024, 64 * 1024)

        cache = object : LruCache<Int, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: Int, value: Bitmap): Int {
                return value.byteCount / 1024
            }
        }
    }

    suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            try {
                pfd = source.openFileDescriptor(context) ?: return@withLock false
                renderer = PdfRenderer(pfd!!)
                pageCount = renderer!!.pageCount
                isInitialized = true
                true
            } catch (e: Exception) {
                e.printStackTrace()
                closeInternal()
                false
            }
        }
    }

    suspend fun getPageInfo(pageIndex: Int): PdfPageInfo = withContext(Dispatchers.IO) {
        pageInfoCache[pageIndex]?.let { return@withContext it }

        renderMutex.withLock {
            pageInfoCache[pageIndex]?.let { return@withLock it }
            val rend = renderer ?: return@withLock PdfPageInfo(pageIndex, 595, 842)
            if (pageIndex < 0 || pageIndex >= pageCount) {
                return@withLock PdfPageInfo(pageIndex, 595, 842)
            }

            try {
                rend.openPage(pageIndex).use { page ->
                    val info = PdfPageInfo(pageIndex, page.width, page.height)
                    pageInfoCache[pageIndex] = info
                    info
                }
            } catch (e: Exception) {
                e.printStackTrace()
                PdfPageInfo(pageIndex, 595, 842)
            }
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (!isInitialized || pageIndex < 0 || pageIndex >= pageCount) return@withContext null

        // Check memory cache first
        cache.get(pageIndex)?.let { cachedBitmap ->
            if (!cachedBitmap.isRecycled) {
                return@withContext cachedBitmap
            } else {
                cache.remove(pageIndex)
            }
        }

        renderMutex.withLock {
            // Re-check cache under lock
            cache.get(pageIndex)?.let { cachedBitmap ->
                if (!cachedBitmap.isRecycled) {
                    return@withLock cachedBitmap
                }
            }

            val rend = renderer ?: return@withLock null
            try {
                rend.openPage(pageIndex).use { page ->
                    val rawWidth = page.width
                    val rawHeight = page.height

                    // Calculate target dimensions keeping aspect ratio
                    val effectiveWidth = targetWidthPx.coerceIn(rawWidth, 2400)
                    val scale = effectiveWidth.toFloat() / rawWidth.toFloat()
                    val effectiveHeight = (rawHeight * scale).roundToInt()

                    val bitmap = Bitmap.createBitmap(
                        effectiveWidth,
                        effectiveHeight,
                        Bitmap.Config.ARGB_8888
                    )
                    // Fill white background (standard for PDFs)
                    bitmap.eraseColor(Color.WHITE)

                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )

                    cache.put(pageIndex, bitmap)
                    bitmap
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun extractPageText(pageIndex: Int): String = withContext(Dispatchers.IO) {
        if (!isInitialized || pageIndex < 0 || pageIndex >= pageCount) return@withContext ""
        textCache[pageIndex]?.let { return@withContext it }

        val text = renderMutex.withLock {
            textCache[pageIndex]?.let { return@withLock it }
            val rend = renderer
            var extracted = ""
            if (rend != null) {
                try {
                    rend.openPage(pageIndex).use { page ->
                        extracted = PdfTextExtractor.extractTextFromPage(page, pageIndex, source, context)
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    extracted = PdfTextExtractor.extractTextFromPage(null, pageIndex, source, context)
                }
            } else {
                extracted = PdfTextExtractor.extractTextFromPage(null, pageIndex, source, context)
            }
            textCache[pageIndex] = extracted
            extracted
        }
        text
    }

    override fun close() {
        closeInternal()
    }

    private fun closeInternal() {
        try {
            cache.evictAll()
            pageInfoCache.clear()
            textCache.clear()
            renderer?.close()
            renderer = null
            pfd?.close()
            pfd = null
            isInitialized = false
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
