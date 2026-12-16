package com.koala.pdf.ui.merger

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.MergeFileItem
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfMerger
import com.koala.pdf.ui.MergeFileItemListSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaPdfPageThumbnail
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaReorderableItemCard
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun PdfMergerScreen(
    onBack: () -> Unit,
    onOpenMergedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val fileItems = rememberSaveable(saver = MergeFileItemListSaver) {
        mutableStateListOf<MergeFileItem>()
    }
    var isInspecting by remember { mutableStateOf(false) }

    var isMerging by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var mergeProgressCurrent by remember { mutableIntStateOf(0) }
    var mergeProgressTotal by remember { mutableIntStateOf(0) }
    var mergedResultUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val selectFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isInspecting = true
                for (uri in uris) {
                    if (fileItems.none { it.uri == uri }) {
                        val item = PdfMerger.inspectPdf(context, uri)
                        if (item.pageCount > 0) {
                            fileItems.add(item)
                        } else {
                            snackbarHostState.showSnackbar("Could not read ${item.displayName} (may be password-protected or corrupted).")
                        }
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
            val itemsToMerge = fileItems.toList()
            isMerging = true
            mergeProgressCurrent = 0
            mergeProgressTotal = itemsToMerge.sumOf { it.pageCount }
            exportJob = scope.launch {
                val result = try {
                    PdfMerger.mergeDocuments(
                        context = context,
                        items = itemsToMerge,
                        destUri = destUri,
                        onProgress = { current, total ->
                            mergeProgressCurrent = current
                            mergeProgressTotal = total
                        }
                    )
                } finally {
                    isMerging = false
                    exportJob = null
                }
                result.fold(
                    onSuccess = {
                        mergedResultUri = destUri
                        showSuccessDialog = true
                    },
                    onFailure = { error ->
                        snackbarHostState.showSnackbar(error.message ?: "Failed to merge PDF files.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (isMerging) return@BackHandler
        onBack()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Merge PDFs",
                subtitle = if (fileItems.isNotEmpty()) "${fileItems.size} files • ${fileItems.sumOf { it.pageCount }} pages" else null,
                onBack = { if (!isMerging) onBack() },
                actions = {
                    if (fileItems.isNotEmpty()) {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Clear All",
                            onClick = { if (!isMerging) fileItems.clear() }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (fileItems.isNotEmpty()) {
                KoalaBottomBar(
                    buttonText = if (fileItems.size < 2) "Add at least 2 files to merge" else "Merge ${fileItems.size} PDFs",
                    iconRes = R.drawable.ic_merge,
                    enabled = fileItems.size >= 2 && !isMerging,
                    onClick = {
                        val timestamp = System.currentTimeMillis() / 1000
                        createDocumentLauncher.launch("Merged_Document_$timestamp.pdf")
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
            if (fileItems.isEmpty() && !isInspecting) {
                item {
                    KoalaEmptyStateCard(
                        iconRes = R.drawable.ic_merge,
                        title = "Combine PDF Documents",
                        description = "Select 2 or more PDFs to merge into a single document in your preferred order.",
                        actionButtonText = "Choose PDF Files",
                        onActionClick = { selectFilesLauncher.launch(arrayOf("application/pdf")) }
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
                            text = "Reading PDF files...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (fileItems.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reorder Files (${fileItems.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        FilledTonalButton(
                            onClick = { selectFilesLauncher.launch(arrayOf("application/pdf")) },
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

                itemsIndexed(fileItems, key = { _, item -> item.uri }) { index, item ->
                    KoalaReorderableItemCard(
                        index = index,
                        title = item.displayName,
                        subtitle = "${item.pageCount} pages • ${formatFileSize(item.sizeBytes)}",
                        canMoveUp = index > 0,
                        canMoveDown = index < fileItems.size - 1,
                        onMoveUp = {
                            val temp = fileItems[index]
                            fileItems[index] = fileItems[index - 1]
                            fileItems[index - 1] = temp
                        },
                        onMoveDown = {
                            val temp = fileItems[index]
                            fileItems[index] = fileItems[index + 1]
                            fileItems[index + 1] = temp
                        },
                        onRemove = { fileItems.removeAt(index) },
                        thumbnail = {
                            KoalaPdfPageThumbnail(
                                source = PdfDocumentSource.FromUri(item.uri, item.displayName, item.sizeBytes),
                                pageIndex = 0,
                                modifier = Modifier.size(40.dp, 54.dp)
                            )
                        }
                    )
                }
            }
        }
    }

    if (isMerging) {
        KoalaProgressDialog(
            title = "Merging PDFs...",
            statusText = "Writing page $mergeProgressCurrent of $mergeProgressTotal",
            current = mergeProgressCurrent,
            total = mergeProgressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Merge Complete!",
            message = "Your PDF files were successfully combined into a single document.",
            onConfirm = {
                showSuccessDialog = false
                mergedResultUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenMergedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
