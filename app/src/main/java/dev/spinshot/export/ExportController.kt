package dev.spinshot.export

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.spinshot.data.Capture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val captureId: String, val progress: Float) : ExportState
    data class Done(val captureId: String) : ExportState
    data class Failed(val captureId: String) : ExportState
}

/**
 * Lives as long as the process, so leaving the viewer does not cancel an export.
 * Runs one export at a time.
 */
class ExportController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val temp get() = File(context.cacheDir, "export.mp4")

    var state by mutableStateOf<ExportState>(ExportState.Idle)
        private set

    /** Call from the main thread. */
    fun export(capture: Capture) {
        if (state is ExportState.Running) return
        state = ExportState.Running(capture.id, 0f)
        scope.launch {
            state = try {
                VideoEncoder.encode(capture, temp) { state = ExportState.Running(capture.id, it) }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT)
                    .format(Date(capture.createdAtMillis))
                GalleryPublisher.publish(context, temp, "SpinShot_$stamp")
                ExportState.Done(capture.id)
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                ExportState.Failed(capture.id)
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Export ran out of memory", e)
                ExportState.Failed(capture.id)
            } finally {
                temp.delete()
            }
        }
    }

    /** Removes a file left by a process killed mid-export. Call only at app start. */
    fun cleanup() {
        temp.delete()
    }

    private companion object {
        const val TAG = "ExportController"
    }
}
