package com.koala.pdf.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

sealed class PdfDocumentSource {
    abstract val displayName: String
    abstract val sizeBytes: Long

    abstract fun openFileDescriptor(context: Context): ParcelFileDescriptor?

    fun toSavedState(): Bundle = Bundle().apply {
        putString(KEY_DISPLAY_NAME, displayName)
        putLong(KEY_SIZE_BYTES, sizeBytes)
        when (this@PdfDocumentSource) {
            is FromUri -> {
                putString(KEY_SOURCE_TYPE, TYPE_URI)
                putString(KEY_LOCATION, uri.toString())
            }
            is FromFile -> {
                putString(KEY_SOURCE_TYPE, TYPE_FILE)
                putString(KEY_LOCATION, file.absolutePath)
            }
        }
    }

    data class FromUri(
        val uri: Uri,
        override val displayName: String,
        override val sizeBytes: Long
    ) : PdfDocumentSource() {
        override fun openFileDescriptor(context: Context): ParcelFileDescriptor? {
            return try {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                    // External viewers do not always offer persistable permissions.
                }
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

    companion object {
        private const val KEY_SOURCE_TYPE = "source_type"
        private const val KEY_LOCATION = "location"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_SIZE_BYTES = "size_bytes"
        private const val TYPE_URI = "uri"
        private const val TYPE_FILE = "file"

        fun fromSavedState(bundle: Bundle): PdfDocumentSource? {
            val location = bundle.getString(KEY_LOCATION) ?: return null
            val displayName = bundle.getString(KEY_DISPLAY_NAME) ?: "Document.pdf"
            val sizeBytes = bundle.getLong(KEY_SIZE_BYTES)
            return when (bundle.getString(KEY_SOURCE_TYPE)) {
                TYPE_URI -> FromUri(Uri.parse(location), displayName, sizeBytes)
                TYPE_FILE -> FromFile(File(location), displayName, sizeBytes)
                else -> null
            }
        }
    }
}
