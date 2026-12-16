package com.koala.pdf.ui.reorder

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
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PageEditItem
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.PageEditItemListSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaPdfPageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaReorderableItemCard
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
fun PdfPageReorderScreen(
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
    val pages = rememberSaveable(saver = PageEditItemListSaver) {
        mutableStateListOf<PageEditItem>()
    }
    var isLoadingPages by remember { mutableStateOf(false) }
    var loadPagesJob by remember { mutableStateOf<Job?>(null) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    fun loadPages(source: PdfDocumentSource.FromUri) {
        if (isProcessing) return
        loadPagesJob?.cancel()
        loadPagesJob = scope.launch {
            isLoadingPages = true
            pages.clear()
            try {
                val count = PdfPageModifier.getPageCount(context, source)
                for (index in 0 until count) {
                    ensureActive()
                    pages.add(PageEditItem(originalIndex = index, rotationDegrees = 0))
                }
            } finally {
                isLoadingPages = false
            }
        }
    }

    fun closeDocument() {
        if (isProcessing) return
        loadPagesJob?.cancel()
        pages.clear()
        selectedSource = null
        isLoadingPages = false
        resultUri = null
        showSuccessDialog = false
    }

    val selectPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
            val source = PdfDocumentSource.FromUri(uri, name, size)
            selectedSource = source
            resultUri = null
            showSuccessDialog = false
            loadPages(source)
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource
        if (destUri != null && source != null) {
            val pagesToExport = pages.toList()
            isProcessing = true
            progressCurrent = 0
            progressTotal = pagesToExport.size
            exportJob = scope.launch {
                val result = try {
                    PdfPageModifier.exportModifiedPdf(
                        context = context,
                        source = source,
                        pages = pagesToExport,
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
                        showSuccessDialog = true
                    },
                    onFailure = { error ->
                        snackbarHostState.showSnackbar(error.message ?: "Failed to export PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (isProcessing) return@BackHandler
        onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Reorder & Rotate",
                subtitle = if (pages.isNotEmpty()) "${pages.size} pages remaining" else null,
                onBack = { if (!isProcessing) onBack() },
                actions = {
                    selectedSource?.let { source ->
                        if (pages.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { loadPages(source) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Reset")
                            }
                        }
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Close PDF",
                            onClick = ::closeDocument
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (pages.isNotEmpty()) {
                KoalaBottomBar(
                    buttonText = "Save PDF (${pages.size} Pages)",
                    iconRes = R.drawable.ic_pages,
                    enabled = pages.isNotEmpty() && !isProcessing,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_Edited.pdf")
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
                        iconRes = R.drawable.ic_pages,
                        title = "Reorder & Rotate Pages",
                        description = "Open any PDF to rearrange pages, rotate orientation (90°/180°/270°), or remove unwanted pages.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            }

            if (isLoadingPages) {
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
                            text = "Loading document pages...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (pages.isNotEmpty() && selectedSource != null) {
                val activeSource = selectedSource!!
                itemsIndexed(pages, key = { _, item -> item.originalIndex }) { index, item ->
                    KoalaReorderableItemCard(
                        index = index,
                        title = "Page ${item.originalIndex + 1} (Source)",
                        subtitle = if (item.rotationDegrees == 0) "Standard (0°)" else "Rotated ${item.rotationDegrees}°",
                        canMoveUp = index > 0,
                        canMoveDown = index < pages.size - 1,
                        onMoveUp = {
                            val temp = pages[index]
                            pages[index] = pages[index - 1]
                            pages[index - 1] = temp
                        },
                        onMoveDown = {
                            val temp = pages[index]
                            pages[index] = pages[index + 1]
                            pages[index + 1] = temp
                        },
                        onRemove = { pages.removeAt(index) },
                        thumbnail = {
                            KoalaPdfPageThumbnail(
                                source = activeSource,
                                pageIndex = item.originalIndex,
                                rotationDegrees = item.rotationDegrees.toFloat(),
                                modifier = Modifier.size(44.dp, 58.dp)
                            )
                        },
                        extraActions = {
                            IconButton(
                                onClick = {
                                    val newRotation = (item.rotationDegrees + 90) % 360
                                    pages[index] = item.copy(rotationDegrees = newRotation)
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_rotate_right),
                                    contentDescription = "Rotate 90 degrees",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Exporting Edited PDF...",
            statusText = "Processing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "PDF Export Complete!",
            message = "Your reorganized PDF has been saved successfully.",
            onConfirm = {
                showSuccessDialog = false
                resultUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenModifiedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
