package dev.spinshot.ui

import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.spinshot.R
import dev.spinshot.core.Scrubbing
import dev.spinshot.data.Capture
import dev.spinshot.data.CaptureRepository
import dev.spinshot.export.ExportController
import dev.spinshot.export.ExportState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class Loaded(val capture: Capture, val frames: List<ImageBitmap>)

private sealed interface LoadState {
    data object Loading : LoadState
    data object Failed : LoadState
    data class Ready(val data: Loaded) : LoadState
}

@Composable
fun ViewerScreen(
    repository: CaptureRepository,
    exporter: ExportController,
    id: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var loadedCount by remember(id) { mutableIntStateOf(0) }
    var totalCount by remember(id) { mutableIntStateOf(0) }
    var reversed by rememberSaveable(id) { mutableStateOf(false) }

    // Every frame is decoded up front: decoding during a swipe would stutter.
    val state by produceState<LoadState>(LoadState.Loading, id) {
        value = withContext(Dispatchers.IO) {
            val capture = repository.get(id) ?: return@withContext LoadState.Failed
            totalCount = capture.frames.size
            val scale = Scrubbing.decodeScale(
                capture.width,
                capture.height,
                capture.frames.size,
                // Bitmap pixels live in native memory (API 26+), so budget by free RAM.
                budgetBytes = ActivityManager.MemoryInfo()
                    .also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
                    .let { (it.availMem / 4).coerceIn(48L shl 20, 320L shl 20) },
            )
            val longSide = max(capture.width, capture.height)
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                if (scale < 1f && longSide > 0) {
                    inScaled = true
                    inDensity = longSide
                    inTargetDensity = max(1, (longSide * scale).toInt())
                }
            }
            val frames = capture.frames.mapNotNull { file ->
                ensureActive()
                BitmapFactory.decodeFile(file.path, options)?.asImageBitmap().also { loadedCount++ }
            }
            if (frames.isEmpty()) LoadState.Failed else LoadState.Ready(Loaded(capture, frames))
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            TextButton(onClick = { reversed = !reversed }) { Text(stringResource(R.string.reverse)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (val current = state) {
                LoadState.Loading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LinearProgressIndicator(
                        progress = { if (totalCount == 0) 0f else loadedCount / totalCount.toFloat() },
                    )
                    Text(stringResource(R.string.loading, loadedCount, totalCount), Modifier.padding(8.dp))
                }
                LoadState.Failed -> Text(stringResource(R.string.load_error))
                is LoadState.Ready -> FrameScrubber(current.data, reversed)
            }
        }
        Text(
            stringResource(R.string.swipe_hint),
            Modifier.align(Alignment.CenterHorizontally).padding(8.dp),
        )
        val ready = state as? LoadState.Ready
        if (ready != null) ExportBar(exporter, ready.data.capture)
    }
}

@Composable
private fun ExportBar(exporter: ExportController, capture: Capture) {
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        if (it) exporter.export(capture)
    }
    val state = exporter.state

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state is ExportState.Running && state.captureId == capture.id) {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
        val message = when {
            denied -> R.string.export_denied
            state is ExportState.Done && state.captureId == capture.id -> R.string.export_done
            state is ExportState.Failed && state.captureId == capture.id -> R.string.export_failed
            else -> null
        }
        if (message != null) Text(stringResource(message))
        Button(
            enabled = capture.frames.size > 1 && state !is ExportState.Running,
            onClick = {
                denied = false
                // Only Android 8 and 9 need a permission to write to the shared Movies folder.
                val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                    PackageManager.PERMISSION_GRANTED
                if (needsPermission) {
                    permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                } else {
                    exporter.export(capture)
                }
            },
        ) {
            Text(stringResource(if (state is ExportState.Running) R.string.exporting else R.string.export))
        }
    }
}

@Composable
private fun FrameScrubber(data: Loaded, reversed: Boolean) {
    val frames = data.frames
    val sweep = data.capture.sweepDegrees
    val scope = rememberCoroutineScope()
    // Fractional frame index; keeping the fraction makes slow drags accumulate correctly.
    val position = remember(data) {
        Animatable(0f).apply { updateBounds(0f, (frames.size - 1).toFloat()) }
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(data) {
                // Touching the image stops a running fling.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    scope.launch { position.stop() }
                }
            }
            .pointerInput(data, reversed) {
                val tracker = VelocityTracker()
                fun perPixel() = Scrubbing.framesPerPixel(frames.size, size.width, sweep, reversed)
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity().x * perPixel()
                        scope.launch {
                            position.animateDecay(velocity, exponentialDecay(frictionMultiplier = 2f))
                        }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    val step = dragAmount * perPixel()
                    scope.launch { position.snapTo(position.value + step) }
                }
            },
    ) {
        // position is read in the draw phase only, so swiping redraws without recomposing.
        val image = frames[position.value.roundToInt().coerceIn(0, frames.size - 1)]
        val scale = min(size.width / image.width, size.height / image.height)
        val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
        drawImage(
            image = image,
            dstOffset = IntOffset(
                ((size.width - drawn.width) / 2).roundToInt(),
                ((size.height - drawn.height) / 2).roundToInt(),
            ),
            dstSize = drawn,
        )
    }
}
