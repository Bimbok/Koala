package com.koala.pdf.ui.removepages

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PageEditItem
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.PdfPageRangeParser
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaPdfPageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaSelectedFileHeader
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun RemovePagesScreen(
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
    var rangeText by rememberSaveable { mutableStateOf("") }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var exportedPageCount by remember { mutableIntStateOf(0) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val parsedRemoveResult = remember(rangeText, pageCount) {
        if (pageCount <= 0 || rangeText.isBlank()) null
        else PdfPageRangeParser.parse(rangeText, pageCount)
    }
    val removedSet = remember(parsedRemoveResult) {
        parsedRemoveResult?.getOrNull()?.toSet().orEmpty()
    }
    val remainingCount = (pageCount - removedSet.size).coerceAtLeast(0)
    val pageRows = remember(pageCount) {
        (0 until pageCount).chunked(3)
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
                    rangeText = ""
                } else {
                    snackbarHostState.showSnackbar("Unable to read PDF (may be encrypted or corrupted).")
                }
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource ?: return@rememberLauncherForActivityResult
        if (destUri != null && removedSet.isNotEmpty() && remainingCount > 0) {
            val pagesToKeep = (0 until pageCount)
                .filter { it !in removedSet }
                .map { PageEditItem(originalIndex = it) }

            isProcessing = true
            progressCurrent = 0
            progressTotal = pagesToKeep.size
            exportJob = scope.launch {
                val result = try {
                    PdfPageModifier.exportModifiedPdf(
                        context = context,
                        source = source,
                        pages = pagesToKeep,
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
                        exportedPageCount = pagesToKeep.size
                        showSuccessDialog = true
                    },
                    onFailure = { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Failed to save trimmed PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (!isProcessing) onBack()
    }

    val canSave = selectedSource != null &&
        removedSet.isNotEmpty() &&
        remainingCount > 0 &&
        parsedRemoveResult?.isSuccess == true &&
        !isProcessing

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Remove Pages",
                subtitle = selectedSource?.let {
                    if (removedSet.isEmpty()) "$pageCount pages" else "Removing ${removedSet.size} • Keeping $remainingCount"
                },
                onBack = { if (!isProcessing) onBack() },
                actions = {
                    if (selectedSource != null) {
                        if (rangeText.isNotEmpty()) {
                            TextButton(onClick = { if (!isProcessing) rangeText = "" }) {
                                Text("Clear")
                            }
                        }
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Close file",
                            onClick = {
                                if (!isProcessing) {
                                    selectedSource = null
                                    pageCount = 0
                                    rangeText = ""
                                }
                            }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (selectedSource != null) {
                val buttonText = when {
                    removedSet.isEmpty() -> "Tap Pages Below to Remove"
                    remainingCount <= 0 -> "Keep at Least 1 Page"
                    else -> "Remove ${removedSet.size} Page${if (removedSet.size == 1) "" else "s"} & Save"
                }
                KoalaBottomBar(
                    buttonText = buttonText,
                    iconRes = R.drawable.ic_delete_sweep,
                    enabled = canSave,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_Trimmed.pdf")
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
                        iconRes = R.drawable.ic_delete_sweep,
                        title = "Remove Pages from PDF",
                        description = "Preview every page as a thumbnail, tap pages or enter ranges to delete, and export the clean PDF.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            } else {
                val activeSource = selectedSource!!

                item {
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

                            val errorMsg = when {
                                rangeText.isNotBlank() && parsedRemoveResult?.isFailure == true ->
                                    parsedRemoveResult.exceptionOrNull()?.message
                                removedSet.isNotEmpty() && remainingCount == 0 ->
                                    "Cannot remove all pages from the document."
                                else -> null
                            }

                            OutlinedTextField(
                                value = rangeText,
                                onValueChange = { rangeText = it },
                                label = { Text("Pages to remove (e.g. 2, 4-6)") },
                                singleLine = true,
                                isError = errorMsg != null,
                                supportingText = {
                                    Text(
                                        text = errorMsg
                                            ?: if (removedSet.isEmpty()) "Tap page thumbnails below or type numbers"
                                            else "Removing ${removedSet.size} of $pageCount pages",
                                        color = if (errorMsg != null) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                items(pageRows) { rowIndices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        for (pageIdx in rowIndices) {
                            val isMarkedForRemoval = pageIdx in removedSet
                            Surface(
                                onClick = {
                                    rangeText = PdfPageRangeParser.togglePage(rangeText, pageIdx, pageCount)
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isMarkedForRemoval) 2.dp else 1.dp,
                                    color = if (isMarkedForRemoval) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(0.72f)
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    KoalaPdfPageThumbnail(
                                        source = activeSource,
                                        pageIndex = pageIdx,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(6.dp)
                                    )

                                    if (isMarkedForRemoval) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.22f))
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_close),
                                                    contentDescription = "Marked to remove",
                                                    tint = MaterialTheme.colorScheme.onError,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(topStart = 8.dp),
                                        color = if (isMarkedForRemoval) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)
                                        },
                                        modifier = Modifier.align(Alignment.BottomEnd)
                                    ) {
                                        Text(
                                            text = "${pageIdx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isMarkedForRemoval) {
                                                MaterialTheme.colorScheme.onError
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                        // Pad partial final row so thumbnails keep uniform 3-column sizing
                        repeat(3 - rowIndices.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Removing Pages...",
            statusText = "Saving page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Pages Removed!",
            message = "Saved a clean $exportedPageCount-page PDF without the removed pages.",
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
