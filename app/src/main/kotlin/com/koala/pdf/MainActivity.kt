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
import com.koala.pdf.ui.pdftoimage.PdfToImageScreen
import com.koala.pdf.ui.reorder.PdfPageReorderScreen
import com.koala.pdf.ui.security.ProtectPdfScreen
import com.koala.pdf.ui.security.RemovePasswordScreen
import com.koala.pdf.ui.split.PdfSplitScreen
import com.koala.pdf.ui.theme.KoalaTheme
import com.koala.pdf.ui.viewer.PdfViewerScreen

private enum class ActiveUtilityScreen {
    HOME,
    MERGER,
    SPLIT,
    IMAGE_TO_PDF,
    PDF_TO_IMAGE,
    COMPRESSOR,
    REORDER,
    REMOVE_PASSWORD,
    PROTECT_PDF
}

class MainActivity : ComponentActivity() {

    private var activeDocumentSource by mutableStateOf<PdfDocumentSource?>(null)
    private var activeScreen by mutableStateOf(ActiveUtilityScreen.HOME)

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
                    val openResultInViewer: (PdfDocumentSource) -> Unit = { source ->
                        activeScreen = ActiveUtilityScreen.HOME
                        activeDocumentSource = source
                    }

                    if (currentDoc != null) {
                        PdfViewerScreen(
                            source = currentDoc,
                            onBack = { activeDocumentSource = null }
                        )
                    } else {
                        when (activeScreen) {
                            ActiveUtilityScreen.HOME -> HomeScreen(
                                onOpenDocument = { activeDocumentSource = it },
                                onNavigateToMerger = { activeScreen = ActiveUtilityScreen.MERGER },
                                onNavigateToSplit = { activeScreen = ActiveUtilityScreen.SPLIT },
                                onNavigateToImageToPdf = { activeScreen = ActiveUtilityScreen.IMAGE_TO_PDF },
                                onNavigateToPdfToImage = { activeScreen = ActiveUtilityScreen.PDF_TO_IMAGE },
                                onNavigateToCompressor = { activeScreen = ActiveUtilityScreen.COMPRESSOR },
                                onNavigateToReorder = { activeScreen = ActiveUtilityScreen.REORDER },
                                onNavigateToRemovePassword = { activeScreen = ActiveUtilityScreen.REMOVE_PASSWORD },
                                onNavigateToProtectPdf = { activeScreen = ActiveUtilityScreen.PROTECT_PDF }
                            )
                            ActiveUtilityScreen.MERGER -> PdfMergerScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenMergedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.SPLIT -> PdfSplitScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenExtractedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.IMAGE_TO_PDF -> ImageToPdfScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenConvertedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.PDF_TO_IMAGE -> PdfToImageScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME }
                            )
                            ActiveUtilityScreen.COMPRESSOR -> PdfCompressorScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenCompressedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.REORDER -> PdfPageReorderScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenModifiedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.REMOVE_PASSWORD -> RemovePasswordScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenDecryptedDocument = openResultInViewer
                            )
                            ActiveUtilityScreen.PROTECT_PDF -> ProtectPdfScreen(
                                onBack = { activeScreen = ActiveUtilityScreen.HOME },
                                onOpenProtectedDocument = openResultInViewer
                            )
                        }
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
            activeDocumentSource = PdfDocumentSource.FromUri.create(this, uri)
        }
    }
}
