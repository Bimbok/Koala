package com.koala.pdf.core

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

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
                var name = "Document.pdf"
                var size = 0L

                try {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (cursor.moveToFirst()) {
                            if (nameIndex != -1) {
                                name = cursor.getString(nameIndex) ?: name
                            }
                            if (sizeIndex != -1) {
                                size = cursor.getLong(sizeIndex)
                            }
                        }
                    }
                } catch (_: Exception) {
                    name = uri.lastPathSegment ?: "Document.pdf"
                }

                return FromUri(uri, name, size)
            }
        }
    }

    data class FromAsset(
        val assetName: String,
        override val displayName: String = "Koala Quick Guide.pdf"
    ) : PdfDocumentSource() {
        override var sizeBytes: Long = 0L

        override fun openFileDescriptor(context: Context): ParcelFileDescriptor? {
            return try {
                val cacheFile = File(context.cacheDir, "sample_${assetName.hashCode()}.pdf")
                if (!cacheFile.exists()) {
                    context.assets.open(assetName).use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                sizeBytes = cacheFile.length()
                ParcelFileDescriptor.open(cacheFile, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (e: Exception) {
                e.printStackTrace()
                null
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
