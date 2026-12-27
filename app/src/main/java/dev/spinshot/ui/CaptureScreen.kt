package dev.spinshot.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.spinshot.R
import dev.spinshot.capture.FrameRecorder
import dev.spinshot.capture.RecordingEvent
import dev.spinshot.capture.RotationSensor
import dev.spinshot.core.CaptureMode
import dev.spinshot.data.CaptureRepository
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CaptureScreen(
    repository: CaptureRepository,
    onGallery: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(hasPermission()) }
    var denied by remember { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    // The user may grant the permission in system settings and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasPermission() }

    if (granted) {
        Recorder(repository, onGallery, onSaved)
    } else {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.permission_needed))
            Button(
                onClick = { request.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.padding(top = 16.dp),
            ) { Text(stringResource(R.string.grant_permission)) }
            if (denied) {
                TextButton(onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                }) { Text(stringResource(R.string.open_settings)) }
            }
            TextButton(onClick = onGallery) { Text(stringResource(R.string.gallery)) }
        }
    }
}

@Composable
private fun Recorder(
    repository: CaptureRepository,
    onGallery: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val saved by rememberUpdatedState(onSaved)

    var recording by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<RecordingEvent.Progress?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    var cameraReady by remember { mutableStateOf(false) }

    val sensor = remember { RotationSensor(context.applicationContext) }
    val store = remember { SettingsStore(context.applicationContext) }
    var settings by remember { mutableStateOf(store.load()) }
    var settingsOpen by remember { mutableStateOf(false) }
    val mode = if (sensor.isAvailable && !settings.noGyro) CaptureMode.ROTATION else CaptureMode.TIME
    val longSide = settings.profile.longSide
    val worker = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            // TextureView based, so the grid composes reliably on top of it.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val recorder = remember {
        FrameRecorder(
            repository = repository,
            worker = worker,
            main = ContextCompat.getMainExecutor(context),
            yaw = { sensor.yawDegrees },
        ) { event ->
            if (event is RecordingEvent.Progress) {
                progress = event
            } else {
                recording = false
                saving = false
                when (event) {
                    is RecordingEvent.Saved -> saved(event.id)
                    RecordingEvent.TooShort -> message = R.string.too_short
                    else -> message = R.string.save_error
                }
            }
        }
    }

    fun stopRecording() {
        if (!recording || saving) return
        saving = true
        recorder.stop()
    }

    LifecycleResumeEffect(sensor) {
        sensor.start()
        onPauseOrDispose { sensor.stop() }
    }
    // Keep what was recorded if the app goes to the background.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stopRecording() }

    DisposableEffect(Unit) {
        onDispose {
            recorder.stop() // queued tasks still run after shutdown()
            worker.shutdown()
        }
    }

    // Rebinds when the quality level asks for a different frame size.
    DisposableEffect(lifecycleOwner, longSide) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var analysis: ImageAnalysis? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (disposed) return@addListener
            try {
                val cameraProvider = future.get()
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                // Same aspect ratio for both, so what you see is what gets saved.
                val previewSize = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
                val frameSize = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            // Sensor orientation is landscape; the recorder shrinks any excess.
                            Size(longSide, longSide * 3 / 4),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .build()
                val preview = Preview.Builder()
                    .setResolutionSelector(previewSize)
                    .setTargetRotation(rotation)
                    .build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val frames = ImageAnalysis.Builder()
                    .setResolutionSelector(frameSize)
                    .setTargetRotation(rotation)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { it.setAnalyzer(worker, recorder) }
                val selector =
                    if (cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    } else {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, frames)
                provider = cameraProvider
                analysis = frames
                cameraReady = true
            } catch (e: Exception) {
                Log.e("CaptureScreen", "Cannot bind camera", e)
                message = R.string.camera_error
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            cameraReady = false
            analysis?.clearAnalyzer()
            provider?.unbindAll()
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { settingsOpen = !settingsOpen }, enabled = !recording) {
                Text(stringResource(if (settingsOpen) R.string.settings_close else R.string.settings))
            }
            TextButton(onClick = onGallery, enabled = !recording) { Text(stringResource(R.string.gallery)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(3f / 4f)) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                ThirdsGrid(Modifier.fillMaxSize())
            }
        }
        if (settingsOpen && !recording) {
            SettingsPanel(settings, hasSensor = sensor.isAvailable) {
                settings = it
                store.save(it)
                message = null
            }
        }
        val current = progress
        if (recording && current != null) {
            val turned = abs(current.sweepDegrees)
            LinearProgressIndicator(
                progress = {
                    if (mode == CaptureMode.ROTATION) {
                        (turned / settings.sweepLimitDegrees).coerceAtMost(1f)
                    } else {
                        current.frames / current.maxFrames.toFloat()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                if (mode == CaptureMode.ROTATION) {
                    stringResource(
                        R.string.angle_frames,
                        turned.roundToInt(),
                        settings.sweepLimitDegrees,
                        current.frames,
                    )
                } else {
                    stringResource(R.string.frames_only, current.frames, current.maxFrames)
                },
                Modifier.padding(8.dp),
            )
        } else {
            val hint = message
                ?: if (mode == CaptureMode.ROTATION) R.string.hint_rotation else R.string.hint_time
            Text(
                stringResource(hint),
                Modifier.padding(8.dp),
                color = if (message != null) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
        Button(
            enabled = cameraReady && !saving,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
            modifier = Modifier.padding(16.dp),
            onClick = {
                if (recording) {
                    stopRecording()
                } else {
                    message = null
                    progress = null
                    recording = true
                    settingsOpen = false
                    recorder.start(mode, settings)
                }
            },
        ) {
            Text(
                stringResource(
                    when {
                        saving -> R.string.saving
                        recording -> R.string.stop
                        else -> R.string.record
                    },
                ),
            )
        }
    }
}

/** Fixed rule-of-thirds guide; drawn on screen only, never into the saved frames. */
@Composable
private fun ThirdsGrid(modifier: Modifier) {
    Canvas(modifier) {
        val color = Color.White.copy(alpha = 0.5f)
        val stroke = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3
            val y = size.height * i / 3
            drawLine(color, Offset(x, 0f), Offset(x, size.height), stroke)
            drawLine(color, Offset(0f, y), Offset(size.width, y), stroke)
        }
    }
}
