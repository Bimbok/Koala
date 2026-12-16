package com.koala.pdf.ui.addimages

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.ImageItem
import com.koala.pdf.core.ImageToPdfConverter
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfImageInserter
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.ImageItemListSaver
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaImageThumbnail
import com.koala.pdf.ui.components.KoalaPagePreviewStrip
import com.koala.pdf.ui.components.KoalaPdfPageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaReorderableItemCard
import com.koala.pdf.ui.components.KoalaSelectedFileHeader
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class InsertPosition(val label: String) {
    END("End"),
    START("Beginning"),
    AFTER_PAGE("After Page")
}

@Composable
fun AddImagesToPdfScreen(
    onBack: () -> Unit,
    onOpenModifiedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSource by rememberSaveable(stateSaver = NullablePdfUriSourceSaver) {
        mutableStateOf<PdfDocumentSource.FromUri?>(null)
    }
    var pageCount by rememberSaveable { mutableIntStateOf(0) }
    var insertPosition by rememberSaveable { mutableStateOf(InsertPosition.END) }
    var afterPageNumber by rememberSaveable { mutableIntStateOf(1) }

    val imageItems = rememberSaveable(saver = ImageItemListSaver) {
        mutableStateListOf<ImageItem>()
    }
    var isInspectingImages by remember { mutableStateOf(false) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var addedImageCount by remember { mutableIntStateOf(0) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            imageItems.forEach { it.file.delete() }
        }
    }

    val selectPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
            val source = PdfDocumentSource.FromUri(uri, name, size)
            scope.launch {
                val count = PdfPageModifier.getPageCount(context, source)
                if (count > 0) {
                    selectedSource = source
                    pageCount = count
                    afterPageNumber = count
                } else {
                    snackbarHostState.showSnackbar("Unable to read PDF (may be encrypted or corrupted).")
                }
            }
        }
    }

    val selectImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isInspectingImages = true
                for (uri in uris) {
                    ImageToPdfConverter.inspectAndCacheImage(context, uri)?.let { imageItems.add(it) }
                }
                isInspectingImages = false
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource ?: return@rememberLauncherForActivityResult
        if (destUri != null && imageItems.isNotEmpty()) {
            val insertAfterCount = when (insertPosition) {
                InsertPosition.START -> 0
                InsertPosition.END -> pageCount
                InsertPosition.AFTER_PAGE -> afterPageNumber.coerceIn(1, pageCount)
            }
            val imagesToInsert = imageItems.toList()
            isProcessing = true
            progressCurrent = 0
            progressTotal = pageCount + imagesToInsert.size
            exportJob = scope.launch {
                val result = try {
                    PdfImageInserter.insertImages(
                        context = context,
                        source = source,
                        images = imagesToInsert,
                        insertAfterPageCount = insertAfterCount,
                        destUri = destUri,
                        onProgress = { cur, tot ->
                            progressCurrent = cur
                            progressTotal = tot
                        }
                    )
                } finally {
                    isProcessing = false
                    exportJob = null
                }
                result.fold(
                    onSuccess = {
                        resultUri = destUri
                        addedImageCount = imagesToInsert.size
                        showSuccessDialog = true
                    },
                    onFailure = { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Failed to add images to PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (!isProcessing) onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Add Images to PDF",
                subtitle = selectedSource?.let { "$pageCount pages + ${imageItems.size} image${if (imageItems.size == 1) "" else "s"}" },
                onBack = { if (!isProcessing) onBack() },
                actions = {
                    if (selectedSource != null) {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Clear",
                            onClick = {
                                if (!isProcessing) {
                                    selectedSource = null
                                    pageCount = 0
                                    imageItems.forEach { it.file.delete() }
                                    imageItems.clear()
                                }
                            }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (selectedSource != null) {
                KoalaBottomBar(
                    buttonText = if (imageItems.isEmpty()) "Select Images First" else "Add ${imageItems.size} Image${if (imageItems.size == 1) "" else "s"} & Save",
                    iconRes = R.drawable.ic_add_to_photos,
                    enabled = imageItems.isNotEmpty() && !isProcessing && !isInspectingImages,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_WithImages.pdf")
                    }
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (selectedSource == null) {
                item {
                    KoalaEmptyStateCard(
                        iconRes = R.drawable.ic_add_to_photos,
                        title = "Add Images to Existing PDF",
                        description = "Choose any PDF document, then pick photos to insert at the start, end, or after a specific page.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            } else {
                val activeSource = selectedSource!!

                item {
                    val highlighted = remember(insertPosition, afterPageNumber, pageCount) {
                        when (insertPosition) {
                            InsertPosition.START -> setOf(0)
                            InsertPosition.END -> setOf((pageCount - 1).coerceAtLeast(0))
                            InsertPosition.AFTER_PAGE -> setOf((afterPageNumber - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0)))
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            KoalaSelectedFileHeader(
                                title = activeSource.displayName,
                                subtitle = "$pageCount pages • ${formatFileSize(activeSource.sizeBytes)}",
                                thumbnail = {
                                    KoalaPdfPageThumbnail(
                                        source = activeSource,
                                        pageIndex = 0,
                                        modifier = Modifier.size(42.dp, 56.dp)
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            KoalaPagePreviewStrip(
                                source = activeSource,
                                pageCount = pageCount,
                                highlightedPages = highlighted,
                                onPageClick = { pageIdx ->
                                    insertPosition = InsertPosition.AFTER_PAGE
                                    afterPageNumber = pageIdx + 1
                                }
                            )
                        }
                    }
                }

                // Insert position selector
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Insert Location",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                InsertPosition.entries.forEach { pos ->
                                    FilterChip(
                                        selected = pos == insertPosition,
                                        onClick = { insertPosition = pos },
                                        label = { Text(pos.label) }
                                    )
                                }
                            }

                            if (insertPosition == InsertPosition.AFTER_PAGE) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Insert after Page $afterPageNumber",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalIconButton(
                                        onClick = { if (afterPageNumber > 1) afterPageNumber-- },
                                        enabled = afterPageNumber > 1
                                    ) {
                                        Text("-", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    FilledTonalIconButton(
                                        onClick = { if (afterPageNumber < pageCount) afterPageNumber++ },
                                        enabled = afterPageNumber < pageCount
                                    ) {
                                        Text("+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Selected images header + Add Images button
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Images to Insert (${imageItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FilledTonalButton(
                            onClick = { if (!isProcessing) selectImagesLauncher.launch("image/*") },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (imageItems.isEmpty()) "Choose Images" else "Add More")
                        }
                    }
                }

                if (isInspectingImages) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Loading images...", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                itemsIndexed(imageItems, key = { _, item -> item.file.absolutePath }) { index, item ->
                    KoalaReorderableItemCard(
                        index = index,
                        title = item.displayName,
                        subtitle = formatFileSize(item.sizeBytes),
                        canMoveUp = index > 0,
                        canMoveDown = index < imageItems.size - 1,
                        onMoveUp = {
                            val tmp = imageItems[index]
                            imageItems[index] = imageItems[index - 1]
                            imageItems[index - 1] = tmp
                        },
                        onMoveDown = {
                            val tmp = imageItems[index]
                            imageItems[index] = imageItems[index + 1]
                            imageItems[index + 1] = tmp
                        },
                        onRemove = {
                            if (!isProcessing) {
                                val removed = imageItems.removeAt(index)
                                removed.file.delete()
                            }
                        },
                        thumbnail = {
                            KoalaImageThumbnail(
                                file = item.file,
                                modifier = Modifier.size(46.dp)
                            )
                        }
                    )
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Adding Images to PDF...",
            statusText = "Writing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Images Added!",
            message = "Your updated PDF with $addedImageCount added image${if (addedImageCount == 1) "" else "s"} has been saved.",
            onConfirm = {
                showSuccessDialog = false
                resultUri?.let { uri ->
                    onOpenModifiedDocument(PdfDocumentSource.FromUri.create(context, uri))
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
