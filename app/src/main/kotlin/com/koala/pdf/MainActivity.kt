package com.koala.pdf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.ui.compressor.PdfCompressorScreen
import com.koala.pdf.ui.home.HomeScreen
import com.koala.pdf.ui.imagetopdf.ImageToPdfScreen
import com.koala.pdf.ui.merger.PdfMergerScreen
import com.koala.pdf.ui.reorder.PdfPageReorderScreen
import com.koala.pdf.ui.security.ProtectPdfScreen
import com.koala.pdf.ui.security.RemovePasswordScreen
import com.koala.pdf.ui.theme.KoalaTheme
import com.koala.pdf.ui.viewer.PdfViewerScreen

class MainActivity : ComponentActivity() {

    private var activeDocumentSource by mutableStateOf<PdfDocumentSource?>(null)
    private var isMergerOpen by mutableStateOf(false)
    private var isImageToPdfOpen by mutableStateOf(false)
    private var isCompressorOpen by mutableStateOf(false)
    private var isReorderOpen by mutableStateOf(false)
    private var isRemovePasswordOpen by mutableStateOf(false)
    private var isProtectPdfOpen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Handle PDF open from outside intent (e.g. file manager, download, WhatsApp)
        handleIntent(intent)

        setContent {
            KoalaTheme(dynamicColor = true) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val currentDoc = activeDocumentSource
                    if (currentDoc != null) {
                        PdfViewerScreen(
                            source = currentDoc,
                            onBack = { activeDocumentSource = null }
                        )
                    } else if (isMergerOpen) {
                        PdfMergerScreen(
                            onBack = { isMergerOpen = false },
                            onOpenMergedDocument = { source ->
                                isMergerOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else if (isImageToPdfOpen) {
                        ImageToPdfScreen(
                            onBack = { isImageToPdfOpen = false },
                            onOpenConvertedDocument = { source ->
                                isImageToPdfOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else if (isCompressorOpen) {
                        PdfCompressorScreen(
                            onBack = { isCompressorOpen = false },
                            onOpenCompressedDocument = { source ->
                                isCompressorOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else if (isReorderOpen) {
                        PdfPageReorderScreen(
                            onBack = { isReorderOpen = false },
                            onOpenModifiedDocument = { source ->
                                isReorderOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else if (isRemovePasswordOpen) {
                        RemovePasswordScreen(
                            onBack = { isRemovePasswordOpen = false },
                            onOpenDecryptedDocument = { source ->
                                isRemovePasswordOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else if (isProtectPdfOpen) {
                        ProtectPdfScreen(
                            onBack = { isProtectPdfOpen = false },
                            onOpenProtectedDocument = { source ->
                                isProtectPdfOpen = false
                                activeDocumentSource = source
                            }
                        )
                    } else {
                        HomeScreen(
                            onOpenDocument = { source ->
                                activeDocumentSource = source
                            },
                            onNavigateToMerger = {
                                isMergerOpen = true
                            },
                            onNavigateToImageToPdf = {
                                isImageToPdfOpen = true
                            },
                            onNavigateToCompressor = {
                                isCompressorOpen = true
                            },
                            onNavigateToReorder = {
                                isReorderOpen = true
                            },
                            onNavigateToRemovePassword = {
                                isRemovePasswordOpen = true
                            },
                            onNavigateToProtectPdf = {
                                isProtectPdfOpen = true
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri: Uri? = intent?.data
        if (uri != null) {
            val source = PdfDocumentSource.FromUri.create(this, uri)
            activeDocumentSource = source
        }
    }
}
