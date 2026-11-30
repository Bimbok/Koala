package com.koala.pdf.ui.security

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.PdfSecurityManager
import com.koala.pdf.core.queryFileNameAndSize
import com.koala.pdf.ui.components.KoalaBottomBar
import com.koala.pdf.ui.components.KoalaEmptyStateCard
import com.koala.pdf.ui.components.KoalaFloatingTopBar
import com.koala.pdf.ui.components.KoalaSuccessDialog
import com.koala.pdf.ui.viewer.formatFileSize
import kotlinx.coroutines.launch

@Composable
fun RemovePasswordScreen(
    onBack: () -> Unit,
    onOpenDecryptedDocument: (PdfDocumentSource) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedSource by remember { mutableStateOf<PdfDocumentSource.FromUri?>(null) }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }
    var showSuccessDialog by remember { mutableStateOf(false) }

    val selectPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val (name, size) = uri.queryFileNameAndSize(context, "Protected_Document.pdf")
            selectedSource = PdfDocumentSource.FromUri(uri, name, size)
            password = ""
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { destUri: Uri? ->
        if (destUri != null && selectedSource != null) {
            scope.launch {
                isProcessing = true
                val result = PdfSecurityManager.removePassword(
                    context = context,
                    source = selectedSource!!,
                    password = password,
                    destUri = destUri
                )
                isProcessing = false
                result.fold(
                    onSuccess = {
                        resultUri = destUri
                        showSuccessDialog = true
                    },
                    onFailure = { error ->
                        snackbarHostState.showSnackbar(error.message ?: "Failed to remove password.")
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
                title = "Remove Password",
                subtitle = selectedSource?.displayName,
                onBack = onBack,
                actions = {
                    if (selectedSource != null) {
                        IconButton(
                            onClick = {
                                selectedSource = null
                                password = ""
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Clear",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (selectedSource != null) {
                KoalaBottomBar(
                    buttonText = "Unlock & Save PDF",
                    iconRes = R.drawable.ic_lock_open,
                    enabled = password.isNotEmpty() && !isProcessing,
                    onClick = {
                        val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                        createDocumentLauncher.launch("${baseName}_Unlocked.pdf")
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
                        iconRes = R.drawable.ic_lock_open,
                        title = "Unlock Protected PDF",
                        description = "Choose a password-protected PDF to decrypt and export a clean, password-free copy.",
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lock),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedSource!!.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatFileSize(selectedSource!!.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(20.dp))

                            Text(
                                text = "Enter Current Password",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Password") },
                                singleLine = true,
                                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (password.isNotEmpty() && !isProcessing) {
                                            val baseName = selectedSource!!.displayName.removeSuffix(".pdf")
                                            createDocumentLauncher.launch("${baseName}_Unlocked.pdf")
                                        }
                                    }
                                ),
                                trailingIcon = {
                                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                        Icon(
                                            painter = painterResource(
                                                if (passwordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility
                                            ),
                                            contentDescription = if (passwordVisible) "Hide" else "Show",
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            if (isProcessing) {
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
                            text = "Decrypting document...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    if (showSuccessDialog) {
        KoalaSuccessDialog(
            title = "Password Removed!",
            message = "Your PDF has been successfully unlocked and saved without password protection.",
            onConfirm = {
                showSuccessDialog = false
                resultUri?.let { uri ->
                    val source = PdfDocumentSource.FromUri.create(context, uri)
                    onOpenDecryptedDocument(source)
                }
            },
            onDismiss = {
                showSuccessDialog = false
                onBack()
            }
        )
    }
}
