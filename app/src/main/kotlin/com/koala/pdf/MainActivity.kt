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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.koala.pdf.core.PdfDocumentSource
import com.koala.pdf.core.RecentFilesManager
import com.koala.pdf.ui.home.HomeScreen
import com.koala.pdf.ui.theme.KoalaTheme
import com.koala.pdf.ui.viewer.PdfViewerScreen

class MainActivity : ComponentActivity() {

    private var activeDocumentSource by mutableStateOf<PdfDocumentSource?>(null)
    private lateinit var recentFilesManager: RecentFilesManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        recentFilesManager = RecentFilesManager(this)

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
                    } else {
                        HomeScreen(
                            onOpenDocument = { source ->
                                activeDocumentSource = source
                                if (source is PdfDocumentSource.FromUri) {
                                    recentFilesManager.addRecentFile(
                                        source.uri,
                                        source.displayName,
                                        source.sizeBytes
                                    )
                                }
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
            recentFilesManager.addRecentFile(uri, source.displayName, source.sizeBytes)
        }
    }
}
