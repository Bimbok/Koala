package com.koala.pdf.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.koala.pdf.R
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.ui.components.KoalaUtilityCard

private data class HomeUtilityOption(
    val title: String,
    val description: String,
    val iconRes: Int,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenDocument: (PdfDocumentSource) -> Unit,
    onNavigateToMerger: () -> Unit,
    onNavigateToSplit: () -> Unit,
    onNavigateToImageToPdf: () -> Unit,
    onNavigateToAddImagesToPdf: () -> Unit,
    onNavigateToPdfToImage: () -> Unit,
    onNavigateToCompressor: () -> Unit,
    onNavigateToReorder: () -> Unit,
    onNavigateToRemovePages: () -> Unit,
    onNavigateToRemovePassword: () -> Unit,
    onNavigateToProtectPdf: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    // Storage Access Framework File Picker Launcher
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            val source = PdfDocumentSource.FromUri.create(context, it)
            onOpenDocument(source)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Koala",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Card
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Text(
                            text = "PDF Viewer",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Made with ❤️ by ",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Text(
                                text = "bimbok",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    uriHandler.openUri("https://bratikmkj.vercel.app")
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Button(
                            onClick = {
                                pdfPickerLauncher.launch(arrayOf("application/pdf"))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder_open),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Open PDF Document",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }

            // Utilities Section
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Utilities",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            val utilities = listOf(
                HomeUtilityOption("Merge PDFs", "Combine multiple PDF documents into a single file", R.drawable.ic_merge, onNavigateToMerger),
                HomeUtilityOption("Split PDF", "Extract page ranges or split into separate PDF files", R.drawable.ic_split, onNavigateToSplit),
                HomeUtilityOption("Image to PDF", "Convert photos and pictures into a clean PDF document", R.drawable.ic_image, onNavigateToImageToPdf),
                HomeUtilityOption("Add Images to PDF", "Insert photos at the start, end, or after any page", R.drawable.ic_add_to_photos, onNavigateToAddImagesToPdf),
                HomeUtilityOption("PDF to Image", "Export PDF pages as crisp PNG or JPEG images", R.drawable.ic_photo_library, onNavigateToPdfToImage),
                HomeUtilityOption("Compress PDF", "Reduce and optimize PDF file size with custom presets", R.drawable.ic_compress, onNavigateToCompressor),
                HomeUtilityOption("Reorder & Rotate Pages", "Rearrange, rotate (90°/180°/270°), or remove pages", R.drawable.ic_pages, onNavigateToReorder),
                HomeUtilityOption("Remove Pages", "Tap page thumbnails or ranges to delete pages", R.drawable.ic_delete_sweep, onNavigateToRemovePages),
                HomeUtilityOption("Remove Password", "Unlock and save a password-free copy of your PDF", R.drawable.ic_lock_open, onNavigateToRemovePassword),
                HomeUtilityOption("Protect with Password", "Encrypt your PDF document with a secure password", R.drawable.ic_lock, onNavigateToProtectPdf)
            )
            items(utilities) { option ->
                KoalaUtilityCard(
                    title = option.title,
                    description = option.description,
                    iconRes = option.iconRes,
                    onClick = option.onClick
                )
            }
        }
    }
}
