package com.koala.pdf.ui.reorder

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PageEditItem
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfPageModifier
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaSuccessDialog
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

    var selectedSource by remember { mutableStateOf<PdfDocumentSource.FromUri?>(null) }
    val pages = remember { mutableStateListOf<PageEditItem>() }
    var isLoadingPages by remember { mutableStateOf(false) }

    var isProcessing by remember { mutableStateOf(false) }
    var progressCurrent by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val selectPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = uri.queryFileNameAndSize(context, "Document.pdf")
            val source = PdfDocumentSource.FromUri(uri, name, size)
            selectedSource = source

            scope.launch {
                isLoadingPages = true
                pages.clear()
                val count = PdfPageModifier.getPageCount(context, source)
                for (i in 0 until count) {
                    pages.add(PageEditItem(originalIndex = i, rotationDegrees = 0))
                }
                isLoadingPages = false
            }
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        if (destUri != null && selectedSource != null) {
            scope.launch {
                isProcessing = true
                progressCurrent = 0
                progressTotal = pages.size

                val os = context.contentResolver.openOutputStream(destUri, "wt")
                if (os != null) {
                    val result = PdfPageModifier.exportModifiedPdf(
                        context = context,
                        source = selectedSource!!,
                        pages = pages.toList(),
                        outputStream = os,
                        onProgress = { cur, tot ->
                            progressCurrent = cur
                            progressTotal = tot
                        }
                    )
                    isProcessing = false
                    result.fold(
                        onSuccess = {
                            resultUri = destUri
                            showSuccessDialog = true
                        },
                        onFailure = { error ->
                            snackbarHostState.showSnackbar(error.message ?: "Failed to export PDF.")
                        }
                    )
                } else {
                    isProcessing = false
                    snackbarHostState.showSnackbar("Unable to write to destination.")
                }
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
                onBack = onBack,
                actions = {
                    if (pages.isNotEmpty() && selectedSource != null) {
                        // Reset pages to original order
                        FilledTonalButton(
                            onClick = {
                                scope.launch {
                                    val count = PdfPageModifier.getPageCount(context, selectedSource!!)
                                    pages.clear()
                                    for (i in 0 until count) {
                                        pages.add(PageEditItem(originalIndex = i, rotationDegrees = 0))
                                    }
                                }
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Reset")
                        }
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
                itemsIndexed(pages, key = { index, item -> "${item.originalIndex}_${index}" }) { index, item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Current page position badge
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Page details
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Page ${item.originalIndex + 1} (Source)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (item.rotationDegrees == 0) "Standard (0°)" else "Rotated ${item.rotationDegrees}°",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (item.rotationDegrees != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Rotate button (+90°)
                            IconButton(
                                onClick = {
                                    val newRotation = (item.rotationDegrees + 90) % 360
                                    pages[index] = item.copy(rotationDegrees = newRotation)
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_rotate_right),
                                    contentDescription = "Rotate 90 degrees",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Move Up
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val temp = pages[index]
                                        pages[index] = pages[index - 1]
                                        pages[index - 1] = temp
                                    }
                                },
                                enabled = index > 0,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_up),
                                    contentDescription = "Move Up",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Move Down
                            IconButton(
                                onClick = {
                                    if (index < pages.size - 1) {
                                        val temp = pages[index]
                                        pages[index] = pages[index + 1]
                                        pages[index + 1] = temp
                                    }
                                },
                                enabled = index < pages.size - 1,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_arrow_down),
                                    contentDescription = "Move Down",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Delete Page
                            IconButton(
                                onClick = { pages.removeAt(index) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_close),
                                    contentDescription = "Remove page",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Exporting Edited PDF...",
            statusText = "Processing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal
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
