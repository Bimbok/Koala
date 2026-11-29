package com.koala.pdf.core

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

sealed class PdfDocumentSource {
    abstract val displayName: String
    abstract val sizeBytes: Long

    abstract fun openFileDescriptor(context: Context): ParcelFileDescriptor?

    data class FromUri(
        val uri: Uri,
        override val displayName: String,
        override val sizeBytes: Long
    ) : PdfDocumentSource() {
        override fun openFileDescriptor(context: Context): ParcelFileDescriptor? {
            return try {
                context.contentResolver.openFileDescriptor(uri, "r")
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

        companion object {
            fun create(context: Context, uri: Uri): FromUri {
                val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
                return FromUri(uri, name, size)
            }
        }
    }

    data class FromFile(
        val file: File,
        override val displayName: String = file.name,
        override val sizeBytes: Long = file.length()
    ) : PdfDocumentSource() {
        override fun openFileDescriptor(context: Context): ParcelFileDescriptor? {
            return try {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }
}
