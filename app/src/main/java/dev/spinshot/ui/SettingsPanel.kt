package dev.spinshot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.spinshot.R
import dev.spinshot.core.CaptureSettings
import kotlin.math.roundToInt

@Composable
fun SettingsPanel(
    settings: CaptureSettings,
    hasSensor: Boolean,
    onChange: (CaptureSettings) -> Unit,
) {
    val timeMode = settings.noGyro || !hasSensor
    // Applied on release: every change of resolution restarts the camera.
    var slider by remember(settings.quality) { mutableFloatStateOf(settings.quality.toFloat()) }
    val shown = CaptureSettings.PROFILES[slider.roundToInt()]

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.smooth))
            Text(stringResource(R.string.sharp))
        }
        Slider(
            value = slider,
            onValueChange = { slider = it },
            onValueChangeFinished = { onChange(settings.withQuality(slider.roundToInt())) },
            valueRange = 0f..CaptureSettings.PROFILES.lastIndex.toFloat(),
            steps = CaptureSettings.PROFILES.size - 2,
        )
        Text(
            if (timeMode) {
                stringResource(R.string.profile_time, shown.shortSide, shown.longSide, shown.maxFrames)
            } else {
                stringResource(
                    R.string.profile_rotation,
                    shown.shortSide,
                    shown.longSide,
                    shown.stepDegrees,
                    shown.maxFrames,
                )
            },
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.no_gyro), Modifier.weight(1f))
            Switch(
                checked = timeMode,
                enabled = hasSensor,
                onCheckedChange = { onChange(settings.copy(noGyro = it)) },
            )
        }

        if (timeMode) {
            Text(stringResource(R.string.interval))
            Choices(CaptureSettings.INTERVALS_MS, settings.intervalMs, { it.toString() }) {
                onChange(settings.copy(intervalMs = it))
            }
        } else {
            Text(stringResource(R.string.sweep_limit))
            Choices(CaptureSettings.SWEEP_LIMITS, settings.sweepLimitDegrees, { "$it°" }) {
                onChange(settings.copy(sweepLimitDegrees = it))
            }
        }
    }
}

@Composable
private fun Choices(options: List<Int>, selected: Int, label: (Int) -> String, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (option in options) {
            val modifier = Modifier.weight(1f)
            val content = PaddingValues(0.dp)
            if (option == selected) {
                Button(onClick = {}, modifier = modifier, contentPadding = content) { Text(label(option)) }
            } else {
                OutlinedButton(onClick = { onSelect(option) }, modifier = modifier, contentPadding = content) {
                    Text(label(option))
                }
            }
        }
    }
}
