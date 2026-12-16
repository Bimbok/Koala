package com.koala.pdf.ui.pdftoimage

import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.ExportImageFormat
import com.koala.pdf.core.ExportImageScale
import com.koala.pdf.core.ImageExportResult
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.PdfPageRangeParser
import com.koala.pdf.core.PdfToImageConverter
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaPagePreviewStrip
import com.koala.pdf.ui.components.KoalaPdfPageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaRadioOptionCard
import com.koala.pdf.ui.components.KoalaSelectedFileHeader
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun PdfToImageScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val supportsGalleryDirect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    var selectedSource by rememberSaveable(stateSaver = NullablePdfUriSourceSaver) {
        mutableStateOf<PdfDocumentSource.FromUri?>(null)
    }
    var pageCount by rememberSaveable { mutableIntStateOf(0) }
    var exportAllPages by rememberSaveable { mutableStateOf(true) }
    var rangeText by rememberSaveable { mutableStateOf("") }
    var selectedFormat by rememberSaveable { mutableStateOf(ExportImageFormat.PNG) }
    var selectedScale by rememberSaveable { mutableStateOf(ExportImageScale.HIGH) }
    var saveToGallery by rememberSaveable { mutableStateOf(supportsGalleryDirect) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var exportResult by remember { mutableStateOf<ImageExportResult?>(null) }

    val parsedRangeResult = remember(exportAllPages, rangeText, pageCount) {
        if (pageCount <= 0) null
        else if (exportAllPages) Result.success((0 until pageCount).toList())
        else PdfPageRangeParser.parse(rangeText, pageCount)
    }

    fun runExport(treeUri: Uri?) {
        if (isProcessing) return
        val source = selectedSource ?: return
        val pages = parsedRangeResult?.getOrNull() ?: return
        val format = selectedFormat
        val scale = selectedScale
        isProcessing = true
        progressCurrent = 0
        progressTotal = pages.size
        exportJob = scope.launch {
            val result = try {
                PdfToImageConverter.exportToImages(
                    context = context,
                    source = source,
                    baseName = source.displayName,
                    zeroBasedPages = pages,
                    format = format,
                    scaleOption = scale,
                    treeUri = treeUri,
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
                onSuccess = { info -> exportResult = info },
                onFailure = { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Failed to export images.")
                }
            )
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
                    exportAllPages = true
                    rangeText = if (count > 1) "1-$count" else "1"
                } else {
                    snackbarHostState.showSnackbar("Unable to read PDF (may be encrypted or corrupted).")
                }
            }
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            runExport(treeUri)
        }
    }

    BackHandler {
        if (!isProcessing) onBack()
    }

    val targetPagesCount = parsedRangeResult?.getOrNull()?.size ?: 0
    val isReadyToExport = selectedSource != null && pageCount > 0 && parsedRangeResult?.isSuccess == true && !isProcessing

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "PDF to Image",
                subtitle = selectedSource?.let { "$pageCount pages • ${it.displayName}" },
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
                                }
                            }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (selectedSource != null) {
                val ctaLabel = if (saveToGallery && supportsGalleryDirect) {
                    "Export $targetPagesCount Image${if (targetPagesCount == 1) "" else "s"} to Gallery"
                } else {
                    "Choose Folder & Export ($targetPagesCount)"
                }
                KoalaBottomBar(
                    buttonText = ctaLabel,
                    iconRes = R.drawable.ic_photo_library,
                    enabled = isReadyToExport,
                    onClick = {
                        if (saveToGallery && supportsGalleryDirect) {
                            runExport(treeUri = null)
                        } else {
                            folderLauncher.launch(null)
                        }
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
                        iconRes = R.drawable.ic_photo_library,
                        title = "Convert PDF to Images",
                        description = "Render PDF pages as crisp PNG or JPEG images and save them to Gallery or any folder.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            } else {
                item {
                    val activeSource = selectedSource!!
                    val highlightedPages = remember(parsedRangeResult) {
                        parsedRangeResult?.getOrNull()?.toSet().orEmpty()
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
                                highlightedPages = highlightedPages,
                                onPageClick = { pageIdx ->
                                    if (exportAllPages) {
                                        exportAllPages = false
                                        rangeText = "${pageIdx + 1}"
                                    } else {
                                        rangeText = PdfPageRangeParser.togglePage(rangeText, pageIdx, pageCount)
                                    }
                                }
                            )
                        }
                    }
                }

                // Pages & Format & Destination card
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
                                text = "Pages",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = exportAllPages,
                                    onClick = { exportAllPages = true },
                                    label = { Text("All ($pageCount)") }
                                )
                                FilterChip(
                                    selected = !exportAllPages,
                                    onClick = { exportAllPages = false },
                                    label = { Text("Custom Range") }
                                )
                            }

                            if (!exportAllPages) {
                                Spacer(modifier = Modifier.height(8.dp))
                                val errorMsg = parsedRangeResult?.exceptionOrNull()?.message
                                OutlinedTextField(
                                    value = rangeText,
                                    onValueChange = { rangeText = it },
                                    label = { Text("Pages (e.g. 1-3, 5)") },
                                    singleLine = true,
                                    isError = errorMsg != null,
                                    supportingText = {
                                        Text(errorMsg ?: "$targetPagesCount of $pageCount pages selected")
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Image Format",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ExportImageFormat.entries.forEach { fmt ->
                                    FilterChip(
                                        selected = fmt == selectedFormat,
                                        onClick = { selectedFormat = fmt },
                                        label = { Text(fmt.label) }
                                    )
                                }
                            }

                            if (supportsGalleryDirect) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Save Location",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = saveToGallery,
                                        onClick = { saveToGallery = true },
                                        label = { Text("Gallery") }
                                    )
                                    FilterChip(
                                        selected = !saveToGallery,
                                        onClick = { saveToGallery = false },
                                        label = { Text("Custom Folder") }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Image Quality",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                items(ExportImageScale.entries.size) { idx ->
                    val option = ExportImageScale.entries[idx]
                    KoalaRadioOptionCard(
                        title = option.title,
                        description = option.description,
                        selected = option == selectedScale,
                        onClick = { selectedScale = option }
                    )
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Exporting Images...",
            statusText = "Rendering page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    val doneResult = exportResult
    if (doneResult != null) {
        val openableUri = doneResult.firstImageUri
        KoalaSuccessDialog(
            title = "Export Complete!",
            message = "Saved ${doneResult.count} ${doneResult.format.extension.uppercase()} image${if (doneResult.count == 1) "" else "s"} to ${doneResult.locationLabel}.",
            confirmButtonText = if (openableUri != null) "View Image" else "Done",
            onConfirm = {
                exportResult = null
                if (openableUri != null) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(openableUri, doneResult.format.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        onBack()
                    }
                } else {
                    onBack()
                }
            },
            onDismiss = {
                exportResult = null
                onBack()
            }
        )
    }
}
