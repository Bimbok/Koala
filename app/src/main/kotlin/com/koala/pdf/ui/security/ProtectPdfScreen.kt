package com.koala.pdf.ui.security

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfSecurityManager
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.NullablePdfUriSourceSaver
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaPasswordField
import com.koala.pdf.ui.components.KoalaProgressDialog
import com.koala.pdf.ui.components.KoalaSelectedFileHeader
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.components.KoalaTopBarIconButton
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun ProtectPdfScreen(
    onBack: () -> Unit,
    onOpenProtectedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSource by rememberSaveable(stateSaver = NullablePdfUriSourceSaver) {
        mutableStateOf<PdfDocumentSource.FromUri?>(null)
    }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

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
            password = ""
            confirmPassword = ""
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        val source = selectedSource
        if (destUri != null && source != null) {
            val selectedPassword = password
            isProcessing = true
            progressCurrent = 0
            progressTotal = 0
            exportJob = scope.launch {
                val result = try {
                    PdfSecurityManager.protectPdf(
                        context = context,
                        source = source,
                        password = selectedPassword,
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
                        snackbarHostState.showSnackbar(error.message ?: "Failed to encrypt PDF.")
                    }
                )
            }
        }
    }

    BackHandler {
        if (isProcessing) return@BackHandler
        onBack()
    }

    val isInputValid = selectedSource != null &&
            password.isNotEmpty() &&
            password == confirmPassword

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            KoalaFloatingTopBar(
                title = "Protect with Password",
                subtitle = selectedSource?.displayName,
                onBack = { if (!isProcessing) onBack() },
                actions = {
                    if (selectedSource != null) {
                        KoalaTopBarIconButton(
                            iconRes = R.drawable.ic_close,
                            contentDescription = "Clear",
                            onClick = {
                                if (!isProcessing) {
                                    selectedSource = null
                                    password = ""
                                    confirmPassword = ""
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
                    buttonText = "Encrypt & Save PDF",
                    iconRes = R.drawable.ic_lock,
                    enabled = isInputValid && !isProcessing,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_Protected.pdf")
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
                        iconRes = R.drawable.ic_lock,
                        title = "Protect PDF Document",
                        description = "Choose any standard PDF document to encrypt with a password.",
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
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        ) {
                            KoalaSelectedFileHeader(
                                title = selectedSource!!.displayName,
                                subtitle = formatFileSize(selectedSource!!.sizeBytes)
                            )

                            Spacer(modifier = Modifier.height(20.dp))

                            Text(
                                text = "Set Security Password",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            KoalaPasswordField(
                                value = password,
                                onValueChange = { password = it },
                                label = "New Password",
                                passwordVisible = passwordVisible,
                                onToggleVisibility = { passwordVisible = !passwordVisible },
                                imeAction = ImeAction.Next
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            KoalaPasswordField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it },
                                label = "Confirm Password",
                                passwordVisible = passwordVisible,
                                imeAction = ImeAction.Done,
                                isError = confirmPassword.isNotEmpty() && password != confirmPassword,
                                supportingText = if (confirmPassword.isNotEmpty() && password != confirmPassword) {
                                    "Passwords do not match."
                                } else null
                            )
                        }
                    }
                }
            }
        }
    }

    if (isProcessing) {
        KoalaProgressDialog(
            title = "Encrypting PDF...",
            statusText = "Processing page $progressCurrent of $progressTotal",
            current = progressCurrent,
            total = progressTotal,
            onCancel = { exportJob?.cancel() }
        )
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "PDF Protected!",
            message = "Your PDF has been encrypted with your password. The document is now password-protected.",
            onConfirm = {
                showSuccessDialog = false
                resultUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenProtectedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
