package com.koala.pdf.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

fun Uri.queryFileNameAndSize(context: Context, defaultName: String = "file"): Pair<String, Long> {
    var name = defaultName
    var size = 0L
    try {
        context.contentResolver.query(this, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIndex != -1) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
            }
        }
    } catch (_: Exception) {
        name = lastPathSegment ?: defaultName
    }
    return Pair(name, size)
}

fun createDocumentInTree(
    context: Context,
    treeUri: Uri,
    mimeType: String,
    displayName: String
): Uri? {
    return try {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        DocumentsContract.createDocument(context.contentResolver, parentDocUri, mimeType, displayName)
    } catch (_: Exception) {
        null
    }
}
