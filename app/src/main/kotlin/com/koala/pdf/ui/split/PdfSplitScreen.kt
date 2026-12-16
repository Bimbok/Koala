package com.koala.pdf.ui.split

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.PdfPageRangeParser
import com.koala.pdf.core.PdfSplitter
import com.koala.pdf.core.SplitMode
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
fun PdfSplitScreen(
    onBack: () -> Unit,
    onOpenExtractedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSource by rememberSaveable(stateSaver = NullablePdfUriSourceSaver) {
        mutableStateOf<PdfDocumentSource.FromUri?>(null)
    }
    var pageCount by rememberSaveable { mutableIntStateOf(0) }
    var selectedMode by rememberSaveable { mutableStateOf(SplitMode.EXTRACT_RANGE) }
    var rangeText by rememberSaveable { mutableStateOf("") }
    var pagesPerPart by rememberSaveable { mutableIntStateOf(2) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var runningMode by remember { mutableStateOf<SplitMode?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var extractedUri by remember { mutableStateOf<Uri?>(null) }
    var splitFilesCount by remember { mutableIntStateOf(0) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val parsedRangeResult = remember(rangeText, pageCount) {
        if (pageCount > 0) PdfPageRangeParser.parse(rangeText, pageCount) else null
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
                    rangeText = if (count > 1) "1-$count" else "1"
                    pagesPerPart = (count / 2).coerceIn(1, 5)
                } else {
                    snackbarHostState.showSnackbar("Unable to read PDF (may be encrypted or corrupted).")
                }
            }
        }
    }

    val extractLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource ?: return@rememberLauncherForActivityResult
        val indices = parsedRangeResult?.getOrNull() ?: return@rememberLauncherForActivityResult
        if (destUri != null) {
            runningMode = SplitMode.EXTRACT_RANGE
            isProcessing = true
            progressCurrent = 0
            progressTotal = indices.size
            exportJob = scope.launch {
                val result = try {
                    PdfSplitter.extractPages(
                        context = context,
                        source = source,
                        zeroBasedPages = indices,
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
                        extractedUri = destUri
                        splitFilesCount = 1
                        showSuccessDialog = true
                    },
                    onFailure = { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Failed to extract pages.")
                    }
                )
            }
        }
    }

    val splitFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        val source = selectedSource ?: return@rememberLauncherForActivityResult
        if (treeUri != null) {
            val mode = selectedMode
            val chunkSize = if (mode == SplitMode.SPLIT_ALL) 1 else pagesPerPart
            runningMode = mode
            isProcessing = true
            progressCurrent = 0
            progressTotal = pageCount
            exportJob = scope.launch {
                val result = try {
                    PdfSplitter.splitToFolder(
                        context = context,
                        source = source,
                        treeUri = treeUri,
                        baseName = source.displayName,
                        pagesPerPart = chunkSize,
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
                    onSuccess = { count ->
                        extractedUri = null
                        splitFilesCount = count
                        showSuccessDialog = true
                    },
                    onFailure = { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Failed to split PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (!isProcessing) onBack()
    }

    val isReadyToRun = when {
        selectedSource == null || pageCount <= 0 || isProcessing -> false
        selectedMode == SplitMode.EXTRACT_RANGE -> parsedRangeResult?.isSuccess == true
        else -> true
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Split PDF",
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
                val buttonLabel = when (selectedMode) {
                    SplitMode.EXTRACT_RANGE -> "Extract & Save PDF"
                    SplitMode.SPLIT_EVERY_N, SplitMode.SPLIT_ALL -> "Choose Folder & Split"
                }
                KoalaBottomBar(
                    buttonText = buttonLabel,
                    iconRes = R.drawable.ic_split,
                    enabled = isReadyToRun,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        if (selectedMode == SplitMode.EXTRACT_RANGE) {
                            extractLauncher.launch("${baseName}_Extracted.pdf")
                        } else {
                            splitFolderLauncher.launch(null)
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
                        iconRes = R.drawable.ic_split,
                        title = "Split or Extract Pages",
                        description = "Extract specific page ranges into a new PDF or split a document into multiple PDF files.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            } else {
                item {
                    val activeSource = selectedSource!!
                    val highlightedPages = remember(selectedMode, parsedRangeResult, pageCount) {
                        if (selectedMode == SplitMode.EXTRACT_RANGE) {
                            parsedRangeResult?.getOrNull()?.toSet().orEmpty()
                        } else {
                            (0 until pageCount).toSet()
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
                                highlightedPages = highlightedPages,
                                onPageClick = if (selectedMode == SplitMode.EXTRACT_RANGE) {
                                    { pageIdx -> rangeText = PdfPageRangeParser.togglePage(rangeText, pageIdx, pageCount) }
                                } else null
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Split Mode",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                items(SplitMode.entries.size) { idx ->
                    val mode = SplitMode.entries[idx]
                    KoalaRadioOptionCard(
                        title = mode.title,
                        description = mode.description,
                        selected = mode == selectedMode,
                        onClick = { selectedMode = mode }
                    )
                }

                if (selectedMode == SplitMode.EXTRACT_RANGE) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                val errorMsg = parsedRangeResult?.exceptionOrNull()?.message
                                val selectedCount = parsedRangeResult?.getOrNull()?.size ?: 0

                                OutlinedTextField(
                                    value = rangeText,
                                    onValueChange = { rangeText = it },
                                    label = { Text("Pages or Ranges (e.g. 1-3, 5)") },
                                    singleLine = true,
                                    isError = errorMsg != null,
                                    supportingText = {
                                        Text(
                                            text = errorMsg ?: "$selectedCount of $pageCount pages selected",
                                            color = if (errorMsg != null) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (pageCount > 1) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    val half = (pageCount / 2).coerceAtLeast(1)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AssistChip(
                                            onClick = { rangeText = "1-$half" },
                                            label = { Text("First Half") }
                                        )
                                        AssistChip(
                                            onClick = { rangeText = "${half + 1}-$pageCount" },
                                            label = { Text("Second Half") }
                                        )
                                        AssistChip(
                                            onClick = { rangeText = (1..pageCount step 2).joinToString(",") },
                                            label = { Text("Odd") }
                                        )
                                        AssistChip(
                                            onClick = { rangeText = (2..pageCount step 2).joinToString(",") },
                                            label = { Text("Even") }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (selectedMode == SplitMode.SPLIT_EVERY_N) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            val parts = (pageCount + pagesPerPart - 1) / pagesPerPart
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$pagesPerPart pages per PDF",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Creates $parts PDF file${if (parts == 1) "" else "s"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalIconButton(
                                    onClick = { if (pagesPerPart > 1) pagesPerPart-- },
                                    enabled = pagesPerPart > 1
                                ) {
                                    Text("-", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                FilledTonalIconButton(
                                    onClick = { if (pagesPerPart < pageCount) pagesPerPart++ },
                                    enabled = pagesPerPart < pageCount
                                ) {
                                    Text("+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = if (runningMode == SplitMode.EXTRACT_RANGE) "Extracting Pages..." else "Splitting PDF...",
            statusText = "Processing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        val singleUri = extractedUri
        if (singleUri != null) {
            KoalaSuccessDialog(
                title = "Pages Extracted!",
                message = "Your extracted PDF has been saved successfully.",
                onConfirm = {
                    showSuccessDialog = false
                    onOpenExtractedDocument(PdfDocumentSource.FromUri.create(context, singleUri))
                },
                onDismiss = {
                    showSuccessDialog = false
                    onBack()
                }
            )
        } else {
            KoalaSuccessDialog(
                title = "PDF Split Complete!",
                message = "Created $splitFilesCount PDF file${if (splitFilesCount == 1) "" else "s"} in the selected folder.",
                confirmButtonText = "Done",
                onConfirm = {
                    showSuccessDialog = false
                    onBack()
                },
                onDismiss = {
                    showSuccessDialog = false
                    onBack()
                }
            )
        }
    }
}
