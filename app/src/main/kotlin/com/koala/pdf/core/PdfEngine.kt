package com.koala.pdf.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import kotlin.math.roundToInt

sealed interface PdfInitResult {
    object Success : PdfInitResult
    data class PasswordRequired(val isRetry: Boolean = false) : PdfInitResult
    data class Error(val message: String) : PdfInitResult
}

private data class PageRenderCacheKey(
    val pageIndex: Int,
    val targetWidthPx: Int
)

class PdfEngine(
    private val context: Context,
    val source: PdfDocumentSource
) : Closeable {

    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val renderMutex = Mutex()

    private val cache: LruCache<PageRenderCacheKey, Bitmap>
    private val pageInfoCache = mutableMapOf<Int, PdfPageInfo>()
    private val pageLinksCache = mutableMapOf<Int, PdfPageLinks>()

    var pageCount: Int = 0
        private set

    var isInitialized: Boolean = false
        private set

    init {
        // Allocate ~25% of available JVM memory up to 64MB for rendered bitmaps cache
        val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSizeKb = (maxMemoryKb / 4).coerceIn(16 * 1024, 64 * 1024)

        cache = object : LruCache<PageRenderCacheKey, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: PageRenderCacheKey, value: Bitmap): Int {
                return value.byteCount / 1024
            }
        }
    }

    suspend fun initialize(password: String? = null): PdfInitResult = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            closeInternal()
            try {
                val descriptor = source.openFileDescriptor(context)
                    ?: return@withLock PdfInitResult.Error("Unable to open PDF file.")
                pfd = descriptor

                if (Build.VERSION.SDK_INT >= 35) {
                    val rend = if (!password.isNullOrEmpty()) {
                        val loadParams = android.graphics.pdf.LoadParams.Builder()
                            .setPassword(password)
                            .build()
                        PdfRenderer(descriptor, loadParams)
                    } else {
                        PdfRenderer(descriptor)
                    }
                    renderer = rend
                    pageCount = rend.pageCount
                    isInitialized = true
                    PdfInitResult.Success
                } else {
                    renderer = PdfRenderer(descriptor)
                    pageCount = renderer!!.pageCount
                    isInitialized = true
                    PdfInitResult.Success
                }
            } catch (e: SecurityException) {
                closeInternal()
                if (Build.VERSION.SDK_INT >= 35) {
                    PdfInitResult.PasswordRequired(isRetry = !password.isNullOrEmpty())
                } else {
                    PdfInitResult.Error("This PDF is password-protected. Password decryption requires Android 15 or higher.")
                }
            } catch (e: Exception) {
                val msg = e.message.orEmpty().lowercase()
                val isEncrypted = msg.contains("password") || msg.contains("encrypt") || e.cause is SecurityException
                closeInternal()
                if (isEncrypted) {
                    if (Build.VERSION.SDK_INT >= 35) {
                        PdfInitResult.PasswordRequired(isRetry = !password.isNullOrEmpty())
                    } else {
                        PdfInitResult.Error("This PDF is password-protected. Password decryption requires Android 15 or higher.")
                    }
                } else {
                    PdfInitResult.Error(e.message ?: "Failed to open PDF document.")
                }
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

        val cacheKey = PageRenderCacheKey(pageIndex, targetWidthPx)

        // Check memory cache first
        cache.get(cacheKey)?.let { cachedBitmap ->
            if (!cachedBitmap.isRecycled) {
                return@withContext cachedBitmap
            } else {
                cache.remove(cacheKey)
            }
        }

        renderMutex.withLock {
            // Re-check cache under lock
            cache.get(cacheKey)?.let { cachedBitmap ->
                if (!cachedBitmap.isRecycled) {
                    return@withLock cachedBitmap
                }
            }

            val rend = renderer ?: return@withLock null
            try {
                rend.openPage(pageIndex).use { page ->
                    val rawWidth = page.width
                    val rawHeight = page.height
                    pageInfoCache.putIfAbsent(pageIndex, PdfPageInfo(pageIndex, rawWidth, rawHeight))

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

                    cache.put(cacheKey, bitmap)
                    bitmap
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun getPageLinks(pageIndex: Int): PdfPageLinks = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35 || !isInitialized || pageIndex < 0 || pageIndex >= pageCount) {
            return@withContext PdfPageLinks()
        }

        renderMutex.withLock {
            pageLinksCache[pageIndex]?.let { return@withLock it }
            val rend = renderer ?: return@withLock PdfPageLinks()
            if (pageIndex < 0 || pageIndex >= pageCount) return@withLock PdfPageLinks()

            try {
                rend.openPage(pageIndex).use { page ->
                    val links = PdfNativeContentHelper.getPageLinks(page)
                    pageLinksCache[pageIndex] = links
                    links
                }
            } catch (e: Exception) {
                e.printStackTrace()
                PdfPageLinks()
            }
        }
    }

    suspend fun selectText(
        pageIndex: Int,
        startPoint: Point,
        stopPoint: Point,
        startIndex: Int = -1,
        stopIndex: Int = -1
    ): PdfTextSelection? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35 || !isInitialized || pageIndex < 0 || pageIndex >= pageCount) {
            return@withContext null
        }

        renderMutex.withLock {
            val rend = renderer ?: return@withLock null
            if (pageIndex < 0 || pageIndex >= pageCount) return@withLock null

            try {
                rend.openPage(pageIndex).use { page ->
                    PdfNativeContentHelper.selectText(
                        page = page,
                        pageIndex = pageIndex,
                        startPoint = startPoint,
                        stopPoint = stopPoint,
                        startIndex = startIndex,
                        stopIndex = stopIndex
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun selectAllTextOnPage(pageIndex: Int): PdfTextSelection? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 35 || !isInitialized || pageIndex < 0 || pageIndex >= pageCount) {
            return@withContext null
        }

        renderMutex.withLock {
            val rend = renderer ?: return@withLock null
            if (pageIndex < 0 || pageIndex >= pageCount) return@withLock null

            try {
                rend.openPage(pageIndex).use { page ->
                    PdfNativeContentHelper.selectAllText(page, pageIndex)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    override fun close() {
        closeInternal()
    }

    private fun closeInternal() {
        try {
            cache.evictAll()
            pageInfoCache.clear()
            pageLinksCache.clear()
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
