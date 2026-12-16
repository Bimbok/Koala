package com.koala.pdf.ui.imagetopdf

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.koala.pdf.ui.ImageItemListSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaImageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaReorderableItemCard
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ImageToPdfScreen(
    onBack: () -> Unit,
    onOpenConvertedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val imageItems = rememberSaveable(saver = ImageItemListSaver) {
        mutableStateListOf<ImageItem>()
    }
    var isInspecting by remember { mutableStateOf(false) }

    var isConverting by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultPdfUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            imageItems.forEach { it.file.delete() }
        }
    }

    val selectImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isInspecting = true
                for (uri in uris) {
                    val item = ImageToPdfConverter.inspectAndCacheImage(context, uri)
                    if (item != null) {
                        imageItems.add(item)
                    }
                }
                isInspecting = false
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        if (destUri != null) {
            val imagesToConvert = imageItems.toList()
            isConverting = true
            progressCurrent = 0
            progressTotal = imagesToConvert.size
            exportJob = scope.launch {
                val result = try {
                    ImageToPdfConverter.convertImagesToPdf(
                        context = context,
                        images = imagesToConvert,
                        destUri = destUri,
                        onProgress = { current, total ->
                            progressCurrent = current
                            progressTotal = total
                        }
                    )
                } finally {
                    isConverting = false
                    exportJob = null
                }
                result.fold(
                    onSuccess = {
                        resultPdfUri = destUri
                        showSuccessDialog = true
                    },
                    onFailure = { error ->
                        snackbarHostState.showSnackbar(error.message ?: "Failed to convert images to PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (isConverting) return@BackHandler
        onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Image to PDF",
                subtitle = if (imageItems.isNotEmpty()) "${imageItems.size} images selected" else null,
                onBack = { if (!isConverting) onBack() },
                actions = {
                    if (imageItems.isNotEmpty()) {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Clear All",
                            onClick = {
                                if (!isConverting) {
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
            if (imageItems.isNotEmpty()) {
                KoalaBottomBar(
                    buttonText = "Convert ${imageItems.size} Images to PDF",
                    iconRes = R.drawable.ic_image,
                    enabled = imageItems.isNotEmpty() && !isConverting,
                    onClick = {
                        val timestamp = System.currentTimeMillis() / 1000
                        createDocumentLauncher.launch("Images_$timestamp.pdf")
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
            if (imageItems.isEmpty() && !isInspecting) {
                item {
                    KoalaEmptyStateCard(
                        iconRes = R.drawable.ic_image,
                        title = "Convert Images to PDF",
                        description = "Select photos from your gallery to create a clean, high-resolution PDF document.",
                        actionButtonText = "Choose Images",
                        onActionClick = { selectImagesLauncher.launch("image/*") }
                    )
                }
            }

            if (isInspecting) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Loading images...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (imageItems.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reorder Images (${imageItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FilledTonalButton(
                            onClick = { selectImagesLauncher.launch("image/*") },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add More")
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
                            val temp = imageItems[index]
                            imageItems[index] = imageItems[index - 1]
                            imageItems[index - 1] = temp
                        },
                        onMoveDown = {
                            val temp = imageItems[index]
                            imageItems[index] = imageItems[index + 1]
                            imageItems[index + 1] = temp
                        },
                        onRemove = {
                            if (!isConverting) {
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

    if (isConverting) {
        KoalaProgressDialog(
            title = "Converting to PDF...",
            statusText = "Adding page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Conversion Complete!",
            message = "Your images have been converted into a PDF document.",
            onConfirm = {
                showSuccessDialog = false
                resultPdfUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenConvertedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
