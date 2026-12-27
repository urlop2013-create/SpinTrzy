package dev.spinshot.ui

import android.content.Context
import dev.spinshot.core.CaptureSettings

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("capture", Context.MODE_PRIVATE)

    fun load(): CaptureSettings {
        val defaults = CaptureSettings()
        return CaptureSettings(
            quality = prefs.getInt("quality", defaults.quality),
            noGyro = prefs.getBoolean("noGyro", defaults.noGyro),
            intervalMs = prefs.getInt("intervalMs", defaults.intervalMs),
            sweepLimitDegrees = prefs.getInt("sweepLimit", defaults.sweepLimitDegrees),
        ).sanitized()
    }

    fun save(settings: CaptureSettings) {
        prefs.edit()
            .putInt("quality", settings.quality)
            .putBoolean("noGyro", settings.noGyro)
            .putInt("intervalMs", settings.intervalMs)
            .putInt("sweepLimit", settings.sweepLimitDegrees)
            .apply()
    }
}
