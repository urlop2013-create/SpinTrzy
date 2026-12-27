package dev.spinshot.core

/** One position of the "smooth - sharp" slider. */
data class QualityProfile(
    val stepDegrees: Float,
    /** Longer edge of a saved 3:4 frame, in pixels. */
    val longSide: Int,
    val jpegQuality: Int,
    /** Safety cap; high enough for a full 360° turn at [stepDegrees]. */
    val maxFrames: Int,
    /** Default frame interval when recording without a gyroscope. */
    val intervalMs: Int,
) {
    val shortSide get() = longSide * 3 / 4
}

data class CaptureSettings(
    val quality: Int = DEFAULT_QUALITY,
    val noGyro: Boolean = false,
    val intervalMs: Int = PROFILES[DEFAULT_QUALITY].intervalMs,
    val sweepLimitDegrees: Int = 360,
) {
    val profile get() = PROFILES[quality]

    /** Moving the slider also resets the interval to the one matching the new level. */
    fun withQuality(level: Int): CaptureSettings {
        val safe = level.coerceIn(PROFILES.indices)
        return copy(quality = safe, intervalMs = PROFILES[safe].intervalMs)
    }

    /** Guards against stale or damaged stored values. */
    fun sanitized() = copy(
        quality = quality.coerceIn(PROFILES.indices),
        intervalMs = if (intervalMs in INTERVALS_MS) intervalMs else PROFILES[DEFAULT_QUALITY].intervalMs,
        sweepLimitDegrees = if (sweepLimitDegrees in SWEEP_LIMITS) sweepLimitDegrees else 360,
    )

    companion object {
        const val DEFAULT_QUALITY = 2

        /** Ordered from smoothest to sharpest. */
        val PROFILES = listOf(
            QualityProfile(1.5f, longSide = 720, jpegQuality = 75, maxFrames = 250, intervalMs = 100),
            QualityProfile(2.0f, longSide = 960, jpegQuality = 80, maxFrames = 200, intervalMs = 150),
            QualityProfile(2.5f, longSide = 1280, jpegQuality = 88, maxFrames = 160, intervalMs = 200),
            QualityProfile(3.0f, longSide = 1440, jpegQuality = 92, maxFrames = 130, intervalMs = 250),
            QualityProfile(4.0f, longSide = 1600, jpegQuality = 95, maxFrames = 100, intervalMs = 300),
        )
        val INTERVALS_MS = listOf(100, 150, 200, 250, 300)
        val SWEEP_LIMITS = listOf(90, 180, 360)
    }
}
