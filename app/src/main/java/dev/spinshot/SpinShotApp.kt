package dev.spinshot

import android.app.Application
import dev.spinshot.data.CaptureRepository
import dev.spinshot.export.ExportController
import java.io.File

class SpinShotApp : Application() {
    val repository by lazy { CaptureRepository(File(filesDir, "captures")) }

    val exporter by lazy { ExportController(this) }

    override fun onCreate() {
        super.onCreate()
        // Runs before any screen exists, so it cannot race with an active recording.
        repository.cleanupIncomplete()
        exporter.cleanup()
    }
}
