package com.koala.pdf.ui

import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import com.koala.pdf.core.ImageItem
import com.koala.pdf.core.MergeFileItem
import com.koala.pdf.core.PageEditItem
import com.koala.pdf.core.PdfDocumentSource
import java.io.File

val NullablePdfUriSourceSaver = Saver<PdfDocumentSource.FromUri?, Bundle>(
    save = { source -> source?.toSavedState() ?: Bundle.EMPTY },
    restore = { bundle -> PdfDocumentSource.fromSavedState(bundle) as? PdfDocumentSource.FromUri }
)

val MergeFileItemListSaver = bundleListSaver<MergeFileItem>(
    saveItem = { item ->
        Bundle().apply {
            putString("uri", item.uri.toString())
            putString("name", item.displayName)
            putLong("size", item.sizeBytes)
            putInt("pages", item.pageCount)
        }
    },
    restoreItem = { bundle ->
        val uri = bundle.getString("uri") ?: return@bundleListSaver null
        MergeFileItem(
            uri = Uri.parse(uri),
            displayName = bundle.getString("name") ?: "Document.pdf",
            sizeBytes = bundle.getLong("size"),
            pageCount = bundle.getInt("pages")
        )
    }
)

val PageEditItemListSaver = bundleListSaver<PageEditItem>(
    saveItem = { item ->
        Bundle().apply {
            putInt("index", item.originalIndex)
            putInt("rotation", item.rotationDegrees)
        }
    },
    restoreItem = { bundle ->
        PageEditItem(
            originalIndex = bundle.getInt("index"),
            rotationDegrees = bundle.getInt("rotation")
        )
    }
)

val ImageItemListSaver = bundleListSaver<ImageItem>(
    saveItem = { item ->
        Bundle().apply {
            putString("path", item.file.absolutePath)
            putString("name", item.displayName)
            putLong("size", item.sizeBytes)
        }
    },
    restoreItem = { bundle ->
        val path = bundle.getString("path") ?: return@bundleListSaver null
        val file = File(path)
        if (!file.isFile) {
            null
        } else {
            ImageItem(
                file = file,
                displayName = bundle.getString("name") ?: file.name,
                sizeBytes = bundle.getLong("size")
            )
        }
    }
)

private fun <T> bundleListSaver(
    saveItem: (T) -> Bundle,
    restoreItem: (Bundle) -> T?
): Saver<SnapshotStateList<T>, ArrayList<Bundle>> = Saver(
    save = { items -> ArrayList(items.map(saveItem)) },
    restore = { bundles -> bundles.mapNotNull(restoreItem).toMutableStateList() }
)
