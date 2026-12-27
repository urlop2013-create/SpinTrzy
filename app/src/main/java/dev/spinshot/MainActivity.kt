package dev.spinshot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.spinshot.ui.CaptureScreen
import dev.spinshot.ui.GalleryScreen
import dev.spinshot.ui.ViewerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        val app = application as SpinShotApp
        val repository = app.repository

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    // Three screens do not justify a navigation library.
                    var galleryOpen by rememberSaveable { mutableStateOf(false) }
                    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
                    val openId = viewing

                    BackHandler(enabled = openId != null || galleryOpen) {
                        if (viewing != null) viewing = null else galleryOpen = false
                    }

                    when {
                        openId != null -> ViewerScreen(repository, app.exporter, openId, onBack = { viewing = null })
                        galleryOpen -> GalleryScreen(
                            repository,
                            onOpen = { viewing = it },
                            onBack = { galleryOpen = false },
                        )
                        else -> CaptureScreen(
                            repository,
                            onGallery = { galleryOpen = true },
                            onSaved = {
                                galleryOpen = true
                                viewing = it
                            },
                        )
                    }
                }
            }
        }
    }
}
