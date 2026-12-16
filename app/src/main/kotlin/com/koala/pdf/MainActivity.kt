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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.ui.addimages.AddImagesToPdfScreen
import com.koala.pdf.ui.compressor.PdfCompressorScreen
import com.koala.pdf.ui.home.HomeScreen
import com.koala.pdf.ui.imagetopdf.ImageToPdfScreen
import com.koala.pdf.ui.merger.PdfMergerScreen
import com.koala.pdf.ui.pdftoimage.PdfToImageScreen
import com.koala.pdf.ui.removepages.RemovePagesScreen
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
    ADD_IMAGES_TO_PDF,
    PDF_TO_IMAGE,
    COMPRESSOR,
    REORDER,
    REMOVE_PAGES,
    REMOVE_PASSWORD,
    PROTECT_PDF
}

class MainActivity : ComponentActivity() {

    private var activeDocumentSource by mutableStateOf<PdfDocumentSource?>(null)
    private var activeScreen by mutableStateOf(ActiveUtilityScreen.HOME)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        activeDocumentSource = savedInstanceState?.getBundle(KEY_ACTIVE_DOCUMENT)?.let {
            PdfDocumentSource.fromSavedState(it)
        }
        activeScreen = savedInstanceState?.getString(KEY_ACTIVE_SCREEN)?.let { name ->
            runCatching { ActiveUtilityScreen.valueOf(name) }.getOrDefault(ActiveUtilityScreen.HOME)
        } ?: ActiveUtilityScreen.HOME

        // Restoring state must not replay the original external VIEW intent over a newer document.
        if (savedInstanceState == null) {
            handleIntent(intent)
        }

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
                    val goHome = { activeScreen = ActiveUtilityScreen.HOME }

                    if (currentDoc != null) {
                        key(currentDoc) {
                            PdfViewerScreen(
                                source = currentDoc,
                                onBack = { activeDocumentSource = null }
                            )
                        }
                    } else {
                        when (activeScreen) {
                            ActiveUtilityScreen.HOME -> HomeScreen(
                                onOpenDocument = { activeDocumentSource = it },
                                onNavigateToMerger = { activeScreen = ActiveUtilityScreen.MERGER },
                                onNavigateToSplit = { activeScreen = ActiveUtilityScreen.SPLIT },
                                onNavigateToImageToPdf = { activeScreen = ActiveUtilityScreen.IMAGE_TO_PDF },
                                onNavigateToAddImagesToPdf = { activeScreen = ActiveUtilityScreen.ADD_IMAGES_TO_PDF },
                                onNavigateToPdfToImage = { activeScreen = ActiveUtilityScreen.PDF_TO_IMAGE },
                                onNavigateToCompressor = { activeScreen = ActiveUtilityScreen.COMPRESSOR },
                                onNavigateToReorder = { activeScreen = ActiveUtilityScreen.REORDER },
                                onNavigateToRemovePages = { activeScreen = ActiveUtilityScreen.REMOVE_PAGES },
                                onNavigateToRemovePassword = { activeScreen = ActiveUtilityScreen.REMOVE_PASSWORD },
                                onNavigateToProtectPdf = { activeScreen = ActiveUtilityScreen.PROTECT_PDF }
                            )
                            ActiveUtilityScreen.MERGER -> PdfMergerScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.SPLIT -> PdfSplitScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.IMAGE_TO_PDF -> ImageToPdfScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.ADD_IMAGES_TO_PDF -> AddImagesToPdfScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.PDF_TO_IMAGE -> PdfToImageScreen(goHome)
                            ActiveUtilityScreen.COMPRESSOR -> PdfCompressorScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.REORDER -> PdfPageReorderScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.REMOVE_PAGES -> RemovePagesScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.REMOVE_PASSWORD -> RemovePasswordScreen(goHome, openResultInViewer)
                            ActiveUtilityScreen.PROTECT_PDF -> ProtectPdfScreen(goHome, openResultInViewer)
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        activeDocumentSource?.let { outState.putBundle(KEY_ACTIVE_DOCUMENT, it.toSavedState()) }
        outState.putString(KEY_ACTIVE_SCREEN, activeScreen.name)
        super.onSaveInstanceState(outState)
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

    companion object {
        private const val KEY_ACTIVE_DOCUMENT = "active_document"
        private const val KEY_ACTIVE_SCREEN = "active_screen"
    }
}
