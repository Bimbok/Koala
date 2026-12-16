package com.koala.pdf.core

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.CoroutineContext

internal class PdfExportTransaction(
    private val context: Context,
    private val inputs: List<PdfDocumentSource>
) {
    private val outputUris = mutableListOf<Uri>()

    /**
     * CreateDocument returns before rendering starts. Only an empty result is registered at this
     * stage; a non-existing size is treated as unknown so an intact document is never deleted
     * before it has been opened for overwrite.
     */
    fun prepare(destination: Uri) {
        validateDestination(destination)
        if (destinationSize(destination) == 0L) track(destination)
    }

    /** Tracks a document created by this operation, including tree and MediaStore outputs. */
    fun trackCreated(destination: Uri) {
        validateDestination(destination)
        track(destination)
    }

    suspend fun write(
        destination: Uri,
        mode: String = "wt",
        block: suspend (OutputStream) -> Unit
    ) {
        prepare(destination)
        currentCoroutineContext().ensureActive()
        val output = context.contentResolver.openOutputStream(destination, mode)
            ?: throw IOException("Unable to open the destination for writing.")
        track(destination)
        output.use { rawStream ->
            val stream = CancellationCheckingOutputStream(rawStream, currentCoroutineContext())
            block(stream)
            stream.flush()
        }
        currentCoroutineContext().ensureActive()
    }

    suspend fun writeDescriptor(destination: Uri, block: suspend (ParcelFileDescriptor) -> Unit) {
        prepare(destination)
        currentCoroutineContext().ensureActive()
        val output = context.contentResolver.openFileDescriptor(destination, "wt")
            ?: throw IOException("Unable to open the destination for writing.")
        track(destination)
        output.use { block(it) }
        currentCoroutineContext().ensureActive()
    }

    fun rollback(cause: Throwable) {
        outputUris.asReversed().forEach { uri ->
            if (isInputDocument(uri)) return@forEach
            try {
                delete(uri)
            } catch (error: Exception) {
                cause.addSuppressed(error)
            }
        }
    }

    private fun track(destination: Uri) {
        if (!outputUris.contains(destination)) outputUris += destination
    }

    private fun validateDestination(destination: Uri) {
        if (isInputDocument(destination)) {
            throw IllegalArgumentException("Choose a destination different from the source PDF.")
        }
    }

    private fun destinationSize(uri: Uri): Long? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = uri.path?.let(::File) ?: return null
            return if (file.exists()) file.length() else 0L
        }
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun delete(uri: Uri) {
        val deleted = when {
            uri.scheme == ContentResolver.SCHEME_FILE -> {
                val file = uri.path?.let(::File) ?: throw IOException("Invalid output path: $uri")
                !file.exists() || file.delete()
            }
            DocumentsContract.isDocumentUri(context, uri) -> {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }
            else -> context.contentResolver.delete(uri, null, null) > 0
        }
        if (!deleted) throw IOException("Unable to remove partial output: $uri")
    }

    private fun isInputDocument(destination: Uri): Boolean = inputs.any { source ->
        when (source) {
            is PdfDocumentSource.FromUri -> sameUri(destination, source.uri)
            is PdfDocumentSource.FromFile -> sameUri(destination, Uri.fromFile(source.file))
        }
    }

    private fun sameUri(first: Uri, second: Uri): Boolean {
        if (first == second || first.normalizeScheme() == second.normalizeScheme()) return true
        if (first.scheme == ContentResolver.SCHEME_FILE && second.scheme == ContentResolver.SCHEME_FILE) {
            val firstPath = first.path
            val secondPath = second.path
            if (firstPath != null && secondPath != null && sameFile(File(firstPath), File(secondPath))) {
                return true
            }
        }
        val sameDocument = try {
            DocumentsContract.isDocumentUri(context, first) &&
                DocumentsContract.isDocumentUri(context, second) &&
                first.authority == second.authority &&
                DocumentsContract.getDocumentId(first) == DocumentsContract.getDocumentId(second)
        } catch (_: Exception) {
            false
        }
        return sameDocument || sameOpenFile(first, second)
    }

    private fun sameOpenFile(first: Uri, second: Uri): Boolean = try {
        context.contentResolver.openFileDescriptor(first, "r")?.use { firstDescriptor ->
            context.contentResolver.openFileDescriptor(second, "r")?.use { secondDescriptor ->
                val firstStat = Os.fstat(firstDescriptor.fileDescriptor)
                val secondStat = Os.fstat(secondDescriptor.fileDescriptor)
                val firstIsRegular = (firstStat.st_mode and OsConstants.S_IFMT) == OsConstants.S_IFREG
                val secondIsRegular = (secondStat.st_mode and OsConstants.S_IFMT) == OsConstants.S_IFREG
                firstIsRegular && secondIsRegular &&
                    firstStat.st_dev != 0L && firstStat.st_ino != 0L &&
                    secondStat.st_dev != 0L && secondStat.st_ino != 0L &&
                    firstStat.st_dev == secondStat.st_dev && firstStat.st_ino == secondStat.st_ino
            }
        } == true
    } catch (_: Exception) {
        false
    }

    private fun sameFile(first: File, second: File): Boolean = try {
        first.canonicalFile == second.canonicalFile
    } catch (_: Exception) {
        first.absoluteFile == second.absoluteFile
    }
}

internal suspend fun <T> pdfExportTransaction(
    context: Context,
    inputs: List<PdfDocumentSource> = emptyList(),
    block: suspend PdfExportTransaction.() -> T
): Result<T> {
    val transaction = PdfExportTransaction(context, inputs)
    return try {
        Result.success(withContext(Dispatchers.IO) { transaction.block() })
    } catch (error: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) {
            transaction.rollback(error)
        }
        when (error) {
            is CancellationException -> throw error
            is Exception -> Result.failure(error)
            else -> throw error
        }
    }
}

private class CancellationCheckingOutputStream(
    private val delegate: OutputStream,
    private val coroutineContext: CoroutineContext
) : OutputStream() {
    override fun write(value: Int) {
        coroutineContext.ensureActive()
        delegate.write(value)
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        coroutineContext.ensureActive()
        delegate.write(buffer, offset, length)
    }

    override fun flush() {
        coroutineContext.ensureActive()
        delegate.flush()
    }

    override fun close() = delegate.close()
}
