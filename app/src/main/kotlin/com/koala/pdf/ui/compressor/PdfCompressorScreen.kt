package com.koala.pdf.ui.compressor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import com.koala.pdf.core.CompressionLevel
import com.koala.pdf.core.PdfCompressor
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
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
fun PdfCompressorScreen(
    onBack: () -> Unit,
    onOpenCompressedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSource by rememberSaveable(stateSaver = NullablePdfUriSourceSaver) {
        mutableStateOf<PdfDocumentSource.FromUri?>(null)
    }
    var selectedLevel by rememberSaveable { mutableStateOf(CompressionLevel.BALANCED) }

    var isProcessing by remember { mutableStateOf(false) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val selectPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
            selectedSource = PdfDocumentSource.FromUri(uri, name, size)
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource
        if (destUri != null && source != null) {
            val level = selectedLevel
            isProcessing = true
            progressCurrent = 0
            progressTotal = 0
            exportJob = scope.launch {
                val result = try {
                    PdfCompressor.compressPdf(
                        context = context,
                        source = source,
                        level = level,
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
                        snackbarHostState.showSnackbar(error.message ?: "Failed to compress PDF.")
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
                title = "Compress PDF",
                subtitle = selectedSource?.displayName,
                onBack = { if (!isProcessing) onBack() },
                actions = {
                    if (selectedSource != null) {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Clear",
                            onClick = { if (!isProcessing) selectedSource = null }
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (selectedSource != null) {
                KoalaBottomBar(
                    buttonText = "Compress & Save PDF",
                    iconRes = R.drawable.ic_compress,
                    enabled = !isProcessing,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_Compressed.pdf")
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (selectedSource == null) {
                item {
                    KoalaEmptyStateCard(
                        iconRes = R.drawable.ic_compress,
                        title = "Reduce PDF Size",
                        description = "Choose any PDF document to compress and optimize its pages for smaller file size.",
                        actionButtonText = "Choose PDF File",
                        onActionClick = { selectPdfLauncher.launch(arrayOf("application/pdf")) }
                    )
                }
            } else {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        KoalaSelectedFileHeader(
                            title = selectedSource!!.displayName,
                            subtitle = "Original Size: ${formatFileSize(selectedSource!!.sizeBytes)}",
                            modifier = Modifier.padding(16.dp),
                            thumbnail = {
                                KoalaPdfPageThumbnail(
                                    source = selectedSource!!,
                                    pageIndex = 0,
                                    modifier = Modifier.size(42.dp, 56.dp)
                                )
                            }
                        )
                    }
                }

                item {
                    Text(
                        text = "Compression Level",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                items(CompressionLevel.entries.size) { index ->
                    val level = CompressionLevel.entries[index]
                    KoalaRadioOptionCard(
                        title = level.title,
                        description = level.description,
                        selected = level == selectedLevel,
                        onClick = { selectedLevel = level }
                    )
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Compressing PDF...",
            statusText = "Processing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Compression Complete!",
            message = "Your optimized PDF has been successfully created and saved.",
            onConfirm = {
                showSuccessDialog = false
                resultUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenCompressedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
